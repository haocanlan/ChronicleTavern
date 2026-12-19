package com.chronicle.tavern.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class SendChatMessageRequest {

    @NotBlank(message = "消息内容不能为空")
    @Size(max = 20000, message = "消息内容不能超过 20000 个字符")
    private String content;

    @Size(max = 64, message = "streamId 长度不能超过 64 个字符")
    private String streamId;

    private Integer contextTokenBudget;

    private Long parentNodeId;

    @Size(max = 128, message = "分支标签长度不能超过 128 个字符")
    private String branchLabel;

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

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

    public Long getParentNodeId() {
        return parentNodeId;
    }

    public void setParentNodeId(Long parentNodeId) {
        this.parentNodeId = parentNodeId;
    }

    public String getBranchLabel() {
        return branchLabel;
    }

    public void setBranchLabel(String branchLabel) {
        this.branchLabel = branchLabel;
    }
}
