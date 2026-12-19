package com.chronicle.tavern.service.gateway;

import com.chronicle.tavern.entity.ModelConfig;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.function.Consumer;

public interface LlmGateway {

    default void streamChat(ModelConfig config, LlmChatRequest request, Consumer<LlmStreamEvent> eventConsumer) {
        streamChat(config, request, eventConsumer, LlmStreamCancellation.none());
    }

    void streamChat(
            ModelConfig config,
            LlmChatRequest request,
            Consumer<LlmStreamEvent> eventConsumer,
            LlmStreamCancellation cancellation
    );

    JsonNode generateWorkshopDraft(ModelConfig config, LlmWorkshopRequest request);

    String generateWorkshopDraftRaw(ModelConfig config, LlmWorkshopFullDraftRequest request);

    String generateWorldbookEntriesRaw(ModelConfig config, LlmWorldbookExpandRequest request);

    String generateStoryRecapRaw(ModelConfig config, LlmStoryRecapRequest request);

    String generateChatSuggestionsRaw(ModelConfig config, LlmChatSuggestionsRequest request);
}
