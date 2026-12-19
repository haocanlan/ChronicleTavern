package com.chronicle.tavern.dto;

public record DeleteBranchPreviewResponse(
        Long nodeId,
        Long parentId,
        boolean canDelete,
        String reason,
        int totalNodesToDelete,
        int userMessageCount,
        int assistantMessageCount,
        int turnCountToDelete,
        boolean affectsCurrentNode,
        Long fallbackNodeId
) {
}
