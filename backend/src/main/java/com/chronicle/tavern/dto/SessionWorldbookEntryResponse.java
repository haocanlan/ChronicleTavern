package com.chronicle.tavern.dto;

import java.util.List;

public record SessionWorldbookEntryResponse(
        Long id,
        Long worldbookId,
        String title,
        String triggerMode,
        List<String> keywords,
        String content,
        int priority,
        boolean defaultEnabled,
        boolean effectiveEnabled,
        boolean overridden
) {
}
