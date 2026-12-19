package com.chronicle.tavern.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public class CreateChatSessionRequest {

    @NotNull(message = "请选择角色卡")
    private Long characterCardId;

    private Long userPersonaId;

    private Boolean useDefaultPersona;

    private Long modelConfigId;

    @Size(max = 200, message = "会话标题不能超过 200 个字符")
    private String title;

    private List<Long> mountedWorldbookIds;

    public Long getCharacterCardId() {
        return characterCardId;
    }

    public void setCharacterCardId(Long characterCardId) {
        this.characterCardId = characterCardId;
    }

    public Long getUserPersonaId() {
        return userPersonaId;
    }

    public void setUserPersonaId(Long userPersonaId) {
        this.userPersonaId = userPersonaId;
    }

    public Boolean getUseDefaultPersona() {
        return useDefaultPersona;
    }

    public void setUseDefaultPersona(Boolean useDefaultPersona) {
        this.useDefaultPersona = useDefaultPersona;
    }

    public Long getModelConfigId() {
        return modelConfigId;
    }

    public void setModelConfigId(Long modelConfigId) {
        this.modelConfigId = modelConfigId;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public List<Long> getMountedWorldbookIds() {
        return mountedWorldbookIds;
    }

    public void setMountedWorldbookIds(List<Long> mountedWorldbookIds) {
        this.mountedWorldbookIds = mountedWorldbookIds;
    }
}
