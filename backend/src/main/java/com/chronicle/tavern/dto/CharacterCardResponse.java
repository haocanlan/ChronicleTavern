package com.chronicle.tavern.dto;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public record CharacterCardResponse(
        Long id,
        Long userId,
        String name,
        String description,
        String personality,
        String scenario,
        String firstMessage,
        String exampleDialogue,
        String systemPrompt,
        String avatarUrl,
        Map<String, String> emotionSprites,
        RpgSchemaConfig rpgSchema,
        Long defaultWorldbookId,
        String defaultWorldbookTitle,
        List<String> tags,
        boolean isPublic,
        int cloneCount,
        Long sourceId,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
        LocalDateTime createdAt,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
        LocalDateTime updatedAt
) {
}
