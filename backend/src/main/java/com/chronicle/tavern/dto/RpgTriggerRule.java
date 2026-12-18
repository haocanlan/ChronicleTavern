package com.chronicle.tavern.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public class RpgTriggerRule {

    private String id;
    private String name;
    private boolean enabled = true;
    private String triggerMode; // "ONCE" | "DYNAMIC"
    private RpgTriggerCondition condition;
    private String hiddenPersonaInjection;
    private String milestoneTitle;

    public RpgTriggerRule() {
    }

    public RpgTriggerRule(
            String id,
            String name,
            boolean enabled,
            String triggerMode,
            RpgTriggerCondition condition,
            String hiddenPersonaInjection,
            String milestoneTitle
    ) {
        this.id = id;
        this.name = name;
        this.enabled = enabled;
        this.triggerMode = triggerMode;
        this.condition = condition;
        this.hiddenPersonaInjection = hiddenPersonaInjection;
        this.milestoneTitle = milestoneTitle;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getTriggerMode() {
        return triggerMode;
    }

    public void setTriggerMode(String triggerMode) {
        this.triggerMode = triggerMode;
    }

    public RpgTriggerCondition getCondition() {
        return condition;
    }

    public void setCondition(RpgTriggerCondition condition) {
        this.condition = condition;
    }

    public String getHiddenPersonaInjection() {
        return hiddenPersonaInjection;
    }

    public void setHiddenPersonaInjection(String hiddenPersonaInjection) {
        this.hiddenPersonaInjection = hiddenPersonaInjection;
    }

    public String getMilestoneTitle() {
        return milestoneTitle;
    }

    public void setMilestoneTitle(String milestoneTitle) {
        this.milestoneTitle = milestoneTitle;
    }
}
