package com.chronicle.tavern.dto;

import com.chronicle.tavern.entity.ModelConfig;
import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalDateTime;

public record ModelConfigResponse(
        Long id,
        Long userId,
        String providerKey,
        String providerLabel,
        String name,
        String baseUrl,
        String apiKeyMasked,
        boolean hasApiKey,
        String modelName,
        boolean isDefault,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
        LocalDateTime createdAt,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
        LocalDateTime updatedAt
) {
    public static ModelConfigResponse from(ModelConfig entity, String providerLabel) {
        boolean hasKey = entity.getApiKeyCipher() != null && !entity.getApiKeyCipher().isBlank();
        String effectiveProviderKey = (entity.getProviderKey() != null && !entity.getProviderKey().isBlank())
                ? entity.getProviderKey()
                : "custom";
        return new ModelConfigResponse(
                entity.getId(),
                entity.getUserId(),
                effectiveProviderKey,
                providerLabel,
                entity.getName(),
                entity.getBaseUrl(),
                entity.getApiKeyMasked(),
                hasKey,
                entity.getModelName(),
                Boolean.TRUE.equals(entity.getIsDefault()),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }
}
