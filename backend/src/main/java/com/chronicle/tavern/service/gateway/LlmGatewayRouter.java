package com.chronicle.tavern.service.gateway;

import com.chronicle.tavern.entity.ModelConfig;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;

import java.util.function.Consumer;

@Service
public class LlmGatewayRouter implements LlmGateway {

    private final DemoMockLlmProvider demoMockLlmProvider;
    private final OpenAiCompatibleLlmProvider openAiCompatibleLlmProvider;

    public LlmGatewayRouter(
            DemoMockLlmProvider demoMockLlmProvider,
            OpenAiCompatibleLlmProvider openAiCompatibleLlmProvider
    ) {
        this.demoMockLlmProvider = demoMockLlmProvider;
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
        if (config != null && Boolean.TRUE.equals(config.getIsBuiltinMock())) {
            demoMockLlmProvider.streamChat(config, request, eventConsumer, effectiveCancel);
            return;
        }
        openAiCompatibleLlmProvider.streamChat(config, request, eventConsumer, effectiveCancel);
    }

    @Override
    public JsonNode generateWorkshopDraft(ModelConfig config, LlmWorkshopRequest request) {
        if (config != null && Boolean.TRUE.equals(config.getIsBuiltinMock())) {
            return demoMockLlmProvider.generateWorkshopDraft(config, request);
        }
        return openAiCompatibleLlmProvider.generateWorkshopDraft(config, request);
    }

    @Override
    public String generateWorkshopDraftRaw(ModelConfig config, LlmWorkshopFullDraftRequest request) {
        if (config != null && Boolean.TRUE.equals(config.getIsBuiltinMock())) {
            return demoMockLlmProvider.generateWorkshopDraftRaw(config, request);
        }
        return openAiCompatibleLlmProvider.generateWorkshopDraftRaw(config, request);
    }

    @Override
    public String polishWorkshopField(ModelConfig config, LlmWorkshopPolishRequest request) {
        if (config != null && Boolean.TRUE.equals(config.getIsBuiltinMock())) {
            return demoMockLlmProvider.polishWorkshopField(config, request);
        }
        return openAiCompatibleLlmProvider.polishWorkshopField(config, request);
    }

    @Override
    public String polishStoryReport(ModelConfig config, LlmStoryPolishRequest request) {
        if (config != null && Boolean.TRUE.equals(config.getIsBuiltinMock())) {
            return demoMockLlmProvider.polishStoryReport(config, request);
        }
        return openAiCompatibleLlmProvider.polishStoryReport(config, request);
    }
}
