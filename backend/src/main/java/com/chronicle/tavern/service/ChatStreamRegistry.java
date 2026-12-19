package com.chronicle.tavern.service;

import com.chronicle.tavern.dto.ChatMessageNodeResponse;
import com.chronicle.tavern.service.gateway.LlmStreamCancellation;
import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

@Component
public class ChatStreamRegistry {

    private final ConcurrentHashMap<Long, ActiveStreamHandle> activeBySession = new ConcurrentHashMap<>();

    public static final class ActiveStreamHandle {
        private final String streamId;
        private final Long sessionId;
        private final Long userId;
        private final LlmStreamCancellation cancellation = new LlmStreamCancellation();
        private final CountDownLatch finishedLatch = new CountDownLatch(1);
        private final AtomicReference<ChatMessageNodeResponse> persistedAssistantNode = new AtomicReference<>();
        private final AtomicReference<String> finalStatus = new AtomicReference<>("INTERRUPTED");

        public ActiveStreamHandle(String streamId, Long sessionId, Long userId) {
            this.streamId = streamId;
            this.sessionId = sessionId;
            this.userId = userId;
        }

        public String getStreamId() {
            return streamId;
        }

        public Long getSessionId() {
            return sessionId;
        }

        public Long getUserId() {
            return userId;
        }

        public LlmStreamCancellation getCancellation() {
            return cancellation;
        }

        public void cancel() {
            cancellation.cancel();
        }

        public boolean isCancelled() {
            return cancellation.isCancelled();
        }

        public void markFinished(String status, ChatMessageNodeResponse assistantNode) {
            if (status != null) {
                finalStatus.set(status);
            }
            persistedAssistantNode.set(assistantNode);
            finishedLatch.countDown();
        }

        public boolean awaitFinished(long timeout, TimeUnit unit) {
            try {
                return finishedLatch.await(timeout, unit);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return false;
            }
        }

        public ChatMessageNodeResponse getPersistedAssistantNode() {
            return persistedAssistantNode.get();
        }

        public String getFinalStatus() {
            return finalStatus.get();
        }
    }

    public boolean tryRegister(ActiveStreamHandle handle) {
        return activeBySession.putIfAbsent(handle.getSessionId(), handle) == null;
    }

    public void unregister(ActiveStreamHandle handle) {
        if (handle != null) {
            activeBySession.remove(handle.getSessionId(), handle);
        }
    }

    public ActiveStreamHandle getActive(Long sessionId) {
        return activeBySession.get(sessionId);
    }

    public ActiveStreamHandle cancel(Long sessionId, String expectedStreamId) {
        ActiveStreamHandle handle = activeBySession.get(sessionId);
        if (handle == null) {
            return null;
        }
        if (expectedStreamId != null && !expectedStreamId.isBlank()
                && !expectedStreamId.trim().equals(handle.getStreamId())) {
            return null;
        }
        handle.cancel();
        return handle;
    }
}
