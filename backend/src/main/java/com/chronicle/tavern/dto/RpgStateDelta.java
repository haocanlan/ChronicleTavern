package com.chronicle.tavern.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public class RpgStateDelta {

    private boolean applied;
    private boolean degraded;
    private String degradeReason;
    private String source; // "LLM" | "MANUAL" | "FALLBACK" | "INTERRUPTED"
    private String reason;
    private String emotion;
    private String previousEmotion;
    private List<RpgStatChange> statChanges = new ArrayList<>();
    private List<String> addedTags = new ArrayList<>();
    private List<String> removedTags = new ArrayList<>();
    private List<String> addedItems = new ArrayList<>();
    private List<String> removedItems = new ArrayList<>();
    private List<RpgUnlockedMilestone> newlyUnlockedMilestones = new ArrayList<>();
    private List<String> deactivatedRuleIds = new ArrayList<>();

    public boolean isApplied() {
        return applied;
    }

    public void setApplied(boolean applied) {
        this.applied = applied;
    }

    public boolean isDegraded() {
        return degraded;
    }

    public void setDegraded(boolean degraded) {
        this.degraded = degraded;
    }

    public String getDegradeReason() {
        return degradeReason;
    }

    public void setDegradeReason(String degradeReason) {
        this.degradeReason = degradeReason;
    }

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public String getEmotion() {
        return emotion;
    }

    public void setEmotion(String emotion) {
        this.emotion = emotion;
    }

    public String getPreviousEmotion() {
        return previousEmotion;
    }

    public void setPreviousEmotion(String previousEmotion) {
        this.previousEmotion = previousEmotion;
    }

    public List<RpgStatChange> getStatChanges() {
        return statChanges;
    }

    public void setStatChanges(List<RpgStatChange> statChanges) {
        this.statChanges = statChanges != null ? new ArrayList<>(statChanges) : new ArrayList<>();
    }

    public List<String> getAddedTags() {
        return addedTags;
    }

    public void setAddedTags(List<String> addedTags) {
        this.addedTags = addedTags != null ? new ArrayList<>(addedTags) : new ArrayList<>();
    }

    public List<String> getRemovedTags() {
        return removedTags;
    }

    public void setRemovedTags(List<String> removedTags) {
        this.removedTags = removedTags != null ? new ArrayList<>(removedTags) : new ArrayList<>();
    }

    public List<String> getAddedItems() {
        return addedItems;
    }

    public void setAddedItems(List<String> addedItems) {
        this.addedItems = addedItems != null ? new ArrayList<>(addedItems) : new ArrayList<>();
    }

    public List<String> getRemovedItems() {
        return removedItems;
    }

    public void setRemovedItems(List<String> removedItems) {
        this.removedItems = removedItems != null ? new ArrayList<>(removedItems) : new ArrayList<>();
    }

    public List<RpgUnlockedMilestone> getNewlyUnlockedMilestones() {
        return newlyUnlockedMilestones;
    }

    public void setNewlyUnlockedMilestones(List<RpgUnlockedMilestone> newlyUnlockedMilestones) {
        this.newlyUnlockedMilestones = newlyUnlockedMilestones != null
                ? new ArrayList<>(newlyUnlockedMilestones)
                : new ArrayList<>();
    }

    public List<String> getDeactivatedRuleIds() {
        return deactivatedRuleIds;
    }

    public void setDeactivatedRuleIds(List<String> deactivatedRuleIds) {
        this.deactivatedRuleIds = deactivatedRuleIds != null ? new ArrayList<>(deactivatedRuleIds) : new ArrayList<>();
    }
}
