package com.chronicle.tavern.dto;

import java.util.List;

public record StoryRecapResponse(
        Long sessionId,
        Long targetNodeId,
        String title,
        String endingStatus,
        String endingLabel,
        boolean endingReached,
        String endingTitle,
        String summary,
        List<String> keyChoices,
        String epilogue,
        int turnCount,
        String finalEmotion,
        List<StoryRecapStatChange> statChanges,
        List<String> unlockedMilestones,
        String modelName,
        String copyText
) {
}
