package com.chronicle.tavern.dto;

import jakarta.validation.constraints.NotNull;

public class ToggleSessionWorldbookEntryRequest {

    @NotNull(message = "请指定词条开关状态")
    private Boolean enabled;

    public Boolean getEnabled() {
        return enabled;
    }

    public void setEnabled(Boolean enabled) {
        this.enabled = enabled;
    }
}
