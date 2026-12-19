package com.chronicle.tavern.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public class RpgStateSnapshot {

    private boolean enabled;
    private String mode;
    private String emotion = "neutral";
    private Map<String, Integer> stats = new LinkedHashMap<>();
    private List<String> statusTags = new ArrayList<>();
    private List<String> items = new ArrayList<>();
    private List<String> unlockedRuleIds = new ArrayList<>();
    private List<String> activeRuleIds = new ArrayList<>();

    public RpgStateSnapshot() {
    }

    public RpgStateSnapshot copy() {
        RpgStateSnapshot clone = new RpgStateSnapshot();
        clone.setEnabled(this.enabled);
        clone.setMode(this.mode);
        clone.setEmotion(this.emotion);
        clone.setStats(new LinkedHashMap<>(this.stats));
        clone.setStatusTags(new ArrayList<>(this.statusTags));
        clone.setItems(new ArrayList<>(this.items));
        clone.setUnlockedRuleIds(new ArrayList<>(this.unlockedRuleIds));
        clone.setActiveRuleIds(new ArrayList<>(this.activeRuleIds));
        return clone;
    }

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

    public String getEmotion() {
        return emotion;
    }

    public void setEmotion(String emotion) {
        this.emotion = (emotion != null && !emotion.isBlank()) ? emotion.trim() : "neutral";
    }

    public Map<String, Integer> getStats() {
        return stats;
    }

    public void setStats(Map<String, Integer> stats) {
        this.stats = stats != null ? new LinkedHashMap<>(stats) : new LinkedHashMap<>();
    }

    public List<String> getStatusTags() {
        return statusTags;
    }

    public void setStatusTags(List<String> statusTags) {
        this.statusTags = statusTags != null ? new ArrayList<>(statusTags) : new ArrayList<>();
    }

    public List<String> getItems() {
        return items;
    }

    public void setItems(List<String> items) {
        this.items = items != null ? new ArrayList<>(items) : new ArrayList<>();
    }

    public List<String> getUnlockedRuleIds() {
        return unlockedRuleIds;
    }

    public void setUnlockedRuleIds(List<String> unlockedRuleIds) {
        this.unlockedRuleIds = unlockedRuleIds != null ? new ArrayList<>(unlockedRuleIds) : new ArrayList<>();
    }

    public List<String> getActiveRuleIds() {
        return activeRuleIds;
    }

    public void setActiveRuleIds(List<String> activeRuleIds) {
        this.activeRuleIds = activeRuleIds != null ? new ArrayList<>(activeRuleIds) : new ArrayList<>();
    }
}
