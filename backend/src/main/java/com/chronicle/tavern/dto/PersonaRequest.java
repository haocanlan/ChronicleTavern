package com.chronicle.tavern.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class PersonaRequest {

    @NotBlank(message = "人设名称不能为空")
    @Size(min = 1, max = 64, message = "人设名称长度需在 1 到 64 个字符之间")
    private String name;

    @Size(max = 2000, message = "身份简介最长 2000 个字符")
    private String description;

    @Size(max = 512, message = "头像地址长度不能超过 512 个字符")
    private String avatarUrl;

    private Boolean isDefault;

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

    public String getAvatarUrl() {
        return avatarUrl;
    }

    public void setAvatarUrl(String avatarUrl) {
        this.avatarUrl = avatarUrl;
    }

    public Boolean getIsDefault() {
        return isDefault;
    }

    public void setIsDefault(Boolean isDefault) {
        this.isDefault = isDefault;
    }
}
