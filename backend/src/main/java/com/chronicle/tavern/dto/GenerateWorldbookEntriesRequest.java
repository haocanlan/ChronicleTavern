package com.chronicle.tavern.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class GenerateWorldbookEntriesRequest {

    @NotBlank(message = "请先输入一句话设定灵感")
    @Size(max = 500, message = "设定灵感长度不能超过 500 个字符")
    private String prompt;

    public String getPrompt() {
        return prompt;
    }

    public void setPrompt(String prompt) {
        this.prompt = prompt;
    }
}
