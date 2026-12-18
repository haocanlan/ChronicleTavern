package com.chronicle.tavern;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.CRC32;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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
    void presetsAndRpgTemplatesEndpointsAndStaticPresetPngServing() throws Exception {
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
            byte[] pngBytes = imgRes.getResponse().getContentAsByteArray();
            assertValidPng(pngBytes);
        }

        // 2. GET /api/characters/rpg-templates returns romance_sim & trpg_adventure
        MvcResult templatesRes = mockMvc.perform(get("/api/characters/rpg-templates")
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].templateKey").value("romance_sim"))
                .andExpect(jsonPath("$.data[0].name").value("恋爱养成"))
                .andExpect(jsonPath("$.data[0].mode").value("ROMANCE"))
                .andExpect(jsonPath("$.data[0].schema.enabled").value(true))
                .andExpect(jsonPath("$.data[0].schema.stats.length()").value(3))
                .andExpect(jsonPath("$.data[0].schema.triggerRules.length()").value(3))
                .andExpect(jsonPath("$.data[1].templateKey").value("trpg_adventure"))
                .andExpect(jsonPath("$.data[1].name").value("跑团冒险"))
                .andExpect(jsonPath("$.data[1].mode").value("TRPG"))
                .andExpect(jsonPath("$.data[1].schema.enabled").value(true))
                .andExpect(jsonPath("$.data[1].schema.stats.length()").value(4))
                .andExpect(jsonPath("$.data[1].schema.triggerRules.length()").value(3))
                .andReturn();
        assertThat(templatesRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("心防松动：微光下的坦白")
                .contains("理智动摇：深渊低语");
    }

    @Test
    void characterCardCrudSearchRpgValidationNullClearingAndOwnershipChecks() throws Exception {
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

        // 1. Create Card 1 with emotionSprites (mixed case & whitespace -> normalized) + rpgSchema + tags
        Map<String, Object> createCard1 = new LinkedHashMap<>();
        createCard1.put("name", "琥珀酒馆老板娘·菲娜");
        createCard1.put("description", "在旧港尽头经营百年酒馆的半精灵调酒师");
        createCard1.put("personality", "表面慵懒随和，实则对每位旅人的过往了如指掌");
        createCard1.put("scenario", "细雨绵绵的秋夜，壁炉火星噼啪作响");
        createCard1.put("firstMessage", "「欢迎光临琥珀酒馆，要来一杯温热的苹果酒吗？」");
        createCard1.put("exampleDialogue", "<START>\n{{user}}: 你认识这张照片吗？\n{{char}}: *手指微顿* \"二十年前的旧事了。\"");
        createCard1.put("systemPrompt", "始终保持酒馆老板娘的沉稳与温柔。");
        createCard1.put("avatarUrl", "/presets/preset-lady.png");
        createCard1.put("emotionSprites", Map.of(
                " Happy ", "/uploads/sprites/fiona-happy.png",
                "SHY", "/uploads/sprites/fiona-shy.png",
                "angry", "   " // blank value should be dropped
        ));
        createCard1.put("rpgSchema", romanceSchema);
        createCard1.put("defaultWorldbookId", aliceWorldbookId);
        createCard1.put("tags", List.of("奇幻", " 恋爱 ", "奇幻", ""));

        MvcResult c1Res = mockMvc.perform(post("/api/characters")
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createCard1)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.name").value("琥珀酒馆老板娘·菲娜"))
                .andExpect(jsonPath("$.data.isPublic").value(false))
                .andExpect(jsonPath("$.data.emotionSprites.happy").value("/uploads/sprites/fiona-happy.png"))
                .andExpect(jsonPath("$.data.emotionSprites.shy").value("/uploads/sprites/fiona-shy.png"))
                .andExpect(jsonPath("$.data.emotionSprites.angry").doesNotExist())
                .andExpect(jsonPath("$.data.tags.length()").value(2))
                .andExpect(jsonPath("$.data.defaultWorldbookId").value(aliceWorldbookId))
                .andExpect(jsonPath("$.data.defaultWorldbookTitle").value("旧港酒馆编年史"))
                .andExpect(jsonPath("$.data.rpgSchema.mode").value("ROMANCE"))
                .andReturn();
        Long card1Id = objectMapper.readTree(c1Res.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("id").asLong();

        // 2. Create Card 2 for search filtering tests
        Map<String, Object> createCard2 = new LinkedHashMap<>();
        createCard2.put("name", "赛博义体侦探·K");
        createCard2.put("description", "穿梭在霓虹雨夜中的前警探");
        createCard2.put("tags", List.of("赛博朋克", "悬疑"));
        MvcResult c2Res = mockMvc.perform(post("/api/characters")
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createCard2)))
                .andExpect(status().isCreated())
                .andReturn();
        Long card2Id = objectMapper.readTree(c2Res.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("id").asLong();

        // 3. Keyword & tag search filtering
        mockMvc.perform(get("/api/characters")
                        .param("keyword", "半精灵")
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

        // 4d. Invalid trigger rule (bad operator / blank milestoneTitle)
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

        mockMvc.perform(post("/api/characters")
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Invalid Item Rule",
                                "rpgSchema", Map.of(
                                        "enabled", true,
                                        "triggerRules", List.of(Map.of(
                                                "triggerMode", "DYNAMIC",
                                                "condition", Map.of("type", "ITEM_HAS", "tagOrItem", "   "),
                                                "milestoneTitle", "标题",
                                                "hiddenPersonaInjection", "注入"
                                        ))
                                )
                        ))))
                .andExpect(status().isBadRequest());

        // 5. LambdaUpdateWrapper null-clearing on PUT
        Map<String, Object> clearFieldsUpdate = new LinkedHashMap<>();
        clearFieldsUpdate.put("name", "琥珀酒馆老板娘·极简版");
        clearFieldsUpdate.put("description", null);
        clearFieldsUpdate.put("personality", null);
        clearFieldsUpdate.put("scenario", null);
        clearFieldsUpdate.put("firstMessage", null);
        clearFieldsUpdate.put("exampleDialogue", null);
        clearFieldsUpdate.put("systemPrompt", null);
        clearFieldsUpdate.put("avatarUrl", null);
        clearFieldsUpdate.put("emotionSprites", null);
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
                .andExpect(jsonPath("$.data.avatarUrl").isEmpty())
                .andExpect(jsonPath("$.data.defaultWorldbookId").isEmpty())
                .andExpect(jsonPath("$.data.rpgSchema").isEmpty())
                .andExpect(jsonPath("$.data.tags.length()").value(0));

        // Verify null clearing persisted in DB
        Map<String, Object> dbRow = jdbcTemplate.queryForMap(
                "SELECT description, avatar_url, default_worldbook_id, emotion_sprites_json, rpg_schema_json, tags_json FROM character_card WHERE id = ?",
                card1Id
        );
        assertThat(dbRow.get("description")).isNull();
        assertThat(dbRow.get("avatar_url")).isNull();
        assertThat(dbRow.get("default_worldbook_id")).isNull();
        assertThat(dbRow.get("emotion_sprites_json")).isNull();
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
        mockMvc.perform(get("/api/characters/{id}/export/json", card1Id).header("Authorization", bob.bearerHeader()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/characters/{id}/export/png", card1Id).header("Authorization", bob.bearerHeader()))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/characters/{id}", missingId).header("Authorization", alice.bearerHeader()))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/characters/{id}", missingId).header("Authorization", alice.bearerHeader()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/characters/{id}/export/json", missingId).header("Authorization", alice.bearerHeader()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/characters/{id}/export/png", missingId).header("Authorization", alice.bearerHeader()))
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
    void sillyTavernV2JsonExportImportLosslessRoundTripAndExternalCompatibility() throws Exception {
        TestUserSession creator = registerUser("v2_json_creator", "pass1234", "JSON创作者");
        TestUserSession importer = registerUser("v2_json_importer", "pass1234", "JSON导入者");

        Map<String, Object> fullCardReq = buildRichCharacterCardPayload("/presets/preset-mage.png");

        MvcResult createRes = mockMvc.perform(post("/api/characters")
                        .header("Authorization", creator.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(fullCardReq)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode createdCard = objectMapper.readTree(createRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data");
        long cardId = createdCard.path("id").asLong();

        // 1. Export as SillyTavern V2 JSON
        MvcResult exportRes = mockMvc.perform(get("/api/characters/{id}/export/json", cardId)
                        .header("Authorization", creator.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("attachment;")))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString(".json")))
                .andReturn();

        String exportedJson = exportRes.getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode v2Root = objectMapper.readTree(exportedJson);
        assertThat(v2Root.path("spec").asText()).isEqualTo("chara_card_v2");
        assertThat(v2Root.path("spec_version").asText()).isEqualTo("2.0");
        assertThat(v2Root.path("data").path("extensions").path("chronicle_tavern").path("rpgSchema").path("mode").asText())
                .isEqualTo("TRPG");
        assertThat(v2Root.path("data").path("extensions").path("chronicle_tavern").path("emotionSprites").path("happy").asText())
                .isEqualTo("/uploads/sprites/astra-happy.png");

        // 2. Re-import exported V2 JSON -> verify lossless round-trip equality
        MvcResult importRes = mockMvc.perform(post("/api/characters/import/json")
                        .header("Authorization", importer.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(exportedJson))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode reimportedCard = objectMapper.readTree(importRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data");

        assertLosslessCardEquality(createdCard, reimportedCard);

        // 3. External V2 JSON with UTF-8 BOM, unknown fields (character_book, depth_prompt), null tags/extensions
        String externalV2WithBom = "\uFEFF" + """
                {
                  "spec": "chara_card_v2",
                  "spec_version": "2.0",
                  "unknown_top_field": "ignored",
                  "data": {
                    "name": "外部旅者·诺亚",
                    "description": "携带未知世界书与扩展字段的外部V2角色卡",
                    "personality": "冷静且好奇",
                    "scenario": "雾气弥漫的旧图书馆",
                    "first_mes": "你好，这里有关于星象的典籍吗？",
                    "mes_example": "<START>\\n{{user}}: 你是谁？\\n{{char}}: 诺亚。",
                    "creator_notes": "imported from external editor",
                    "system_prompt": "保持学者口吻",
                    "tags": null,
                    "extensions": null,
                    "character_book": { "name": "外部世界书", "entries": [] },
                    "depth_prompt": { "prompt": "internal", "depth": 4 }
                  }
                }
                """;

        mockMvc.perform(post("/api/characters/import/json")
                        .header("Authorization", importer.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(externalV2WithBom))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.name").value("外部旅者·诺亚"))
                .andExpect(jsonPath("$.data.firstMessage").value("你好，这里有关于星象的典籍吗？"))
                .andExpect(jsonPath("$.data.systemPrompt").value("保持学者口吻"))
                .andExpect(jsonPath("$.data.tags.length()").value(0));

        // 4. SillyTavern V1 flat JSON fallback
        String v1FlatJson = """
                {
                  "name": "V1经典角色·亚瑟",
                  "description": "来自早期格式的老兵骑士",
                  "personality": "刚毅正直",
                  "scenario": "边境哨塔",
                  "first_mes": "站住，报上你的来意。",
                  "mes_example": "<START>\\n{{user}}: 路过\\n{{char}}: 通行吧。"
                }
                """;

        mockMvc.perform(post("/api/characters/import/json")
                        .header("Authorization", importer.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(v1FlatJson))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.name").value("V1经典角色·亚瑟"))
                .andExpect(jsonPath("$.data.firstMessage").value("站住，报上你的来意。"));
    }

    @Test
    void sillyTavernV2PngSteganographyRoundTripAndMalformedRejection() throws Exception {
        TestUserSession creator = registerUser("png_creator", "pass1234", "PNG创作者");
        TestUserSession importer = registerUser("png_importer", "pass1234", "PNG导入者");

        // Case A: Card with uploaded valid PNG avatar
        MockMultipartFile pngAvatarFile = new MockMultipartFile(
                "file", "astra-avatar.png", "image/png", SAMPLE_PNG
        );
        MvcResult uploadPngRes = mockMvc.perform(multipart("/api/files/upload")
                        .file(pngAvatarFile)
                        .param("category", "avatars")
                        .header("Authorization", creator.bearerHeader()))
                .andExpect(status().isOk())
                .andReturn();
        String uploadedPngAvatarUrl = objectMapper.readTree(uploadPngRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("url").asText();

        Map<String, Object> cardWithPngAvatarReq = buildRichCharacterCardPayload(uploadedPngAvatarUrl);
        MvcResult cardPngCreate = mockMvc.perform(post("/api/characters")
                        .header("Authorization", creator.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(cardWithPngAvatarReq)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode createdPngCard = objectMapper.readTree(cardPngCreate.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data");
        long cardWithPngId = createdPngCard.path("id").asLong();

        // Export as V2 PNG
        MvcResult exportPngRes = mockMvc.perform(get("/api/characters/{id}/export/png", cardWithPngId)
                        .header("Authorization", creator.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString(".png")))
                .andReturn();
        byte[] exportedPngBytes = exportPngRes.getResponse().getContentAsByteArray();
        assertValidPng(exportedPngBytes);
        String embeddedJson = extractCharaTextChunk(exportedPngBytes);
        assertThat(embeddedJson).isNotNull();
        assertThat(objectMapper.readTree(embeddedJson).path("spec").asText()).isEqualTo("chara_card_v2");

        // Re-import exported PNG via POST /api/characters/import/png
        MockMultipartFile exportedPngMultipart = new MockMultipartFile(
                "file", "exported-astra.png", "image/png", exportedPngBytes
        );
        MvcResult reimportPngRes = mockMvc.perform(multipart("/api/characters/import/png")
                        .file(exportedPngMultipart)
                        .header("Authorization", importer.bearerHeader()))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode reimportedFromPng = objectMapper.readTree(reimportPngRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data");

        assertLosslessCardEquality(createdPngCard, reimportedFromPng);
        String storedCardAvatarUrl = reimportedFromPng.path("avatarUrl").asText();
        assertThat(storedCardAvatarUrl).startsWith("/uploads/cards/").endsWith(".png");

        // Stored avatarUrl must be served at /uploads/... without authentication and return valid PNG bytes
        MvcResult servedAvatarRes = mockMvc.perform(get(storedCardAvatarUrl))
                .andExpect(status().isOk())
                .andReturn();
        assertValidPng(servedAvatarRes.getResponse().getContentAsByteArray());

        // Case B: Card with .webp uploaded avatar (ImageIO.read returns null in Java 17) -> must fallback cleanly to crest PNG
        byte[] fakeWebpBytes = "RIFF\u0024\u0000\u0000\u0000WEBPVP8 ".getBytes(StandardCharsets.ISO_8859_1);
        MockMultipartFile webpAvatarFile = new MockMultipartFile(
                "file", "avatar.webp", "image/webp", fakeWebpBytes
        );
        MvcResult uploadWebpRes = mockMvc.perform(multipart("/api/files/upload")
                        .file(webpAvatarFile)
                        .param("category", "avatars")
                        .header("Authorization", creator.bearerHeader()))
                .andExpect(status().isOk())
                .andReturn();
        String webpAvatarUrl = objectMapper.readTree(uploadWebpRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("url").asText();

        Map<String, Object> cardWithWebpReq = buildRichCharacterCardPayload(webpAvatarUrl);
        cardWithWebpReq.put("name", "WebP回退测试角色");
        MvcResult cardWebpCreate = mockMvc.perform(post("/api/characters")
                        .header("Authorization", creator.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(cardWithWebpReq)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode createdWebpCard = objectMapper.readTree(cardWebpCreate.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data");
        long cardWebpId = createdWebpCard.path("id").asLong();

        MvcResult exportWebpFallbackRes = mockMvc.perform(get("/api/characters/{id}/export/png", cardWebpId)
                        .header("Authorization", creator.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andReturn();
        byte[] fallbackPngBytes = exportWebpFallbackRes.getResponse().getContentAsByteArray();
        assertValidPng(fallbackPngBytes);
        assertThat(extractCharaTextChunk(fallbackPngBytes)).isNotNull();

        // Re-import via unified /api/characters/import/file endpoint
        MockMultipartFile fallbackPngMultipart = new MockMultipartFile(
                "file", "fallback-card.png", "image/png", fallbackPngBytes
        );
        MvcResult reimportFilePngRes = mockMvc.perform(multipart("/api/characters/import/file")
                        .file(fallbackPngMultipart)
                        .header("Authorization", importer.bearerHeader()))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode reimportedWebpCard = objectMapper.readTree(reimportFilePngRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data");
        assertLosslessCardEquality(createdWebpCard, reimportedWebpCard);
        assertThat(reimportedWebpCard.path("avatarUrl").asText()).startsWith("/uploads/cards/").endsWith(".png");

        // Also verify /api/characters/import/file works for .json upload
        byte[] jsonBytes = mockMvc.perform(get("/api/characters/{id}/export/json", cardWithPngId)
                        .header("Authorization", creator.bearerHeader()))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsByteArray();
        mockMvc.perform(multipart("/api/characters/import/file")
                        .file(new MockMultipartFile("file", "card.json", "application/json", jsonBytes))
                        .header("Authorization", importer.bearerHeader()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.name").value("星界占卜师·阿斯特拉"));

        // Case C: Malformed & non-chara PNG rejections (400 Bad Request)
        // 1. Plain valid PNG without tEXt/chara chunk
        mockMvc.perform(multipart("/api/characters/import/png")
                        .file(new MockMultipartFile("file", "plain.png", "image/png", SAMPLE_PNG))
                        .header("Authorization", importer.bearerHeader()))
                .andExpect(status().isBadRequest());

        // 2. Non-PNG file disguised as .png
        mockMvc.perform(multipart("/api/characters/import/png")
                        .file(new MockMultipartFile("file", "fake.png", "image/png", "not-a-png-file".getBytes(StandardCharsets.UTF_8)))
                        .header("Authorization", importer.bearerHeader()))
                .andExpect(status().isBadRequest());

        // 3. Corrupted PNG with oversized/negative chunk length (must reject with 400, never 500 OOM/NegativeArraySize)
        byte[] corruptChunkPng = new byte[]{
                (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
                0x7F, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, 't', 'E', 'X', 't',
                0x00, 0x00, 0x00, 0x00
        };
        mockMvc.perform(multipart("/api/characters/import/png")
                        .file(new MockMultipartFile("file", "corrupt.png", "image/png", corruptChunkPng))
                        .header("Authorization", importer.bearerHeader()))
                .andExpect(status().isBadRequest());

        byte[] negativeChunkPng = new byte[]{
                (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
                (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFE, 't', 'E', 'X', 't',
                0x00, 0x00, 0x00, 0x00
        };
        mockMvc.perform(multipart("/api/characters/import/png")
                        .file(new MockMultipartFile("file", "negative-len.png", "image/png", negativeChunkPng))
                        .header("Authorization", importer.bearerHeader()))
                .andExpect(status().isBadRequest());

        // 4. PNG with tEXt/chara containing invalid Base64
        byte[] invalidBase64Png = buildPngWithCharaText("!!!not-valid-base64!!!");
        mockMvc.perform(multipart("/api/characters/import/png")
                        .file(new MockMultipartFile("file", "bad-b64.png", "image/png", invalidBase64Png))
                        .header("Authorization", importer.bearerHeader()))
                .andExpect(status().isBadRequest());
    }

    private Map<String, Object> buildRichCharacterCardPayload(String avatarUrl) {
        Map<String, Object> rpgSchema = new LinkedHashMap<>();
        rpgSchema.put("enabled", true);
        rpgSchema.put("mode", "TRPG");
        rpgSchema.put("templateKey", "trpg_adventure");
        rpgSchema.put("stats", List.of(
                Map.of("key", "hp", "label", "生命值", "initialValue", 100, "minValue", 0, "maxValue", 100),
                Map.of("key", "san", "label", "理智值", "initialValue", 80, "minValue", 0, "maxValue", 100)
        ));
        rpgSchema.put("statusTags", List.of("星象共鸣", "清醒"));
        rpgSchema.put("initialItems", List.of("黄铜星盘", "银质钥匙"));
        rpgSchema.put("triggerRules", List.of(
                Map.of(
                        "id", "rule_san_30",
                        "name", "理智警戒",
                        "enabled", true,
                        "triggerMode", "DYNAMIC",
                        "condition", Map.of(
                                "type", "STAT_COMPARE",
                                "statKey", "san",
                                "operator", "<=",
                                "targetValue", 30
                        ),
                        "milestoneTitle", "星界低语侵蚀",
                        "hiddenPersonaInjection", "你开始听见星辰深处的低语，语气变得紧绷而神秘。"
                ),
                Map.of(
                        "id", "rule_item_key",
                        "name", "解锁星门",
                        "enabled", true,
                        "triggerMode", "ONCE",
                        "condition", Map.of(
                                "type", "ITEM_HAS",
                                "tagOrItem", "银质钥匙"
                        ),
                        "milestoneTitle", "隐秘观测室已开启",
                        "hiddenPersonaInjection", "星门钥匙产生共鸣，你向旅人揭示了失落的星图。"
                )
        ));

        Map<String, Object> card = new LinkedHashMap<>();
        card.put("name", "星界占卜师·阿斯特拉");
        card.put("description", "守望废弃天文台的神秘占卜师");
        card.put("personality", "敏锐、优雅且带着淡淡的宿命感");
        card.put("scenario", "午夜时分的玻璃穹顶观测台");
        card.put("firstMessage", "「星轨偏离了半寸……看来你正是预言中的变量。」");
        card.put("exampleDialogue", "<START>\n{{user}}: 你看到了什么？\n{{char}}: *转动星盘* \"命运的余烬。\"");
        card.put("systemPrompt", "以第二人称动作描写与古雅对白回应旅人。");
        card.put("avatarUrl", avatarUrl);
        card.put("emotionSprites", Map.of(
                "happy", "/uploads/sprites/astra-happy.png",
                "shy", "/uploads/sprites/astra-shy.png",
                "sad", "/uploads/sprites/astra-sad.png"
        ));
        card.put("rpgSchema", rpgSchema);
        card.put("defaultWorldbookId", null);
        card.put("tags", List.of("跑团", "星象", "奇幻"));
        return card;
    }

    private void assertLosslessCardEquality(JsonNode expected, JsonNode actual) {
        assertThat(actual.path("name").asText()).isEqualTo(expected.path("name").asText());
        assertThat(actual.path("description").asText()).isEqualTo(expected.path("description").asText());
        assertThat(actual.path("personality").asText()).isEqualTo(expected.path("personality").asText());
        assertThat(actual.path("scenario").asText()).isEqualTo(expected.path("scenario").asText());
        assertThat(actual.path("firstMessage").asText()).isEqualTo(expected.path("firstMessage").asText());
        assertThat(actual.path("exampleDialogue").asText()).isEqualTo(expected.path("exampleDialogue").asText());
        assertThat(actual.path("systemPrompt").asText()).isEqualTo(expected.path("systemPrompt").asText());
        assertThat(actual.path("defaultWorldbookId")).isEqualTo(expected.path("defaultWorldbookId"));
        assertThat(actual.path("tags")).isEqualTo(expected.path("tags"));
        assertThat(actual.path("emotionSprites")).isEqualTo(expected.path("emotionSprites"));
        assertThat(actual.path("rpgSchema")).isEqualTo(expected.path("rpgSchema"));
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

    private String extractCharaTextChunk(byte[] bytes) {
        int offset = PNG_SIGNATURE.length;
        while (offset + 8 <= bytes.length) {
            int length = ((bytes[offset] & 0xFF) << 24)
                    | ((bytes[offset + 1] & 0xFF) << 16)
                    | ((bytes[offset + 2] & 0xFF) << 8)
                    | (bytes[offset + 3] & 0xFF);
            String type = new String(bytes, offset + 4, 4, StandardCharsets.ISO_8859_1);
            int dataOffset = offset + 8;
            if ("tEXt".equals(type)) {
                int end = dataOffset + length;
                for (int i = dataOffset; i < end; i++) {
                    if (bytes[i] == 0x00) {
                        String keyword = new String(bytes, dataOffset, i - dataOffset, StandardCharsets.ISO_8859_1);
                        if ("chara".equals(keyword)) {
                            String b64 = new String(bytes, i + 1, end - (i + 1), StandardCharsets.ISO_8859_1);
                            return new String(Base64.getMimeDecoder().decode(b64), StandardCharsets.UTF_8);
                        }
                        break;
                    }
                }
            }
            offset = dataOffset + length + 4;
            if ("IEND".equals(type)) {
                break;
            }
        }
        return null;
    }

    private byte[] buildPngWithCharaText(String rawPayload) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        // Copy SAMPLE_PNG up to IEND (last 12 bytes)
        out.write(SAMPLE_PNG, 0, SAMPLE_PNG.length - 12);

        byte[] keyword = "chara".getBytes(StandardCharsets.ISO_8859_1);
        byte[] payloadBytes = rawPayload.getBytes(StandardCharsets.ISO_8859_1);
        byte[] data = new byte[keyword.length + 1 + payloadBytes.length];
        System.arraycopy(keyword, 0, data, 0, keyword.length);
        data[keyword.length] = 0x00;
        System.arraycopy(payloadBytes, 0, data, keyword.length + 1, payloadBytes.length);

        byte[] type = "tEXt".getBytes(StandardCharsets.ISO_8859_1);
        CRC32 crc = new CRC32();
        crc.update(type);
        crc.update(data);
        int crcVal = (int) crc.getValue();

        out.write((data.length >>> 24) & 0xFF);
        out.write((data.length >>> 16) & 0xFF);
        out.write((data.length >>> 8) & 0xFF);
        out.write(data.length & 0xFF);
        out.write(type);
        out.write(data);
        out.write((crcVal >>> 24) & 0xFF);
        out.write((crcVal >>> 16) & 0xFF);
        out.write((crcVal >>> 8) & 0xFF);
        out.write(crcVal & 0xFF);

        // Append IEND
        out.write(SAMPLE_PNG, SAMPLE_PNG.length - 12, 12);
        return out.toByteArray();
    }
}
