package com.chronicle.tavern.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

public class WorkshopGenerateRequest {

    private Long modelConfigId;

    @NotBlank(message = "请输入一句话脑洞或核心创意")
    @Size(max = 2000, message = "核心脑洞长度不能超过 2000 个字符")
    private String idea;

    private List<String> tags;

    private List<String> personalityKeywords;

    @Size(max = 64, message = "RPG 模板标识长度不能超过 64 个字符")
    private String rpgTemplateKey;

    @Size(max = 500, message = "文风偏好长度不能超过 500 个字符")
    private String styleHint;

    public Long getModelConfigId() {
        return modelConfigId;
    }

    public void setModelConfigId(Long modelConfigId) {
        this.modelConfigId = modelConfigId;
    }

    public String getIdea() {
        return idea;
    }

    public void setIdea(String idea) {
        this.idea = idea;
    }

    public List<String> getTags() {
        return tags;
    }

    public void setTags(List<String> tags) {
        this.tags = tags;
    }

    public List<String> getPersonalityKeywords() {
        return personalityKeywords;
    }

    public void setPersonalityKeywords(List<String> personalityKeywords) {
        this.personalityKeywords = personalityKeywords;
    }

    public String getRpgTemplateKey() {
        return rpgTemplateKey;
    }

    public void setRpgTemplateKey(String rpgTemplateKey) {
        this.rpgTemplateKey = rpgTemplateKey;
    }

    public String getStyleHint() {
        return styleHint;
    }

    public void setStyleHint(String styleHint) {
        this.styleHint = styleHint;
    }
}
