package com.chronicle.tavern;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class RpgStateEngineIntegrationTest extends AbstractIntegrationTest {

    private WireMockServer wireMockServer;

    @AfterEach
    void tearDownWireMock() {
        if (wireMockServer != null && wireMockServer.isRunning()) {
            wireMockServer.stop();
        }
    }

    private WireMockServer startWireMock() {
        wireMockServer = new WireMockServer(wireMockConfig().dynamicPort());
        wireMockServer.start();
        return wireMockServer;
    }

    @Test
    void streamingInterceptionClampingDeduplicationAndTriggerInjectionAcrossTurns() throws Exception {
        TestUserSession user = registerUser("rpg_engine_user", "pass1234", "跑团旅人");
        WireMockServer wm = startWireMock();
        Long wmModelId = createWireMockModel(user, "RPG WireMock", wm.baseUrl() + "/v1", "sk-rpg-test-123456", "gpt-rpg");

        Map<String, Object> rpgSchema = buildRichRpgSchema(50, 10, 80);
        Long charId = createCharacterWithRpg(user, "莉莉丝", "星辉酒馆守密人", "夜幕降临，旅人请坐。", rpgSchema);
        Long sessionId = createSession(user, charId, wmModelId);

        // Turn 1: Fragment <rpg_state> and </rpg_state> across arbitrary SSE chunk boundaries,
        // push stats past min/max bounds, include duplicate tags/items and non-existent removals,
        // and satisfy ONCE (stat & item) + DYNAMIC (san <= 30) triggers simultaneously.
        String turn1Sse = buildOpenAiSseBody(List.of(
                "月光洒在木桌上，",
                "她轻轻抿了一口红茶。",
                "<rpg",
                "_sta",
                "te>\n{\"stats\":{\"affection\":\"+80\",\"hp\":-50,\"san\":-55,\"unknownStat\":99},",
                "\"emotion\":\"害羞\",",
                "\"addTags\":[\"心意微动\",\"心意微动\",\"初识旅人\"],",
                "\"removeTags\":[\"初识旅人\",\"不存在标签\"],",
                "\"addItems\":[\"古老钥匙\",\"火把\",\"古老钥匙\"],",
                "\"removeItems\":[\"止血药水\",\"不存在道具\"],",
                "\"reason\":\"真诚的守候与古老钥匙触发了命运转折\"}\n</rpg_",
                "state>"
        ));
        wm.stubFor(WireMock.post(WireMock.urlEqualTo("/v1/chat/completions"))
                .willReturn(WireMock.aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "text/event-stream; charset=UTF-8")
                        .withBody(turn1Sse)));

        List<SseEventRecord> turn1Events = performChatStream(user, sessionId, Map.of("content", "我带着古老钥匙来赴约了"));

        // 1. Prose tokens MUST NEVER leak any <rpg_state> tag text or JSON payload
        String turn1Prose = collectProse(turn1Events);
        assertThat(turn1Prose).isEqualTo("月光洒在木桌上，她轻轻抿了一口红茶。");
        assertThat(turn1Prose).doesNotContain("<rpg").doesNotContain("rpg_state").doesNotContain("affection");

        // 2. Verify SSE event ordering: `state` appears before `done`
        int stateIdx = indexOfEvent(turn1Events, "state");
        int doneIdx = indexOfEvent(turn1Events, "done");
        assertThat(stateIdx).isGreaterThan(0);
        assertThat(doneIdx).isGreaterThan(stateIdx);

        JsonNode stateJson = objectMapper.readTree(turn1Events.get(stateIdx).data());
        JsonNode snapshot = stateJson.path("snapshot");
        JsonNode delta = stateJson.path("delta");

        // 3. Verify strict boundary clamping
        assertThat(snapshot.path("stats").path("affection").asInt()).isEqualTo(100);
        assertThat(snapshot.path("stats").path("hp").asInt()).isEqualTo(0);
        assertThat(snapshot.path("stats").path("san").asInt()).isEqualTo(25);
        assertThat(snapshot.path("stats").has("unknownStat")).isFalse();
        assertThat(snapshot.path("emotion").asText()).isEqualTo("shy");

        assertThat(delta.path("applied").asBoolean()).isTrue();
        assertThat(delta.path("degraded").asBoolean()).isFalse();
        assertThat(delta.path("reason").asText()).isEqualTo("真诚的守候与古老钥匙触发了命运转折");
        assertThat(delta.path("statChanges")).hasSize(3);

        JsonNode affChange = findStatChange(delta.path("statChanges"), "affection");
        assertThat(affChange.path("before").asInt()).isEqualTo(50);
        assertThat(affChange.path("requestedDelta").asInt()).isEqualTo(80);
        assertThat(affChange.path("actualDelta").asInt()).isEqualTo(50);
        assertThat(affChange.path("after").asInt()).isEqualTo(100);
        assertThat(affChange.path("clamped").asBoolean()).isTrue();

        JsonNode hpChange = findStatChange(delta.path("statChanges"), "hp");
        assertThat(hpChange.path("before").asInt()).isEqualTo(10);
        assertThat(hpChange.path("requestedDelta").asInt()).isEqualTo(-50);
        assertThat(hpChange.path("actualDelta").asInt()).isEqualTo(-10);
        assertThat(hpChange.path("after").asInt()).isEqualTo(0);
        assertThat(hpChange.path("clamped").asBoolean()).isTrue();

        // 4. Verify status tags and inventory deduplication + exact diff
        assertThat(jsonArrayToStrings(snapshot.path("statusTags"))).containsExactly("心意微动");
        assertThat(jsonArrayToStrings(delta.path("addedTags"))).containsExactly("心意微动");
        assertThat(jsonArrayToStrings(delta.path("removedTags"))).containsExactly("初识旅人");

        assertThat(jsonArrayToStrings(snapshot.path("items"))).containsExactly("火把", "古老钥匙");
        assertThat(jsonArrayToStrings(delta.path("addedItems"))).containsExactly("古老钥匙");
        assertThat(jsonArrayToStrings(delta.path("removedItems"))).containsExactly("止血药水");

        // 5. Verify all 3 milestones newly unlocked
        List<String> newlyUnlockedIds = extractField(stateJson.path("newlyUnlockedMilestones"), "ruleId");
        assertThat(newlyUnlockedIds).containsExactlyInAnyOrder("rule_aff_60", "rule_item_key", "rule_san_low");
        assertThat(jsonArrayToStrings(snapshot.path("unlockedRuleIds")))
                .containsExactlyInAnyOrder("rule_aff_60", "rule_item_key");
        assertThat(jsonArrayToStrings(snapshot.path("activeRuleIds")))
                .containsExactlyInAnyOrder("rule_aff_60", "rule_item_key", "rule_san_low");

        // 6. Verify Turn 1 Prompt already included initial RPG state & <rpg_state> protocol,
        //    and NOT yet the locked hidden personas
        String turn1System = extractLastWireMockSystemPrompt(wm);
        assertThat(turn1System).contains("【当前 RPG 状态快照】").contains("<rpg_state>");
        assertThat(turn1System).doesNotContain("HIDDEN_PERSONA_AFFECTION_60_SECRET");
        assertThat(turn1System).doesNotContain("HIDDEN_PERSONA_ANCIENT_KEY_UNLOCKED");
        assertThat(turn1System).doesNotContain("HIDDEN_PERSONA_SAN_LOW_WHISPER");

        // 7. Verify DB persistence via GET /api/chat/sessions/{id}
        MvcResult detailRes = mockMvc.perform(get("/api/chat/sessions/{id}", sessionId)
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.activeRpgState.stats.affection").value(100))
                .andExpect(jsonPath("$.data.activeRpgState.stats.hp").value(0))
                .andExpect(jsonPath("$.data.activeRpgState.stats.san").value(25))
                .andExpect(jsonPath("$.data.activeRpgState.emotion").value("shy"))
                .andReturn();
        JsonNode detailNode = objectMapper.readTree(detailRes.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
        JsonNode persistedAssistant = detailNode.path("messages").get(2);
        assertThat(persistedAssistant.path("content").asText()).isEqualTo("月光洒在木桌上，她轻轻抿了一口红茶。");
        assertThat(persistedAssistant.path("rpgStateDelta").path("reason").asText()).isEqualTo("真诚的守候与古老钥匙触发了命运转折");

        // Turn 2: Verify hidden personas are automatically injected into Prompt,
        // then recover san above 30 (deactivating DYNAMIC rule) and lower affection below 60 (ONCE rule MUST remain active!)
        wm.resetAll();
        wm.stubFor(WireMock.post(WireMock.urlEqualTo("/v1/chat/completions"))
                .willReturn(WireMock.aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "text/event-stream; charset=UTF-8")
                        .withBody(buildOpenAiSseBody(List.of(
                                "她缓缓吐出一口气，神色恢复了清明。",
                                "<rpg_state>{\"stats\":{\"affection\":-60,\"san\":40},\"emotion\":\"happy\",\"reason\":\"理智恢复但好感略有回落\"}</rpg_state>"
                        )))));

        List<SseEventRecord> turn2Events = performChatStream(user, sessionId, Map.of("content", "冷静下来，喝口安神茶吧"));
        String turn2System = extractLastWireMockSystemPrompt(wm);
        assertThat(turn2System)
                .contains("HIDDEN_PERSONA_AFFECTION_60_SECRET")
                .contains("HIDDEN_PERSONA_ANCIENT_KEY_UNLOCKED")
                .contains("HIDDEN_PERSONA_SAN_LOW_WHISPER");

        JsonNode turn2State = objectMapper.readTree(findSingleEvent(turn2Events, "state").data());
        assertThat(turn2State.path("snapshot").path("stats").path("affection").asInt()).isEqualTo(40);
        assertThat(turn2State.path("snapshot").path("stats").path("san").asInt()).isEqualTo(65);
        assertThat(turn2State.path("newlyUnlockedMilestones")).isEmpty();
        assertThat(jsonArrayToStrings(turn2State.path("delta").path("deactivatedRuleIds"))).containsExactly("rule_san_low");
        assertThat(jsonArrayToStrings(turn2State.path("snapshot").path("unlockedRuleIds")))
                .containsExactlyInAnyOrder("rule_aff_60", "rule_item_key");
        assertThat(jsonArrayToStrings(turn2State.path("snapshot").path("activeRuleIds")))
                .containsExactlyInAnyOrder("rule_aff_60", "rule_item_key");

        // Turn 3: Verify deactivated DYNAMIC rule is no longer injected, while ONCE rules remain injected
        wm.resetRequests();
        performChatStream(user, sessionId, Map.of("content", "接下来我们去密室看看？"));
        String turn3System = extractLastWireMockSystemPrompt(wm);
        assertThat(turn3System)
                .contains("HIDDEN_PERSONA_AFFECTION_60_SECRET")
                .contains("HIDDEN_PERSONA_ANCIENT_KEY_UNLOCKED")
                .doesNotContain("HIDDEN_PERSONA_SAN_LOW_WHISPER");
    }

    @Test
    void gracefulDegradationWhenRpgTagMissingOrJsonMalformed() throws Exception {
        TestUserSession user = registerUser("rpg_degrade_user", "pass1234", "容错测试员");
        WireMockServer wm = startWireMock();
        Long wmModelId = createWireMockModel(user, "Degrade WireMock", wm.baseUrl() + "/v1", "sk-deg-123456", "gpt-deg");

        Map<String, Object> rpgSchema = buildRichRpgSchema(20, 100, 80);
        Long charId = createCharacterWithRpg(user, "艾琳", "酒馆掌柜", "欢迎光临。", rpgSchema);
        Long sessionId = createSession(user, charId, wmModelId);

        // Turn 1: Valid state update moves affection 20 -> 35 and adds "星纹怀表"
        wm.stubFor(WireMock.post(WireMock.urlEqualTo("/v1/chat/completions"))
                .willReturn(WireMock.aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "text/event-stream; charset=UTF-8")
                        .withBody(buildOpenAiSseBody(List.of(
                                "她微笑着递过一枚星纹怀表。",
                                "<rpg_state>{\"stats\":{\"affection\":15},\"addItems\":[\"星纹怀表\"],\"emotion\":\"happy\",\"reason\":\"赠礼\"}</rpg_state>"
                        )))));
        performChatStream(user, sessionId, Map.of("content", "我来听你讲故事"));

        // Turn 2: Model completely omits <rpg_state> block -> graceful fallback preserving parent snapshot
        wm.resetAll();
        wm.stubFor(WireMock.post(WireMock.urlEqualTo("/v1/chat/completions"))
                .willReturn(WireMock.aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "text/event-stream; charset=UTF-8")
                        .withBody(buildOpenAiSseBody(List.of("壁炉火光摇曳，", "她只是安静地听着窗外雨声。")))));

        List<SseEventRecord> missingEvents = performChatStream(user, sessionId, Map.of("content", "今天雨好大"));
        assertThat(collectProse(missingEvents)).isEqualTo("壁炉火光摇曳，她只是安静地听着窗外雨声。");

        JsonNode missingState = objectMapper.readTree(findSingleEvent(missingEvents, "state").data());
        assertThat(missingState.path("delta").path("applied").asBoolean()).isFalse();
        assertThat(missingState.path("delta").path("degraded").asBoolean()).isTrue();
        assertThat(missingState.path("delta").path("degradeReason").asText()).isEqualTo("MISSING_TAG");
        assertThat(missingState.path("snapshot").path("stats").path("affection").asInt()).isEqualTo(35);
        assertThat(jsonArrayToStrings(missingState.path("snapshot").path("items"))).contains("星纹怀表");

        JsonNode missingDone = objectMapper.readTree(findSingleEvent(missingEvents, "done").data());
        assertThat(missingDone.path("status").asText()).isEqualTo("COMPLETED");

        // Turn 3: Model outputs malformed JSON inside fragmented <rpg_state>...</rpg_state> ->
        // ZERO leakage into prose, graceful fallback preserving parent snapshot
        wm.resetAll();
        wm.stubFor(WireMock.post(WireMock.urlEqualTo("/v1/chat/completions"))
                .willReturn(WireMock.aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "text/event-stream; charset=UTF-8")
                        .withBody(buildOpenAiSseBody(List.of(
                                "她轻轻颔首，",
                                "把茶杯推到你手边。",
                                "<rpg_st",
                                "ate>{stats: broken_json_not_valid !!!",
                                "</rpg_state>"
                        )))));

        List<SseEventRecord> malformedEvents = performChatStream(user, sessionId, Map.of("content", "谢谢你的热茶"));
        String malformedProse = collectProse(malformedEvents);
        assertThat(malformedProse).isEqualTo("她轻轻颔首，把茶杯推到你手边。");
        assertThat(malformedProse).doesNotContain("<rpg_state>").doesNotContain("broken_json");

        JsonNode malformedState = objectMapper.readTree(findSingleEvent(malformedEvents, "state").data());
        assertThat(malformedState.path("delta").path("applied").asBoolean()).isFalse();
        assertThat(malformedState.path("delta").path("degraded").asBoolean()).isTrue();
        assertThat(malformedState.path("delta").path("degradeReason").asText()).isEqualTo("MALFORMED_JSON");
        assertThat(malformedState.path("snapshot").path("stats").path("affection").asInt()).isEqualTo(35);
        assertThat(jsonArrayToStrings(malformedState.path("snapshot").path("items"))).contains("星纹怀表");

        // Verify persisted session remains healthy with 7 nodes (root + 3 user + 3 assistant)
        mockMvc.perform(get("/api/chat/sessions/{id}", sessionId)
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.messages.length()").value(7))
                .andExpect(jsonPath("$.data.activeRpgState.stats.affection").value(35));
    }

    @Test
    void manualRpgStateAdjustmentClampsReevaluatesTriggersAndEnforcesOwnership() throws Exception {
        TestUserSession alice = registerUser("rpg_manual_alice", "pass1234", "爱丽丝");
        TestUserSession bob = registerUser("rpg_manual_bob", "pass1234", "鲍勃");
        WireMockServer wm = startWireMock();
        Long wmModelId = createWireMockModel(alice, "Manual WireMock", wm.baseUrl() + "/v1", "sk-manual-123456", "gpt-manual");

        Map<String, Object> rpgSchema = buildRichRpgSchema(20, 100, 80);
        Long rpgCharId = createCharacterWithRpg(alice, "塞拉", "炼金术师", "欢迎来到炼金工坊。", rpgSchema);
        Long sessionId = createSession(alice, rpgCharId, wmModelId);

        // Non-RPG character session should return 400 on manual RPG adjustment
        Long plainCharId = createCharacterWithRpg(alice, "普通路人", "纯剧情角色", "你好。", null);
        Long plainSessionId = createSession(alice, plainCharId, wmModelId);

        mockMvc.perform(patch("/api/chat/sessions/{id}/rpg-state", plainSessionId)
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("emotion", "happy"))))
                .andExpect(status().isBadRequest());

        // Cross-user ownership check: Bob receives 403 Forbidden
        mockMvc.perform(patch("/api/chat/sessions/{id}/rpg-state", sessionId)
                        .header("Authorization", bob.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("stats", Map.of("affection", 80)))))
                .andExpect(status().isForbidden());

        // Manual override with out-of-bounds values, duplicate tags/items, and trigger-satisfying state
        MvcResult patchRes = mockMvc.perform(patch("/api/chat/sessions/{id}/rpg-state", sessionId)
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "stats", Map.of("affection", 180, "san", -20),
                                "emotion", "surprised",
                                "statusTags", List.of("深度信赖", "深度信赖", "手动纠偏"),
                                "items", List.of("火把", "古老钥匙", "古老钥匙"),
                                "reason", "补录漏记的古老钥匙并修正好感与理智值"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.snapshot.stats.affection").value(100))
                .andExpect(jsonPath("$.data.snapshot.stats.san").value(0))
                .andExpect(jsonPath("$.data.snapshot.emotion").value("surprised"))
                .andExpect(jsonPath("$.data.delta.source").value("MANUAL"))
                .andExpect(jsonPath("$.data.delta.reason").value("补录漏记的古老钥匙并修正好感与理智值"))
                .andReturn();

        JsonNode patchData = objectMapper.readTree(patchRes.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
        assertThat(jsonArrayToStrings(patchData.path("snapshot").path("statusTags"))).containsExactly("深度信赖", "手动纠偏");
        assertThat(jsonArrayToStrings(patchData.path("snapshot").path("items"))).containsExactly("火把", "古老钥匙");

        List<String> unlocked = extractField(patchData.path("newlyUnlockedMilestones"), "ruleId");
        assertThat(unlocked).containsExactlyInAnyOrder("rule_aff_60", "rule_item_key", "rule_san_low");

        JsonNode affChange = findStatChange(patchData.path("delta").path("statChanges"), "affection");
        assertThat(affChange.path("clamped").asBoolean()).isTrue();
        assertThat(affChange.path("after").asInt()).isEqualTo(100);

        // Next LLM turn immediately reflects the manually corrected snapshot AND injects unlocked hidden personas
        wm.stubFor(WireMock.post(WireMock.urlEqualTo("/v1/chat/completions"))
                .willReturn(WireMock.aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "text/event-stream; charset=UTF-8")
                        .withBody(buildOpenAiSseBody(List.of("她惊讶地接过古老钥匙。")))));

        performChatStream(alice, sessionId, Map.of("content", "你看我找到了什么"));
        String nextSystemPrompt = extractLastWireMockSystemPrompt(wm);
        assertThat(nextSystemPrompt)
                .contains("古老钥匙")
                .contains("深度信赖")
                .contains("HIDDEN_PERSONA_AFFECTION_60_SECRET")
                .contains("HIDDEN_PERSONA_ANCIENT_KEY_UNLOCKED")
                .contains("HIDDEN_PERSONA_SAN_LOW_WHISPER");
    }

    @Test
    void demoMockDrivesRpgStateProgressionAndMilestoneUnlockWithoutApiKey() throws Exception {
        TestUserSession user = registerUser("rpg_demo_user", "pass1234", "免密演示玩家");

        Map<String, Object> rpgSchema = buildRichRpgSchema(55, 100, 80);
        Long charId = createCharacterWithRpg(user, "星语者艾琳", "占星师", "星光正亮，欢迎归来。", rpgSchema);
        Long sessionId = createSession(user, charId, null);

        List<SseEventRecord> events = performChatStream(user, sessionId, Map.of(
                "content", "我给你带了一份礼物和约定，还有这把古老钥匙"
        ));

        String prose = collectProse(events);
        assertThat(prose).contains("星语者艾琳")
                .doesNotContain("<rpg_state>")
                .doesNotContain("<!--RPG_STATE_START-->");

        JsonNode stateJson = objectMapper.readTree(findSingleEvent(events, "state").data());
        assertThat(stateJson.path("snapshot").path("stats").path("affection").asInt()).isEqualTo(60);
        assertThat(stateJson.path("snapshot").path("emotion").asText()).isEqualTo("shy");
        assertThat(jsonArrayToStrings(stateJson.path("snapshot").path("items"))).contains("古老钥匙");
        assertThat(extractField(stateJson.path("newlyUnlockedMilestones"), "ruleId"))
                .containsExactlyInAnyOrder("rule_aff_60", "rule_item_key");
    }

    // ---- Helpers ----

    private Map<String, Object> buildRichRpgSchema(int initAffection, int initHp, int initSan) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("enabled", true);
        schema.put("mode", "CUSTOM");
        schema.put("stats", List.of(
                Map.of("key", "affection", "label", "好感度", "initialValue", initAffection, "minValue", 0, "maxValue", 100),
                Map.of("key", "hp", "label", "生命值", "initialValue", initHp, "minValue", 0, "maxValue", 100),
                Map.of("key", "san", "label", "理智值", "initialValue", initSan, "minValue", 0, "maxValue", 100)
        ));
        schema.put("statusTags", List.of("初识旅人"));
        schema.put("initialItems", List.of("火把", "止血药水"));
        schema.put("triggerRules", List.of(
                Map.of(
                        "id", "rule_aff_60",
                        "name", "好感破冰",
                        "enabled", true,
                        "triggerMode", "ONCE",
                        "condition", Map.of("type", "STAT_COMPARE", "statKey", "affection", "operator", ">=", "targetValue", 60),
                        "milestoneTitle", "心防松动：微光下的坦白",
                        "hiddenPersonaInjection", "HIDDEN_PERSONA_AFFECTION_60_SECRET 角色彻底卸下心防。"
                ),
                Map.of(
                        "id", "rule_item_key",
                        "name", "持有古老钥匙",
                        "enabled", true,
                        "triggerMode", "ONCE",
                        "condition", Map.of("type", "ITEM_HAS", "tagOrItem", "古老钥匙"),
                        "milestoneTitle", "密室之门已开启",
                        "hiddenPersonaInjection", "HIDDEN_PERSONA_ANCIENT_KEY_UNLOCKED 密室机关响应了古老钥匙。"
                ),
                Map.of(
                        "id", "rule_san_low",
                        "name", "理智警戒",
                        "enabled", true,
                        "triggerMode", "DYNAMIC",
                        "condition", Map.of("type", "STAT_COMPARE", "statKey", "san", "operator", "<=", "targetValue", 30),
                        "milestoneTitle", "理智动摇：深渊低语",
                        "hiddenPersonaInjection", "HIDDEN_PERSONA_SAN_LOW_WHISPER 阴影与低语在耳畔回响。"
                )
        ));
        return schema;
    }

    private Long createWireMockModel(TestUserSession user, String name, String baseUrl, String apiKey, String modelName) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/models")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", name,
                                "baseUrl", baseUrl,
                                "apiKey", apiKey,
                                "modelName", modelName
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data").path("id").asLong();
    }

    private Long createCharacterWithRpg(
            TestUserSession user,
            String name,
            String description,
            String firstMessage,
            Map<String, Object> rpgSchema
    ) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("description", description);
        body.put("firstMessage", firstMessage);
        if (rpgSchema != null) {
            body.put("rpgSchema", rpgSchema);
        }
        MvcResult res = mockMvc.perform(post("/api/characters")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data").path("id").asLong();
    }

    private Long createSession(TestUserSession user, Long characterId, Long modelId) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("characterCardId", characterId);
        if (modelId != null) {
            body.put("modelConfigId", modelId);
        }
        MvcResult res = mockMvc.perform(post("/api/chat/sessions")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("session").path("id").asLong();
    }

    private List<SseEventRecord> performChatStream(TestUserSession user, Long sessionId, Map<String, Object> payload) throws Exception {
        MvcResult asyncResult = mockMvc.perform(post("/api/chat/sessions/{id}/messages/stream", sessionId)
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(request().asyncStarted())
                .andReturn();
        asyncResult.getAsyncResult(10_000);

        MvcResult sseResult = mockMvc.perform(asyncDispatch(asyncResult))
                .andExpect(status().isOk())
                .andReturn();
        return parseSseEvents(sseResult.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private String extractLastWireMockSystemPrompt(WireMockServer wm) throws Exception {
        List<LoggedRequest> reqs = wm.findAll(WireMock.postRequestedFor(WireMock.urlEqualTo("/v1/chat/completions")));
        assertThat(reqs).isNotEmpty();
        LoggedRequest last = reqs.get(reqs.size() - 1);
        return objectMapper.readTree(last.getBodyAsString()).path("messages").get(0).path("content").asText();
    }

    private String buildOpenAiSseBody(List<String> deltas) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (String delta : deltas) {
            Map<String, Object> chunk = Map.of(
                    "id", "chatcmpl-rpg",
                    "object", "chat.completion.chunk",
                    "choices", List.of(Map.of("index", 0, "delta", Map.of("content", delta)))
            );
            sb.append("data: ").append(objectMapper.writeValueAsString(chunk)).append("\n\n");
        }
        sb.append("data: [DONE]\n\n");
        return sb.toString();
    }

    private record SseEventRecord(String name, String data) {
    }

    private List<SseEventRecord> parseSseEvents(String body) {
        List<SseEventRecord> events = new ArrayList<>();
        String[] blocks = body.split("\\r?\\n\\r?\\n");
        for (String block : blocks) {
            if (block.isBlank()) {
                continue;
            }
            String eventName = "message";
            StringBuilder dataBuilder = new StringBuilder();
            for (String line : block.split("\\r?\\n")) {
                if (line.startsWith("event:")) {
                    eventName = line.substring("event:".length()).trim();
                } else if (line.startsWith("data:")) {
                    if (!dataBuilder.isEmpty()) {
                        dataBuilder.append('\n');
                    }
                    String val = line.substring("data:".length());
                    dataBuilder.append(val.startsWith(" ") ? val.substring(1) : val);
                }
            }
            if (!dataBuilder.isEmpty()) {
                events.add(new SseEventRecord(eventName, dataBuilder.toString()));
            }
        }
        return events;
    }

    private String collectProse(List<SseEventRecord> events) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (SseEventRecord event : events) {
            if ("token".equals(event.name())) {
                sb.append(objectMapper.readTree(event.data()).path("content").asText());
            }
        }
        return sb.toString();
    }

    private int indexOfEvent(List<SseEventRecord> events, String name) {
        for (int i = 0; i < events.size(); i++) {
            if (name.equals(events.get(i).name())) {
                return i;
            }
        }
        return -1;
    }

    private SseEventRecord findSingleEvent(List<SseEventRecord> events, String name) {
        List<SseEventRecord> matched = events.stream().filter(e -> name.equals(e.name())).toList();
        assertThat(matched).hasSize(1);
        return matched.get(0);
    }

    private JsonNode findStatChange(JsonNode statChangesArray, String key) {
        for (JsonNode item : statChangesArray) {
            if (key.equals(item.path("key").asText())) {
                return item;
            }
        }
        throw new AssertionError("Stat change not found for key=" + key);
    }

    private List<String> jsonArrayToStrings(JsonNode arr) {
        List<String> list = new ArrayList<>();
        if (arr != null && arr.isArray()) {
            for (JsonNode n : arr) {
                list.add(n.asText());
            }
        }
        return list;
    }

    private List<String> extractField(JsonNode arr, String field) {
        List<String> list = new ArrayList<>();
        if (arr != null && arr.isArray()) {
            for (JsonNode n : arr) {
                list.add(n.path(field).asText());
            }
        }
        return list;
    }
}
