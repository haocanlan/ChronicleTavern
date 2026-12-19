package com.chronicle.tavern.dto;

import java.util.List;

public record UpdateRpgStateResponse(
        Long sessionId,
        Long nodeId,
        RpgStateSnapshot snapshot,
        RpgStateDelta delta,
        List<RpgUnlockedMilestone> newlyUnlockedMilestones,
        List<RpgUnlockedMilestone> activeMilestones,
        ChatMessageNodeResponse node,
        RpgStateSnapshot activeRpgState
) {
}
