package com.chronicle.tavern.dto;

public record WorkshopDraftResponse(
        WorkshopCharacterDraft characterCard,
        WorkshopWorldbookDraft worldbook,
        Long usedModelConfigId,
        String usedModelName,
        boolean isBuiltinMock,
        boolean repaired
) {
}
