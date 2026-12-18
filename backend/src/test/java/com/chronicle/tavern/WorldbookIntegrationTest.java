package com.chronicle.tavern;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WorldbookIntegrationTest extends AbstractIntegrationTest {

    @Test
    void worldbookCrudSearchNullClearingAndEntryCountSummary() throws Exception {
        TestUserSession alice = registerUser("wb_alice", "pass1234", "世界观作者爱丽丝");
        TestUserSession bob = registerUser("wb_bob", "pass1234", "访客鲍勃");

        // Unauthenticated requests must be rejected with 401
        mockMvc.perform(get("/api/worldbooks"))
                .andExpect(status().isUnauthorized());

        // 1. Create worldbook 1 with tags normalization (trim + dedupe + blank removal)
        Map<String, Object> createWb1 = new LinkedHashMap<>();
        createWb1.put("title", "银月帝国编年史");
        createWb1.put("description", "记录银月大陆的魔法体系、王室谱系与禁地传说");
        createWb1.put("tags", List.of("奇幻", " 魔法 ", "奇幻", "   ", "王国"));

        MvcResult wb1Res = mockMvc.perform(post("/api/worldbooks")
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createWb1)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.title").value("银月帝国编年史"))
                .andExpect(jsonPath("$.data.description").value("记录银月大陆的魔法体系、王室谱系与禁地传说"))
                .andExpect(jsonPath("$.data.tags.length()").value(3))
                .andExpect(jsonPath("$.data.tags[0]").value("奇幻"))
                .andExpect(jsonPath("$.data.tags[1]").value("魔法"))
                .andExpect(jsonPath("$.data.tags[2]").value("王国"))
                .andExpect(jsonPath("$.data.isPublic").value(false))
                .andExpect(jsonPath("$.data.cloneCount").value(0))
                .andExpect(jsonPath("$.data.entryCount").value(0))
                .andExpect(jsonPath("$.data.entries.length()").value(0))
                .andReturn();
        Long wb1Id = readId(wb1Res);

        // 2. Create worldbook 2 for filtering tests
        MvcResult wb2Res = mockMvc.perform(post("/api/worldbooks")
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "霓虹雨城档案",
                                "description", "2099 年巨型企业掌控下的义体都市设定",
                                "tags", List.of("赛博朋克", "悬疑")
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        Long wb2Id = readId(wb2Res);

        // 3. List & filter by keyword and tag
        mockMvc.perform(get("/api/worldbooks")
                        .header("Authorization", alice.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));

        mockMvc.perform(get("/api/worldbooks")
                        .param("keyword", "义体")
                        .header("Authorization", alice.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(wb2Id));

        mockMvc.perform(get("/api/worldbooks")
                        .param("tag", "奇幻")
                        .header("Authorization", alice.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(wb1Id));

        // Bob's list must be empty
        mockMvc.perform(get("/api/worldbooks")
                        .header("Authorization", bob.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));

        // 4. Update worldbook 1 and verify null-clearing of description & tags
        Map<String, Object> clearUpdate = new LinkedHashMap<>();
        clearUpdate.put("title", "银月帝国编年史·修订版");
        clearUpdate.put("description", null);
        clearUpdate.put("tags", null);

        mockMvc.perform(put("/api/worldbooks/{id}", wb1Id)
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(clearUpdate)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("银月帝国编年史·修订版"))
                .andExpect(jsonPath("$.data.description").isEmpty())
                .andExpect(jsonPath("$.data.tags.length()").value(0));

        Map<String, Object> dbRow = jdbcTemplate.queryForMap(
                "SELECT title, description, tags_json FROM worldbook WHERE id = ?",
                wb1Id
        );
        assertThat(dbRow.get("title")).isEqualTo("银月帝国编年史·修订版");
        assertThat(dbRow.get("description")).isNull();
        assertThat(dbRow.get("tags_json")).isNull();

        // 5. Validation rejection: blank title -> 400
        mockMvc.perform(post("/api/worldbooks")
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("title", "   "))))
                .andExpect(status().isBadRequest());

        // 6. Delete worldbook 2
        mockMvc.perform(delete("/api/worldbooks/{id}", wb2Id)
                        .header("Authorization", alice.bearerHeader()))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/worldbooks/{id}", wb2Id)
                        .header("Authorization", alice.bearerHeader()))
                .andExpect(status().isNotFound());
    }

    @Test
    void worldbookEntryCrudTriggerModesPriorityOrderingToggleAndValidation() throws Exception {
        TestUserSession creator = registerUser("entry_creator", "pass1234", "词条创作者");

        Long wbId = createWorldbook(creator, "星海议会设定集", "星际联邦与古神遗迹", List.of("科幻", "跑团"));

        // 1. Create CONSTANT entry (low priority 50, enabled = true, no keywords needed)
        Map<String, Object> constantReq = new LinkedHashMap<>();
        constantReq.put("title", "世界总纲·星海纪元");
        constantReq.put("triggerMode", "constant"); // lowercase -> normalized to CONSTANT
        constantReq.put("content", "当前为星海纪元 3042 年，三大星域由议会共同治理。");
        constantReq.put("priority", 50);
        constantReq.put("enabled", true);

        MvcResult e1Res = mockMvc.perform(post("/api/worldbooks/{wbId}/entries", wbId)
                        .header("Authorization", creator.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(constantReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.worldbookId").value(wbId))
                .andExpect(jsonPath("$.data.title").value("世界总纲·星海纪元"))
                .andExpect(jsonPath("$.data.triggerMode").value("CONSTANT"))
                .andExpect(jsonPath("$.data.keywords.length()").value(0))
                .andExpect(jsonPath("$.data.priority").value(50))
                .andExpect(jsonPath("$.data.enabled").value(true))
                .andReturn();
        Long constantEntryId = readId(e1Res);

        // 2. Create KEYWORD entry (high priority 300, enabled = true, keywords trimmed & deduped)
        Map<String, Object> keywordReq = new LinkedHashMap<>();
        keywordReq.put("title", "跃迁禁令·暗物质航道");
        keywordReq.put("triggerMode", "KEYWORD");
        keywordReq.put("keywords", List.of("暗物质", " 跃迁 ", "暗物质", ""));
        keywordReq.put("content", "未经议会授权不得开启暗物质跃迁引擎，违者将触发哨兵舰队拦截。");
        keywordReq.put("priority", 300);
        keywordReq.put("enabled", true);

        MvcResult e2Res = mockMvc.perform(post("/api/worldbooks/{wbId}/entries", wbId)
                        .header("Authorization", creator.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(keywordReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.triggerMode").value("KEYWORD"))
                .andExpect(jsonPath("$.data.keywords.length()").value(2))
                .andExpect(jsonPath("$.data.keywords[0]").value("暗物质"))
                .andExpect(jsonPath("$.data.keywords[1]").value("跃迁"))
                .andExpect(jsonPath("$.data.priority").value(300))
                .andExpect(jsonPath("$.data.enabled").value(true))
                .andReturn();
        Long keywordEntryId = readId(e2Res);

        // 3. Create disabled KEYWORD entry (default priority 100)
        Map<String, Object> disabledReq = new LinkedHashMap<>();
        disabledReq.put("title", "古神遗迹·虚空低语");
        disabledReq.put("triggerMode", "KEYWORD");
        disabledReq.put("keywords", List.of("遗迹", "古神"));
        disabledReq.put("content", "靠近遗迹核心的生物会听到不可名状的低语。");
        disabledReq.put("enabled", false);

        MvcResult e3Res = mockMvc.perform(post("/api/worldbooks/{wbId}/entries", wbId)
                        .header("Authorization", creator.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(disabledReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.priority").value(100))
                .andExpect(jsonPath("$.data.enabled").value(false))
                .andReturn();
        Long disabledEntryId = readId(e3Res);

        // 4. Verify worldbook detail returns entries ordered by priority DESC (300 -> 100 -> 50) and accurate summary counts
        mockMvc.perform(get("/api/worldbooks/{id}", wbId)
                        .header("Authorization", creator.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.entryCount").value(3))
                .andExpect(jsonPath("$.data.enabledEntryCount").value(2))
                .andExpect(jsonPath("$.data.constantEntryCount").value(1))
                .andExpect(jsonPath("$.data.entries.length()").value(3))
                .andExpect(jsonPath("$.data.entries[0].id").value(keywordEntryId))
                .andExpect(jsonPath("$.data.entries[1].id").value(disabledEntryId))
                .andExpect(jsonPath("$.data.entries[2].id").value(constantEntryId));

        // Verify list endpoint also returns accurate counts
        mockMvc.perform(get("/api/worldbooks")
                        .header("Authorization", creator.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].entryCount").value(3))
                .andExpect(jsonPath("$.data[0].enabledEntryCount").value(2))
                .andExpect(jsonPath("$.data[0].constantEntryCount").value(1));

        // 5. Filter entries by triggerMode, enabled, and keyword
        mockMvc.perform(get("/api/worldbooks/{wbId}/entries", wbId)
                        .param("triggerMode", "CONSTANT")
                        .header("Authorization", creator.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(constantEntryId));

        mockMvc.perform(get("/api/worldbooks/{wbId}/entries", wbId)
                        .param("enabled", "false")
                        .header("Authorization", creator.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(disabledEntryId));

        mockMvc.perform(get("/api/worldbooks/{wbId}/entries", wbId)
                        .param("keyword", "哨兵")
                        .header("Authorization", creator.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(keywordEntryId));

        // 6. Toggle enabled via PATCH
        mockMvc.perform(patch("/api/worldbooks/{wbId}/entries/{entryId}/enabled", wbId, disabledEntryId)
                        .header("Authorization", creator.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("enabled", true))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enabled").value(true));

        // Verify persisted in DB
        Boolean enabledInDb = jdbcTemplate.queryForObject(
                "SELECT enabled FROM worldbook_entry WHERE id = ?",
                Boolean.class,
                disabledEntryId
        );
        assertThat(enabledInDb).isTrue();

        // 7. Update entry: switch KEYWORD -> CONSTANT and clear keywords, raise priority to 500
        Map<String, Object> switchToConstant = new LinkedHashMap<>();
        switchToConstant.put("title", "古神遗迹·常驻背景");
        switchToConstant.put("triggerMode", "CONSTANT");
        switchToConstant.put("keywords", List.of());
        switchToConstant.put("content", "整片星域都笼罩在古神遗迹的微弱辐射中。");
        switchToConstant.put("priority", 500);
        switchToConstant.put("enabled", true);

        mockMvc.perform(put("/api/worldbooks/{wbId}/entries/{entryId}", wbId, disabledEntryId)
                        .header("Authorization", creator.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(switchToConstant)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.triggerMode").value("CONSTANT"))
                .andExpect(jsonPath("$.data.keywords.length()").value(0))
                .andExpect(jsonPath("$.data.priority").value(500));

        Map<String, Object> updatedEntryRow = jdbcTemplate.queryForMap(
                "SELECT trigger_mode, keywords_json, priority FROM worldbook_entry WHERE id = ?",
                disabledEntryId
        );
        assertThat(updatedEntryRow.get("trigger_mode")).isEqualTo("CONSTANT");
        assertThat(updatedEntryRow.get("keywords_json")).isNull();
        assertThat(((Number) updatedEntryRow.get("priority")).intValue()).isEqualTo(500);

        // Verify priority order updated (500 -> 300 -> 50)
        mockMvc.perform(get("/api/worldbooks/{wbId}/entries", wbId)
                        .header("Authorization", creator.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(disabledEntryId))
                .andExpect(jsonPath("$.data[1].id").value(keywordEntryId))
                .andExpect(jsonPath("$.data[2].id").value(constantEntryId));

        // 8. Validation errors (400 Bad Request)
        // 8a. KEYWORD mode without keywords
        mockMvc.perform(post("/api/worldbooks/{wbId}/entries", wbId)
                        .header("Authorization", creator.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "无关键词词条",
                                "triggerMode", "KEYWORD",
                                "keywords", List.of("   "),
                                "content", "内容"
                        ))))
                .andExpect(status().isBadRequest());

        // 8b. Invalid triggerMode
        mockMvc.perform(post("/api/worldbooks/{wbId}/entries", wbId)
                        .header("Authorization", creator.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "非法模式",
                                "triggerMode", "REGEX",
                                "keywords", List.of("foo"),
                                "content", "内容"
                        ))))
                .andExpect(status().isBadRequest());

        // 8c. Out-of-range priority
        mockMvc.perform(post("/api/worldbooks/{wbId}/entries", wbId)
                        .header("Authorization", creator.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "负优先级",
                                "triggerMode", "CONSTANT",
                                "content", "内容",
                                "priority", -1
                        ))))
                .andExpect(status().isBadRequest());

        // 8d. Blank content
        mockMvc.perform(post("/api/worldbooks/{wbId}/entries", wbId)
                        .header("Authorization", creator.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "空内容",
                                "triggerMode", "CONSTANT",
                                "content", "   "
                        ))))
                .andExpect(status().isBadRequest());

        // 9. Delete entry
        mockMvc.perform(delete("/api/worldbooks/{wbId}/entries/{entryId}", wbId, constantEntryId)
                        .header("Authorization", creator.bearerHeader()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/worldbooks/{wbId}/entries/{entryId}", wbId, constantEntryId)
                        .header("Authorization", creator.bearerHeader()))
                .andExpect(status().isNotFound());
    }

    @Test
    void strictOwnershipIsolationAcrossWorldbooksAndEntries() throws Exception {
        TestUserSession alice = registerUser("iso_alice", "pass1234", "爱丽丝");
        TestUserSession bob = registerUser("iso_bob", "pass1234", "鲍勃");

        Long aliceWbId = createWorldbook(alice, "爱丽丝私有世界书", "绝密设定", List.of("私有"));
        Long bobWbId = createWorldbook(bob, "鲍勃的世界书", "鲍勃设定", List.of("公开"));

        MvcResult entryRes = mockMvc.perform(post("/api/worldbooks/{wbId}/entries", aliceWbId)
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "爱丽丝机密词条",
                                "triggerMode", "CONSTANT",
                                "content", "仅爱丽丝可读写的设定正文"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        Long aliceEntryId = readId(entryRes);

        // Bob cannot read, update, or delete Alice's worldbook -> 403
        mockMvc.perform(get("/api/worldbooks/{id}", aliceWbId).header("Authorization", bob.bearerHeader()))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/worldbooks/{id}", aliceWbId)
                        .header("Authorization", bob.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("title", "越权修改"))))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/worldbooks/{id}", aliceWbId).header("Authorization", bob.bearerHeader()))
                .andExpect(status().isForbidden());

        // Bob cannot list, get, create, update, toggle, or delete entries under Alice's worldbook -> 403
        mockMvc.perform(get("/api/worldbooks/{wbId}/entries", aliceWbId).header("Authorization", bob.bearerHeader()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/worldbooks/{wbId}/entries/{entryId}", aliceWbId, aliceEntryId)
                        .header("Authorization", bob.bearerHeader()))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/worldbooks/{wbId}/entries", aliceWbId)
                        .header("Authorization", bob.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "越权插入",
                                "triggerMode", "CONSTANT",
                                "content", "恶意内容"
                        ))))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/worldbooks/{wbId}/entries/{entryId}", aliceWbId, aliceEntryId)
                        .header("Authorization", bob.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "越权改写",
                                "triggerMode", "CONSTANT",
                                "content", "恶意内容"
                        ))))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/worldbooks/{wbId}/entries/{entryId}/enabled", aliceWbId, aliceEntryId)
                        .header("Authorization", bob.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("enabled", false))))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/worldbooks/{wbId}/entries/{entryId}", aliceWbId, aliceEntryId)
                        .header("Authorization", bob.bearerHeader()))
                .andExpect(status().isForbidden());

        // Cross-worldbook IDOR attempt: Bob uses his own worldbookId with Alice's entryId -> 404
        mockMvc.perform(get("/api/worldbooks/{wbId}/entries/{entryId}", bobWbId, aliceEntryId)
                        .header("Authorization", bob.bearerHeader()))
                .andExpect(status().isNotFound());
        mockMvc.perform(put("/api/worldbooks/{wbId}/entries/{entryId}", bobWbId, aliceEntryId)
                        .header("Authorization", bob.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "IDOR 篡改",
                                "triggerMode", "CONSTANT",
                                "content", "内容"
                        ))))
                .andExpect(status().isNotFound());
        mockMvc.perform(patch("/api/worldbooks/{wbId}/entries/{entryId}/enabled", bobWbId, aliceEntryId)
                        .header("Authorization", bob.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("enabled", false))))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/worldbooks/{wbId}/entries/{entryId}", bobWbId, aliceEntryId)
                        .header("Authorization", bob.bearerHeader()))
                .andExpect(status().isNotFound());

        // Missing worldbook -> 404
        long missingId = 999999L;
        mockMvc.perform(get("/api/worldbooks/{id}", missingId).header("Authorization", alice.bearerHeader()))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/worldbooks/{id}", missingId).header("Authorization", alice.bearerHeader()))
                .andExpect(status().isNotFound());
    }

    @Test
    void characterDefaultWorldbookBindingUnbindingOwnershipAndCascadeUnbindOnDelete() throws Exception {
        TestUserSession alice = registerUser("bind_alice", "pass1234", "绑定测试爱丽丝");
        TestUserSession bob = registerUser("bind_bob", "pass1234", "绑定测试鲍勃");

        Long aliceWb1 = createWorldbook(alice, "雾都侦探世界观", "维多利亚雾都", List.of("悬疑"));
        Long aliceWb2 = createWorldbook(alice, "蒸汽朋克学院", "齿轮与炼金术", List.of("蒸汽朋克"));
        Long bobWb = createWorldbook(bob, "鲍勃专属世界书", "他人世界观", List.of("私有"));

        // Add an entry to aliceWb1 to also verify entry cascade deletion when worldbook is deleted
        mockMvc.perform(post("/api/worldbooks/{wbId}/entries", aliceWb1)
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "贝克街迷雾",
                                "triggerMode", "KEYWORD",
                                "keywords", List.of("迷雾", "贝克街"),
                                "content", "每逢午夜，雾气会掩盖钟楼的回响。"
                        ))))
                .andExpect(status().isCreated());

        // 1. Alice creates a character card bound to her own worldbook 1
        MvcResult createCardRes = mockMvc.perform(post("/api/characters")
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "雾都调查员·莱恩",
                                "description", "擅长痕迹推理的私家侦探",
                                "defaultWorldbookId", aliceWb1
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.defaultWorldbookId").value(aliceWb1))
                .andExpect(jsonPath("$.data.defaultWorldbookTitle").value("雾都侦探世界观"))
                .andReturn();
        Long cardId = readId(createCardRes);

        // 2. Verify list & get endpoints return bound worldbook ID & title
        mockMvc.perform(get("/api/characters")
                        .header("Authorization", alice.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].defaultWorldbookId").value(aliceWb1))
                .andExpect(jsonPath("$.data[0].defaultWorldbookTitle").value("雾都侦探世界观"));

        // 3. Reject binding another user's worldbook on create (403) and update (403)
        mockMvc.perform(post("/api/characters")
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "越权绑定角色",
                                "defaultWorldbookId", bobWb
                        ))))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/characters/{id}", cardId)
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "雾都调查员·莱恩",
                                "defaultWorldbookId", bobWb
                        ))))
                .andExpect(status().isForbidden());

        // 4. Reject binding nonexistent worldbook (404)
        mockMvc.perform(put("/api/characters/{id}", cardId)
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "雾都调查员·莱恩",
                                "defaultWorldbookId", 888888L
                        ))))
                .andExpect(status().isNotFound());

        // 5. Switch bound worldbook to aliceWb2
        mockMvc.perform(put("/api/characters/{id}", cardId)
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "雾都调查员·莱恩",
                                "defaultWorldbookId", aliceWb2
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.defaultWorldbookId").value(aliceWb2))
                .andExpect(jsonPath("$.data.defaultWorldbookTitle").value("蒸汽朋克学院"));

        // 6. Unbind default worldbook (set null)
        Map<String, Object> unbindReq = new LinkedHashMap<>();
        unbindReq.put("name", "雾都调查员·莱恩");
        unbindReq.put("defaultWorldbookId", null);

        mockMvc.perform(put("/api/characters/{id}", cardId)
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(unbindReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.defaultWorldbookId").isEmpty())
                .andExpect(jsonPath("$.data.defaultWorldbookTitle").isEmpty());

        Long dbWbId = jdbcTemplate.queryForObject(
                "SELECT default_worldbook_id FROM character_card WHERE id = ?",
                Long.class,
                cardId
        );
        assertThat(dbWbId).isNull();

        // 7. Re-bind to aliceWb1, then verify V2 export -> Bob import safely strips foreign defaultWorldbookId,
        //    while Alice re-import preserves her own defaultWorldbookId
        mockMvc.perform(put("/api/characters/{id}", cardId)
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "雾都调查员·莱恩",
                                "defaultWorldbookId", aliceWb1
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.defaultWorldbookId").value(aliceWb1));

        String exportedV2Json = mockMvc.perform(get("/api/characters/{id}/export/json", cardId)
                        .header("Authorization", alice.bearerHeader()))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);

        // Bob imports Alice's exported V2 JSON -> succeeds with defaultWorldbookId stripped to null
        mockMvc.perform(post("/api/characters/import/json")
                        .header("Authorization", bob.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(exportedV2Json))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.defaultWorldbookId").isEmpty());

        // Alice re-imports her own exported V2 JSON -> preserves her owned defaultWorldbookId
        mockMvc.perform(post("/api/characters/import/json")
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(exportedV2Json))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.defaultWorldbookId").value(aliceWb1))
                .andExpect(jsonPath("$.data.defaultWorldbookTitle").value("雾都侦探世界观"));

        // 8. Delete aliceWb1 -> entries are deleted AND character card's defaultWorldbookId is cleanly unbound to null
        mockMvc.perform(delete("/api/worldbooks/{id}", aliceWb1)
                        .header("Authorization", alice.bearerHeader()))
                .andExpect(status().isOk());

        Integer remainingEntries = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM worldbook_entry WHERE worldbook_id = ?",
                Integer.class,
                aliceWb1
        );
        assertThat(remainingEntries).isZero();

        mockMvc.perform(get("/api/characters/{id}", cardId)
                        .header("Authorization", alice.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.defaultWorldbookId").isEmpty())
                .andExpect(jsonPath("$.data.defaultWorldbookTitle").isEmpty());
    }

    private Long createWorldbook(TestUserSession user, String title, String description, List<String> tags) throws Exception {
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("title", title);
        req.put("description", description);
        req.put("tags", tags);

        MvcResult res = mockMvc.perform(post("/api/worldbooks")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andReturn();
        return readId(res);
    }

    private Long readId(MvcResult result) throws Exception {
        JsonNode root = objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
        return root.path("data").path("id").asLong();
    }
}
