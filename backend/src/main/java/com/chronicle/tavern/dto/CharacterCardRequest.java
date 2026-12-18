package com.chronicle.tavern.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;

public class CharacterCardRequest {

    @NotBlank(message = "角色名称不能为空")
    @Size(min = 1, max = 128, message = "角色名称长度需在 1 到 128 个字符之间")
    private String name;

    @Size(max = 10000, message = "角色简介最长 10000 个字符")
    private String description;

    @Size(max = 10000, message = "性格设定最长 10000 个字符")
    private String personality;

    @Size(max = 10000, message = "场景背景最长 10000 个字符")
    private String scenario;

    private String firstMessage;
    private String exampleDialogue;
    private String systemPrompt;

    @Size(max = 512, message = "头像地址长度不能超过 512 个字符")
    private String avatarUrl;

    private Map<String, String> emotionSprites;
    private RpgSchemaConfig rpgSchema;
    private Long defaultWorldbookId;
    private List<String> tags;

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

    public Map<String, String> getEmotionSprites() {
        return emotionSprites;
    }

    public void setEmotionSprites(Map<String, String> emotionSprites) {
        this.emotionSprites = emotionSprites;
    }

    public RpgSchemaConfig getRpgSchema() {
        return rpgSchema;
    }

    public void setRpgSchema(RpgSchemaConfig rpgSchema) {
        this.rpgSchema = rpgSchema;
    }

    public Long getDefaultWorldbookId() {
        return defaultWorldbookId;
    }

    public void setDefaultWorldbookId(Long defaultWorldbookId) {
        this.defaultWorldbookId = defaultWorldbookId;
    }

    public List<String> getTags() {
        return tags;
    }

    public void setTags(List<String> tags) {
        this.tags = tags;
    }
}
