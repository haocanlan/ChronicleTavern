package com.chronicle.tavern.service.gateway;

import java.util.List;

public record LlmStoryRecapRequest(
        String sessionTitle,
        String characterName,
        String playerName,
        String storyGoal,
        boolean endingReached,
        String endingTitle,
        int turnCount,
        String finalEmotion,
        List<String> statSummaryLines,
        List<String> unlockedMilestones,
        String transcript
) {
}
