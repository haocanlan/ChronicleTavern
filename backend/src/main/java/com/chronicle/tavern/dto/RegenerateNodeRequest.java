package com.chronicle.tavern.dto;

import jakarta.validation.constraints.Size;

public class RegenerateNodeRequest {

    @Size(max = 64, message = "streamId 长度不能超过 64 个字符")
    private String streamId;

    private Integer contextTokenBudget;

    @Size(max = 128, message = "分支标签长度不能超过 128 个字符")
    private String branchLabel;

    public String getStreamId() {
        return streamId;
    }

    public void setStreamId(String streamId) {
        this.streamId = streamId;
    }

    public Integer getContextTokenBudget() {
        return contextTokenBudget;
    }

    public void setContextTokenBudget(Integer contextTokenBudget) {
        this.contextTokenBudget = contextTokenBudget;
    }

    public String getBranchLabel() {
        return branchLabel;
    }

    public void setBranchLabel(String branchLabel) {
        this.branchLabel = branchLabel;
    }
}
