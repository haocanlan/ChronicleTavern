package com.chronicle.tavern.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public class RpgSchemaConfig {

    private boolean enabled;
    private String mode;        // "NONE" | "ROMANCE" | "TRPG" | "CUSTOM"
    private String templateKey; // "romance_sim" | "trpg_adventure" | null
    private List<RpgStatDefinition> stats = new ArrayList<>();
    private List<String> statusTags = new ArrayList<>();
    private List<String> initialItems = new ArrayList<>();
    private List<RpgTriggerRule> triggerRules = new ArrayList<>();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getMode() {
        return mode;
    }

    public void setMode(String mode) {
        this.mode = mode;
    }

    public String getTemplateKey() {
        return templateKey;
    }

    public void setTemplateKey(String templateKey) {
        this.templateKey = templateKey;
    }

    public List<RpgStatDefinition> getStats() {
        return stats;
    }

    public void setStats(List<RpgStatDefinition> stats) {
        this.stats = stats != null ? stats : new ArrayList<>();
    }

    public List<String> getStatusTags() {
        return statusTags;
    }

    public void setStatusTags(List<String> statusTags) {
        this.statusTags = statusTags != null ? statusTags : new ArrayList<>();
    }

    public List<String> getInitialItems() {
        return initialItems;
    }

    public void setInitialItems(List<String> initialItems) {
        this.initialItems = initialItems != null ? initialItems : new ArrayList<>();
    }

    public List<RpgTriggerRule> getTriggerRules() {
        return triggerRules;
    }

    public void setTriggerRules(List<RpgTriggerRule> triggerRules) {
        this.triggerRules = triggerRules != null ? triggerRules : new ArrayList<>();
    }
}
