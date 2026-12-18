package com.chronicle.tavern.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class WorkshopPolishRequest {

    private Long modelConfigId;

    @NotBlank(message = "待润色字段标识不能为空")
    @Size(max = 128, message = "字段标识长度不能超过 128 个字符")
    private String fieldPath;

    @Size(max = 128, message = "字段名称长度不能超过 128 个字符")
    private String fieldLabel;

    @Size(max = 20000, message = "待润色内容长度不能超过 20000 个字符")
    private String currentValue;

    @Size(max = 1000, message = "润色指令长度不能超过 1000 个字符")
    private String instruction;

    private WorkshopPolishContext context;

    public Long getModelConfigId() {
        return modelConfigId;
    }

    public void setModelConfigId(Long modelConfigId) {
        this.modelConfigId = modelConfigId;
    }

    public String getFieldPath() {
        return fieldPath;
    }

    public void setFieldPath(String fieldPath) {
        this.fieldPath = fieldPath;
    }

    public String getFieldLabel() {
        return fieldLabel;
    }

    public void setFieldLabel(String fieldLabel) {
        this.fieldLabel = fieldLabel;
    }

    public String getCurrentValue() {
        return currentValue;
    }

    public void setCurrentValue(String currentValue) {
        this.currentValue = currentValue;
    }

    public String getInstruction() {
        return instruction;
    }

    public void setInstruction(String instruction) {
        this.instruction = instruction;
    }

    public WorkshopPolishContext getContext() {
        return context;
    }

    public void setContext(WorkshopPolishContext context) {
        this.context = context;
    }
}
