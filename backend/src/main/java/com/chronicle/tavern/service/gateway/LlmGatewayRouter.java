package com.chronicle.tavern.service.gateway;

import com.chronicle.tavern.entity.ModelConfig;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;

import java.util.function.Consumer;

@Service
public class LlmGatewayRouter implements LlmGateway {

    private final OpenAiCompatibleLlmProvider openAiCompatibleLlmProvider;

    public LlmGatewayRouter(OpenAiCompatibleLlmProvider openAiCompatibleLlmProvider) {
        this.openAiCompatibleLlmProvider = openAiCompatibleLlmProvider;
    }

    @Override
    public void streamChat(
            ModelConfig config,
            LlmChatRequest request,
            Consumer<LlmStreamEvent> eventConsumer,
            LlmStreamCancellation cancellation
    ) {
        LlmStreamCancellation effectiveCancel = cancellation != null ? cancellation : LlmStreamCancellation.none();
        openAiCompatibleLlmProvider.streamChat(config, request, eventConsumer, effectiveCancel);
    }

    @Override
    public JsonNode generateWorkshopDraft(ModelConfig config, LlmWorkshopRequest request) {
        return openAiCompatibleLlmProvider.generateWorkshopDraft(config, request);
    }

    @Override
    public String generateWorkshopDraftRaw(ModelConfig config, LlmWorkshopFullDraftRequest request) {
        return openAiCompatibleLlmProvider.generateWorkshopDraftRaw(config, request);
    }

    @Override
    public String generateWorldbookEntriesRaw(ModelConfig config, LlmWorldbookExpandRequest request) {
        return openAiCompatibleLlmProvider.generateWorldbookEntriesRaw(config, request);
    }

    @Override
    public String generateStoryRecapRaw(ModelConfig config, LlmStoryRecapRequest request) {
        return openAiCompatibleLlmProvider.generateStoryRecapRaw(config, request);
    }

    @Override
    public String generateChatSuggestionsRaw(ModelConfig config, LlmChatSuggestionsRequest request) {
        return openAiCompatibleLlmProvider.generateChatSuggestionsRaw(config, request);
    }
}
