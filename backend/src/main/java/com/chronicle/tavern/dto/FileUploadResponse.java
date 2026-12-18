package com.chronicle.tavern.dto;

public record FileUploadResponse(
        String url,
        String originalFilename,
        long size,
        String contentType
) {
}
