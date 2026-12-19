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

class ChatWorkbenchIntegrationTest extends AbstractIntegrationTest {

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
    void sessionLifecycleHotSwapModelAndPersonaAndOwnershipIsolation() throws Exception {
        TestUserSession alice = registerUser("chat_alice", "pass1234", "爱丽丝");
        TestUserSession bob = registerUser("chat_bob", "pass1234", "鲍勃");

        WireMockServer wm = startWireMock();
        Long modelAId = createWireMockModel(alice, "主战模型 A", wm.baseUrl() + "/v1", "sk-key-a-12345678", "model-alpha");
        Long modelBId = createWireMockModel(alice, "热切换模型 B", wm.baseUrl() + "/v1", "sk-key-b-87654321", "model-beta");

        Long persona1Id = createPersona(alice, "旅人凯尔", "来自北境的流浪剑士，习惯轻声试探。", true);
        Long persona2Id = createPersona(alice, "密探希尔", "王都暗影司的情报官，擅长套话与推理。", false);

        Long defaultWbId = createWorldbook(alice, "琥珀酒馆总纲", "默认世界书");
        createWorldbookEntry(alice, defaultWbId, "酒馆规矩", "CONSTANT", List.of(), "在琥珀酒馆内禁止拔剑。", 100, true);

        Long characterId = createCharacter(
                alice,
                "薇拉",
                "琥珀酒馆的冷面老板娘",
                "外冷内热、洞悉人心",
                "暮色雨夜的琥珀酒馆吧台",
                "欢迎回来，{{user}}。我是{{char}}，今晚要喝点什么？",
                defaultWbId
        );

        // 1. Create session with character + persona1 (automatically resolves global default model A)
        MvcResult createRes = mockMvc.perform(post("/api/chat/sessions")
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "characterCardId", characterId,
                                "userPersonaId", persona1Id
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.character.name").value("薇拉"))
                .andExpect(jsonPath("$.data.persona.id").value(persona1Id))
                .andExpect(jsonPath("$.data.model.id").value(modelAId))
                .andExpect(jsonPath("$.data.mountedWorldbooks.length()").value(1))
                .andExpect(jsonPath("$.data.mountedWorldbooks[0].id").value(defaultWbId))
                .andExpect(jsonPath("$.data.mountedWorldbooks[0].isCharacterDefault").value(true))
                .andExpect(jsonPath("$.data.messages.length()").value(1))
                .andExpect(jsonPath("$.data.messages[0].role").value("ASSISTANT"))
                .andExpect(jsonPath("$.data.messages[0].status").value("COMPLETED"))
                .andExpect(jsonPath("$.data.messages[0].content").value("欢迎回来，旅人凯尔。我是薇拉，今晚要喝点什么？"))
                .andReturn();

        JsonNode createdData = objectMapper.readTree(createRes.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
        Long sessionId = createdData.path("session").path("id").asLong();
        Long rootNodeId = createdData.path("messages").get(0).path("id").asLong();
        assertThat(createdData.path("session").path("currentNodeId").asLong()).isEqualTo(rootNodeId);

        // 2. Turn 1 with Model A + Persona 1
        wm.stubFor(WireMock.post(WireMock.urlEqualTo("/v1/chat/completions"))
                .withRequestBody(WireMock.matchingJsonPath("$.model", WireMock.equalTo("model-alpha")))
                .willReturn(WireMock.aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "text/event-stream; charset=UTF-8")
                        .withBody(buildOpenAiSseBody(List.of("*薇拉擦拭着琥珀酒杯，*", "「北境的剑士，今晚风雪不小。」")))));

        List<SseEventRecord> turn1Events = performChatStream(alice, sessionId, Map.of("content", "来一杯热蜂蜜酒。"));
        assertThat(collectProse(turn1Events)).isEqualTo("*薇拉擦拭着琥珀酒杯，*「北境的剑士，今晚风雪不小。」");

        SseEventRecord turn1Done = findSingleEvent(turn1Events, "done");
        JsonNode turn1DoneJson = objectMapper.readTree(turn1Done.data());
        assertThat(turn1DoneJson.path("status").asText()).isEqualTo("COMPLETED");
        assertThat(turn1DoneJson.path("assistantNode").path("modelName").asText()).isEqualTo("model-alpha");
        assertThat(turn1DoneJson.path("assistantNode").path("status").asText()).isEqualTo("COMPLETED");

        List<LoggedRequest> requestsAfterTurn1 = wm.findAll(WireMock.postRequestedFor(WireMock.urlEqualTo("/v1/chat/completions")));
        assertThat(requestsAfterTurn1).hasSize(1);
        JsonNode turn1ReqBody = objectMapper.readTree(requestsAfterTurn1.get(0).getBodyAsString());
        assertThat(turn1ReqBody.path("model").asText()).isEqualTo("model-alpha");
        String turn1System = turn1ReqBody.path("messages").get(0).path("content").asText();
        assertThat(turn1System).contains("旅人凯尔").contains("来自北境的流浪剑士").contains("在琥珀酒馆内禁止拔剑");

        // 3. Switch global default model to Model B + hot-swap Persona 2 + rename title mid-session
        mockMvc.perform(patch("/api/models/{id}/default", modelBId)
                        .header("Authorization", alice.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(modelBId))
                .andExpect(jsonPath("$.data.isDefault").value(true));

        mockMvc.perform(patch("/api/chat/sessions/{id}", sessionId)
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "暗影密谈篇",
                                "userPersonaId", persona2Id
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.session.title").value("暗影密谈篇"))
                .andExpect(jsonPath("$.data.model.id").value(modelBId))
                .andExpect(jsonPath("$.data.persona.id").value(persona2Id));

        // 4. Turn 2 immediately uses global default Model B and Persona 2 (plus fixed server sampling defaults)
        wm.resetRequests();
        wm.stubFor(WireMock.post(WireMock.urlEqualTo("/v1/chat/completions"))
                .withRequestBody(WireMock.matchingJsonPath("$.model", WireMock.equalTo("model-beta")))
                .willReturn(WireMock.aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "text/event-stream; charset=UTF-8")
                        .withBody(buildOpenAiSseBody(List.of("「王都暗影司的人，", "竟然也找到了这里。」")))));

        List<SseEventRecord> turn2Events = performChatStream(alice, sessionId, Map.of("content", "我代表王都暗影司而来。"));
        assertThat(collectProse(turn2Events)).isEqualTo("「王都暗影司的人，竟然也找到了这里。」");

        List<LoggedRequest> requestsAfterTurn2 = wm.findAll(WireMock.postRequestedFor(WireMock.urlEqualTo("/v1/chat/completions")));
        assertThat(requestsAfterTurn2).hasSize(1);
        JsonNode turn2ReqBody = objectMapper.readTree(requestsAfterTurn2.get(0).getBodyAsString());
        assertThat(turn2ReqBody.path("model").asText()).isEqualTo("model-beta");
        assertThat(turn2ReqBody.path("temperature").asDouble()).isEqualTo(0.7);
        assertThat(turn2ReqBody.path("top_p").asDouble()).isEqualTo(0.9);
        assertThat(turn2ReqBody.path("max_tokens").asInt()).isEqualTo(2048);
        String turn2System = turn2ReqBody.path("messages").get(0).path("content").asText();
        assertThat(turn2System).contains("密探希尔").contains("王都暗影司的情报官");
        assertThat(turn2System).doesNotContain("旅人凯尔");

        // 4b. Verify fallback when no model is marked default in DB (falls back to first available config)
        jdbcTemplate.update("UPDATE model_config SET is_default = 0 WHERE user_id = ?", alice.userId());
        wm.resetRequests();
        List<SseEventRecord> fallbackTurnEvents = performChatStream(alice, sessionId, Map.of("content", "回退默认测试"));
        assertThat(collectProse(fallbackTurnEvents)).contains("北境的剑士");
        List<LoggedRequest> fallbackRequests = wm.findAll(WireMock.postRequestedFor(WireMock.urlEqualTo("/v1/chat/completions")));
        assertThat(fallbackRequests).hasSize(1);
        assertThat(objectMapper.readTree(fallbackRequests.get(0).getBodyAsString()).path("model").asText()).isEqualTo("model-alpha");

        // Restore default to modelB and verify persisted message chain (root + 3 turns = 7 nodes)
        mockMvc.perform(patch("/api/models/{id}/default", modelBId)
                        .header("Authorization", alice.bearerHeader()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/chat/sessions/{id}", sessionId)
                        .header("Authorization", alice.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.messages.length()").value(7))
                .andExpect(jsonPath("$.data.messages[4].modelName").value("model-beta"))
                .andExpect(jsonPath("$.data.messages[6].modelName").value("model-alpha"));

        // 4c. Deleting all models causes next message send to return 400 + MODEL_NOT_CONFIGURED
        mockMvc.perform(delete("/api/models/{id}", modelAId).header("Authorization", alice.bearerHeader()))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/models/{id}", modelBId).header("Authorization", alice.bearerHeader()))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/chat/sessions/{id}/messages/stream", sessionId)
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("content", "删完模型后发消息"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("MODEL_NOT_CONFIGURED"));

        // 5. Cross-user ownership checks: Bob cannot access or manipulate Alice's session
        mockMvc.perform(get("/api/chat/sessions/{id}", sessionId)
                        .header("Authorization", bob.bearerHeader()))
                .andExpect(status().isForbidden());

        mockMvc.perform(patch("/api/chat/sessions/{id}", sessionId)
                        .header("Authorization", bob.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("title", "越权篡改"))))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/chat/sessions/{id}/messages/stream", sessionId)
                        .header("Authorization", bob.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("content", "越权发消息"))))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/chat/sessions/{id}/stop", sessionId)
                        .header("Authorization", bob.bearerHeader()))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/chat/sessions/{id}", sessionId)
                        .header("Authorization", bob.bearerHeader()))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/chat/sessions")
                        .header("Authorization", bob.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("characterCardId", characterId))))
                .andExpect(status().isForbidden());

        // 6. Alice deletes session cleanly
        mockMvc.perform(delete("/api/chat/sessions/{id}", sessionId)
                        .header("Authorization", alice.bearerHeader()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/chat/sessions/{id}", sessionId)
                        .header("Authorization", alice.bearerHeader()))
                .andExpect(status().isNotFound());
    }

    @Test
    void worldbookDynamicMountEntryTogglesAndKeywordMatching() throws Exception {
        TestUserSession user = registerUser("wb_chat_user", "pass1234", "设定学家");
        WireMockServer wm = startWireMock();
        Long wmModelId = createWireMockModel(user, "WB WireMock", wm.baseUrl() + "/v1", "sk-wb-key-123456", "gpt-wb");

        Long wb1Id = createWorldbook(user, "主世界书·酒馆编年", "默认绑定世界书");
        Long e1Const = createWorldbookEntry(user, wb1Id, "酒馆铁律", "CONSTANT", List.of(), "CONSTANT_ENTRY_ONE_TAVERN_RULE", 100, true);
        Long e2Kw = createWorldbookEntry(user, wb1Id, "黑鸦密信", "KEYWORD", List.of("黑鸦", "密信"), "KEYWORD_ENTRY_TWO_RAVEN_LETTER", 90, true);
        Long e3OffConst = createWorldbookEntry(user, wb1Id, "隐藏暗门", "CONSTANT", List.of(), "CONSTANT_ENTRY_THREE_SECRET_DOOR", 80, false);

        Long wb2Id = createWorldbook(user, "外挂世界书·北境传说", "临时挂载世界书");
        createWorldbookEntry(user, wb2Id, "北境霜律", "CONSTANT", List.of(), "CONSTANT_ENTRY_FOUR_FROST_LAW", 95, true);
        createWorldbookEntry(user, wb2Id, "星霜古剑", "KEYWORD", List.of("星霜剑", "古剑"), "KEYWORD_ENTRY_FIVE_STARFROST_SWORD", 85, true);

        Long characterId = createCharacter(
                user,
                "罗兰",
                "守望酒馆的旧骑士",
                "沉稳寡言",
                "壁炉旁的旧木桌",
                "炉火正旺，坐下聊聊吧。",
                wb1Id
        );

        Long sessionId = createSession(user, characterId, null, wmModelId);

        wm.stubFor(WireMock.post(WireMock.urlEqualTo("/v1/chat/completions"))
                .willReturn(WireMock.aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "text/event-stream; charset=UTF-8")
                        .withBody(buildOpenAiSseBody(List.of("罗兰微微颔首，", "神情若有所思。")))));

        // Turn 1: Only WB1 mounted, no keyword mentioned -> only e1Const injected
        List<SseEventRecord> turn1Events = performChatStream(user, sessionId, Map.of("content", "今天天气不错。"));
        JsonNode turn1Done = objectMapper.readTree(findSingleEvent(turn1Events, "done").data());
        assertThat(turn1Done.path("matchedWorldbookEntries")).hasSize(1);
        assertThat(turn1Done.path("matchedWorldbookEntries").get(0).path("entryTitle").asText()).isEqualTo("酒馆铁律");

        String turn1System = extractLastWireMockSystemPrompt(wm);
        assertThat(turn1System).contains("CONSTANT_ENTRY_ONE_TAVERN_RULE");
        assertThat(turn1System).doesNotContain("KEYWORD_ENTRY_TWO_RAVEN_LETTER");
        assertThat(turn1System).doesNotContain("CONSTANT_ENTRY_THREE_SECRET_DOOR");
        assertThat(turn1System).doesNotContain("CONSTANT_ENTRY_FOUR_FROST_LAW");

        // Dynamically mount WB2, disable e1Const at session level, enable e3OffConst at session level
        mockMvc.perform(put("/api/chat/sessions/{id}/worldbooks", sessionId)
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "mountedWorldbookIds", List.of(wb1Id, wb2Id)
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mountedWorldbooks.length()").value(2));

        mockMvc.perform(patch("/api/chat/sessions/{id}/worldbooks/entries/{entryId}", sessionId, e1Const)
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("enabled", false))))
                .andExpect(status().isOk());

        mockMvc.perform(patch("/api/chat/sessions/{id}/worldbooks/entries/{entryId}", sessionId, e3OffConst)
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("enabled", true))))
                .andExpect(status().isOk());

        // Verify global WB1 entry defaults were NOT mutated by session-level toggles
        mockMvc.perform(get("/api/worldbooks/{id}", wb1Id)
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.entries[0].id").value(e1Const))
                .andExpect(jsonPath("$.data.entries[0].enabled").value(true))
                .andExpect(jsonPath("$.data.entries[2].id").value(e3OffConst))
                .andExpect(jsonPath("$.data.entries[2].enabled").value(false));

        // Turn 2: Mention keywords "黑鸦" and "星霜剑" -> e3OffConst + e4Const + e2Kw + e5Kw injected; e1Const excluded!
        wm.resetRequests();
        List<SseEventRecord> turn2Events = performChatStream(user, sessionId, Map.of(
                "content", "我刚刚收到了黑鸦送来的消息，里面提到了失落的星霜剑！"
        ));
        JsonNode turn2Done = objectMapper.readTree(findSingleEvent(turn2Events, "done").data());
        assertThat(turn2Done.path("matchedWorldbookEntries")).hasSize(4);

        String turn2System = extractLastWireMockSystemPrompt(wm);
        assertThat(turn2System).doesNotContain("CONSTANT_ENTRY_ONE_TAVERN_RULE");
        assertThat(turn2System).contains("CONSTANT_ENTRY_FOUR_FROST_LAW");
        assertThat(turn2System).contains("CONSTANT_ENTRY_THREE_SECRET_DOOR");
        assertThat(turn2System).contains("KEYWORD_ENTRY_TWO_RAVEN_LETTER");
        assertThat(turn2System).contains("KEYWORD_ENTRY_FIVE_STARFROST_SWORD");

        // Verify CONSTANT entries appear before KEYWORD entries in priority order
        assertThat(turn2System.indexOf("CONSTANT_ENTRY_FOUR_FROST_LAW"))
                .isLessThan(turn2System.indexOf("CONSTANT_ENTRY_THREE_SECRET_DOOR"));
        assertThat(turn2System.indexOf("CONSTANT_ENTRY_THREE_SECRET_DOOR"))
                .isLessThan(turn2System.indexOf("KEYWORD_ENTRY_TWO_RAVEN_LETTER"));
        assertThat(turn2System.indexOf("KEYWORD_ENTRY_TWO_RAVEN_LETTER"))
                .isLessThan(turn2System.indexOf("KEYWORD_ENTRY_FIVE_STARFROST_SWORD"));

        // Unmount WB2 and verify WB2 entries no longer inject even when keyword is present
        mockMvc.perform(put("/api/chat/sessions/{id}/worldbooks", sessionId)
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "mountedWorldbookIds", List.of(wb1Id)
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mountedWorldbooks.length()").value(1));

        wm.resetRequests();
        performChatStream(user, sessionId, Map.of("content", "再跟我讲讲星霜剑吧。"));
        String turn3System = extractLastWireMockSystemPrompt(wm);
        assertThat(turn3System).doesNotContain("CONSTANT_ENTRY_FOUR_FROST_LAW");
        assertThat(turn3System).doesNotContain("KEYWORD_ENTRY_FIVE_STARFROST_SWORD");
        assertThat(turn3System).contains("CONSTANT_ENTRY_THREE_SECRET_DOOR");
    }

    @Test
    void slidingWindowTrimsOldHistoryWhilePreservingPersonaAndWorldbooks() throws Exception {
        TestUserSession user = registerUser("window_user", "pass1234", "长篇旅人");
        WireMockServer wm = startWireMock();
        Long wmModelId = createWireMockModel(user, "Window WireMock", wm.baseUrl() + "/v1", "sk-win-key-123456", "gpt-window");

        Long wbId = createWorldbook(user, "龙晶世界书", "测试裁剪保留世界书");
        createWorldbookEntry(user, wbId, "常驻世界法则", "CONSTANT", List.of(), "WORLD_CONST_ANCHOR_KEEP_ME", 100, true);
        createWorldbookEntry(user, wbId, "龙晶传说", "KEYWORD", List.of("龙晶"), "WORLD_KEYWORD_ANCHOR_DRAGON_CRYSTAL", 90, true);

        Long characterId = createCharacter(
                user,
                "索菲亚",
                "CORE_PERSONA_ANCHOR_SOPHIA 银月图书馆的守书人",
                "博学冷静",
                "星光穹顶之下",
                "ROOT_OPENING_ANCIENT_MARKER " + "古老书架上落满尘埃与星辉。".repeat(12),
                wbId
        );

        Long sessionId = createSession(user, characterId, null, wmModelId);

        // Stub replies with long text so history grows rapidly
        String longReply = "这是经过数个章节沉淀下来的详尽酒馆叙述与回忆片段，记录了无数旅人的足迹。".repeat(8);
        wm.stubFor(WireMock.post(WireMock.urlEqualTo("/v1/chat/completions"))
                .willReturn(WireMock.aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "text/event-stream; charset=UTF-8")
                        .withBody(buildOpenAiSseBody(List.of(longReply)))));

        // Build up 4 historical turns
        performChatStream(user, sessionId, Map.of(
                "content", "TURN_1_OLD_MARKER " + "第一回合的漫长旅途回忆与细节记录。".repeat(12)
        ));
        performChatStream(user, sessionId, Map.of(
                "content", "TURN_2_OLD_MARKER " + "第二回合的古老商队交涉与地图线索。".repeat(12)
        ));
        performChatStream(user, sessionId, Map.of(
                "content", "TURN_3_MID_MARKER " + "第三回合的地下城探索与机关解谜。".repeat(12)
        ));

        // Final turn with explicit tight contextTokenBudget (600 tokens) and keyword "龙晶"
        wm.resetRequests();
        List<SseEventRecord> finalEvents = performChatStream(user, sessionId, Map.of(
                "content", "TURN_FINAL_LATEST_MARKER 请告诉我关于龙晶的真相！",
                "contextTokenBudget", 600
        ));

        JsonNode doneJson = objectMapper.readTree(findSingleEvent(finalEvents, "done").data());
        assertThat(doneJson.path("status").asText()).isEqualTo("COMPLETED");
        assertThat(doneJson.path("trimmedHistoryCount").asInt()).isGreaterThanOrEqualTo(3);

        List<LoggedRequest> reqs = wm.findAll(WireMock.postRequestedFor(WireMock.urlEqualTo("/v1/chat/completions")));
        assertThat(reqs).hasSize(1);
        JsonNode messages = objectMapper.readTree(reqs.get(0).getBodyAsString()).path("messages");

        // System message must ALWAYS preserve core persona + CONSTANT + matched KEYWORD worldbook entries
        String systemPrompt = messages.get(0).path("content").asText();
        assertThat(systemPrompt)
                .contains("CORE_PERSONA_ANCHOR_SOPHIA")
                .contains("WORLD_CONST_ANCHOR_KEEP_ME")
                .contains("WORLD_KEYWORD_ANCHOR_DRAGON_CRYSTAL");

        // Latest user message must ALWAYS be present, while ancient turns must be trimmed
        String allHistoryJson = messages.toString();
        assertThat(allHistoryJson).contains("TURN_FINAL_LATEST_MARKER");
        assertThat(allHistoryJson).doesNotContain("ROOT_OPENING_ANCIENT_MARKER");
        assertThat(allHistoryJson).doesNotContain("TURN_1_OLD_MARKER");
    }

    @Test
    void sessionWithoutModelFailsGracefullyOnStreamAndUsesDefaultModelOnceConfigured() throws Exception {
        TestUserSession user = registerUser("no_model_chat_user", "pass1234", "无模型玩家");
        Long characterId = createCharacter(
                user,
                "星语者艾琳",
                "琥珀酒馆阁楼占星师",
                "温柔神秘",
                "星图铺满的长桌前",
                "夜风正好，欢迎推开这扇门。",
                null
        );

        // Creating a session without any configured model returns 400 + MODEL_NOT_CONFIGURED
        mockMvc.perform(post("/api/chat/sessions")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "characterCardId", characterId
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("MODEL_NOT_CONFIGURED"));

        // Once the user adds a model (automatically default), creating session & streaming work seamlessly
        WireMockServer wm = startWireMock();
        createWireMockModel(user, "默认测试模型", wm.baseUrl() + "/v1", "sk-default-chat-123456", "deepseek-chat");
        Long sessionId = createSession(user, characterId, null, null);
        wm.stubFor(WireMock.post(WireMock.urlEqualTo("/v1/chat/completions"))
                .willReturn(WireMock.aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "text/event-stream; charset=UTF-8")
                        .withBody(buildOpenAiSseBody(List.of("星语者艾琳微微一笑，", "「欢迎推开阁楼的木门。」")))));

        List<SseEventRecord> events = performChatStream(user, sessionId, Map.of(
                "content", "我给你带了一份星纹怀表礼物，还记得我们的约定吗？"
        ));

        String prose = collectProse(events);
        assertThat(prose).isEqualTo("星语者艾琳微微一笑，「欢迎推开阁楼的木门。」");

        JsonNode doneJson = objectMapper.readTree(findSingleEvent(events, "done").data());
        assertThat(doneJson.path("status").asText()).isEqualTo("COMPLETED");
        Long savedAssistantId = doneJson.path("assistantNode").path("id").asLong();
        assertThat(savedAssistantId).isPositive();

        // Reload session and verify persisted conversation history
        mockMvc.perform(get("/api/chat/sessions/{id}", sessionId)
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.session.currentNodeId").value(savedAssistantId))
                .andExpect(jsonPath("$.data.messages.length()").value(3))
                .andExpect(jsonPath("$.data.messages[1].role").value("USER"))
                .andExpect(jsonPath("$.data.messages[2].role").value("ASSISTANT"))
                .andExpect(jsonPath("$.data.messages[2].status").value("COMPLETED"))
                .andExpect(jsonPath("$.data.messages[2].content").value(prose));
    }

    // ---- Helpers ----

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

    private Long createPersona(TestUserSession user, String name, String description, boolean isDefault) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/personas")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", name,
                                "description", description,
                                "isDefault", isDefault
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data").path("id").asLong();
    }

    private Long createWorldbook(TestUserSession user, String title, String description) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/worldbooks")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", title,
                                "description", description,
                                "tags", List.of("奇幻")
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data").path("id").asLong();
    }

    private Long createWorldbookEntry(
            TestUserSession user,
            Long worldbookId,
            String title,
            String triggerMode,
            List<String> keywords,
            String content,
            int priority,
            boolean enabled
    ) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/worldbooks/{id}/entries", worldbookId)
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", title,
                                "triggerMode", triggerMode,
                                "keywords", keywords,
                                "content", content,
                                "priority", priority,
                                "enabled", enabled
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data").path("id").asLong();
    }

    private Long createCharacter(
            TestUserSession user,
            String name,
            String description,
            String personality,
            String scenario,
            String firstMessage,
            Long defaultWorldbookId
    ) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("description", description);
        body.put("personality", personality);
        body.put("scenario", scenario);
        body.put("firstMessage", firstMessage);
        if (defaultWorldbookId != null) {
            body.put("defaultWorldbookId", defaultWorldbookId);
        }
        MvcResult res = mockMvc.perform(post("/api/characters")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data").path("id").asLong();
    }

    private Long createSession(TestUserSession user, Long characterId, Long personaId, Long modelId) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("characterCardId", characterId);
        if (personaId != null) {
            body.put("userPersonaId", personaId);
        }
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
                    "id", "chatcmpl-test",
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

    private SseEventRecord findSingleEvent(List<SseEventRecord> events, String name) {
        List<SseEventRecord> matched = events.stream().filter(e -> name.equals(e.name())).toList();
        assertThat(matched).hasSize(1);
        return matched.get(0);
    }
}
