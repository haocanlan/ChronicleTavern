package com.chronicle.tavern.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record RpgUnlockedMilestone(
        String ruleId,
        String name,
        String milestoneTitle,
        String triggerMode,
        String hiddenPersonaInjection
) {
}
