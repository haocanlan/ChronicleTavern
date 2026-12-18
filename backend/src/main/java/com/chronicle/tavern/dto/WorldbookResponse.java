package com.chronicle.tavern.dto;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalDateTime;
import java.util.List;

public record WorldbookResponse(
        Long id,
        Long userId,
        String title,
        String description,
        List<String> tags,
        boolean isPublic,
        int cloneCount,
        Long sourceId,
        int entryCount,
        int enabledEntryCount,
        int constantEntryCount,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
        LocalDateTime createdAt,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
        LocalDateTime updatedAt
) {
}
