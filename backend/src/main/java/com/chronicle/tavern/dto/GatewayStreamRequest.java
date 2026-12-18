package com.chronicle.tavern.dto;

import com.chronicle.tavern.service.gateway.LlmChatMessage;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.Valid;

import java.util.List;
import java.util.Map;

public class GatewayStreamRequest {

    private Long modelConfigId;

    @Valid
    private List<LlmChatMessage> messages;

    private String characterName;

    private JsonNode rpgSchema;

    private Map<String, Object> rpgState;

    public Long getModelConfigId() {
        return modelConfigId;
    }

    public void setModelConfigId(Long modelConfigId) {
        this.modelConfigId = modelConfigId;
    }

    public List<LlmChatMessage> getMessages() {
        return messages;
    }

    public void setMessages(List<LlmChatMessage> messages) {
        this.messages = messages;
    }

    public String getCharacterName() {
        return characterName;
    }

    public void setCharacterName(String characterName) {
        this.characterName = characterName;
    }

    public JsonNode getRpgSchema() {
        return rpgSchema;
    }

    public void setRpgSchema(JsonNode rpgSchema) {
        this.rpgSchema = rpgSchema;
    }

    public Map<String, Object> getRpgState() {
        return rpgState;
    }

    public void setRpgState(Map<String, Object> rpgState) {
        this.rpgState = rpgState;
    }
}
