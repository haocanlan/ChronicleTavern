package com.chronicle.tavern.dto;

import com.chronicle.tavern.entity.ModelConfig;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;

public record ModelConfigResponse(
        Long id,
        Long userId,
        String name,
        String baseUrl,
        String apiKeyMasked,
        boolean hasApiKey,
        String modelName,
        SamplingParams samplingParams,
        boolean isBuiltinMock,
        boolean isDefault,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
        LocalDateTime createdAt,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
        LocalDateTime updatedAt
) {
    public static ModelConfigResponse from(ModelConfig entity, ObjectMapper objectMapper) {
        SamplingParams parsedParams = SamplingParams.defaults();
        String json = entity.getSamplingParamsJson();
        if (json != null && !json.isBlank()) {
            try {
                SamplingParams deserialized = objectMapper.readValue(json, SamplingParams.class);
                parsedParams = SamplingParams.mergeWithDefaults(deserialized);
            } catch (JsonProcessingException ignored) {
                parsedParams = SamplingParams.defaults();
            }
        }
        boolean hasKey = entity.getApiKeyCipher() != null && !entity.getApiKeyCipher().isBlank();
        return new ModelConfigResponse(
                entity.getId(),
                entity.getUserId(),
                entity.getName(),
                entity.getBaseUrl(),
                entity.getApiKeyMasked(),
                hasKey,
                entity.getModelName(),
                parsedParams,
                Boolean.TRUE.equals(entity.getIsBuiltinMock()),
                Boolean.TRUE.equals(entity.getIsDefault()),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }
}
