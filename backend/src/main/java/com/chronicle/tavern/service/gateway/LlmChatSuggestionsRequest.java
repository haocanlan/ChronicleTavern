package com.chronicle.tavern.service.gateway;

public record LlmChatSuggestionsRequest(
        String characterName,
        String characterDescription,
        String characterPersonality,
        String scenario,
        String storyGoal,
        String playerName,
        String playerDescription,
        String rpgStateSummary,
        String recentTranscript
) {
}
