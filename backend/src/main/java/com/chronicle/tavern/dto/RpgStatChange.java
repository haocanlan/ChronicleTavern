package com.chronicle.tavern.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record RpgStatChange(
        String key,
        String label,
        int before,
        int requestedDelta,
        int actualDelta,
        int after,
        int minValue,
        int maxValue,
        boolean clamped
) {
}
