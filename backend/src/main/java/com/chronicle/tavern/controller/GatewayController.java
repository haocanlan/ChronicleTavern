package com.chronicle.tavern.controller;

import com.chronicle.tavern.common.ApiResponse;
import com.chronicle.tavern.dto.GatewayStreamRequest;
import com.chronicle.tavern.dto.GatewayWorkshopRequest;
import com.chronicle.tavern.entity.ModelConfig;
import com.chronicle.tavern.security.CurrentUserContext;
import com.chronicle.tavern.service.ModelConfigService;
import com.chronicle.tavern.service.gateway.LlmChatRequest;
import com.chronicle.tavern.service.gateway.LlmGateway;
import com.chronicle.tavern.service.gateway.LlmStreamEvent;
import com.chronicle.tavern.service.gateway.LlmWorkshopRequest;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.annotation.PreDestroy;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

@RestController
@RequestMapping("/api/gateway")
public class GatewayController {

    private static final Logger log = LoggerFactory.getLogger(GatewayController.class);
    private static final long SSE_TIMEOUT_MS = 120_000L;

    private final ModelConfigService modelConfigService;
    private final LlmGateway llmGateway;
    private final ExecutorService streamExecutor;

    public GatewayController(ModelConfigService modelConfigService, LlmGateway llmGateway) {
        this.modelConfigService = modelConfigService;
        this.llmGateway = llmGateway;
        AtomicInteger counter = new AtomicInteger(1);
        ThreadFactory factory = runnable -> {
            Thread t = new Thread(runnable, "llm-sse-worker-" + counter.getAndIncrement());
            t.setDaemon(true);
            return t;
        };
        this.streamExecutor = new ThreadPoolExecutor(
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
    public void shutdownExecutor() {
        streamExecutor.shutdown();
    }

    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamChat(@Valid @RequestBody GatewayStreamRequest request) {
        // Synchronously resolve user and verify ModelConfig ownership before async SseEmitter work
        Long userId = CurrentUserContext.requireUserId();
        ModelConfig config = modelConfigService.resolveOwnedOrDefault(request.getModelConfigId(), userId);

        LlmChatRequest llmRequest = new LlmChatRequest(
                request.getMessages(),
                request.getCharacterName(),
                request.getRpgSchema(),
                request.getRpgState()
        );

        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        AtomicBoolean closed = new AtomicBoolean(false);
        emitter.onCompletion(() -> closed.set(true));
        emitter.onTimeout(() -> completeQuietly(emitter, closed));
        emitter.onError(ex -> closed.set(true));

        streamExecutor.execute(() -> {
            try {
                llmGateway.streamChat(config, llmRequest, event -> {
                    if (closed.get()) {
                        return;
                    }
                    sendStreamEvent(emitter, closed, event);
                });
                if (!closed.get()) {
                    completeQuietly(emitter, closed);
                }
            } catch (Exception ex) {
                log.warn("SSE stream error for modelConfigId={}: {}", config.getId(), ex.getMessage());
                if (!closed.get()) {
                    try {
                        String message = ex.getMessage() != null && !ex.getMessage().isBlank()
                                ? ex.getMessage()
                                : "模型流式生成失败";
                        emitter.send(SseEmitter.event()
                                .name("error")
                                .data(Map.of("message", message), MediaType.APPLICATION_JSON));
                    } catch (IOException | IllegalStateException sendEx) {
                        closed.set(true);
                        log.debug("Failed to send SSE error event: {}", sendEx.getMessage());
                    } finally {
                        completeQuietly(emitter, closed);
                    }
                }
            }
        });

        return emitter;
    }

    @PostMapping("/workshop/draft")
    public ApiResponse<JsonNode> generateWorkshopDraft(@Valid @RequestBody GatewayWorkshopRequest request) {
        Long userId = CurrentUserContext.requireUserId();
        ModelConfig config = modelConfigService.resolveOwnedOrDefault(request.getModelConfigId(), userId);
        LlmWorkshopRequest llmRequest = new LlmWorkshopRequest(
                request.getPrompt(),
                request.getTags(),
                request.getStyleHint()
        );
        return ApiResponse.ok(llmGateway.generateWorkshopDraft(config, llmRequest));
    }

    private void sendStreamEvent(SseEmitter emitter, AtomicBoolean closed, LlmStreamEvent event) {
        if (event == null || closed.get() || "RPG_STATE_MALFORMED".equalsIgnoreCase(event.type())) {
            return;
        }
        String eventName = event.type() != null ? event.type().toLowerCase(Locale.ROOT) : "chunk";
        Object payload = "error".equals(eventName)
                ? Map.of("message", event.content() != null ? event.content() : "模型流式生成失败")
                : event;
        try {
            emitter.send(SseEmitter.event()
                    .name(eventName)
                    .data(payload, MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException ex) {
            log.debug("SSE client disconnected or emitter already completed: {}", ex.getMessage());
            completeQuietly(emitter, closed);
        }
    }

    private void completeQuietly(SseEmitter emitter, AtomicBoolean closed) {
        closed.set(true);
        try {
            emitter.complete();
        } catch (IllegalStateException ex) {
            log.debug("SSE emitter already completed: {}", ex.getMessage());
        }
    }
}
