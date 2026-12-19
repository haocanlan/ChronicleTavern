package com.chronicle.tavern.dto;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalDateTime;

public record ChatSessionSummaryResponse(
        Long id,
        String title,
        Long characterCardId,
        String characterName,
        String characterAvatarUrl,
        Long userPersonaId,
        String userPersonaName,
        Long modelConfigId,
        String modelConfigName,
        String modelName,
        boolean isBuiltinMock,
        Long currentNodeId,
        String lastMessagePreview,
        String lastMessageStatus,
        int messageCount,
        int mountedWorldbookCount,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
        LocalDateTime createdAt,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
        LocalDateTime updatedAt
) {
}
