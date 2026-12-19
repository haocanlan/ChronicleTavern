package com.chronicle.tavern.service.gateway;

import java.util.List;

public record LlmStoryPolishRequest(
        String sessionTitle,
        String characterName,
        String playerName,
        String rawMarkdown,
        List<String> unlockedMilestoneTitles,
        int turnCount
) {
}
