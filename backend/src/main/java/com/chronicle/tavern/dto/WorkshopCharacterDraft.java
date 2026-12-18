package com.chronicle.tavern.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public class WorkshopCharacterDraft {

    private String name;
    private String description;
    private String personality;
    private String scenario;
    private String firstMessage;
    private String exampleDialogue;
    private String systemPrompt;
    private String avatarUrl;
    private List<String> tags = new ArrayList<>();
    private RpgSchemaConfig rpgSchema;

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getPersonality() {
        return personality;
    }

    public void setPersonality(String personality) {
        this.personality = personality;
    }

    public String getScenario() {
        return scenario;
    }

    public void setScenario(String scenario) {
        this.scenario = scenario;
    }

    public String getFirstMessage() {
        return firstMessage;
    }

    public void setFirstMessage(String firstMessage) {
        this.firstMessage = firstMessage;
    }

    public String getExampleDialogue() {
        return exampleDialogue;
    }

    public void setExampleDialogue(String exampleDialogue) {
        this.exampleDialogue = exampleDialogue;
    }

    public String getSystemPrompt() {
        return systemPrompt;
    }

    public void setSystemPrompt(String systemPrompt) {
        this.systemPrompt = systemPrompt;
    }

    public String getAvatarUrl() {
        return avatarUrl;
    }

    public void setAvatarUrl(String avatarUrl) {
        this.avatarUrl = avatarUrl;
    }

    public List<String> getTags() {
        return tags;
    }

    public void setTags(List<String> tags) {
        this.tags = tags != null ? tags : new ArrayList<>();
    }

    public RpgSchemaConfig getRpgSchema() {
        return rpgSchema;
    }

    public void setRpgSchema(RpgSchemaConfig rpgSchema) {
        this.rpgSchema = rpgSchema;
    }
}
