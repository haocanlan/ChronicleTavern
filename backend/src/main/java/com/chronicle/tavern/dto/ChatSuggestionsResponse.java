package com.chronicle.tavern.dto;

import java.util.List;

public record ChatSuggestionsResponse(
        Long sessionId,
        Long anchorNodeId,
        String modelName,
        List<ChatSuggestionItem> suggestions
) {
}
