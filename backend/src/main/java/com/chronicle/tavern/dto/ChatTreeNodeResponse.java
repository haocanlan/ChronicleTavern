package com.chronicle.tavern.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.databind.JsonNode;

import java.time.LocalDateTime;
import java.util.List;

public record ChatTreeNodeResponse(
        Long id,
        Long sessionId,
        Long parentId,
        String role,
        String content,
        String status,
        String branchLabel,
        String summary,
        String modelName,
        JsonNode rpgStateSnapshot,
        JsonNode rpgStateDelta,
        boolean endingReached,
        String endingTitle,
        int siblingOrder,
        int siblingIndex,
        int siblingCount,
        List<Long> siblingIds,
        int childCount,
        int depth,
        boolean onActivePath,
        boolean isCurrent,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
        LocalDateTime createdAt
) {
}
