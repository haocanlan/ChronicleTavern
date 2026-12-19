package com.chronicle.tavern.dto;

import jakarta.validation.constraints.Size;

public class UpdateChatSessionRequest {

    @Size(max = 200, message = "会话标题不能超过 200 个字符")
    private String title;

    private Long modelConfigId;

    private Long userPersonaId;

    private Boolean clearUserPersona;

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public Long getModelConfigId() {
        return modelConfigId;
    }

    public void setModelConfigId(Long modelConfigId) {
        this.modelConfigId = modelConfigId;
    }

    public Long getUserPersonaId() {
        return userPersonaId;
    }

    public void setUserPersonaId(Long userPersonaId) {
        this.userPersonaId = userPersonaId;
    }

    public Boolean getClearUserPersona() {
        return clearUserPersona;
    }

    public void setClearUserPersona(Boolean clearUserPersona) {
        this.clearUserPersona = clearUserPersona;
    }
}
