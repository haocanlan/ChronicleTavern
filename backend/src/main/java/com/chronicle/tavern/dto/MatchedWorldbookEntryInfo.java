package com.chronicle.tavern.dto;

public record MatchedWorldbookEntryInfo(
        Long entryId,
        Long worldbookId,
        String worldbookTitle,
        String entryTitle,
        String triggerMode,
        int priority,
        String matchedKeyword
) {
}
