package com.chronicle.tavern.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

@TableName("character_card")
public class CharacterCard {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String name;
    private String description;
    private String personality;
    private String scenario;
    private String firstMessage;
    private String exampleDialogue;
    private String systemPrompt;
    private String avatarUrl;
    private String emotionSpritesJson;
    private String rpgSchemaJson;
    private Long defaultWorldbookId;
    private String tagsJson;
    private Boolean isPublic;
    private Integer cloneCount;
    private Long sourceId;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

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

    public String getEmotionSpritesJson() {
        return emotionSpritesJson;
    }

    public void setEmotionSpritesJson(String emotionSpritesJson) {
        this.emotionSpritesJson = emotionSpritesJson;
    }

    public String getRpgSchemaJson() {
        return rpgSchemaJson;
    }

    public void setRpgSchemaJson(String rpgSchemaJson) {
        this.rpgSchemaJson = rpgSchemaJson;
    }

    public Long getDefaultWorldbookId() {
        return defaultWorldbookId;
    }

    public void setDefaultWorldbookId(Long defaultWorldbookId) {
        this.defaultWorldbookId = defaultWorldbookId;
    }

    public String getTagsJson() {
        return tagsJson;
    }

    public void setTagsJson(String tagsJson) {
        this.tagsJson = tagsJson;
    }

    public Boolean getIsPublic() {
        return isPublic;
    }

    public void setIsPublic(Boolean isPublic) {
        this.isPublic = isPublic;
    }

    public Integer getCloneCount() {
        return cloneCount;
    }

    public void setCloneCount(Integer cloneCount) {
        this.cloneCount = cloneCount;
    }

    public Long getSourceId() {
        return sourceId;
    }

    public void setSourceId(Long sourceId) {
        this.sourceId = sourceId;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
