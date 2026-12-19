package com.chronicle.tavern.dto;

public class ExportMarkdownRequest {

    private Boolean polishWithAi = false;

    private Long modelConfigId;

    private Long targetNodeId;

    private Boolean includeRpgSummary = true;

    public Boolean getPolishWithAi() {
        return polishWithAi;
    }

    public void setPolishWithAi(Boolean polishWithAi) {
        this.polishWithAi = polishWithAi;
    }

    public Long getModelConfigId() {
        return modelConfigId;
    }

    public void setModelConfigId(Long modelConfigId) {
        this.modelConfigId = modelConfigId;
    }

    public Long getTargetNodeId() {
        return targetNodeId;
    }

    public void setTargetNodeId(Long targetNodeId) {
        this.targetNodeId = targetNodeId;
    }

    public Boolean getIncludeRpgSummary() {
        return includeRpgSummary;
    }

    public void setIncludeRpgSummary(Boolean includeRpgSummary) {
        this.includeRpgSummary = includeRpgSummary;
    }
}
