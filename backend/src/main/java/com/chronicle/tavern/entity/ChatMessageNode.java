package com.chronicle.tavern.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

@TableName("chat_message_node")
public class ChatMessageNode {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long sessionId;
    private Long parentId;
    private String role;
    private String content;
    private String status;
    private String branchLabel;
    private String summary;
    private String modelName;
    private String rpgStateSnapshotJson;
    private String rpgStateDeltaJson;
    private Boolean endingReached;
    private String endingTitle;
    private Integer siblingOrder;
    private LocalDateTime createdAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getSessionId() {
        return sessionId;
    }

    public void setSessionId(Long sessionId) {
        this.sessionId = sessionId;
    }

    public Long getParentId() {
        return parentId;
    }

    public void setParentId(Long parentId) {
        this.parentId = parentId;
    }

    public String getRole() {
        return role;
    }

    public void setRole(String role) {
        this.role = role;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getBranchLabel() {
        return branchLabel;
    }

    public void setBranchLabel(String branchLabel) {
        this.branchLabel = branchLabel;
    }

    public String getSummary() {
        return summary;
    }

    public void setSummary(String summary) {
        this.summary = summary;
    }

    public String getModelName() {
        return modelName;
    }

    public void setModelName(String modelName) {
        this.modelName = modelName;
    }

    public String getRpgStateSnapshotJson() {
        return rpgStateSnapshotJson;
    }

    public void setRpgStateSnapshotJson(String rpgStateSnapshotJson) {
        this.rpgStateSnapshotJson = rpgStateSnapshotJson;
    }

    public String getRpgStateDeltaJson() {
        return rpgStateDeltaJson;
    }

    public void setRpgStateDeltaJson(String rpgStateDeltaJson) {
        this.rpgStateDeltaJson = rpgStateDeltaJson;
    }

    public Boolean getEndingReached() {
        return endingReached;
    }

    public void setEndingReached(Boolean endingReached) {
        this.endingReached = endingReached;
    }

    public String getEndingTitle() {
        return endingTitle;
    }

    public void setEndingTitle(String endingTitle) {
        this.endingTitle = endingTitle;
    }

    public Integer getSiblingOrder() {
        return siblingOrder;
    }

    public void setSiblingOrder(Integer siblingOrder) {
        this.siblingOrder = siblingOrder;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
