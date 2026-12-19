package com.chronicle.tavern;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ModelConfigIntegrationTest extends AbstractIntegrationTest {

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
    void emptyModelListAndNoConfiguredModelReturnsHelpfulBadRequest() throws Exception {
        TestUserSession user = registerUser("empty_model_user", "pass1234", "酒馆旅人");

        // Fresh user starts with an empty model list (no virtual built-in mock model)
        mockMvc.perform(get("/api/models")
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));

        // Calling gateway endpoints without any configured model returns 400 + MODEL_NOT_CONFIGURED
        mockMvc.perform(post("/api/gateway/chat/stream")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "messages", List.of(Map.of("role", "user", "content", "你好"))
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("MODEL_NOT_CONFIGURED"));

        mockMvc.perform(post("/api/gateway/workshop/draft")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "prompt", "银月森林的流浪魔药师"
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("MODEL_NOT_CONFIGURED"));

        mockMvc.perform(post("/api/workshop/generate")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "idea", "银月森林的流浪魔药师"
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("MODEL_NOT_CONFIGURED"));

        // Creating a chat session without any configured model also returns 400 + MODEL_NOT_CONFIGURED
        MvcResult cardRes = mockMvc.perform(post("/api/characters")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "测试旅伴",
                                "description", "测试简介"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        Long cardId = objectMapper.readTree(cardRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("id").asLong();

        mockMvc.perform(post("/api/chat/sessions")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "characterCardId", cardId
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("MODEL_NOT_CONFIGURED"));

        // Creating first model via built-in preset automatically resolves baseUrl, auto-names, sets default
        MvcResult createRes = mockMvc.perform(post("/api/models")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "providerKey", "deepseek",
                                "apiKey", "sk-first-model-12345678",
                                "modelName", "deepseek-chat",
                                "isDefault", false
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.providerKey").value("deepseek"))
                .andExpect(jsonPath("$.data.providerLabel").value("DeepSeek"))
                .andExpect(jsonPath("$.data.baseUrl").value("https://api.deepseek.com/v1"))
                .andExpect(jsonPath("$.data.name").value("DeepSeek · deepseek-chat"))
                .andExpect(jsonPath("$.data.isDefault").value(true))
                .andExpect(jsonPath("$.data.samplingParams").doesNotExist())
                .andReturn();
        Long firstId = objectMapper.readTree(createRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("id").asLong();

        mockMvc.perform(delete("/api/models/{id}", firstId)
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/models")
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    void providerPresetsResolutionSchemaCleanupAndDraftProbe() throws Exception {
        TestUserSession user = registerUser("preset_user", "pass1234", "厂商预设测试员");

        // 1. Verify DB schema has removed sampling_params_json and chat_session.model_config_id
        Integer samplingColCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'model_config' AND COLUMN_NAME = 'sampling_params_json'",
                Integer.class
        );
        Integer sessionModelColCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'chat_session' AND COLUMN_NAME = 'model_config_id'",
                Integer.class
        );
        assertThat(samplingColCount).isZero();
        assertThat(sessionModelColCount).isZero();

        // 2. GET /api/models/presets returns common providers + custom at end
        mockMvc.perform(get("/api/models/presets")
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(6))
                .andExpect(jsonPath("$.data[0].providerKey").value("deepseek"))
                .andExpect(jsonPath("$.data[0].baseUrl").value("https://api.deepseek.com/v1"))
                .andExpect(jsonPath("$.data[0].recommendedModels.length()").value(2))
                .andExpect(jsonPath("$.data[1].providerKey").value("openai"))
                .andExpect(jsonPath("$.data[2].providerKey").value("siliconflow"))
                .andExpect(jsonPath("$.data[3].providerKey").value("zhipu"))
                .andExpect(jsonPath("$.data[4].providerKey").value("moonshot"))
                .andExpect(jsonPath("$.data[5].providerKey").value("custom"))
                .andExpect(jsonPath("$.data[5].custom").value(true));

        // 3. Built-in preset ignores arbitrary baseUrl and always binds official preset endpoint
        mockMvc.perform(post("/api/models")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "providerKey", "openai",
                                "baseUrl", "https://malicious.override.invalid/v1",
                                "apiKey", "sk-openai-official-12345678",
                                "modelName", "gpt-4o-mini"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.providerKey").value("openai"))
                .andExpect(jsonPath("$.data.baseUrl").value("https://api.openai.com/v1"))
                .andExpect(jsonPath("$.data.name").value("OpenAI · gpt-4o-mini"))
                .andExpect(jsonPath("$.data.samplingParams").doesNotExist());

        // 4. Unknown providerKey rejected with 400
        mockMvc.perform(post("/api/models")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "providerKey", "unknown_vendor",
                                "apiKey", "sk-12345678",
                                "modelName", "some-model"
                        ))))
                .andExpect(status().isBadRequest());

        // 5. Custom provider requires valid baseUrl
        mockMvc.perform(post("/api/models")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "providerKey", "custom",
                                "baseUrl", "",
                                "apiKey", "sk-12345678",
                                "modelName", "qwen2.5:7b"
                        ))))
                .andExpect(status().isBadRequest());

        // 6. Draft probe endpoint (POST /api/models/probe) tests WireMock without persisting
        WireMockServer wm = startWireMock();
        String apiKey = "sk-draft-probe-987654321";
        wm.stubFor(WireMock.get(WireMock.urlEqualTo("/v1/models"))
                .withHeader("Authorization", WireMock.equalTo("Bearer " + apiKey))
                .willReturn(WireMock.aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"data\":[{\"id\":\"qwen2.5:7b\"}]}")));

        mockMvc.perform(post("/api/models/probe")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "providerKey", "custom",
                                "baseUrl", wm.baseUrl() + "/v1",
                                "apiKey", apiKey,
                                "modelName", "qwen2.5:7b"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.success").value(true))
                .andExpect(jsonPath("$.data.httpStatus").value(200))
                .andExpect(jsonPath("$.data.errorType").value("NONE"));

        // Draft probe rejects SSRF metadata host with INVALID_URL
        mockMvc.perform(post("/api/models/probe")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "providerKey", "custom",
                                "baseUrl", "http://169.254.169.254/latest/meta-data",
                                "apiKey", apiKey,
                                "modelName", "qwen2.5:7b"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.success").value(false))
                .andExpect(jsonPath("$.data.errorType").value("INVALID_URL"));

        // Confirm draft probe did not create extra rows (only the OpenAI one exists)
        mockMvc.perform(get("/api/models")
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));
    }

    @Test
    void multiModelCrudAesGcmEncryptionNonDisclosureAndDefaultInvariants() throws Exception {
        TestUserSession user = registerUser("crypto_user", "pass1234", "加密测试员");
        String rawKey = "sk-chronicle-secret-1234567890abcd";

        // Create Model A with rawKey (isDefault = true)
        MvcResult createARes = mockMvc.perform(post("/api/models")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "providerKey", "custom",
                                "name", "主战 OpenAI",
                                "baseUrl", "https://api.example.com/v1",
                                "apiKey", rawKey,
                                "modelName", "gpt-4o-mini",
                                "isDefault", true
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.name").value("主战 OpenAI"))
                .andExpect(jsonPath("$.data.providerKey").value("custom"))
                .andExpect(jsonPath("$.data.apiKeyMasked").value("sk-c****abcd"))
                .andExpect(jsonPath("$.data.hasApiKey").value(true))
                .andExpect(jsonPath("$.data.isDefault").value(true))
                .andExpect(jsonPath("$.data.samplingParams").doesNotExist())
                .andReturn();

        String createABody = createARes.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertNoSecretDisclosure(createABody, rawKey);
        Long modelAId = objectMapper.readTree(createABody).path("data").path("id").asLong();

        // Create Model B with the EXACT SAME rawKey -> must produce distinct AES-GCM ciphertext
        MvcResult createBRes = mockMvc.perform(post("/api/models")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "备用 DeepSeek",
                                "baseUrl", "https://backup.example.com/v1",
                                "apiKey", rawKey,
                                "modelName", "deepseek-chat",
                                "isDefault", false
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.apiKeyMasked").value("sk-c****abcd"))
                .andExpect(jsonPath("$.data.isDefault").value(false))
                .andReturn();

        String createBBody = createBRes.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertNoSecretDisclosure(createBBody, rawKey);
        Long modelBId = objectMapper.readTree(createBBody).path("data").path("id").asLong();

        // Verify AES-GCM ciphertext format & distinctness in DB
        String cipherA = jdbcTemplate.queryForObject(
                "SELECT api_key_cipher FROM model_config WHERE id = ?", String.class, modelAId);
        String cipherB = jdbcTemplate.queryForObject(
                "SELECT api_key_cipher FROM model_config WHERE id = ?", String.class, modelBId);
        assertThat(cipherA).startsWith("v1:");
        assertThat(cipherA.split(":")).hasSize(3);
        assertThat(cipherA).doesNotContain(rawKey);
        assertThat(cipherB).startsWith("v1:");
        assertThat(cipherB.split(":")).hasSize(3);
        assertThat(cipherB).doesNotContain(rawKey);
        assertThat(cipherA).isNotEqualTo(cipherB);

        // Verify GET /api/models and GET /api/models/{id} never expose plaintext or cipher
        MvcResult listRes = mockMvc.perform(get("/api/models")
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].id").value(modelAId))
                .andExpect(jsonPath("$.data[0].isDefault").value(true))
                .andReturn();
        assertNoSecretDisclosure(listRes.getResponse().getContentAsString(StandardCharsets.UTF_8), rawKey);

        MvcResult getOneRes = mockMvc.perform(get("/api/models/{id}", modelAId)
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(modelAId))
                .andReturn();
        assertNoSecretDisclosure(getOneRes.getResponse().getContentAsString(StandardCharsets.UTF_8), rawKey);

        // PUT with blank apiKey preserves existing cipher & mask
        Map<String, Object> keepKeyUpdate = new LinkedHashMap<>();
        keepKeyUpdate.put("providerKey", "custom");
        keepKeyUpdate.put("name", "主战 OpenAI Pro");
        keepKeyUpdate.put("baseUrl", "https://api.example.com/v1");
        keepKeyUpdate.put("apiKey", "   ");
        keepKeyUpdate.put("modelName", "gpt-4o");

        MvcResult keepKeyRes = mockMvc.perform(put("/api/models/{id}", modelAId)
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(keepKeyUpdate)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("主战 OpenAI Pro"))
                .andExpect(jsonPath("$.data.modelName").value("gpt-4o"))
                .andExpect(jsonPath("$.data.apiKeyMasked").value("sk-c****abcd"))
                .andExpect(jsonPath("$.data.isDefault").value(true))
                .andReturn();
        assertNoSecretDisclosure(keepKeyRes.getResponse().getContentAsString(StandardCharsets.UTF_8), rawKey);

        String cipherAAfterBlankPut = jdbcTemplate.queryForObject(
                "SELECT api_key_cipher FROM model_config WHERE id = ?", String.class, modelAId);
        assertThat(cipherAAfterBlankPut).isEqualTo(cipherA);

        // PUT with new apiKey rotates cipher & updates mask
        String newKey = "sk-rotated-key-99887766wxyz";
        Map<String, Object> rotateKeyUpdate = new LinkedHashMap<>();
        rotateKeyUpdate.put("name", "主战 OpenAI Rotated");
        rotateKeyUpdate.put("baseUrl", "https://api.example.com/v1");
        rotateKeyUpdate.put("apiKey", newKey);
        rotateKeyUpdate.put("modelName", "gpt-4o");

        MvcResult rotateRes = mockMvc.perform(put("/api/models/{id}", modelAId)
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(rotateKeyUpdate)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.apiKeyMasked").value("sk-r****wxyz"))
                .andReturn();
        assertNoSecretDisclosure(rotateRes.getResponse().getContentAsString(StandardCharsets.UTF_8), newKey);

        String cipherAAfterRotate = jdbcTemplate.queryForObject(
                "SELECT api_key_cipher FROM model_config WHERE id = ?", String.class, modelAId);
        assertThat(cipherAAfterRotate).startsWith("v1:").isNotEqualTo(cipherA);

        // PUT with isDefault=false on current default auto-promotes another config (Model B)
        Map<String, Object> clearDefaultUpdate = new LinkedHashMap<>();
        clearDefaultUpdate.put("name", "主战 OpenAI Rotated");
        clearDefaultUpdate.put("baseUrl", "https://api.example.com/v1");
        clearDefaultUpdate.put("modelName", "gpt-4o");
        clearDefaultUpdate.put("isDefault", false);

        mockMvc.perform(put("/api/models/{id}", modelAId)
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(clearDefaultUpdate)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isDefault").value(false));

        mockMvc.perform(get("/api/models/{id}", modelBId)
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isDefault").value(true));

        // PATCH /{id}/default switches default back to Model A, then back to Model B
        MvcResult patchDefaultRes = mockMvc.perform(patch("/api/models/{id}/default", modelBId)
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(modelBId))
                .andExpect(jsonPath("$.data.isDefault").value(true))
                .andReturn();
        assertNoSecretDisclosure(patchDefaultRes.getResponse().getContentAsString(StandardCharsets.UTF_8), rawKey);

        // DELETE default Model B -> auto-promotes Model A back to default
        mockMvc.perform(delete("/api/models/{id}", modelBId)
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/models/{id}", modelAId)
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isDefault").value(true));

        // Validation: invalid URL scheme & metadata IP rejected with 400
        mockMvc.perform(post("/api/models")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Bad Scheme",
                                "baseUrl", "ftp://example.com/v1",
                                "apiKey", "sk-12345",
                                "modelName", "gpt-4o"
                        ))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/models")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Blocked SSRF",
                                "baseUrl", "http://169.254.169.254/latest/meta-data",
                                "apiKey", "sk-12345",
                                "modelName", "gpt-4o"
                        ))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsSsrfIpv6LinkLocalZoneIdAndUserInfoBaseUrls() throws Exception {
        TestUserSession user = registerUser("ssrf_guard_user", "pass1234", "安全测试员");

        List<String> rejectedUrls = List.of(
                "http://[fe80::1%25en0]:9/v1",
                "http://[fe80::1]/v1",
                "http://user:pass@localhost:8080/v1"
        );

        for (String baseUrl : rejectedUrls) {
            mockMvc.perform(post("/api/models")
                            .header("Authorization", user.bearerHeader())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "name", "Blocked SSRF URL",
                                    "baseUrl", baseUrl,
                                    "apiKey", "sk-12345",
                                    "modelName", "gpt-4o"
                            ))))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    void crossUserOwnershipAndMissingIdChecksAcrossAllModelAndGatewayEndpoints() throws Exception {
        TestUserSession alice = registerUser("model_alice", "pass1234", "爱丽丝");
        TestUserSession bob = registerUser("model_bob", "pass1234", "鲍勃");

        MvcResult created = mockMvc.perform(post("/api/models")
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "爱丽丝私有模型",
                                "baseUrl", "https://api.example.com/v1",
                                "apiKey", "sk-alice-private-key-9999",
                                "modelName", "gpt-4o"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        Long aliceModelId = objectMapper.readTree(created.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("id").asLong();
        long missingId = 9999999L;

        // 403 Forbidden for Bob across CRUD, default, test, and gateway endpoints
        mockMvc.perform(get("/api/models/{id}", aliceModelId)
                        .header("Authorization", bob.bearerHeader()))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/models/{id}", aliceModelId)
                        .header("Authorization", bob.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "篡改",
                                "baseUrl", "https://evil.example.com/v1",
                                "modelName", "gpt-4o"
                        ))))
                .andExpect(status().isForbidden());

        mockMvc.perform(patch("/api/models/{id}/default", aliceModelId)
                        .header("Authorization", bob.bearerHeader()))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/models/{id}/default", aliceModelId)
                        .header("Authorization", bob.bearerHeader()))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/models/{id}", aliceModelId)
                        .header("Authorization", bob.bearerHeader()))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/models/{id}/test", aliceModelId)
                        .header("Authorization", bob.bearerHeader()))
                .andExpect(status().isForbidden());

        // Bob has no model configured; gateway endpoints always resolve Bob's own default model (never Alice's)
        mockMvc.perform(post("/api/gateway/chat/stream")
                        .header("Authorization", bob.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "messages", List.of(Map.of("role", "user", "content", "hello"))
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("MODEL_NOT_CONFIGURED"));

        mockMvc.perform(post("/api/gateway/workshop/draft")
                        .header("Authorization", bob.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "prompt", "窃取模型"
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("MODEL_NOT_CONFIGURED"));

        // 404 Not Found for missing model ID across CRUD, default, and test endpoints
        mockMvc.perform(get("/api/models/{id}", missingId)
                        .header("Authorization", alice.bearerHeader()))
                .andExpect(status().isNotFound());

        mockMvc.perform(put("/api/models/{id}", missingId)
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "不存在",
                                "baseUrl", "https://api.example.com/v1",
                                "modelName", "gpt-4o"
                        ))))
                .andExpect(status().isNotFound());

        mockMvc.perform(patch("/api/models/{id}/default", missingId)
                        .header("Authorization", alice.bearerHeader()))
                .andExpect(status().isNotFound());

        mockMvc.perform(delete("/api/models/{id}", missingId)
                        .header("Authorization", alice.bearerHeader()))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/models/{id}/test", missingId)
                        .header("Authorization", alice.bearerHeader()))
                .andExpect(status().isNotFound());
    }

    @Test
    void connectivityProbeCoversAllWireMockPaths() throws Exception {
        TestUserSession user = registerUser("probe_user", "pass1234", "探活测试");
        WireMockServer wm = startWireMock();
        String baseUrl = wm.baseUrl() + "/v1";
        String apiKey = "sk-probe-wiremock-1234567890";

        // Create WireMock-backed model config
        MvcResult createRes = mockMvc.perform(post("/api/models")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "WireMock 模型",
                                "baseUrl", baseUrl,
                                "apiKey", apiKey,
                                "modelName", "gpt-wiremock"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        Long wmModelId = objectMapper.readTree(createRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("id").asLong();

        // 2. WireMock 200 /v1/models success + elapsedMs
        wm.stubFor(WireMock.get(WireMock.urlEqualTo("/v1/models"))
                .withHeader("Authorization", WireMock.equalTo("Bearer " + apiKey))
                .willReturn(WireMock.aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"data\":[{\"id\":\"gpt-wiremock\"}]}")));

        mockMvc.perform(post("/api/models/{id}/test", wmModelId)
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.success").value(true))
                .andExpect(jsonPath("$.data.httpStatus").value(200))
                .andExpect(jsonPath("$.data.errorType").value("NONE"))
                .andExpect(jsonPath("$.data.elapsedMs").isNumber());

        wm.verify(1, WireMock.getRequestedFor(WireMock.urlEqualTo("/v1/models"))
                .withHeader("Authorization", WireMock.equalTo("Bearer " + apiKey)));

        // 3. WireMock 404 /v1/models + 200 /v1/chat/completions fallback success
        wm.resetAll();
        wm.stubFor(WireMock.get(WireMock.urlEqualTo("/v1/models"))
                .willReturn(WireMock.aResponse().withStatus(404)));
        wm.stubFor(WireMock.post(WireMock.urlEqualTo("/v1/chat/completions"))
                .withHeader("Authorization", WireMock.equalTo("Bearer " + apiKey))
                .willReturn(WireMock.aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"id\":\"chatcmpl-1\",\"choices\":[{\"message\":{\"content\":\"pong\"}}]}")));

        mockMvc.perform(post("/api/models/{id}/test", wmModelId)
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.success").value(true))
                .andExpect(jsonPath("$.data.httpStatus").value(200))
                .andExpect(jsonPath("$.data.errorType").value("NONE"));

        wm.verify(1, WireMock.postRequestedFor(WireMock.urlEqualTo("/v1/chat/completions"))
                .withHeader("Authorization", WireMock.equalTo("Bearer " + apiKey))
                .withRequestBody(WireMock.matchingJsonPath("$.model", WireMock.equalTo("gpt-wiremock")))
                .withRequestBody(WireMock.matchingJsonPath("$.max_tokens", WireMock.equalTo("1")))
                .withRequestBody(WireMock.matchingJsonPath("$.stream", WireMock.equalTo("false"))));

        // 4. 401 AUTH_ERROR
        wm.resetAll();
        wm.stubFor(WireMock.get(WireMock.urlEqualTo("/v1/models"))
                .willReturn(WireMock.aResponse().withStatus(401).withBody("{\"error\":\"invalid_api_key\"}")));

        mockMvc.perform(post("/api/models/{id}/test", wmModelId)
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.success").value(false))
                .andExpect(jsonPath("$.data.httpStatus").value(401))
                .andExpect(jsonPath("$.data.errorType").value("AUTH_ERROR"));

        // 5. 500 UPSTREAM_ERROR
        wm.resetAll();
        wm.stubFor(WireMock.get(WireMock.urlEqualTo("/v1/models"))
                .willReturn(WireMock.aResponse().withStatus(500).withBody("Internal Server Error")));

        mockMvc.perform(post("/api/models/{id}/test", wmModelId)
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.success").value(false))
                .andExpect(jsonPath("$.data.httpStatus").value(500))
                .andExpect(jsonPath("$.data.errorType").value("UPSTREAM_ERROR"));

        // 6. Slow delay TIMEOUT (application-test.yml probe-timeout-ms = 1500)
        wm.resetAll();
        wm.stubFor(WireMock.get(WireMock.urlEqualTo("/v1/models"))
                .willReturn(WireMock.aResponse()
                        .withFixedDelay(2500)
                        .withStatus(200)
                        .withBody("{}")));

        mockMvc.perform(post("/api/models/{id}/test", wmModelId)
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.success").value(false))
                .andExpect(jsonPath("$.data.errorType").value("TIMEOUT"));

        // 7. Unreachable port NETWORK_ERROR
        int unusedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            unusedPort = socket.getLocalPort();
        }
        MvcResult unreachableRes = mockMvc.perform(post("/api/models")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "不可达端口模型",
                                "baseUrl", "http://127.0.0.1:" + unusedPort + "/v1",
                                "apiKey", apiKey,
                                "modelName", "gpt-offline"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        Long unreachableId = objectMapper.readTree(unreachableRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("id").asLong();

        mockMvc.perform(post("/api/models/{id}/test", unreachableId)
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.success").value(false))
                .andExpect(jsonPath("$.data.errorType").value("NETWORK_ERROR"));
    }

    @Test
    void unifiedGatewaySupportsWireMockSplitMarkerSseAndWorkshopDraft() throws Exception {
        TestUserSession user = registerUser("gateway_user", "pass1234", "网关旅人");

        // 1. WireMock OpenAI-compatible SSE stream with RPG markers split across delta boundaries
        WireMockServer wm = startWireMock();
        String apiKey = "sk-wiremock-gateway-key-778899";
        mockMvc.perform(post("/api/models")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "providerKey", "custom",
                                "name", "WireMock Gateway",
                                "baseUrl", wm.baseUrl() + "/v1",
                                "apiKey", apiKey,
                                "modelName", "gpt-4o-stub"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.samplingParams").doesNotExist());

        // Split <!--RPG_STATE_START--> and <!--RPG_STATE_END--> across multiple SSE delta chunks
        String wiremockSse = buildOpenAiSseBody(List.of(
                "夜雨敲打着",
                "酒馆的彩色玻璃窗。",
                "<!--RPG_",
                "STATE_START-->\n{\"statChanges\":{\"affection\":10},",
                "\"addTags\":[\"信赖升温\"],\"emotion\":\"happy\"}\n<!--RPG_STATE_",
                "END-->"
        ));

        wm.stubFor(WireMock.post(WireMock.urlEqualTo("/v1/chat/completions"))
                .withHeader("Authorization", WireMock.equalTo("Bearer " + apiKey))
                .withRequestBody(WireMock.matchingJsonPath("$.stream", WireMock.equalTo("true")))
                .willReturn(WireMock.aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "text/event-stream; charset=UTF-8")
                        .withBody(wiremockSse)));

        MvcResult wmAsync = mockMvc.perform(post("/api/gateway/chat/stream")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "characterName", "艾琳",
                                "messages", List.of(Map.of("role", "user", "content", "今晚雨好大"))
                        ))))
                .andExpect(request().asyncStarted())
                .andReturn();
        wmAsync.getAsyncResult(10_000);

        MvcResult wmSseResult = mockMvc.perform(asyncDispatch(wmAsync))
                .andExpect(status().isOk())
                .andReturn();

        List<SseEventRecord> wmEvents = parseSseEvents(wmSseResult.getResponse().getContentAsString(StandardCharsets.UTF_8));
        List<SseEventRecord> wmChunks = wmEvents.stream().filter(e -> "chunk".equals(e.name())).toList();
        List<SseEventRecord> wmRpgStates = wmEvents.stream().filter(e -> "rpg_state".equals(e.name())).toList();
        List<SseEventRecord> wmDones = wmEvents.stream().filter(e -> "done".equals(e.name())).toList();

        StringBuilder wmProse = new StringBuilder();
        for (SseEventRecord chunk : wmChunks) {
            String text = objectMapper.readTree(chunk.data()).path("content").asText();
            assertThat(text).doesNotContain("<!--RPG_");
            assertThat(text).doesNotContain("STATE_START");
            assertThat(text).doesNotContain("STATE_END");
            wmProse.append(text);
        }
        assertThat(wmProse.toString()).isEqualTo("夜雨敲打着酒馆的彩色玻璃窗。");

        assertThat(wmRpgStates).hasSize(1);
        JsonNode wmRpgPayload = objectMapper.readTree(wmRpgStates.get(0).data());
        assertThat(wmRpgPayload.path("rpgDelta").path("statChanges").path("affection").asInt()).isEqualTo(10);
        assertThat(wmRpgPayload.path("rpgDelta").path("emotion").asText()).isEqualTo("happy");
        assertThat(wmRpgPayload.path("rpgDelta").path("addTags").get(0).asText()).isEqualTo("信赖升温");
        assertThat(wmRpgPayload.path("rawBlock").asText())
                .contains("<!--RPG_STATE_START-->")
                .contains("<!--RPG_STATE_END-->");
        assertThat(wmDones).hasSize(1);

        // Verify fixed server-side default sampling params are sent to upstream LLM
        wm.verify(1, WireMock.postRequestedFor(WireMock.urlEqualTo("/v1/chat/completions"))
                .withHeader("Authorization", WireMock.equalTo("Bearer " + apiKey))
                .withRequestBody(WireMock.matchingJsonPath("$.model", WireMock.equalTo("gpt-4o-stub")))
                .withRequestBody(WireMock.matchingJsonPath("$.stream", WireMock.equalTo("true")))
                .withRequestBody(WireMock.matchingJsonPath("$.temperature", WireMock.equalTo("0.7")))
                .withRequestBody(WireMock.matchingJsonPath("$.top_p", WireMock.equalTo("0.9")))
                .withRequestBody(WireMock.matchingJsonPath("$.max_tokens", WireMock.equalTo("2048"))));

        // 4. WireMock Workshop Draft verifying Authorization: Bearer <decryptedKey>
        wm.resetAll();
        String draftJsonContent = objectMapper.writeValueAsString(Map.of(
                "characterCard", Map.of(
                        "name", "赛博夜行者·V",
                        "description", "穿行于霓虹雨巷的情报掮客",
                        "tags", List.of("赛博朋克", "悬疑")
                ),
                "worldbook", Map.of(
                        "title", "新港城暗网",
                        "entries", List.of(Map.of(
                                "title", "神经义体法则",
                                "triggerMode", "CONSTANT",
                                "content", "所有义体都需要定期校准。"
                        ))
                )
        ));
        String openAiDraftResponse = objectMapper.writeValueAsString(Map.of(
                "id", "chatcmpl-draft",
                "choices", List.of(Map.of(
                        "message", Map.of("role", "assistant", "content", draftJsonContent)
                ))
        ));

        wm.stubFor(WireMock.post(WireMock.urlEqualTo("/v1/chat/completions"))
                .withHeader("Authorization", WireMock.equalTo("Bearer " + apiKey))
                .withRequestBody(WireMock.matchingJsonPath("$.stream", WireMock.equalTo("false")))
                .willReturn(WireMock.aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(openAiDraftResponse)));

        mockMvc.perform(post("/api/gateway/workshop/draft")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "prompt", "赛博朋克情报掮客",
                                "tags", List.of("赛博朋克"),
                                "styleHint", "冷峻硬核"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.characterCard.name").value("赛博夜行者·V"))
                .andExpect(jsonPath("$.data.worldbook.title").value("新港城暗网"))
                .andExpect(jsonPath("$.data.worldbook.entries[0].title").value("神经义体法则"));

        wm.verify(1, WireMock.postRequestedFor(WireMock.urlEqualTo("/v1/chat/completions"))
                .withHeader("Authorization", WireMock.equalTo("Bearer " + apiKey))
                .withRequestBody(WireMock.matchingJsonPath("$.response_format.type", WireMock.equalTo("json_object")))
                .withRequestBody(WireMock.matchingJsonPath("$.stream", WireMock.equalTo("false")))
                .withRequestBody(WireMock.matchingJsonPath("$.temperature", WireMock.equalTo("0.7")))
                .withRequestBody(WireMock.matchingJsonPath("$.top_p", WireMock.equalTo("0.9")))
                .withRequestBody(WireMock.matchingJsonPath("$.max_tokens", WireMock.equalTo("2048"))));
    }

    private void assertNoSecretDisclosure(String responseBody, String plaintextKey) {
        assertThat(responseBody).doesNotContain(plaintextKey);
        assertThat(responseBody).doesNotContain("\"apiKey\"");
        assertThat(responseBody).doesNotContain("apiKeyCipher");
    }

    private String buildOpenAiSseBody(List<String> deltas) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (String delta : deltas) {
            String lineJson = objectMapper.writeValueAsString(Map.of(
                    "choices", List.of(Map.of("delta", Map.of("content", delta)))
            ));
            sb.append("data: ").append(lineJson).append("\n\n");
        }
        sb.append("data: [DONE]\n\n");
        return sb.toString();
    }

    private List<SseEventRecord> parseSseEvents(String body) {
        List<SseEventRecord> events = new ArrayList<>();
        String normalized = body.replace("\r\n", "\n");
        String[] blocks = normalized.split("\n\n");
        for (String block : blocks) {
            if (block.isBlank()) {
                continue;
            }
            String eventName = null;
            StringBuilder data = new StringBuilder();
            for (String line : block.split("\n")) {
                if (line.startsWith("event:")) {
                    eventName = line.substring("event:".length()).trim();
                } else if (line.startsWith("data:")) {
                    if (!data.isEmpty()) {
                        data.append("\n");
                    }
                    data.append(line.substring("data:".length()).trim());
                }
            }
            if (eventName != null || !data.isEmpty()) {
                events.add(new SseEventRecord(eventName != null ? eventName : "message", data.toString()));
            }
        }
        return events;
    }

    private record SseEventRecord(String name, String data) {
    }
}
