package com.chronicle.tavern.service.gateway;

import java.util.List;

public record LlmWorldbookExpandRequest(
        String worldbookTitle,
        String worldbookDescription,
        List<String> existingEntryTitles,
        String userPrompt
) {
}
