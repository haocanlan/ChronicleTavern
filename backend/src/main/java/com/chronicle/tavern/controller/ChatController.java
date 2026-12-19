package com.chronicle.tavern.controller;

import com.chronicle.tavern.common.ApiResponse;
import com.chronicle.tavern.common.BusinessException;
import com.chronicle.tavern.dto.*;
import com.chronicle.tavern.security.CurrentUserContext;
import com.chronicle.tavern.service.ChatService;
import com.chronicle.tavern.service.ChatStreamRegistry;
import com.chronicle.tavern.service.RpgStateEngineService;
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
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

@RestController
@RequestMapping("/api/chat/sessions")
public class ChatController {

    private static final Logger log = LoggerFactory.getLogger(ChatController.class);
    private static final long SSE_TIMEOUT_MS = 180_000L;

    private final ChatService chatService;
    private final ChatStreamRegistry chatStreamRegistry;
    private final RpgStateEngineService rpgStateEngineService;
    private final LlmGateway llmGateway;
    private final ObjectMapper objectMapper;
    private final ExecutorService chatStreamExecutor;

    public ChatController(
            ChatService chatService,
            ChatStreamRegistry chatStreamRegistry,
            RpgStateEngineService rpgStateEngineService,
            LlmGateway llmGateway,
            ObjectMapper objectMapper
    ) {
        this.chatService = chatService;
        this.chatStreamRegistry = chatStreamRegistry;
        this.rpgStateEngineService = rpgStateEngineService;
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

    @PatchMapping("/{id}/rpg-state")
    public ApiResponse<UpdateRpgStateResponse> updateNodeRpgState(
            @PathVariable("id") Long id,
            @Valid @RequestBody UpdateRpgStateRequest request
    ) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok("RPG 状态快照已更新", chatService.updateNodeRpgState(id, userId, request));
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

    @GetMapping("/{id}/tree")
    public ApiResponse<ChatTreeResponse> getSessionTree(@PathVariable("id") Long id) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok(chatService.getSessionTree(id, userId));
    }

    @PostMapping("/{id}/nodes/{nodeId}/checkout")
    public ApiResponse<ChatSessionDetailResponse> checkoutNode(
            @PathVariable("id") Long id,
            @PathVariable("nodeId") Long nodeId,
            @RequestBody(required = false) CheckoutNodeRequest request
    ) {
        Long userId = CurrentUserContext.requireUserId();
        boolean followToLeaf = request != null && Boolean.TRUE.equals(request.getFollowToLeaf());
        return ApiResponse.ok("时空跳转成功", chatService.checkoutNode(id, nodeId, userId, followToLeaf));
    }

    @PatchMapping("/{id}/nodes/{nodeId}")
    public ApiResponse<ChatMessageNodeResponse> updateNodeLabel(
            @PathVariable("id") Long id,
            @PathVariable("nodeId") Long nodeId,
            @Valid @RequestBody UpdateChatNodeRequest request
    ) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok("分支标签已更新", chatService.updateNodeLabel(id, nodeId, userId, request));
    }

    @GetMapping("/{id}/nodes/{nodeId}/delete-preview")
    public ApiResponse<DeleteBranchPreviewResponse> previewDeleteBranch(
            @PathVariable("id") Long id,
            @PathVariable("nodeId") Long nodeId
    ) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok(chatService.previewDeleteBranch(id, nodeId, userId));
    }

    @DeleteMapping("/{id}/nodes/{nodeId}")
    public ApiResponse<DeleteBranchResponse> deleteBranch(
            @PathVariable("id") Long id,
            @PathVariable("nodeId") Long nodeId
    ) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok("分支子树已删除", chatService.deleteBranch(id, nodeId, userId));
    }

    @PostMapping("/{id}/nodes/{nodeId}/edit-fork")
    public ApiResponse<ChatSessionDetailResponse> editForkAssistantNode(
            @PathVariable("id") Long id,
            @PathVariable("nodeId") Long nodeId,
            @Valid @RequestBody EditForkNodeRequest request
    ) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok("已创建编辑后的平行分支", chatService.editForkAssistantNode(id, nodeId, userId, request));
    }

    @PostMapping("/{id}/export/markdown/preview")
    public ApiResponse<ExportMarkdownResponse> previewMarkdownExport(
            @PathVariable("id") Long id,
            @RequestBody(required = false) ExportMarkdownRequest request
    ) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok(chatService.exportMarkdownReport(id, userId, request));
    }

    @PostMapping("/{id}/export/markdown")
    public ResponseEntity<byte[]> exportMarkdown(
            @PathVariable("id") Long id,
            @RequestBody(required = false) ExportMarkdownRequest request
    ) {
        Long userId = CurrentUserContext.requireUserId();
        ExportMarkdownResponse export = chatService.exportMarkdownReport(id, userId, request);
        byte[] bytes = export.markdown().getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "markdown", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, buildMarkdownContentDisposition(export.filename()))
                .header("X-Export-Polished", String.valueOf(export.polished()))
                .body(bytes);
    }

    @PostMapping(value = "/{id}/messages/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamMessage(
            @PathVariable("id") Long sessionId,
            @Valid @RequestBody SendChatMessageRequest request
    ) {
        Long userId = CurrentUserContext.requireUserId();
        return launchStreamingTurn(
                sessionId,
                userId,
                request.getStreamId(),
                () -> chatService.prepareStreamTurn(sessionId, userId, request)
        );
    }

    @PostMapping(value = "/{id}/nodes/{nodeId}/fork/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter forkFromNodeStream(
            @PathVariable("id") Long sessionId,
            @PathVariable("nodeId") Long nodeId,
            @Valid @RequestBody SendChatMessageRequest request
    ) {
        Long userId = CurrentUserContext.requireUserId();
        request.setParentNodeId(nodeId);
        return launchStreamingTurn(
                sessionId,
                userId,
                request.getStreamId(),
                () -> chatService.prepareStreamTurn(sessionId, userId, request)
        );
    }

    @PostMapping(value = "/{id}/nodes/{nodeId}/regenerate/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter regenerateNodeStream(
            @PathVariable("id") Long sessionId,
            @PathVariable("nodeId") Long nodeId,
            @Valid @RequestBody(required = false) RegenerateNodeRequest request
    ) {
        Long userId = CurrentUserContext.requireUserId();
        RegenerateNodeRequest effectiveReq = request != null ? request : new RegenerateNodeRequest();
        return launchStreamingTurn(
                sessionId,
                userId,
                effectiveReq.getStreamId(),
                () -> chatService.prepareRegenerateTurn(sessionId, nodeId, userId, effectiveReq)
        );
    }

    @PostMapping(value = "/{id}/nodes/{nodeId}/edit-fork/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter editForkNodeStream(
            @PathVariable("id") Long sessionId,
            @PathVariable("nodeId") Long nodeId,
            @Valid @RequestBody EditForkNodeRequest request
    ) {
        Long userId = CurrentUserContext.requireUserId();
        return launchStreamingTurn(
                sessionId,
                userId,
                request.getStreamId(),
                () -> chatService.prepareEditForkStreamTurn(sessionId, nodeId, userId, request)
        );
    }

    private SseEmitter launchStreamingTurn(
            Long sessionId,
            Long userId,
            String requestedStreamId,
            Supplier<ChatService.PreparedChatTurn> turnPreparer
    ) {
        chatService.verifySessionOwnershipForStream(sessionId, userId);

        String streamId = (requestedStreamId != null && !requestedStreamId.isBlank())
                ? requestedStreamId.trim()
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
            turn = turnPreparer.get();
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

    private static final class CapturedRpgSignal {
        Map<String, Object> delta;
        boolean malformed;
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
        CapturedRpgSignal rpgSignal = new CapturedRpgSignal();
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
            startPayload.put("activeRuleIds", turn.inheritedSnapshot() != null
                    ? turn.inheritedSnapshot().getActiveRuleIds()
                    : List.of());
            sendEvent(emitter, emitterClosed, handle, "start", startPayload);

            if (!handle.isCancelled()) {
                LlmChatRequest llmRequest = new LlmChatRequest(
                        turn.assembledPrompt().messages(),
                        turn.character().getName(),
                        parseJsonOrNull(turn.character().getRpgSchemaJson()),
                        rpgStateEngineService.snapshotToMap(turn.inheritedSnapshot()),
                        turn.variationIndex()
                );

                llmGateway.streamChat(
                        turn.modelConfig(),
                        llmRequest,
                        event -> handleGatewayEvent(event, proseBuilder, rpgSignal, emitter, emitterClosed, handle),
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
            boolean rpgEnabled = turn.rpgSchema() != null && turn.rpgSchema().isEnabled();
            String finalStatus;
            ChatMessageNodeResponse persistedAssistant = null;
            RpgStateEngineService.StateTransitionResult stateResult = null;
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
                                turn.inheritedRpgStateSnapshotJson(),
                                null,
                                turn.assistantBranchLabel()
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
                                turn.inheritedRpgStateSnapshotJson(),
                                null,
                                turn.assistantBranchLabel()
                        );
                    }
                } else {
                    finalStatus = ChatService.STATUS_COMPLETED;
                    String nextSnapshotJson = turn.inheritedRpgStateSnapshotJson();
                    String nextDeltaJson = null;

                    if (rpgEnabled) {
                        if (rpgSignal.delta != null) {
                            stateResult = rpgStateEngineService.applyLlmDelta(
                                    turn.rpgSchema(),
                                    turn.inheritedSnapshot(),
                                    rpgSignal.delta
                            );
                        } else if (rpgSignal.malformed) {
                            stateResult = rpgStateEngineService.buildDegradedTransition(
                                    turn.rpgSchema(),
                                    turn.inheritedSnapshot(),
                                    RpgStateEngineService.DEGRADE_MALFORMED_JSON,
                                    RpgStateEngineService.SOURCE_FALLBACK
                            );
                        } else {
                            stateResult = rpgStateEngineService.buildDegradedTransition(
                                    turn.rpgSchema(),
                                    turn.inheritedSnapshot(),
                                    RpgStateEngineService.DEGRADE_MISSING_TAG,
                                    RpgStateEngineService.SOURCE_FALLBACK
                            );
                        }
                        if (stateResult != null) {
                            nextSnapshotJson = rpgStateEngineService.toJson(stateResult.snapshot());
                            nextDeltaJson = rpgStateEngineService.toJson(stateResult.delta());
                        }
                    }

                    persistedAssistant = chatService.persistAssistantTurn(
                            turn.sessionId(),
                            userId,
                            turn.userNode().id(),
                            accumulated,
                            ChatService.STATUS_COMPLETED,
                            turn.modelConfig().getModelName(),
                            nextSnapshotJson,
                            nextDeltaJson,
                            turn.assistantBranchLabel()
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
                    if (!wasInterrupted && rpgEnabled && stateResult != null && persistedAssistant != null) {
                        Map<String, Object> statePayload = new LinkedHashMap<>();
                        statePayload.put("streamId", handle.getStreamId());
                        statePayload.put("sessionId", turn.sessionId());
                        statePayload.put("nodeId", persistedAssistant.id());
                        statePayload.put("snapshot", stateResult.snapshot());
                        statePayload.put("delta", stateResult.delta());
                        statePayload.put("newlyUnlockedMilestones", stateResult.delta().getNewlyUnlockedMilestones());
                        statePayload.put("activeMilestones", stateResult.activeMilestones());
                        sendEventQuietly(emitter, emitterClosed, "state", statePayload);
                    }

                    Map<String, Object> donePayload = new LinkedHashMap<>();
                    donePayload.put("streamId", handle.getStreamId());
                    donePayload.put("sessionId", turn.sessionId());
                    donePayload.put("status", finalStatus);
                    donePayload.put("userNode", turn.userNode());
                    donePayload.put("assistantNode", persistedAssistant);
                    donePayload.put("activeRpgState", stateResult != null
                            ? stateResult.snapshot()
                            : turn.inheritedSnapshot());
                    donePayload.put("rpgStateDelta", stateResult != null ? stateResult.delta() : null);
                    donePayload.put("newlyUnlockedMilestones", stateResult != null
                            ? stateResult.delta().getNewlyUnlockedMilestones()
                            : List.of());
                    donePayload.put("activeMilestones", stateResult != null
                            ? stateResult.activeMilestones()
                            : turn.activeMilestones());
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
            CapturedRpgSignal rpgSignal,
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
        } else if ("RPG_STATE".equalsIgnoreCase(event.type()) && event.rpgDelta() != null) {
            rpgSignal.delta = event.rpgDelta();
            rpgSignal.malformed = false;
        } else if ("RPG_STATE_MALFORMED".equalsIgnoreCase(event.type())) {
            if (rpgSignal.delta == null) {
                rpgSignal.malformed = true;
            }
        } else if ("ERROR".equalsIgnoreCase(event.type())) {
            throw new IllegalStateException(event.content() != null ? event.content() : "上游模型返回错误");
        }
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

    private String buildMarkdownContentDisposition(String rawFilename) {
        String base = (rawFilename == null || rawFilename.isBlank()) ? "chronicle-story.md" : rawFilename.trim();
        if (!base.toLowerCase().endsWith(".md")) {
            base = base + ".md";
        }
        String stem = base.substring(0, base.length() - 3);
        String asciiSafe = stem.replaceAll("[^a-zA-Z0-9._-]", "_")
                .replaceAll("_+", "_")
                .replaceAll("^_+|_+$", "");
        if (asciiSafe.isEmpty()) {
            asciiSafe = "chronicle-story";
        }
        String encoded = URLEncoder.encode(base, StandardCharsets.UTF_8).replace("+", "%20");
        return "attachment; filename=\"" + asciiSafe + ".md\"; filename*=UTF-8''" + encoded;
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
