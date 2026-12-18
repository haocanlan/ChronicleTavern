package com.chronicle.tavern.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

public class WorldbookRequest {

    @NotBlank(message = "世界书标题不能为空")
    @Size(min = 1, max = 128, message = "世界书标题长度需在 1 到 128 个字符之间")
    private String title;

    @Size(max = 10000, message = "世界书简介最长 10000 个字符")
    private String description;

    private List<String> tags;

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public List<String> getTags() {
        return tags;
    }

    public void setTags(List<String> tags) {
        this.tags = tags;
    }
}
