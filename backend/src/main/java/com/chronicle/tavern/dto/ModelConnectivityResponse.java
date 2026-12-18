package com.chronicle.tavern.dto;

public record ModelConnectivityResponse(
        boolean success,
        long elapsedMs,
        Integer httpStatus,
        String errorType,
        String message
) {
}
