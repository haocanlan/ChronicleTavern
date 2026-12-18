package com.chronicle.tavern.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

public class GatewayWorkshopRequest {

    private Long modelConfigId;

    @NotBlank(message = "创作灵感提示词不能为空")
    @Size(max = 4000, message = "创作灵感提示词不能超过 4000 个字符")
    private String prompt;

    private List<String> tags;

    @Size(max = 500, message = "文风偏好提示不能超过 500 个字符")
    private String styleHint;

    public Long getModelConfigId() {
        return modelConfigId;
    }

    public void setModelConfigId(Long modelConfigId) {
        this.modelConfigId = modelConfigId;
    }

    public String getPrompt() {
        return prompt;
    }

    public void setPrompt(String prompt) {
        this.prompt = prompt;
    }

    public List<String> getTags() {
        return tags;
    }

    public void setTags(List<String> tags) {
        this.tags = tags;
    }

    public String getStyleHint() {
        return styleHint;
    }

    public void setStyleHint(String styleHint) {
        this.styleHint = styleHint;
    }
}
