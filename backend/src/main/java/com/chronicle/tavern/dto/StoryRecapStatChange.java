package com.chronicle.tavern.dto;

public record StoryRecapStatChange(
        String key,
        String label,
        int initialValue,
        int finalValue,
        int delta,
        int minValue,
        int maxValue
) {
}
