package com.chronicle.tavern.service.gateway;

import com.chronicle.tavern.entity.ModelConfig;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.function.Consumer;

public interface LlmGateway {

    void streamChat(ModelConfig config, LlmChatRequest request, Consumer<LlmStreamEvent> eventConsumer);

    JsonNode generateWorkshopDraft(ModelConfig config, LlmWorkshopRequest request);
}
