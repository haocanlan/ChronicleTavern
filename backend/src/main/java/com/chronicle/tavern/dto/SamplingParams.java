package com.chronicle.tavern.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

@JsonIgnoreProperties(ignoreUnknown = true)
public class SamplingParams {

    public static final double DEFAULT_TEMPERATURE = 0.7;
    public static final double DEFAULT_TOP_P = 0.9;
    public static final int DEFAULT_MAX_TOKENS = 2048;
    public static final double DEFAULT_FREQUENCY_PENALTY = 0.0;
    public static final double DEFAULT_PRESENCE_PENALTY = 0.0;

    @DecimalMin(value = "0.0", message = "temperature 不能小于 0.0")
    @DecimalMax(value = "2.0", message = "temperature 不能大于 2.0")
    private Double temperature = DEFAULT_TEMPERATURE;

    @DecimalMin(value = "0.0", message = "topP 不能小于 0.0")
    @DecimalMax(value = "1.0", message = "topP 不能大于 1.0")
    private Double topP = DEFAULT_TOP_P;

    @Min(value = 1, message = "maxTokens 不能小于 1")
    @Max(value = 128000, message = "maxTokens 不能大于 128000")
    private Integer maxTokens = DEFAULT_MAX_TOKENS;

    @DecimalMin(value = "-2.0", message = "frequencyPenalty 不能小于 -2.0")
    @DecimalMax(value = "2.0", message = "frequencyPenalty 不能大于 2.0")
    private Double frequencyPenalty = DEFAULT_FREQUENCY_PENALTY;

    @DecimalMin(value = "-2.0", message = "presencePenalty 不能小于 -2.0")
    @DecimalMax(value = "2.0", message = "presencePenalty 不能大于 2.0")
    private Double presencePenalty = DEFAULT_PRESENCE_PENALTY;

    public static SamplingParams defaults() {
        return new SamplingParams();
    }

    public SamplingParams normalized() {
        SamplingParams copy = new SamplingParams();
        copy.setTemperature(temperature != null ? temperature : DEFAULT_TEMPERATURE);
        copy.setTopP(topP != null ? topP : DEFAULT_TOP_P);
        copy.setMaxTokens(maxTokens != null ? maxTokens : DEFAULT_MAX_TOKENS);
        copy.setFrequencyPenalty(frequencyPenalty != null ? frequencyPenalty : DEFAULT_FREQUENCY_PENALTY);
        copy.setPresencePenalty(presencePenalty != null ? presencePenalty : DEFAULT_PRESENCE_PENALTY);
        return copy;
    }

    public static SamplingParams mergeWithDefaults(SamplingParams params) {
        return params == null ? defaults() : params.normalized();
    }

    public Double getTemperature() {
        return temperature;
    }

    public void setTemperature(Double temperature) {
        this.temperature = temperature;
    }

    public Double getTopP() {
        return topP;
    }

    public void setTopP(Double topP) {
        this.topP = topP;
    }

    public Integer getMaxTokens() {
        return maxTokens;
    }

    public void setMaxTokens(Integer maxTokens) {
        this.maxTokens = maxTokens;
    }

    public Double getFrequencyPenalty() {
        return frequencyPenalty;
    }

    public void setFrequencyPenalty(Double frequencyPenalty) {
        this.frequencyPenalty = frequencyPenalty;
    }

    public Double getPresencePenalty() {
        return presencePenalty;
    }

    public void setPresencePenalty(Double presencePenalty) {
        this.presencePenalty = presencePenalty;
    }
}
