package com.chronicle.tavern.dto;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;

public record ChatSessionDetailResponse(
        ChatSessionSummaryResponse session,
        SessionWorldbookBindings worldbookBindings,
        CharacterCardResponse character,
        PersonaResponse persona,
        ModelConfigResponse model,
        List<SessionWorldbookResponse> mountedWorldbooks,
        List<ChatMessageNodeResponse> messages,
        JsonNode activeRpgState,
        ContextBudgetInfo contextBudget
) {
    public record ContextBudgetInfo(
            int maxContextTokens,
            int reservedOutputTokens,
            int keywordScanDepth
    ) {
    }
}
