package com.chronicle.tavern.dto;

import java.util.List;

public record GenerateWorldbookEntriesResponse(
        Long worldbookId,
        String modelName,
        boolean repaired,
        List<WorldbookEntryResponse> entries
) {
}
