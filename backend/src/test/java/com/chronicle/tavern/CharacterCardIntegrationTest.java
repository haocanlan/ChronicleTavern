package com.chronicle.tavern;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CharacterCardIntegrationTest extends AbstractIntegrationTest {

    private static final byte[] PNG_SIGNATURE = new byte[]{
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    };

    // Minimal valid 1x1 PNG bytes
    private static final byte[] SAMPLE_PNG = new byte[]{
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
            0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
            0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15, (byte) 0xC4,
            (byte) 0x89, 0x00, 0x00, 0x00, 0x0A, 0x49, 0x44, 0x41,
            0x54, 0x78, (byte) 0x9C, 0x63, 0x00, 0x01, 0x00, 0x00,
            0x05, 0x00, 0x01, 0x0D, 0x0A, 0x2D, (byte) 0xB4, 0x00,
            0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44, (byte) 0xAE,
            0x42, 0x60, (byte) 0x82
    };

    @Test
    void presetsAndSlimRpgTemplatesEndpointsAndStaticPresetPngServing() throws Exception {
        TestUserSession user = registerUser("preset_user", "pass1234", "酒馆创作者");

        // 1. GET /api/characters/presets returns 6 presets, and each /presets/preset-*.png serves 200 without auth
        MvcResult presetsRes = mockMvc.perform(get("/api/characters/presets")
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(6))
                .andReturn();

        JsonNode presets = objectMapper.readTree(presetsRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data");
        for (JsonNode preset : presets) {
            String url = preset.path("url").asText();
            assertThat(url).startsWith("/presets/preset-").endsWith(".png");

            // Static resource must be accessible without Bearer token
            MvcResult imgRes = mockMvc.perform(get(url))
                    .andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.IMAGE_PNG))
                    .andReturn();
            assertValidPng(imgRes.getResponse().getContentAsByteArray());
        }

        // 2. GET /api/characters/rpg-templates returns slimmed romance_sim & trpg_adventure (2-3 stats, STAT_COMPARE only, no items/statusTags)
        MvcResult templatesRes = mockMvc.perform(get("/api/characters/rpg-templates")
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].templateKey").value("romance_sim"))
                .andExpect(jsonPath("$.data[0].mode").value("ROMANCE"))
                .andExpect(jsonPath("$.data[0].schema.enabled").value(true))
                .andExpect(jsonPath("$.data[0].schema.stats.length()").value(3))
                .andExpect(jsonPath("$.data[0].schema.triggerRules.length()").value(3))
                .andExpect(jsonPath("$.data[0].schema.statusTags").doesNotExist())
                .andExpect(jsonPath("$.data[0].schema.initialItems").doesNotExist())
                .andExpect(jsonPath("$.data[1].templateKey").value("trpg_adventure"))
                .andExpect(jsonPath("$.data[1].mode").value("TRPG"))
                .andExpect(jsonPath("$.data[1].schema.enabled").value(true))
                .andExpect(jsonPath("$.data[1].schema.stats.length()").value(3))
                .andExpect(jsonPath("$.data[1].schema.triggerRules.length()").value(3))
                .andExpect(jsonPath("$.data[1].schema.statusTags").doesNotExist())
                .andExpect(jsonPath("$.data[1].schema.initialItems").doesNotExist())
                .andReturn();

        JsonNode templatesNode = objectMapper.readTree(templatesRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data");
        for (JsonNode tpl : templatesNode) {
            for (JsonNode rule : tpl.path("schema").path("triggerRules")) {
                assertThat(rule.path("condition").path("type").asText()).isEqualTo("STAT_COMPARE");
                assertThat(rule.path("condition").has("tagOrItem")).isFalse();
            }
        }
    }

    @Test
    void characterCardCrudStoryGoalSearchRpgValidationNullClearingAndOwnershipChecks() throws Exception {
        TestUserSession alice = registerUser("card_alice", "pass1234", "创作者爱丽丝");
        TestUserSession bob = registerUser("card_bob", "pass1234", "访客鲍勃");

        // Fetch romance_sim template to embed in Card 1
        MvcResult templatesRes = mockMvc.perform(get("/api/characters/rpg-templates")
                        .header("Authorization", alice.bearerHeader()))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode romanceSchema = objectMapper.readTree(templatesRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").get(0).path("schema");

        // Create a real worldbook owned by Alice for default worldbook binding
        MvcResult wbRes = mockMvc.perform(post("/api/worldbooks")
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "旧港酒馆编年史",
                                "description", "旧港与半精灵酒馆的世界观总纲"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        Long aliceWorldbookId = objectMapper.readTree(wbRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("id").asLong();

        // 1. Create Card 1 with storyGoal + slim rpgSchema + tags (verify deprecated fields are not returned)
        Map<String, Object> createCard1 = new LinkedHashMap<>();
        createCard1.put("name", "琥珀酒馆老板娘·菲娜");
        createCard1.put("description", "在旧港尽头经营百年酒馆的半精灵调酒师");
        createCard1.put("personality", "表面慵懒随和，实则对每位旅人的过往了如指掌");
        createCard1.put("scenario", "细雨绵绵的秋夜，壁炉火星噼啪作响");
        createCard1.put("storyGoal", "在黎明停雨前赢得菲娜的信任，解开旧港失踪怀表的秘密");
        createCard1.put("firstMessage", "「欢迎光临琥珀酒馆，要来一杯温热的苹果酒吗？」");
        createCard1.put("avatarUrl", "/presets/preset-lady.png");
        createCard1.put("rpgSchema", romanceSchema);
        createCard1.put("defaultWorldbookId", aliceWorldbookId);
        createCard1.put("tags", List.of("奇幻", " 恋爱 ", "奇幻", ""));

        MvcResult c1Res = mockMvc.perform(post("/api/characters")
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createCard1)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.name").value("琥珀酒馆老板娘·菲娜"))
                .andExpect(jsonPath("$.data.storyGoal").value("在黎明停雨前赢得菲娜的信任，解开旧港失踪怀表的秘密"))
                .andExpect(jsonPath("$.data.isPublic").value(false))
                .andExpect(jsonPath("$.data.exampleDialogue").doesNotExist())
                .andExpect(jsonPath("$.data.systemPrompt").doesNotExist())
                .andExpect(jsonPath("$.data.emotionSprites").doesNotExist())
                .andExpect(jsonPath("$.data.tags.length()").value(2))
                .andExpect(jsonPath("$.data.defaultWorldbookId").value(aliceWorldbookId))
                .andExpect(jsonPath("$.data.defaultWorldbookTitle").value("旧港酒馆编年史"))
                .andExpect(jsonPath("$.data.rpgSchema.mode").value("ROMANCE"))
                .andExpect(jsonPath("$.data.rpgSchema.statusTags").doesNotExist())
                .andExpect(jsonPath("$.data.rpgSchema.initialItems").doesNotExist())
                .andReturn();
        Long card1Id = objectMapper.readTree(c1Res.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("id").asLong();

        // 2. Create Card 2 for search filtering tests
        Map<String, Object> createCard2 = new LinkedHashMap<>();
        createCard2.put("name", "赛博义体侦探·K");
        createCard2.put("description", "穿梭在霓虹雨夜中的前警探");
        createCard2.put("storyGoal", "在封锁解除前找出失窃神经芯片的幕后雇主");
        createCard2.put("tags", List.of("赛博朋克", "悬疑"));
        MvcResult c2Res = mockMvc.perform(post("/api/characters")
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createCard2)))
                .andExpect(status().isCreated())
                .andReturn();
        Long card2Id = objectMapper.readTree(c2Res.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("id").asLong();

        // 3. Keyword (including storyGoal) & tag search filtering
        mockMvc.perform(get("/api/characters")
                        .param("keyword", "失踪怀表")
                        .header("Authorization", alice.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(card1Id));

        mockMvc.perform(get("/api/characters")
                        .param("tag", "赛博朋克")
                        .header("Authorization", alice.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(card2Id));

        // 4. RPG schema validation rejections (400 Bad Request)
        // 4a. Duplicate stat keys
        mockMvc.perform(post("/api/characters")
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Invalid Stat Duplicate",
                                "rpgSchema", Map.of(
                                        "enabled", true,
                                        "stats", List.of(
                                                Map.of("key", "hp", "label", "HP", "initialValue", 50, "minValue", 0, "maxValue", 100),
                                                Map.of("key", "hp", "label", "生命", "initialValue", 50, "minValue", 0, "maxValue", 100)
                                        )
                                )
                        ))))
                .andExpect(status().isBadRequest());

        // 4b. minValue > maxValue
        mockMvc.perform(post("/api/characters")
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Invalid MinMax",
                                "rpgSchema", Map.of(
                                        "enabled", true,
                                        "stats", List.of(
                                                Map.of("key", "san", "label", "理智", "initialValue", 50, "minValue", 80, "maxValue", 40)
                                        )
                                )
                        ))))
                .andExpect(status().isBadRequest());

        // 4c. initialValue out of [minValue, maxValue]
        mockMvc.perform(post("/api/characters")
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Invalid Initial",
                                "rpgSchema", Map.of(
                                        "enabled", true,
                                        "stats", List.of(
                                                Map.of("key", "affection", "label", "好感", "initialValue", 120, "minValue", 0, "maxValue", 100)
                                        )
                                )
                        ))))
                .andExpect(status().isBadRequest());

        // 4d. Invalid operator on STAT_COMPARE
        mockMvc.perform(post("/api/characters")
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Invalid Rule",
                                "rpgSchema", Map.of(
                                        "enabled", true,
                                        "stats", List.of(
                                                Map.of("key", "hp", "label", "HP", "initialValue", 50, "minValue", 0, "maxValue", 100)
                                        ),
                                        "triggerRules", List.of(Map.of(
                                                "triggerMode", "ONCE",
                                                "condition", Map.of("type", "STAT_COMPARE", "statKey", "hp", "operator", "~=", "targetValue", 10),
                                                "milestoneTitle", "触发",
                                                "hiddenPersonaInjection", "注入"
                                        ))
                                )
                        ))))
                .andExpect(status().isBadRequest());

        // 4e. Deprecated ITEM_HAS & STATUS_HAS condition types must be rejected with 400
        mockMvc.perform(post("/api/characters")
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Deprecated Item Rule",
                                "rpgSchema", Map.of(
                                        "enabled", true,
                                        "triggerRules", List.of(Map.of(
                                                "triggerMode", "ONCE",
                                                "condition", Map.of("type", "ITEM_HAS", "tagOrItem", "古老钥匙"),
                                                "milestoneTitle", "标题",
                                                "hiddenPersonaInjection", "注入"
                                        ))
                                )
                        ))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/characters")
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Deprecated Status Rule",
                                "rpgSchema", Map.of(
                                        "enabled", true,
                                        "triggerRules", List.of(Map.of(
                                                "triggerMode", "DYNAMIC",
                                                "condition", Map.of("type", "STATUS_HAS", "tagOrItem", "信赖"),
                                                "milestoneTitle", "标题",
                                                "hiddenPersonaInjection", "注入"
                                        ))
                                )
                        ))))
                .andExpect(status().isBadRequest());

        // 5. LambdaUpdateWrapper null-clearing on PUT (including storyGoal)
        Map<String, Object> clearFieldsUpdate = new LinkedHashMap<>();
        clearFieldsUpdate.put("name", "琥珀酒馆老板娘·极简版");
        clearFieldsUpdate.put("description", null);
        clearFieldsUpdate.put("personality", null);
        clearFieldsUpdate.put("scenario", null);
        clearFieldsUpdate.put("storyGoal", null);
        clearFieldsUpdate.put("firstMessage", null);
        clearFieldsUpdate.put("avatarUrl", null);
        clearFieldsUpdate.put("rpgSchema", null);
        clearFieldsUpdate.put("defaultWorldbookId", null);
        clearFieldsUpdate.put("tags", null);

        mockMvc.perform(put("/api/characters/{id}", card1Id)
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(clearFieldsUpdate)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("琥珀酒馆老板娘·极简版"))
                .andExpect(jsonPath("$.data.description").isEmpty())
                .andExpect(jsonPath("$.data.storyGoal").isEmpty())
                .andExpect(jsonPath("$.data.avatarUrl").isEmpty())
                .andExpect(jsonPath("$.data.defaultWorldbookId").isEmpty())
                .andExpect(jsonPath("$.data.rpgSchema").isEmpty())
                .andExpect(jsonPath("$.data.tags.length()").value(0));

        // Verify null clearing persisted in DB (and slimmed table columns match)
        Map<String, Object> dbRow = jdbcTemplate.queryForMap(
                "SELECT description, story_goal, avatar_url, default_worldbook_id, rpg_schema_json, tags_json FROM character_card WHERE id = ?",
                card1Id
        );
        assertThat(dbRow.get("description")).isNull();
        assertThat(dbRow.get("story_goal")).isNull();
        assertThat(dbRow.get("avatar_url")).isNull();
        assertThat(dbRow.get("default_worldbook_id")).isNull();
        assertThat(dbRow.get("rpg_schema_json")).isNull();
        assertThat(dbRow.get("tags_json")).isNull();

        // 6. Ownership checks (403 for Bob, 404 for missing ID)
        long missingId = 9999999L;
        mockMvc.perform(get("/api/characters/{id}", card1Id).header("Authorization", bob.bearerHeader()))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/characters/{id}", card1Id)
                        .header("Authorization", bob.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "篡改"))))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/characters/{id}", card1Id).header("Authorization", bob.bearerHeader()))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/characters/{id}", missingId).header("Authorization", alice.bearerHeader()))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/characters/{id}", missingId).header("Authorization", alice.bearerHeader()))
                .andExpect(status().isNotFound());

        // Bob's list does not include Alice's cards
        mockMvc.perform(get("/api/characters").header("Authorization", bob.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));

        // 7. Delete Card 2
        mockMvc.perform(delete("/api/characters/{id}", card2Id)
                        .header("Authorization", alice.bearerHeader()))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/characters/{id}", card2Id)
                        .header("Authorization", alice.bearerHeader()))
                .andExpect(status().isNotFound());
    }

    @Test
    void removedV2EndpointsPolishEndpointAndNonAvatarUploadCategoriesAreInaccessible() throws Exception {
        TestUserSession user = registerUser("removed_ep_user", "pass1234", "清理验收者");

        MvcResult createRes = mockMvc.perform(post("/api/characters")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "测试剧本"))))
                .andExpect(status().isCreated())
                .andReturn();
        long cardId = objectMapper.readTree(createRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("id").asLong();

        // Removed SillyTavern V2 import/export endpoints must be inaccessible (404/405)
        int importJsonStatus = mockMvc.perform(post("/api/characters/import/json")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"V2\"}"))
                .andReturn().getResponse().getStatus();
        assertThat(importJsonStatus).isIn(404, 405);

        int importPngStatus = mockMvc.perform(multipart("/api/characters/import/png")
                        .file(new MockMultipartFile("file", "card.png", "image/png", SAMPLE_PNG))
                        .header("Authorization", user.bearerHeader()))
                .andReturn().getResponse().getStatus();
        assertThat(importPngStatus).isIn(404, 405);

        int importFileStatus = mockMvc.perform(multipart("/api/characters/import/file")
                        .file(new MockMultipartFile("file", "card.png", "image/png", SAMPLE_PNG))
                        .header("Authorization", user.bearerHeader()))
                .andReturn().getResponse().getStatus();
        assertThat(importFileStatus).isIn(404, 405);

        int exportJsonStatus = mockMvc.perform(get("/api/characters/{id}/export/json", cardId)
                        .header("Authorization", user.bearerHeader()))
                .andReturn().getResponse().getStatus();
        assertThat(exportJsonStatus).isIn(404, 405);

        int exportPngStatus = mockMvc.perform(get("/api/characters/{id}/export/png", cardId)
                        .header("Authorization", user.bearerHeader()))
                .andReturn().getResponse().getStatus();
        assertThat(exportPngStatus).isIn(404, 405);

        // Removed single-field workshop polish endpoint must be inaccessible (404/405)
        int polishStatus = mockMvc.perform(post("/api/workshop/polish")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fieldPath", "characterCard.firstMessage",
                                "currentValue", "你好"
                        ))))
                .andReturn().getResponse().getStatus();
        assertThat(polishStatus).isIn(404, 405);

        // File upload only accepts category=avatars; sprites and cards must return 400
        mockMvc.perform(multipart("/api/files/upload")
                        .file(new MockMultipartFile("file", "avatar.png", "image/png", SAMPLE_PNG))
                        .param("category", "avatars")
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.url").value(org.hamcrest.Matchers.startsWith("/uploads/avatars/")));

        mockMvc.perform(multipart("/api/files/upload")
                        .file(new MockMultipartFile("file", "happy.png", "image/png", SAMPLE_PNG))
                        .param("category", "sprites")
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isBadRequest());

        mockMvc.perform(multipart("/api/files/upload")
                        .file(new MockMultipartFile("file", "card.png", "image/png", SAMPLE_PNG))
                        .param("category", "cards")
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isBadRequest());
    }

    private void assertValidPng(byte[] bytes) {
        assertThat(bytes).isNotNull();
        assertThat(bytes.length).isGreaterThan(PNG_SIGNATURE.length + 12);
        for (int i = 0; i < PNG_SIGNATURE.length; i++) {
            assertThat(bytes[i]).isEqualTo(PNG_SIGNATURE[i]);
        }
        int offset = PNG_SIGNATURE.length;
        boolean sawIend = false;
        while (offset < bytes.length) {
            assertThat(offset + 8).isLessThanOrEqualTo(bytes.length);
            int length = ((bytes[offset] & 0xFF) << 24)
                    | ((bytes[offset + 1] & 0xFF) << 16)
                    | ((bytes[offset + 2] & 0xFF) << 8)
                    | (bytes[offset + 3] & 0xFF);
            String type = new String(bytes, offset + 4, 4, StandardCharsets.ISO_8859_1);
            int dataOffset = offset + 8;
            assertThat(length).isGreaterThanOrEqualTo(0);
            assertThat(dataOffset + length + 4).isLessThanOrEqualTo(bytes.length);
            offset = dataOffset + length + 4;
            if ("IEND".equals(type)) {
                sawIend = true;
                break;
            }
        }
        assertThat(sawIend).isTrue();
    }
}
