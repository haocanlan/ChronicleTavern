package com.chronicle.tavern.service.gateway;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;

public record LlmChatRequest(
        List<LlmChatMessage> messages,
        String characterName,
        JsonNode rpgSchema,
        Map<String, Object> rpgState
) {
}
