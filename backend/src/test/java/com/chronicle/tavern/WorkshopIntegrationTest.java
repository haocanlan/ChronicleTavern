package com.chronicle.tavern;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WorkshopIntegrationTest extends AbstractIntegrationTest {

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
    void demoMockWorkshopGeneratesCompleteDraftsAcrossTemplatesAndPolishesFields() throws Exception {
        TestUserSession user = registerUser("ws_demo_user", "pass1234", "灵感旅人");

        // 1. Generate with Demo Mock + romance_sim template
        MvcResult romanceRes = mockMvc.perform(post("/api/workshop/generate")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "idea", "失忆的银月占星师在琥珀酒馆守护破碎星图",
                                "tags", List.of("奇幻", "恋爱"),
                                "personalityKeywords", List.of("外冷内热", "神秘优雅", "暗藏温柔"),
                                "rpgTemplateKey", "romance_sim",
                                "styleHint", "细腻奇幻酒馆叙事"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isBuiltinMock").value(true))
                .andExpect(jsonPath("$.data.repaired").value(false))
                .andExpect(jsonPath("$.data.characterCard.name").isNotEmpty())
                .andExpect(jsonPath("$.data.characterCard.firstMessage").isNotEmpty())
                .andExpect(jsonPath("$.data.characterCard.rpgSchema.enabled").value(true))
                .andExpect(jsonPath("$.data.characterCard.rpgSchema.mode").value("ROMANCE"))
                .andExpect(jsonPath("$.data.characterCard.rpgSchema.stats.length()").value(3))
                .andExpect(jsonPath("$.data.characterCard.rpgSchema.triggerRules.length()").value(3))
                .andExpect(jsonPath("$.data.worldbook.title").isNotEmpty())
                .andExpect(jsonPath("$.data.worldbook.entries.length()").value(4))
                .andReturn();

        JsonNode romanceData = objectMapper.readTree(romanceRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data");
        assertThat(romanceData.path("characterCard").path("personality").asText()).contains("外冷内热");
        assertThat(romanceData.path("characterCard").path("rpgSchema").path("triggerRules").size()).isBetween(2, 3);
        assertThat(romanceData.path("worldbook").path("entries").size()).isBetween(3, 5);

        // Verify worldbook entries mix CONSTANT and KEYWORD with non-empty keywords for KEYWORD entries
        int constantCount = 0;
        int keywordCount = 0;
        for (JsonNode entry : romanceData.path("worldbook").path("entries")) {
            String mode = entry.path("triggerMode").asText();
            if ("CONSTANT".equals(mode)) {
                constantCount++;
            } else if ("KEYWORD".equals(mode)) {
                keywordCount++;
                assertThat(entry.path("keywords").size()).isGreaterThan(0);
            }
        }
        assertThat(constantCount).isGreaterThanOrEqualTo(1);
        assertThat(keywordCount).isGreaterThanOrEqualTo(2);

        // 2. Generate with Demo Mock + trpg_adventure template
        mockMvc.perform(post("/api/workshop/generate")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "idea", "旧港雾都的炼金调查员追查沉船禁忌秘闻",
                                "tags", List.of("跑团", "克苏鲁"),
                                "personalityKeywords", List.of("冷静理性", "毒舌"),
                                "rpgTemplateKey", "trpg_adventure"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.characterCard.rpgSchema.enabled").value(true))
                .andExpect(jsonPath("$.data.characterCard.rpgSchema.mode").value("TRPG"))
                .andExpect(jsonPath("$.data.characterCard.rpgSchema.stats.length()").value(4))
                .andExpect(jsonPath("$.data.characterCard.rpgSchema.triggerRules.length()").value(3))
                .andExpect(jsonPath("$.data.worldbook.entries.length()").value(4));

        // 3. Demo Mock single-field polish for firstMessage & worldbook entry content
        String origFirstMsg = romanceData.path("characterCard").path("firstMessage").asText();
        MvcResult polishFirstRes = mockMvc.perform(post("/api/workshop/polish")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fieldPath", "characterCard.firstMessage",
                                "fieldLabel", "开场白",
                                "currentValue", origFirstMsg,
                                "instruction", "增加雨夜酒馆氛围与眼神拉扯",
                                "context", Map.of(
                                        "characterName", romanceData.path("characterCard").path("name").asText(),
                                        "tags", List.of("奇幻", "恋爱")
                                )
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fieldPath").value("characterCard.firstMessage"))
                .andExpect(jsonPath("$.data.isBuiltinMock").value(true))
                .andExpect(jsonPath("$.data.polishedValue").isNotEmpty())
                .andReturn();
        String polishedFirst = objectMapper.readTree(polishFirstRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("polishedValue").asText();
        assertThat(polishedFirst).isNotEqualTo(origFirstMsg);
        assertThat(polishedFirst).contains("雨夜酒馆氛围");

        MvcResult polishEntryRes = mockMvc.perform(post("/api/workshop/polish")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fieldPath", "worldbookEntry.content",
                                "fieldLabel", "世界书词条正文",
                                "currentValue", "星纹信物记录着古老契约。",
                                "instruction", "补充隐秘伏笔",
                                "context", Map.of(
                                        "characterName", romanceData.path("characterCard").path("name").asText(),
                                        "entryTitle", "关键信物与尘封约定"
                                )
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.polishedValue").isNotEmpty())
                .andReturn();
        String polishedEntry = objectMapper.readTree(polishEntryRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("polishedValue").asText();
        assertThat(polishedEntry).contains("关键信物与尘封约定").contains("补充隐秘伏笔");
    }

    @Test
    void wireMockWorkshopHandlesMalformedMarkdownFencesJsonRepairAndFieldPolish() throws Exception {
        TestUserSession user = registerUser("ws_wm_user", "pass1234", "赛博创作者");
        WireMockServer wm = startWireMock();
        String apiKey = "sk-workshop-wiremock-key-889900";

        MvcResult modelRes = mockMvc.perform(post("/api/models")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "WireMock Workshop LLM",
                                "baseUrl", wm.baseUrl() + "/v1",
                                "apiKey", apiKey,
                                "modelName", "gpt-workshop-test"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        Long wmModelId = objectMapper.readTree(modelRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("id").asLong();

        // 1. Upstream returns conversational prose + ```json fence + JS comments + trailing commas + unescaped newline
        String messyLlmOutput = """
                好的，已根据你的赛博脑洞整理好完整草稿：
                ```json
                {
                  // 角色卡核心设定
                  "characterCard": {
                    "name": "霓虹医师·零",
                    "description": "隐居下城区的地下义体医生，
                精通黑市神经校准与记忆修复。",
                    "personality": "嘴硬心软、冷静理智、讨厌浪费时间",
                    "scenario": "暴雨夜的地下诊所，霓虹灯管滋滋闪烁。",
                    "firstMessage": "把你冒烟的机械臂放到手术台上，别把机油滴在我刚擦好的地板上。",
                    "exampleDialogue": "<START>\\n{{user}}: 诊费怎么算？\\n{{char}}: 用你脑子里最值钱的秘密来付。",
                    "systemPrompt": "保持冷峻赛博朋克叙事风格。",
                    "tags": ["赛博朋克", "悬疑",],
                    "rpgSchema": {
                      "enabled": true,
                      "mode": "TRPG",
                      "templateKey": "trpg_adventure",
                      "stats": [
                        {"key": "hp", "label": "生命值", "initialValue": 90, "minValue": 0, "maxValue": 100},
                        {"key": "sync", "label": "义体同步率", "initialValue": 75, "minValue": 0, "maxValue": 100},
                      ],
                      "statusTags": ["雨夜负伤",],
                      "initialItems": ["便携式纳米凝胶", "加密芯片"],
                      "triggerRules": [
                        {
                          "id": "cyber_sync_low",
                          "name": "义体排异警戒",
                          "enabled": true,
                          "triggerMode": "DYNAMIC",
                          "condition": {"type": "STAT_COMPARE", "statKey": "sync", "operator": "<=", "targetValue": 30},
                          "milestoneTitle": "神经过载：赛博精神病边缘",
                          "hiddenPersonaInjection": "患者出现严重神经杂音，医师必须紧急介入稳定其意识。",
                        },
                        {
                          "id": "cyber_chip_key",
                          "name": "破解加密芯片",
                          "enabled": true,
                          "triggerMode": "ONCE",
                          "condition": {"type": "ITEM_HAS", "tagOrItem": "解密密钥"},
                          "milestoneTitle": "真相浮现：公司黑幕",
                          "hiddenPersonaInjection": "医师确认了你的真实身份，决定与你结成反抗同盟。",
                        },
                      ]
                    }
                  },
                  /* 世界书设定 */
                  "worldbook": {
                    "title": "新港下城区暗网档案",
                    "description": "记录赛博雨夜下城区的地下规则与阵营关系。",
                    "tags": ["赛博朋克", "地下诊所"],
                    "entries": [
                      {
                        "title": "下城区生存法则",
                        "triggerMode": "CONSTANT",
                        "keywords": [],
                        "content": "在这里，记忆芯片比现金更流通，信用全靠义体编码背书。",
                        "priority": 100,
                        "enabled": true,
                      },
                      {
                        "title": "黑市义体诊所",
                        "triggerMode": "KEYWORD",
                        "keywords": ["诊所", "义体", "手术台"],
                        "content": "零的地下诊所位于旧地铁换乘口深处，从不向巨企报备病历。",
                        "priority": 90,
                        "enabled": true,
                      },
                      {
                        "title": "荒坂追猎小队",
                        "triggerMode": "KEYWORD",
                        "keywords": ["芯片", "追杀", "公司"],
                        "content": "巨企清道夫正全城搜寻一枚失窃的神经协议加密芯片。",
                        "priority": 85,
                        "enabled": true,
                      },
                    ]
                  },
                }
                ```
                祝你创作愉快！
                """;

        wm.stubFor(WireMock.post(WireMock.urlEqualTo("/v1/chat/completions"))
                .withHeader("Authorization", WireMock.equalTo("Bearer " + apiKey))
                .willReturn(WireMock.aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(objectMapper.writeValueAsString(Map.of(
                                "id", "chatcmpl-ws-messy",
                                "choices", List.of(Map.of(
                                        "message", Map.of("role", "assistant", "content", messyLlmOutput)
                                ))
                        )))));

        mockMvc.perform(post("/api/workshop/generate")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "modelConfigId", wmModelId,
                                "idea", "暴雨夜地下义体医生收留携带机密芯片的失忆雇佣兵",
                                "tags", List.of("赛博朋克", "悬疑"),
                                "personalityKeywords", List.of("嘴硬心软", "冷静理智"),
                                "rpgTemplateKey", "trpg_adventure"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isBuiltinMock").value(false))
                .andExpect(jsonPath("$.data.repaired").value(true))
                .andExpect(jsonPath("$.data.characterCard.name").value("霓虹医师·零"))
                .andExpect(jsonPath("$.data.characterCard.rpgSchema.stats.length()").value(2))
                .andExpect(jsonPath("$.data.characterCard.rpgSchema.triggerRules.length()").value(2))
                .andExpect(jsonPath("$.data.worldbook.title").value("新港下城区暗网档案"))
                .andExpect(jsonPath("$.data.worldbook.entries.length()").value(3));

        wm.verify(1, WireMock.postRequestedFor(WireMock.urlEqualTo("/v1/chat/completions"))
                .withHeader("Authorization", WireMock.equalTo("Bearer " + apiKey))
                .withRequestBody(WireMock.matchingJsonPath("$.model", WireMock.equalTo("gpt-workshop-test")))
                .withRequestBody(WireMock.matchingJsonPath("$.response_format.type", WireMock.equalTo("json_object"))));

        // 2. WireMock single-field polish (strips accidental markdown fences around polished prose)
        wm.resetAll();
        wm.stubFor(WireMock.post(WireMock.urlEqualTo("/v1/chat/completions"))
                .withHeader("Authorization", WireMock.equalTo("Bearer " + apiKey))
                .willReturn(WireMock.aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(objectMapper.writeValueAsString(Map.of(
                                "id", "chatcmpl-ws-polish",
                                "choices", List.of(Map.of(
                                        "message", Map.of(
                                                "role", "assistant",
                                                "content", "```text\n冷白的手术灯骤然亮起，零摘下沾着机油的手套冷冷睨你一眼：「把冒烟的义肢搭上台面——撑过今晚，你欠我一个真相。」\n```"
                                        )
                                ))
                        )))));

        mockMvc.perform(post("/api/workshop/polish")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "modelConfigId", wmModelId,
                                "fieldPath", "characterCard.firstMessage",
                                "fieldLabel", "开场白",
                                "currentValue", "把你冒烟的机械臂放到手术台上。",
                                "instruction", "更有冷峻电影质感",
                                "context", Map.of("characterName", "霓虹医师·零")
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isBuiltinMock").value(false))
                .andExpect(jsonPath("$.data.polishedValue").value("冷白的手术灯骤然亮起，零摘下沾着机油的手套冷冷睨你一眼：「把冒烟的义肢搭上台面——撑过今晚，你欠我一个真相。」"));

        // 3. Unparseable upstream output returns 502 Bad Gateway gracefully
        wm.resetAll();
        wm.stubFor(WireMock.post(WireMock.urlEqualTo("/v1/chat/completions"))
                .willReturn(WireMock.aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(objectMapper.writeValueAsString(Map.of(
                                "id", "chatcmpl-ws-broken",
                                "choices", List.of(Map.of(
                                        "message", Map.of("role", "assistant", "content", "抱歉，我无法生成这个内容。")
                                ))
                        )))));

        mockMvc.perform(post("/api/workshop/generate")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "modelConfigId", wmModelId,
                                "idea", "测试无法解析的输出"
                        ))))
                .andExpect(status().isBadGateway());
    }

    @Test
    void commitDraftCreatesCharacterAndBoundWorldbookAtomicallyAndRollsBackOnError() throws Exception {
        TestUserSession user = registerUser("ws_commit_user", "pass1234", "入库测试员");

        // 1. Generate a draft via Demo Mock
        MvcResult genRes = mockMvc.perform(post("/api/workshop/generate")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "idea", "古风书院毒舌师姐守护禁书阁秘录",
                                "tags", List.of("古风", "悬疑"),
                                "personalityKeywords", List.of("毒舌", "护短"),
                                "rpgTemplateKey", "romance_sim"
                        ))))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode draftData = objectMapper.readTree(genRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data");
        @SuppressWarnings("unchecked")
        Map<String, Object> characterCard = objectMapper.convertValue(draftData.path("characterCard"), LinkedHashMap.class);
        @SuppressWarnings("unchecked")
        Map<String, Object> worldbook = objectMapper.convertValue(draftData.path("worldbook"), LinkedHashMap.class);

        // User edits character name & worldbook title before committing
        characterCard.put("name", "沈清晏 · 禁书阁主");
        worldbook.put("title", "青崖书院禁书秘录");

        // 2. Commit in single transaction
        MvcResult commitRes = mockMvc.perform(post("/api/workshop/commit")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "characterCard", characterCard,
                                "worldbook", worldbook,
                                "createWorldbook", true
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.characterCard.id").isNumber())
                .andExpect(jsonPath("$.data.characterCard.name").value("沈清晏 · 禁书阁主"))
                .andExpect(jsonPath("$.data.characterCard.defaultWorldbookId").isNumber())
                .andExpect(jsonPath("$.data.characterCard.defaultWorldbookTitle").value("青崖书院禁书秘录"))
                .andExpect(jsonPath("$.data.worldbook.id").isNumber())
                .andExpect(jsonPath("$.data.worldbook.title").value("青崖书院禁书秘录"))
                .andExpect(jsonPath("$.data.worldbook.entryCount").value(4))
                .andExpect(jsonPath("$.data.worldbook.entries.length()").value(4))
                .andReturn();

        JsonNode commitData = objectMapper.readTree(commitRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data");
        Long cardId = commitData.path("characterCard").path("id").asLong();
        Long wbId = commitData.path("worldbook").path("id").asLong();
        assertThat(commitData.path("characterCard").path("defaultWorldbookId").asLong()).isEqualTo(wbId);

        // Verify persisted records are queryable via standard Character & Worldbook APIs
        mockMvc.perform(get("/api/characters/{id}", cardId)
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("沈清晏 · 禁书阁主"))
                .andExpect(jsonPath("$.data.defaultWorldbookId").value(wbId))
                .andExpect(jsonPath("$.data.defaultWorldbookTitle").value("青崖书院禁书秘录"))
                .andExpect(jsonPath("$.data.rpgSchema.triggerRules.length()").value(3));

        mockMvc.perform(get("/api/worldbooks/{id}", wbId)
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("青崖书院禁书秘录"))
                .andExpect(jsonPath("$.data.entries.length()").value(4));

        // 3. Transaction atomicity test: valid worldbook + invalid character RPG stat range -> full rollback!
        Map<String, Object> badCard = new LinkedHashMap<>(characterCard);
        badCard.put("name", "回滚测试角色");
        badCard.put("rpgSchema", Map.of(
                "enabled", true,
                "mode", "CUSTOM",
                "stats", List.of(Map.of(
                        "key", "broken_stat",
                        "label", "非法属性",
                        "initialValue", 50,
                        "minValue", 100,
                        "maxValue", 10
                )),
                "statusTags", List.of(),
                "initialItems", List.of(),
                "triggerRules", List.of()
        ));
        Map<String, Object> rollbackWb = new LinkedHashMap<>(worldbook);
        rollbackWb.put("title", "不应落库的回滚世界书");

        mockMvc.perform(post("/api/workshop/commit")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "characterCard", badCard,
                                "worldbook", rollbackWb,
                                "createWorldbook", true
                        ))))
                .andExpect(status().isBadRequest());

        Integer wbCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM worldbook WHERE user_id = ?", Integer.class, user.userId());
        Integer entryCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM worldbook_entry", Integer.class);
        Integer cardCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM character_card WHERE user_id = ?", Integer.class, user.userId());
        // Only the 1 valid commit from step 2 exists — nothing from the failed step 3 leaked!
        assertThat(wbCount).isEqualTo(1);
        assertThat(entryCount).isEqualTo(4);
        assertThat(cardCount).isEqualTo(1);
    }

    @Test
    void enforcesAuthenticationAndCrossUserModelOwnershipOnWorkshopEndpoints() throws Exception {
        // Unauthenticated requests are rejected with 401
        mockMvc.perform(post("/api/workshop/generate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("idea", "未登录测试"))))
                .andExpect(status().isUnauthorized());

        TestUserSession alice = registerUser("ws_alice", "pass1234", "爱丽丝");
        TestUserSession bob = registerUser("ws_bob", "pass1234", "鲍勃");

        MvcResult aliceModelRes = mockMvc.perform(post("/api/models")
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "爱丽丝私有模型",
                                "baseUrl", "https://api.example.com/v1",
                                "apiKey", "sk-alice-workshop-secret",
                                "modelName", "gpt-4o"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        Long aliceModelId = objectMapper.readTree(aliceModelRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("id").asLong();

        // Bob cannot use Alice's modelConfigId in /api/workshop/generate or /api/workshop/polish
        mockMvc.perform(post("/api/workshop/generate")
                        .header("Authorization", bob.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "modelConfigId", aliceModelId,
                                "idea", "越权调用"
                        ))))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/workshop/polish")
                        .header("Authorization", bob.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "modelConfigId", aliceModelId,
                                "fieldPath", "characterCard.firstMessage",
                                "currentValue", "你好"
                        ))))
                .andExpect(status().isForbidden());
    }
}
