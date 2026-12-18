package com.chronicle.tavern.service.gateway;

import com.chronicle.tavern.dto.WorkshopPolishContext;

public record LlmWorkshopPolishRequest(
        String fieldPath,
        String fieldLabel,
        String currentValue,
        String instruction,
        WorkshopPolishContext context
) {
}
