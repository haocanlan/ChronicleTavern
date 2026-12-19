package com.chronicle.tavern.dto;

import java.util.List;

public record SessionWorldbookResponse(
        Long id,
        String title,
        String description,
        List<String> tags,
        boolean isCharacterDefault,
        int entryCount,
        int enabledEntryCount,
        List<SessionWorldbookEntryResponse> entries
) {
}
