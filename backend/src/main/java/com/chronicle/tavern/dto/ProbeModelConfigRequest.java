package com.chronicle.tavern.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class ProbeModelConfigRequest {

    @Size(max = 32, message = "厂商标识长度不能超过 32 个字符")
    private String providerKey;

    @Size(max = 512, message = "Base URL 长度不能超过 512 个字符")
    private String baseUrl;

    @NotBlank(message = "API Key 不能为空")
    @Size(max = 512, message = "API Key 长度不能超过 512 个字符")
    private String apiKey;

    @NotBlank(message = "模型标识不能为空")
    @Size(max = 128, message = "模型标识长度不能超过 128 个字符")
    private String modelName;

    public String getProviderKey() {
        return providerKey;
    }

    public void setProviderKey(String providerKey) {
        this.providerKey = providerKey;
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
}
