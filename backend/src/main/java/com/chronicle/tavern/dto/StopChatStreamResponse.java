package com.chronicle.tavern.dto;

public record StopChatStreamResponse(
        boolean stopped,
        String streamId,
        String status,
        ChatMessageNodeResponse assistantNode
) {
}
