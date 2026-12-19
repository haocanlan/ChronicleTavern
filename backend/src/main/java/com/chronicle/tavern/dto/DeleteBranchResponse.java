package com.chronicle.tavern.dto;

public record DeleteBranchResponse(
        Long deletedNodeId,
        int deletedNodeCount,
        int deletedTurnCount,
        boolean pointerRolledBack,
        Long newCurrentNodeId,
        ChatSessionDetailResponse sessionDetail
) {
}
