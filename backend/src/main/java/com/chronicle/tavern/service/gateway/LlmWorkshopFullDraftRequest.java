package com.chronicle.tavern.service.gateway;

import com.chronicle.tavern.dto.RpgTemplatePreset;

import java.util.List;

public record LlmWorkshopFullDraftRequest(
        String idea,
        List<String> tags,
        List<String> personalityKeywords,
        String rpgTemplateKey,
        String styleHint,
        RpgTemplatePreset rpgTemplate
) {
}
