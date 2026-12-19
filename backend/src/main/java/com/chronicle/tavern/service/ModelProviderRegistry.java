package com.chronicle.tavern.service;

import com.chronicle.tavern.common.BusinessException;
import com.chronicle.tavern.dto.ModelProviderPreset;
import com.chronicle.tavern.dto.ModelProviderPreset.RecommendedModelOption;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Component
public class ModelProviderRegistry {

    public static final String PROVIDER_DEEPSEEK = "deepseek";
    public static final String PROVIDER_OPENAI = "openai";
    public static final String PROVIDER_SILICONFLOW = "siliconflow";
    public static final String PROVIDER_ZHIPU = "zhipu";
    public static final String PROVIDER_MOONSHOT = "moonshot";
    public static final String PROVIDER_CUSTOM = "custom";

    private final List<ModelProviderPreset> presets;
    private final Map<String, ModelProviderPreset> byKey;

    public ModelProviderRegistry() {
        this.presets = List.of(
                new ModelProviderPreset(
                        PROVIDER_DEEPSEEK,
                        "DeepSeek",
                        "中文叙事与角色扮演口碑之选，性价比极高",
                        "https://api.deepseek.com/v1",
                        false,
                        List.of(
                                new RecommendedModelOption("deepseek-chat", "DeepSeek-V3", "推荐"),
                                new RecommendedModelOption("deepseek-reasoner", "DeepSeek-R1", "深度推理")
                        )
                ),
                new ModelProviderPreset(
                        PROVIDER_OPENAI,
                        "OpenAI",
                        "稳定均衡的通用旗舰与轻快对话模型",
                        "https://api.openai.com/v1",
                        false,
                        List.of(
                                new RecommendedModelOption("gpt-4o-mini", "GPT-4o mini", "高性价比"),
                                new RecommendedModelOption("gpt-4o", "GPT-4o", "旗舰"),
                                new RecommendedModelOption("gpt-4.1-mini", "GPT-4.1 mini", "均衡")
                        )
                ),
                new ModelProviderPreset(
                        PROVIDER_SILICONFLOW,
                        "硅基流动",
                        "国内直连聚合多家开源大模型，响应迅速",
                        "https://api.siliconflow.cn/v1",
                        false,
                        List.of(
                                new RecommendedModelOption("deepseek-ai/DeepSeek-V3", "DeepSeek-V3", "推荐"),
                                new RecommendedModelOption("Qwen/Qwen2.5-72B-Instruct", "Qwen 2.5 72B", "中文强"),
                                new RecommendedModelOption("deepseek-ai/DeepSeek-R1", "DeepSeek-R1", "深度推理")
                        )
                ),
                new ModelProviderPreset(
                        PROVIDER_ZHIPU,
                        "智谱 AI",
                        "GLM 系列中文语境自然，支持免费极速通道",
                        "https://open.bigmodel.cn/api/paas/v4",
                        false,
                        List.of(
                                new RecommendedModelOption("glm-4-plus", "GLM-4 Plus", "旗舰"),
                                new RecommendedModelOption("glm-4-flash", "GLM-4 Flash", "极速"),
                                new RecommendedModelOption("glm-4-air", "GLM-4 Air", "轻快")
                        )
                ),
                new ModelProviderPreset(
                        PROVIDER_MOONSHOT,
                        "Moonshot (Kimi)",
                        "擅长长上下文连续剧情与细腻对话文风",
                        "https://api.moonshot.cn/v1",
                        false,
                        List.of(
                                new RecommendedModelOption("moonshot-v1-8k", "Kimi 8K", "推荐"),
                                new RecommendedModelOption("moonshot-v1-32k", "Kimi 32K", "长上下文"),
                                new RecommendedModelOption("kimi-k2-0711-preview", "Kimi K2", "新一代")
                        )
                ),
                new ModelProviderPreset(
                        PROVIDER_CUSTOM,
                        "自定义兼容接口",
                        "支持第三方中转站、OpenRouter、本地 Ollama 等 OpenAI 兼容服务",
                        "",
                        true,
                        List.of()
                )
        );

        Map<String, ModelProviderPreset> map = new LinkedHashMap<>();
        for (ModelProviderPreset preset : this.presets) {
            map.put(preset.providerKey(), preset);
        }
        this.byKey = Map.copyOf(map);
    }

    public List<ModelProviderPreset> listAll() {
        return presets;
    }

    public ModelProviderPreset resolveOrThrow(String rawProviderKey) {
        String key = normalizeKeyOrDefaultCustom(rawProviderKey);
        ModelProviderPreset preset = byKey.get(key);
        if (preset == null) {
            throw BusinessException.badRequest("不支持的模型厂商类型：" + rawProviderKey);
        }
        return preset;
    }

    public ModelProviderPreset findOrCustom(String rawProviderKey) {
        if (rawProviderKey == null || rawProviderKey.isBlank()) {
            return byKey.get(PROVIDER_CUSTOM);
        }
        return byKey.getOrDefault(rawProviderKey.trim().toLowerCase(Locale.ROOT), byKey.get(PROVIDER_CUSTOM));
    }

    public String displayNameFor(String rawProviderKey) {
        return findOrCustom(rawProviderKey).displayName();
    }

    private String normalizeKeyOrDefaultCustom(String rawProviderKey) {
        if (rawProviderKey == null || rawProviderKey.isBlank()) {
            return PROVIDER_CUSTOM;
        }
        return rawProviderKey.trim().toLowerCase(Locale.ROOT);
    }
}
