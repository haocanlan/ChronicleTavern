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
    void streamingInterceptionStoryGoalInjectionClampingAndStatCompareTriggersAcrossTurns() throws Exception {
        TestUserSession user = registerUser("rpg_engine_user", "pass1234", "跑团旅人");
        WireMockServer wm = startWireMock();
        createWireMockModel(user, "RPG WireMock", wm.baseUrl() + "/v1", "sk-rpg-test-123456", "gpt-rpg");

        Map<String, Object> rpgSchema = buildSlimRpgSchema(50, 30, 80);
        String storyGoal = "在午夜钟声响起前赢得莉莉丝的信任并揭开星辉酒馆密室真相";
        Long charId = createCharacterWithRpg(user, "莉莉丝", "星辉酒馆守密人", storyGoal, "夜幕降临，旅人请坐。", rpgSchema);
        Long sessionId = createSession(user, charId);

        // Turn 1: Fragment <rpg_state> and </rpg_state> across arbitrary SSE chunk boundaries,
        // push stats past min/max bounds, and trigger ONCE (affection >= 60, hp <= 20) + DYNAMIC (san <= 30) rules.
        String turn1Sse = buildOpenAiSseBody(List.of(
                "月光洒在木桌上，",
                "她轻轻抿了一口红茶。",
                "<rpg",
                "_sta",
                "te>\n{\"stats\":{\"affection\":\"+80\",\"hp\":-50,\"san\":-55,\"unknownStat\":99},",
                "\"emotion\":\"害羞\",",
                "\"reason\":\"真诚的守候与险境共担触发了命运转折\"}\n</rpg_",
                "state>"
        ));
        wm.stubFor(WireMock.post(WireMock.urlEqualTo("/v1/chat/completions"))
                .willReturn(WireMock.aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "text/event-stream; charset=UTF-8")
                        .withBody(turn1Sse)));

        List<SseEventRecord> turn1Events = performChatStream(user, sessionId, Map.of("content", "我带着星图线索来赴约了"));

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

        // 3. Verify strict boundary clamping & absence of removed statusTags/items fields
        assertThat(snapshot.path("stats").path("affection").asInt()).isEqualTo(100);
        assertThat(snapshot.path("stats").path("hp").asInt()).isEqualTo(0);
        assertThat(snapshot.path("stats").path("san").asInt()).isEqualTo(25);
        assertThat(snapshot.path("stats").has("unknownStat")).isFalse();
        assertThat(snapshot.path("emotion").asText()).isEqualTo("shy");
        assertThat(snapshot.has("statusTags")).isFalse();
        assertThat(snapshot.has("items")).isFalse();

        assertThat(delta.path("applied").asBoolean()).isTrue();
        assertThat(delta.path("degraded").asBoolean()).isFalse();
        assertThat(delta.path("reason").asText()).isEqualTo("真诚的守候与险境共担触发了命运转折");
        assertThat(delta.path("statChanges")).hasSize(3);
        assertThat(delta.has("addedTags")).isFalse();
        assertThat(delta.has("removedTags")).isFalse();
        assertThat(delta.has("addedItems")).isFalse();
        assertThat(delta.has("removedItems")).isFalse();

        JsonNode affChange = findStatChange(delta.path("statChanges"), "affection");
        assertThat(affChange.path("before").asInt()).isEqualTo(50);
        assertThat(affChange.path("requestedDelta").asInt()).isEqualTo(80);
        assertThat(affChange.path("actualDelta").asInt()).isEqualTo(50);
        assertThat(affChange.path("after").asInt()).isEqualTo(100);
        assertThat(affChange.path("clamped").asBoolean()).isTrue();

        JsonNode hpChange = findStatChange(delta.path("statChanges"), "hp");
        assertThat(hpChange.path("before").asInt()).isEqualTo(30);
        assertThat(hpChange.path("requestedDelta").asInt()).isEqualTo(-50);
        assertThat(hpChange.path("actualDelta").asInt()).isEqualTo(-30);
        assertThat(hpChange.path("after").asInt()).isEqualTo(0);
        assertThat(hpChange.path("clamped").asBoolean()).isTrue();

        // 4. Verify all 3 STAT_COMPARE milestones newly unlocked
        List<String> newlyUnlockedIds = extractField(stateJson.path("newlyUnlockedMilestones"), "ruleId");
        assertThat(newlyUnlockedIds).containsExactlyInAnyOrder("rule_aff_60", "rule_hp_low", "rule_san_low");
        assertThat(jsonArrayToStrings(snapshot.path("unlockedRuleIds")))
                .containsExactlyInAnyOrder("rule_aff_60", "rule_hp_low");
        assertThat(jsonArrayToStrings(snapshot.path("activeRuleIds")))
                .containsExactlyInAnyOrder("rule_aff_60", "rule_hp_low", "rule_san_low");

        // 5. Verify Turn 1 Prompt injected storyGoal + 8–15 turn soft pacing + slim RPG state & protocol (NO items/statusTags)
        String turn1System = extractLastWireMockSystemPrompt(wm);
        assertThat(turn1System)
                .contains("【本局小目标】")
                .contains(storyGoal)
                .contains("8–15 轮")
                .contains("【当前 RPG 状态快照】")
                .contains("<rpg_state>");
        assertThat(turn1System)
                .doesNotContain("addTags")
                .doesNotContain("addItems")
                .doesNotContain("物品栏")
                .doesNotContain("状态标签")
                .doesNotContain("HIDDEN_PERSONA_AFFECTION_60_SECRET")
                .doesNotContain("HIDDEN_PERSONA_HP_LOW_RESCUE")
                .doesNotContain("HIDDEN_PERSONA_SAN_LOW_WHISPER");

        // 6. Verify DB persistence via GET /api/chat/sessions/{id}
        MvcResult detailRes = mockMvc.perform(get("/api/chat/sessions/{id}", sessionId)
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.character.storyGoal").value(storyGoal))
                .andExpect(jsonPath("$.data.activeRpgState.stats.affection").value(100))
                .andExpect(jsonPath("$.data.activeRpgState.stats.hp").value(0))
                .andExpect(jsonPath("$.data.activeRpgState.stats.san").value(25))
                .andExpect(jsonPath("$.data.activeRpgState.emotion").value("shy"))
                .andExpect(jsonPath("$.data.activeRpgState.items").doesNotExist())
                .andExpect(jsonPath("$.data.activeRpgState.statusTags").doesNotExist())
                .andReturn();
        JsonNode detailNode = objectMapper.readTree(detailRes.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
        JsonNode persistedAssistant = detailNode.path("messages").get(2);
        assertThat(persistedAssistant.path("content").asText()).isEqualTo("月光洒在木桌上，她轻轻抿了一口红茶。");
        assertThat(persistedAssistant.path("rpgStateDelta").path("reason").asText()).isEqualTo("真诚的守候与险境共担触发了命运转折");

        // Turn 2: Verify hidden personas are automatically injected into Prompt,
        // then recover san above 30 (deactivating DYNAMIC rule) and lower affection below 60 (ONCE rules remain active!)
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
                .contains("HIDDEN_PERSONA_HP_LOW_RESCUE")
                .contains("HIDDEN_PERSONA_SAN_LOW_WHISPER");

        JsonNode turn2State = objectMapper.readTree(findSingleEvent(turn2Events, "state").data());
        assertThat(turn2State.path("snapshot").path("stats").path("affection").asInt()).isEqualTo(40);
        assertThat(turn2State.path("snapshot").path("stats").path("san").asInt()).isEqualTo(65);
        assertThat(turn2State.path("newlyUnlockedMilestones")).isEmpty();
        assertThat(jsonArrayToStrings(turn2State.path("delta").path("deactivatedRuleIds"))).containsExactly("rule_san_low");
        assertThat(jsonArrayToStrings(turn2State.path("snapshot").path("unlockedRuleIds")))
                .containsExactlyInAnyOrder("rule_aff_60", "rule_hp_low");
        assertThat(jsonArrayToStrings(turn2State.path("snapshot").path("activeRuleIds")))
                .containsExactlyInAnyOrder("rule_aff_60", "rule_hp_low");

        // Turn 3: Verify deactivated DYNAMIC rule is no longer injected, while ONCE rules remain injected
        wm.resetRequests();
        performChatStream(user, sessionId, Map.of("content", "接下来我们去密室看看？"));
        String turn3System = extractLastWireMockSystemPrompt(wm);
        assertThat(turn3System)
                .contains("HIDDEN_PERSONA_AFFECTION_60_SECRET")
                .contains("HIDDEN_PERSONA_HP_LOW_RESCUE")
                .doesNotContain("HIDDEN_PERSONA_SAN_LOW_WHISPER");
    }

    @Test
    void gracefulDegradationWhenRpgTagMissingOrJsonMalformed() throws Exception {
        TestUserSession user = registerUser("rpg_degrade_user", "pass1234", "容错测试员");
        WireMockServer wm = startWireMock();
        createWireMockModel(user, "Degrade WireMock", wm.baseUrl() + "/v1", "sk-deg-123456", "gpt-deg");

        Map<String, Object> rpgSchema = buildSlimRpgSchema(20, 100, 80);
        Long charId = createCharacterWithRpg(user, "艾琳", "酒馆掌柜", "查明雨夜访客的身份", "欢迎光临。", rpgSchema);
        Long sessionId = createSession(user, charId);

        // Turn 1: Valid state update moves affection 20 -> 35
        wm.stubFor(WireMock.post(WireMock.urlEqualTo("/v1/chat/completions"))
                .willReturn(WireMock.aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "text/event-stream; charset=UTF-8")
                        .withBody(buildOpenAiSseBody(List.of(
                                "她微笑着递过一杯温茶。",
                                "<rpg_state>{\"stats\":{\"affection\":15},\"emotion\":\"happy\",\"reason\":\"倾听心事\"}</rpg_state>"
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
        assertThat(missingState.path("snapshot").path("emotion").asText()).isEqualTo("happy");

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

        // Verify persisted session remains healthy with 7 nodes (root + 3 user + 3 assistant)
        mockMvc.perform(get("/api/chat/sessions/{id}", sessionId)
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.messages.length()").value(7))
                .andExpect(jsonPath("$.data.activeRpgState.stats.affection").value(35));
    }

    @Test
    void manualRpgStateAdjustmentOnlyModifiesStatsAndEmotionAndReevaluatesTriggers() throws Exception {
        TestUserSession alice = registerUser("rpg_manual_alice", "pass1234", "爱丽丝");
        TestUserSession bob = registerUser("rpg_manual_bob", "pass1234", "鲍勃");
        WireMockServer wm = startWireMock();
        createWireMockModel(alice, "Manual WireMock", wm.baseUrl() + "/v1", "sk-manual-123456", "gpt-manual");

        Map<String, Object> rpgSchema = buildSlimRpgSchema(20, 100, 80);
        Long rpgCharId = createCharacterWithRpg(alice, "塞拉", "炼金术师", "在药剂失效前完成炼金配方", "欢迎来到炼金工坊。", rpgSchema);
        Long sessionId = createSession(alice, rpgCharId);

        // Non-RPG character session should return 400 on manual RPG adjustment
        Long plainCharId = createCharacterWithRpg(alice, "普通路人", "纯剧情角色", null, "你好。", null);
        Long plainSessionId = createSession(alice, plainCharId);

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

        // Manual override with out-of-bounds values & emotion change -> clamps and recalculates STAT_COMPARE milestones
        MvcResult patchRes = mockMvc.perform(patch("/api/chat/sessions/{id}/rpg-state", sessionId)
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "stats", Map.of("affection", 180, "hp", 10, "san", -20),
                                "emotion", "surprised",
                                "reason", "手动微调好感、生命与理智值"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.snapshot.stats.affection").value(100))
                .andExpect(jsonPath("$.data.snapshot.stats.hp").value(10))
                .andExpect(jsonPath("$.data.snapshot.stats.san").value(0))
                .andExpect(jsonPath("$.data.snapshot.emotion").value("surprised"))
                .andExpect(jsonPath("$.data.snapshot.statusTags").doesNotExist())
                .andExpect(jsonPath("$.data.snapshot.items").doesNotExist())
                .andExpect(jsonPath("$.data.delta.source").value("MANUAL"))
                .andExpect(jsonPath("$.data.delta.reason").value("手动微调好感、生命与理智值"))
                .andReturn();

        JsonNode patchData = objectMapper.readTree(patchRes.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
        List<String> unlocked = extractField(patchData.path("newlyUnlockedMilestones"), "ruleId");
        assertThat(unlocked).containsExactlyInAnyOrder("rule_aff_60", "rule_hp_low", "rule_san_low");

        JsonNode affChange = findStatChange(patchData.path("delta").path("statChanges"), "affection");
        assertThat(affChange.path("clamped").asBoolean()).isTrue();
        assertThat(affChange.path("after").asInt()).isEqualTo(100);

        // Next LLM turn immediately reflects the manually corrected snapshot AND injects unlocked hidden personas
        wm.stubFor(WireMock.post(WireMock.urlEqualTo("/v1/chat/completions"))
                .willReturn(WireMock.aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "text/event-stream; charset=UTF-8")
                        .withBody(buildOpenAiSseBody(List.of("她惊讶地望向你手中的配方。")))));

        performChatStream(alice, sessionId, Map.of("content", "你看我配好了最终试剂"));
        String nextSystemPrompt = extractLastWireMockSystemPrompt(wm);
        assertThat(nextSystemPrompt)
                .contains("在药剂失效前完成炼金配方")
                .contains("HIDDEN_PERSONA_AFFECTION_60_SECRET")
                .contains("HIDDEN_PERSONA_HP_LOW_RESCUE")
                .contains("HIDDEN_PERSONA_SAN_LOW_WHISPER");
    }

    @Test
    void pureStoryStreamingEndingSignalPersistenceFreeContinuationAndMalformedGracefulDegradation() throws Exception {
        TestUserSession user = registerUser("pure_ending_user", "pass1234", "纯剧情旅人");
        WireMockServer wm = startWireMock();
        Long modelId = createWireMockModel(user, "Pure Ending WM", wm.baseUrl() + "/v1", "sk-pure-123456", "gpt-pure");

        String storyGoal = "在雨夜车站告别前说出藏在心底十年的秘密";
        Long charId = createCharacterWithRpg(user, "沈知夏", "旧城雨夜的故人", storyGoal, "站台灯光昏黄，列车还有十分钟进站。", null);
        Long sessionId = createSession(user, charId);

        // Turn 1: Ordinary pure-story turn with NO <rpg_state> tag -> no error, endingReached=false
        wm.stubFor(WireMock.post(WireMock.urlEqualTo("/v1/chat/completions"))
                .willReturn(WireMock.aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "text/event-stream; charset=UTF-8")
                        .withBody(buildOpenAiSseBody(List.of("她收起雨伞，轻声问你这些年过得如何。")))));

        List<SseEventRecord> turn1Events = performChatStream(user, sessionId, Map.of("content", "好久不见，你还留着那张旧车票吗？"));
        assertThat(collectProse(turn1Events)).isEqualTo("她收起雨伞，轻声问你这些年过得如何。");
        JsonNode turn1Done = objectMapper.readTree(findSingleEvent(turn1Events, "done").data());
        assertThat(turn1Done.path("endingReached").asBoolean()).isFalse();
        assertThat(turn1Done.path("assistantNode").path("endingReached").asBoolean()).isFalse();

        // Confirm pure-story system prompt includes storyGoal + ending protocol
        String turn1System = extractLastWireMockSystemPrompt(wm);
        assertThat(turn1System)
                .contains(storyGoal)
                .contains("endingReached");

        // Turn 2: Fragmented <rpg_state> carrying endingReached=true & endingTitle wrapped in 《》 ->
        // ZERO prose leakage, stripped title persisted to DB and tree!
        wm.resetAll();
        wm.stubFor(WireMock.post(WireMock.urlEqualTo("/v1/chat/completions"))
                .willReturn(WireMock.aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "text/event-stream; charset=UTF-8")
                        .withBody(buildOpenAiSseBody(List.of(
                                "列车汽笛拉响，",
                                "她笑着把车票放进你掌心。",
                                "<rpg_st",
                                "ate>{\"endingReached\":true,\"endingTitle\":\"《雨夜重逢》\"}</rpg_",
                                "state>"
                        )))));

        List<SseEventRecord> turn2Events = performChatStream(user, sessionId, Map.of("content", "其实那年我一直都在等你的回信"));
        String turn2Prose = collectProse(turn2Events);
        assertThat(turn2Prose).isEqualTo("列车汽笛拉响，她笑着把车票放进你掌心。");
        assertThat(turn2Prose).doesNotContain("<rpg").doesNotContain("endingReached");

        JsonNode turn2Done = objectMapper.readTree(findSingleEvent(turn2Events, "done").data());
        assertThat(turn2Done.path("endingReached").asBoolean()).isTrue();
        assertThat(turn2Done.path("endingTitle").asText()).isEqualTo("雨夜重逢");
        assertThat(turn2Done.path("assistantNode").path("endingReached").asBoolean()).isTrue();
        assertThat(turn2Done.path("assistantNode").path("endingTitle").asText()).isEqualTo("雨夜重逢");

        // Turn 3: Free continuation after ending + malformed <rpg_state> JSON -> graceful degradation, zero leakage
        wm.resetAll();
        wm.stubFor(WireMock.post(WireMock.urlEqualTo("/v1/chat/completions"))
                .willReturn(WireMock.aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "text/event-stream; charset=UTF-8")
                        .withBody(buildOpenAiSseBody(List.of(
                                "车门缓缓关上，你们相约下个秋天再见。",
                                "<rpg_state>{endingReached: broken_json</rpg_state>"
                        )))));

        List<SseEventRecord> turn3Events = performChatStream(user, sessionId, Map.of("content", "我们下个秋天再一起去海边吧"));
        String turn3Prose = collectProse(turn3Events);
        assertThat(turn3Prose).isEqualTo("车门缓缓关上，你们相约下个秋天再见。");
        assertThat(turn3Prose).doesNotContain("broken_json").doesNotContain("<rpg_state>");

        JsonNode turn3Done = objectMapper.readTree(findSingleEvent(turn3Events, "done").data());
        assertThat(turn3Done.path("status").asText()).isEqualTo("COMPLETED");
        assertThat(turn3Done.path("endingReached").asBoolean()).isFalse();
        assertThat(turn3Done.path("assistantNode").path("endingReached").asBoolean()).isFalse();

        // Deleting user's only model causes recap & suggestions to return 400 MODEL_NOT_CONFIGURED
        mockMvc.perform(delete("/api/models/{id}", modelId)
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/chat/sessions/{id}/recap", sessionId)
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("MODEL_NOT_CONFIGURED"));

        mockMvc.perform(post("/api/chat/sessions/{id}/suggestions", sessionId)
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("MODEL_NOT_CONFIGURED"));
    }

    // ---- Helpers ----

    private Map<String, Object> buildSlimRpgSchema(int initAffection, int initHp, int initSan) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("enabled", true);
        schema.put("mode", "CUSTOM");
        schema.put("stats", List.of(
                Map.of("key", "affection", "label", "好感度", "initialValue", initAffection, "minValue", 0, "maxValue", 100),
                Map.of("key", "hp", "label", "生命值", "initialValue", initHp, "minValue", 0, "maxValue", 100),
                Map.of("key", "san", "label", "理智值", "initialValue", initSan, "minValue", 0, "maxValue", 100)
        ));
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
                        "id", "rule_hp_low",
                        "name", "生死相托",
                        "enabled", true,
                        "triggerMode", "ONCE",
                        "condition", Map.of("type", "STAT_COMPARE", "statKey", "hp", "operator", "<=", "targetValue", 20),
                        "milestoneTitle", "危局共渡：生死相托",
                        "hiddenPersonaInjection", "HIDDEN_PERSONA_HP_LOW_RESCUE 角色在绝境中毫不犹豫地守护你。"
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
            String storyGoal,
            String firstMessage,
            Map<String, Object> rpgSchema
    ) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("description", description);
        if (storyGoal != null) {
            body.put("storyGoal", storyGoal);
        }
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

    private Long createSession(TestUserSession user, Long characterId) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("characterCardId", characterId);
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
