package com.chronicle.tavern.dto;

import jakarta.validation.constraints.Size;

public class UpdateChatNodeRequest {

    @Size(max = 128, message = "分支标签长度不能超过 128 个字符")
    private String branchLabel;

    public String getBranchLabel() {
        return branchLabel;
    }

    public void setBranchLabel(String branchLabel) {
        this.branchLabel = branchLabel;
    }
}
