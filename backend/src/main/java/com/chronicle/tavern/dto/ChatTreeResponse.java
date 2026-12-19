package com.chronicle.tavern.dto;

import java.util.List;

public record ChatTreeResponse(
        Long sessionId,
        String sessionTitle,
        Long rootNodeId,
        Long currentNodeId,
        int totalNodes,
        int branchCount,
        List<Long> activePathNodeIds,
        List<ChatTreeNodeResponse> nodes,
        List<ChatTreeEdgeResponse> edges
) {
}
