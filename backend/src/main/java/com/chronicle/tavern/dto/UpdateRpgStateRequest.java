package com.chronicle.tavern.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public class UpdateRpgStateRequest {

    private Long nodeId;
    private Map<String, Integer> stats;

    @Size(max = 32, message = "情绪标识长度不能超过 32 个字符")
    private String emotion;

    private List<String> statusTags;
    private List<String> items;

    @Size(max = 200, message = "纠偏备注长度不能超过 200 个字符")
    private String reason;

    public Long getNodeId() {
        return nodeId;
    }

    public void setNodeId(Long nodeId) {
        this.nodeId = nodeId;
    }

    public Map<String, Integer> getStats() {
        return stats;
    }

    public void setStats(Map<String, Integer> stats) {
        this.stats = stats;
    }

    public String getEmotion() {
        return emotion;
    }

    public void setEmotion(String emotion) {
        this.emotion = emotion;
    }

    public List<String> getStatusTags() {
        return statusTags;
    }

    public void setStatusTags(List<String> statusTags) {
        this.statusTags = statusTags;
    }

    public List<String> getItems() {
        return items;
    }

    public void setItems(List<String> items) {
        this.items = items;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }
}
