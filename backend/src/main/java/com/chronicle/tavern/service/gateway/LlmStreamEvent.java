package com.chronicle.tavern.service.gateway;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.Map;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record LlmStreamEvent(
        String type,
        String content,
        Map<String, Object> rpgDelta,
        String rawBlock
) {
    public static LlmStreamEvent chunk(String content) {
        return new LlmStreamEvent("CHUNK", content, null, null);
    }

    public static LlmStreamEvent rpgState(Map<String, Object> rpgDelta, String rawBlock) {
        return new LlmStreamEvent("RPG_STATE", null, rpgDelta, rawBlock);
    }

    public static LlmStreamEvent rpgStateMalformed(String rawBlock) {
        return new LlmStreamEvent("RPG_STATE_MALFORMED", null, null, rawBlock);
    }

    public static LlmStreamEvent done() {
        return new LlmStreamEvent("DONE", null, null, null);
    }

    public static LlmStreamEvent error(String message) {
        return new LlmStreamEvent("ERROR", message, null, null);
    }
}
