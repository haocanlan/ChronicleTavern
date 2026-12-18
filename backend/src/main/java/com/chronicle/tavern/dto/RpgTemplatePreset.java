package com.chronicle.tavern.dto;

public record RpgTemplatePreset(
        String templateKey,
        String name,
        String description,
        String mode,
        RpgSchemaConfig schema
) {
}
