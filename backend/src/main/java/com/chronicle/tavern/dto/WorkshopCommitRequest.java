package com.chronicle.tavern.dto;

import jakarta.validation.constraints.NotNull;

public class WorkshopCommitRequest {

    @NotNull(message = "角色卡草稿不能为空")
    private WorkshopCharacterDraft characterCard;

    private WorkshopWorldbookDraft worldbook;

    private Boolean createWorldbook = true;

    public WorkshopCharacterDraft getCharacterCard() {
        return characterCard;
    }

    public void setCharacterCard(WorkshopCharacterDraft characterCard) {
        this.characterCard = characterCard;
    }

    public WorkshopWorldbookDraft getWorldbook() {
        return worldbook;
    }

    public void setWorldbook(WorkshopWorldbookDraft worldbook) {
        this.worldbook = worldbook;
    }

    public Boolean getCreateWorldbook() {
        return createWorldbook;
    }

    public void setCreateWorldbook(Boolean createWorldbook) {
        this.createWorldbook = createWorldbook;
    }
}
