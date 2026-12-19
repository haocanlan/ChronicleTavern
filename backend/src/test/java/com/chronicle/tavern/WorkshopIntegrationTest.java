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
    void workshopRequiresConfiguredModelWhenNoModelExists() throws Exception {
        TestUserSession user = registerUser("ws_no_model_user", "pass1234", "无模型旅人");

        mockMvc.perform(post("/api/workshop/generate")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "idea", "失忆的银月占星师在琥珀酒馆守护破碎星图",
                                "tags", List.of("奇幻", "恋爱"),
                                "rpgTemplateKey", "romance_sim"
                        ))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/workshop/polish")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fieldPath", "characterCard.firstMessage",
                                "currentValue", "你好"
                        ))))
                .andExpect(status().isBadRequest());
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
        WireMockServer wm = startWireMock();
        String apiKey = "sk-workshop-commit-key-123456";

        mockMvc.perform(post("/api/models")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "WireMock Commit LLM",
                                "baseUrl", wm.baseUrl() + "/v1",
                                "apiKey", apiKey,
                                "modelName", "gpt-commit-test",
                                "isDefault", true
                        ))))
                .andExpect(status().isCreated());

        String draftJson = """
                {
                  "characterCard": {
                    "name": "沈清晏",
                    "description": "古风书院禁书阁主，表面毒舌冷峻，实则暗中护短。",
                    "personality": "毒舌、护短、外冷内热",
                    "scenario": "青崖书院禁书阁，雨打竹林。",
                    "firstMessage": "私闯禁书阁者按院规处置——不过看你手里拿的是残卷，先坐下吧。",
                    "exampleDialogue": "<START>\\n{{user}}: 师姐，这本残卷能借我吗？\\n{{char}}: 借？拿你的悟性来换。",
                    "systemPrompt": "保持古风书院悬疑氛围与角色反差感。",
                    "tags": ["古风", "悬疑"],
                    "rpgSchema": {
                      "enabled": true,
                      "mode": "ROMANCE",
                      "templateKey": "romance_sim",
                      "stats": [
                        {"key": "affection", "label": "好感度", "initialValue": 30, "minValue": 0, "maxValue": 100},
                        {"key": "trust", "label": "信赖度", "initialValue": 25, "minValue": 0, "maxValue": 100},
                        {"key": "mood", "label": "心情值", "initialValue": 60, "minValue": 0, "maxValue": 100}
                      ],
                      "statusTags": ["初入禁书阁"],
                      "initialItems": ["青崖玉牌"],
                      "triggerRules": [
                        {"id": "r1", "name": "心防松动", "enabled": true, "triggerMode": "ONCE", "condition": {"type": "STAT_COMPARE", "statKey": "affection", "operator": ">=", "targetValue": 60}, "milestoneTitle": "雨夜赠卷", "hiddenPersonaInjection": "语气柔和，主动指点秘录线索。"},
                        {"id": "r2", "name": "深厚信赖", "enabled": true, "triggerMode": "ONCE", "condition": {"type": "STAT_COMPARE", "statKey": "trust", "operator": ">=", "targetValue": 70}, "milestoneTitle": "禁阁密钥", "hiddenPersonaInjection": "交付禁书阁内室钥匙。"},
                        {"id": "r3", "name": "情绪波动", "enabled": true, "triggerMode": "DYNAMIC", "condition": {"type": "STAT_COMPARE", "statKey": "mood", "operator": "<=", "targetValue": 30}, "milestoneTitle": "冷霜微起", "hiddenPersonaInjection": "言辞更加犀利警惕。"}
                      ]
                    }
                  },
                  "worldbook": {
                    "title": "青崖书院秘录",
                    "description": "青崖书院禁书阁与古卷谜案设定集。",
                    "tags": ["古风", "悬疑"],
                    "entries": [
                      {"title": "书院总纲", "triggerMode": "CONSTANT", "keywords": [], "content": "青崖书院藏有前朝秘史，禁书阁由阁主独掌。", "priority": 100, "enabled": true},
                      {"title": "青崖玉牌", "triggerMode": "KEYWORD", "keywords": ["玉牌", "令牌"], "content": "出入禁书阁的唯一凭证。", "priority": 90, "enabled": true},
                      {"title": "残卷谜案", "triggerMode": "KEYWORD", "keywords": ["残卷", "秘录"], "content": "二十年前失踪的半卷典籍牵涉书院旧案。", "priority": 85, "enabled": true},
                      {"title": "竹林密道", "triggerMode": "KEYWORD", "keywords": ["竹林", "密道"], "content": "禁书阁后院竹林隐藏通往山谷的石阶。", "priority": 80, "enabled": true}
                    ]
                  }
                }
                """;
        wm.stubFor(WireMock.post(WireMock.urlEqualTo("/v1/chat/completions"))
                .willReturn(WireMock.aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(objectMapper.writeValueAsString(Map.of(
                                "id", "chatcmpl-ws-commit",
                                "choices", List.of(Map.of(
                                        "message", Map.of("role", "assistant", "content", draftJson)
                                ))
                        )))));

        // 1. Generate a draft via default OpenAI-compatible model (WireMock)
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

        // Bob has no configured model and always resolves his own global default (never Alice's)
        mockMvc.perform(post("/api/workshop/generate")
                        .header("Authorization", bob.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "idea", "越权调用"
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("MODEL_NOT_CONFIGURED"));

        mockMvc.perform(post("/api/workshop/polish")
                        .header("Authorization", bob.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fieldPath", "characterCard.firstMessage",
                                "currentValue", "你好"
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("MODEL_NOT_CONFIGURED"));
    }
}
