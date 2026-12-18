package com.chronicle.tavern.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class CreateModelConfigRequest {

    @NotBlank(message = "配置名称不能为空")
    @Size(max = 100, message = "配置名称长度不能超过 100 个字符")
    private String name;

    @NotBlank(message = "Base URL 不能为空")
    @Size(max = 512, message = "Base URL 长度不能超过 512 个字符")
    private String baseUrl;

    @NotBlank(message = "API Key 不能为空")
    @Size(max = 512, message = "API Key 长度不能超过 512 个字符")
    private String apiKey;

    @NotBlank(message = "模型标识不能为空")
    @Size(max = 128, message = "模型标识长度不能超过 128 个字符")
    private String modelName;

    @Valid
    private SamplingParams samplingParams;

    private Boolean isDefault;

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public String getApiKey() {
        return apiKey;
    }

    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    public String getModelName() {
        return modelName;
    }

    public void setModelName(String modelName) {
        this.modelName = modelName;
    }

    public SamplingParams getSamplingParams() {
        return samplingParams;
    }

    public void setSamplingParams(SamplingParams samplingParams) {
        this.samplingParams = samplingParams;
    }

    public Boolean getIsDefault() {
        return isDefault;
    }

    public void setIsDefault(Boolean isDefault) {
        this.isDefault = isDefault;
    }
}
