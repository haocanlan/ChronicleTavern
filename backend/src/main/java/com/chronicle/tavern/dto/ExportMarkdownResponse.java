package com.chronicle.tavern.dto;

public record ExportMarkdownResponse(
        String filename,
        String markdown,
        boolean polished,
        String modelName,
        int messageCount,
        int turnCount,
        int milestoneCount
) {
}
