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
    public void streamChat(ModelConfig config, LlmChatRequest request, Consumer<LlmStreamEvent> eventConsumer) {
        if (config != null && Boolean.TRUE.equals(config.getIsBuiltinMock())) {
            demoMockLlmProvider.streamChat(config, request, eventConsumer);
            return;
        }
        openAiCompatibleLlmProvider.streamChat(config, request, eventConsumer);
    }

    @Override
    public JsonNode generateWorkshopDraft(ModelConfig config, LlmWorkshopRequest request) {
        if (config != null && Boolean.TRUE.equals(config.getIsBuiltinMock())) {
            return demoMockLlmProvider.generateWorkshopDraft(config, request);
        }
        return openAiCompatibleLlmProvider.generateWorkshopDraft(config, request);
    }
}
