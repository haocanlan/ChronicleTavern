package com.chronicle.tavern.dto;

public record WorkshopPolishResponse(
        String fieldPath,
        String originalValue,
        String polishedValue,
        Long usedModelConfigId,
        String usedModelName,
        boolean isBuiltinMock
) {
}
