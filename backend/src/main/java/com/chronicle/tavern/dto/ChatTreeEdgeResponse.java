package com.chronicle.tavern.dto;

public record ChatTreeEdgeResponse(
        String id,
        Long source,
        Long target,
        boolean onActivePath
) {
}
