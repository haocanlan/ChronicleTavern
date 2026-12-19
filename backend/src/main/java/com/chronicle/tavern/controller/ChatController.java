package com.chronicle.tavern.controller;

import com.chronicle.tavern.common.ApiResponse;
import com.chronicle.tavern.common.BusinessException;
import com.chronicle.tavern.dto.*;
import com.chronicle.tavern.security.CurrentUserContext;
import com.chronicle.tavern.service.ChatService;
import com.chronicle.tavern.service.ChatStreamRegistry;
import com.chronicle.tavern.service.gateway.LlmChatRequest;
import com.chronicle.tavern.service.gateway.LlmGateway;
import com.chronicle.tavern.service.gateway.LlmStreamEvent;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

@RestController
@RequestMapping("/api/chat/sessions")
public class ChatController {

    private static final Logger log = LoggerFactory.getLogger(ChatController.class);
    private static final long SSE_TIMEOUT_MS = 180_000L;

    private final ChatService chatService;
    private final ChatStreamRegistry chatStreamRegistry;
    private final LlmGateway llmGateway;
    private final ObjectMapper objectMapper;
    private final ExecutorService chatStreamExecutor;

    public ChatController(
            ChatService chatService,
            ChatStreamRegistry chatStreamRegistry,
            LlmGateway llmGateway,
            ObjectMapper objectMapper
    ) {
        this.chatService = chatService;
        this.chatStreamRegistry = chatStreamRegistry;
        this.llmGateway = llmGateway;
        this.objectMapper = objectMapper;
        AtomicInteger counter = new AtomicInteger(1);
        ThreadFactory factory = runnable -> {
            Thread t = new Thread(runnable, "chat-sse-worker-" + counter.getAndIncrement());
            t.setDaemon(true);
            return t;
        };
        this.chatStreamExecutor = new ThreadPoolExecutor(
                4,
                32,
                60L,
                TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(128),
                factory,
                new ThreadPoolExecutor.CallerRunsPolicy()
        );
    }

    @PreDestroy
    public void shutdown() {
        chatStreamExecutor.shutdown();
    }

    @GetMapping
    public ApiResponse<List<ChatSessionSummaryResponse>> listSessions() {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok(chatService.listMySessions(userId));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<ChatSessionDetailResponse>> createSession(
            @Valid @RequestBody CreateChatSessionRequest request
    ) {
        Long userId = CurrentUserContext.requireUserId();
        ChatSessionDetailResponse detail = chatService.createSession(userId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok("会话创建成功", detail));
    }

    @GetMapping("/{id}")
    public ApiResponse<ChatSessionDetailResponse> getSession(@PathVariable("id") Long id) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok(chatService.getSessionDetail(id, userId));
    }

    @PatchMapping("/{id}")
    public ApiResponse<ChatSessionDetailResponse> updateSession(
            @PathVariable("id") Long id,
            @Valid @RequestBody UpdateChatSessionRequest request
    ) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok("会话配置已更新", chatService.updateSession(id, userId, request));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> deleteSession(@PathVariable("id") Long id) {
        Long userId = CurrentUserContext.requireUserId();
        chatService.deleteSession(id, userId);
        return ApiResponse.ok("会话已删除", null);
    }

    @PutMapping("/{id}/worldbooks")
    public ApiResponse<ChatSessionDetailResponse> updateWorldbooks(
            @PathVariable("id") Long id,
            @Valid @RequestBody UpdateSessionWorldbooksRequest request
    ) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok("会话世界书配置已更新", chatService.updateSessionWorldbooks(id, userId, request));
    }

    @PatchMapping("/{id}/worldbooks/entries/{entryId}")
    public ApiResponse<ChatSessionDetailResponse> toggleWorldbookEntry(
            @PathVariable("id") Long id,
            @PathVariable("entryId") Long entryId,
            @Valid @RequestBody ToggleSessionWorldbookEntryRequest request
    ) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok(
                "词条开关已更新",
                chatService.toggleSessionWorldbookEntry(id, entryId, userId, Boolean.TRUE.equals(request.getEnabled()))
        );
    }

    @PostMapping("/{id}/stop")
    public ApiResponse<StopChatStreamResponse> stopStream(
            @PathVariable("id") Long id,
            @RequestBody(required = false) StopChatStreamRequest request
    ) {
        Long userId = CurrentUserContext.requireUserId();
        String streamId = request != null ? request.getStreamId() : null;
        return ApiResponse.ok(chatService.stopActiveStream(id, userId, streamId));
    }

    @PostMapping(value = "/{id}/messages/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamMessage(
            @PathVariable("id") Long sessionId,
            @Valid @RequestBody SendChatMessageRequest request
    ) {
        Long userId = CurrentUserContext.requireUserId();
        chatService.verifySessionOwnershipForStream(sessionId, userId);

        String streamId = (request.getStreamId() != null && !request.getStreamId().isBlank())
                ? request.getStreamId().trim()
                : UUID.randomUUID().toString();

        ChatStreamRegistry.ActiveStreamHandle handle = new ChatStreamRegistry.ActiveStreamHandle(
                streamId,
                sessionId,
                userId
        );
        if (!chatStreamRegistry.tryRegister(handle)) {
            throw new BusinessException(HttpStatus.CONFLICT, "当前会话正在生成回复，请先停止或等待本轮生成完成");
        }

        ChatService.PreparedChatTurn turn;
        try {
            turn = chatService.prepareStreamTurn(sessionId, userId, request);
        } catch (RuntimeException ex) {
            chatStreamRegistry.unregister(handle);
            handle.markFinished(ChatService.STATUS_ERROR, null);
            throw ex;
        }

        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        AtomicBoolean emitterClosed = new AtomicBoolean(false);
        AtomicBoolean finished = new AtomicBoolean(false);

        emitter.onCompletion(() -> {
            emitterClosed.set(true);
            if (!finished.get()) {
                handle.cancel();
            }
        });
        emitter.onTimeout(() -> {
            emitterClosed.set(true);
            if (!finished.get()) {
                handle.cancel();
            }
            completeQuietly(emitter, emitterClosed);
        });
        emitter.onError(ex -> {
            emitterClosed.set(true);
            if (!finished.get()) {
                handle.cancel();
            }
        });

        chatStreamExecutor.execute(() -> executeStreamingTurn(turn, handle, emitter, emitterClosed, finished, userId));
        return emitter;
    }

    private void executeStreamingTurn(
            ChatService.PreparedChatTurn turn,
            ChatStreamRegistry.ActiveStreamHandle handle,
            SseEmitter emitter,
            AtomicBoolean emitterClosed,
            AtomicBoolean finished,
            Long userId
    ) {
        StringBuilder proseBuilder = new StringBuilder();
        boolean streamFailed = false;
        String errorMessage = null;

        try {
            Map<String, Object> startPayload = new LinkedHashMap<>();
            startPayload.put("streamId", handle.getStreamId());
            startPayload.put("sessionId", turn.sessionId());
            startPayload.put("userNode", turn.userNode());
            startPayload.put("modelName", turn.modelConfig().getModelName());
            startPayload.put("matchedWorldbookEntries", turn.assembledPrompt().matchedWorldbookEntries());
            startPayload.put("trimmedHistoryCount", turn.assembledPrompt().trimmedHistoryCount());
            startPayload.put("estimatedPromptTokens", turn.assembledPrompt().estimatedPromptTokens());
            startPayload.put("effectivePromptBudget", turn.assembledPrompt().effectivePromptBudget());
            sendEvent(emitter, emitterClosed, handle, "start", startPayload);

            if (!handle.isCancelled()) {
                LlmChatRequest llmRequest = new LlmChatRequest(
                        turn.assembledPrompt().messages(),
                        turn.character().getName(),
                        parseJsonOrNull(turn.character().getRpgSchemaJson()),
                        null
                );

                llmGateway.streamChat(
                        turn.modelConfig(),
                        llmRequest,
                        event -> handleGatewayEvent(event, proseBuilder, emitter, emitterClosed, handle),
                        handle.getCancellation()
                );
            }
        } catch (Exception ex) {
            if (!handle.isCancelled()) {
                streamFailed = true;
                errorMessage = ex.getMessage() != null && !ex.getMessage().isBlank()
                        ? ex.getMessage()
                        : "模型流式生成失败";
                log.warn("Chat SSE stream failed for sessionId={}: {}", turn.sessionId(), errorMessage);
            }
        } finally {
            // Clear interrupt flag before JDBC persistence so MySQL driver never sees an interrupted thread
            Thread.interrupted();

            boolean wasInterrupted = handle.isCancelled();
            String finalStatus;
            ChatMessageNodeResponse persistedAssistant = null;
            String accumulated = proseBuilder.toString();

            try {
                if (wasInterrupted) {
                    finalStatus = ChatService.STATUS_INTERRUPTED;
                    if (!accumulated.isEmpty()) {
                        persistedAssistant = chatService.persistAssistantTurn(
                                turn.sessionId(),
                                userId,
                                turn.userNode().id(),
                                accumulated,
                                ChatService.STATUS_INTERRUPTED,
                                turn.modelConfig().getModelName(),
                                turn.inheritedRpgStateSnapshotJson()
                        );
                    }
                } else if (streamFailed) {
                    finalStatus = ChatService.STATUS_ERROR;
                    if (!accumulated.isEmpty()) {
                        persistedAssistant = chatService.persistAssistantTurn(
                                turn.sessionId(),
                                userId,
                                turn.userNode().id(),
                                accumulated,
                                ChatService.STATUS_INTERRUPTED,
                                turn.modelConfig().getModelName(),
                                turn.inheritedRpgStateSnapshotJson()
                        );
                    }
                } else {
                    finalStatus = ChatService.STATUS_COMPLETED;
                    persistedAssistant = chatService.persistAssistantTurn(
                            turn.sessionId(),
                            userId,
                            turn.userNode().id(),
                            accumulated,
                            ChatService.STATUS_COMPLETED,
                            turn.modelConfig().getModelName(),
                            turn.inheritedRpgStateSnapshotJson()
                    );
                }
            } catch (Exception persistEx) {
                log.error("Failed to persist assistant node for sessionId={}: {}", turn.sessionId(), persistEx.getMessage(), persistEx);
                finalStatus = ChatService.STATUS_ERROR;
                if (errorMessage == null) {
                    errorMessage = "保存回复内容失败";
                }
            }

            finished.set(true);
            chatStreamRegistry.unregister(handle);
            handle.markFinished(finalStatus, persistedAssistant);

            if (!emitterClosed.get()) {
                if (streamFailed && !wasInterrupted) {
                    Map<String, Object> errPayload = new LinkedHashMap<>();
                    errPayload.put("streamId", handle.getStreamId());
                    errPayload.put("message", errorMessage != null ? errorMessage : "模型流式生成失败");
                    if (persistedAssistant != null) {
                        errPayload.put("assistantNode", persistedAssistant);
                    }
                    sendEventQuietly(emitter, emitterClosed, "error", errPayload);
                } else {
                    Map<String, Object> donePayload = new LinkedHashMap<>();
                    donePayload.put("streamId", handle.getStreamId());
                    donePayload.put("sessionId", turn.sessionId());
                    donePayload.put("status", finalStatus);
                    donePayload.put("userNode", turn.userNode());
                    donePayload.put("assistantNode", persistedAssistant);
                    donePayload.put("matchedWorldbookEntries", turn.assembledPrompt().matchedWorldbookEntries());
                    donePayload.put("trimmedHistoryCount", turn.assembledPrompt().trimmedHistoryCount());
                    donePayload.put("estimatedPromptTokens", turn.assembledPrompt().estimatedPromptTokens());
                    donePayload.put("effectivePromptBudget", turn.assembledPrompt().effectivePromptBudget());
                    sendEventQuietly(emitter, emitterClosed, "done", donePayload);
                }
                completeQuietly(emitter, emitterClosed);
            }
        }
    }

    private void handleGatewayEvent(
            LlmStreamEvent event,
            StringBuilder proseBuilder,
            SseEmitter emitter,
            AtomicBoolean emitterClosed,
            ChatStreamRegistry.ActiveStreamHandle handle
    ) {
        if (event == null || handle.isCancelled()) {
            return;
        }
        if ("CHUNK".equalsIgnoreCase(event.type()) && event.content() != null && !event.content().isEmpty()) {
            if (sendEvent(emitter, emitterClosed, handle, "token", Map.of("content", event.content()))) {
                proseBuilder.append(event.content());
            }
        } else if ("ERROR".equalsIgnoreCase(event.type())) {
            throw new IllegalStateException(event.content() != null ? event.content() : "上游模型返回错误");
        }
        // Note: RPG_STATE events are silently suppressed from prose tokens here and will be processed by Issue #9.
    }

    private boolean sendEvent(
            SseEmitter emitter,
            AtomicBoolean emitterClosed,
            ChatStreamRegistry.ActiveStreamHandle handle,
            String eventName,
            Object data
    ) {
        if (emitterClosed.get() || handle.isCancelled()) {
            return false;
        }
        try {
            emitter.send(SseEmitter.event()
                    .name(eventName)
                    .data(data, MediaType.APPLICATION_JSON));
            return true;
        } catch (IOException | IllegalStateException ex) {
            log.debug("Client disconnected during SSE send (event={}): {}", eventName, ex.getMessage());
            emitterClosed.set(true);
            handle.cancel();
            return false;
        }
    }

    private void sendEventQuietly(
            SseEmitter emitter,
            AtomicBoolean emitterClosed,
            String eventName,
            Object data
    ) {
        if (emitterClosed.get()) {
            return;
        }
        try {
            emitter.send(SseEmitter.event()
                    .name(eventName)
                    .data(data, MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException ex) {
            emitterClosed.set(true);
        }
    }

    private void completeQuietly(SseEmitter emitter, AtomicBoolean emitterClosed) {
        emitterClosed.set(true);
        try {
            emitter.complete();
        } catch (IllegalStateException ex) {
            log.debug("SSE emitter already completed: {}", ex.getMessage());
        }
    }

    private JsonNode parseJsonOrNull(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(json);
        } catch (JsonProcessingException ex) {
            return null;
        }
    }
}
