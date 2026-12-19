package com.chronicle.tavern.dto;

import java.util.List;

public record ModelProviderPreset(
        String providerKey,
        String displayName,
        String description,
        String baseUrl,
        boolean custom,
        List<RecommendedModelOption> recommendedModels
) {
    public record RecommendedModelOption(
            String modelName,
            String label,
            String tag
    ) {
    }
}
