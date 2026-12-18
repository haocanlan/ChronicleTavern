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
    void builtinDemoMockProvisioningProtectionAndUpdatePreservation() throws Exception {
        TestUserSession user = registerUser("mock_user", "pass1234", "酒馆旅人");

        // Lazy provisioning on first GET /api/models (idempotent)
        MvcResult firstList = mockMvc.perform(get("/api/models")
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].isBuiltinMock").value(true))
                .andExpect(jsonPath("$.data[0].isDefault").value(true))
                .andExpect(jsonPath("$.data[0].apiKeyMasked").value("内置免 Key"))
                .andExpect(jsonPath("$.data[0].hasApiKey").value(false))
                .andExpect(jsonPath("$.data[0].baseUrl").value("mock://chronicle-tavern/v1"))
                .andExpect(jsonPath("$.data[0].modelName").value("chronicle-demo-mock-v1"))
                .andReturn();

        Long mockId = objectMapper.readTree(firstList.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").get(0).path("id").asLong();

        // Calling GET /api/models again does not duplicate Demo Mock
        mockMvc.perform(get("/api/models")
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(mockId));

        // Built-in Demo Mock cannot be deleted (400)
        mockMvc.perform(delete("/api/models/{id}", mockId)
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isBadRequest());

        // Built-in Demo Mock update allows name & samplingParams while preserving mock constants
        Map<String, Object> updateMockBody = new LinkedHashMap<>();
        updateMockBody.put("name", "我的演示网关");
        updateMockBody.put("baseUrl", "https://attacker.example.com/v1");
        updateMockBody.put("apiKey", "sk-should-be-ignored");
        updateMockBody.put("modelName", "gpt-hacked");
        updateMockBody.put("samplingParams", Map.of(
                "temperature", 0.55,
                "topP", 0.85,
                "maxTokens", 1024
        ));
        updateMockBody.put("isDefault", false); // Only 1 config -> remains default

        MvcResult updateRes = mockMvc.perform(put("/api/models/{id}", mockId)
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateMockBody)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("我的演示网关"))
                .andExpect(jsonPath("$.data.isBuiltinMock").value(true))
                .andExpect(jsonPath("$.data.isDefault").value(true))
                .andExpect(jsonPath("$.data.baseUrl").value("mock://chronicle-tavern/v1"))
                .andExpect(jsonPath("$.data.modelName").value("chronicle-demo-mock-v1"))
                .andExpect(jsonPath("$.data.apiKeyMasked").value("内置免 Key"))
                .andExpect(jsonPath("$.data.hasApiKey").value(false))
                .andExpect(jsonPath("$.data.samplingParams.temperature").value(0.55))
                .andExpect(jsonPath("$.data.samplingParams.topP").value(0.85))
                .andExpect(jsonPath("$.data.samplingParams.maxTokens").value(1024))
                .andReturn();

        assertNoSecretDisclosure(updateRes.getResponse().getContentAsString(StandardCharsets.UTF_8), "sk-should-be-ignored");

        String storedCipher = jdbcTemplate.queryForObject(
                "SELECT api_key_cipher FROM model_config WHERE id = ?",
                String.class,
                mockId
        );
        assertThat(storedCipher).isNull();
    }

    @Test
    void multiModelCrudAesGcmEncryptionNonDisclosureAndDefaultInvariants() throws Exception {
        TestUserSession user = registerUser("crypto_user", "pass1234", "加密测试员");
        String rawKey = "sk-chronicle-secret-1234567890abcd";

        // Trigger lazy Demo Mock first
        MvcResult initialList = mockMvc.perform(get("/api/models")
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andReturn();
        Long mockId = objectMapper.readTree(initialList.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").get(0).path("id").asLong();

        // Create Model A with rawKey (isDefault = true)
        MvcResult createARes = mockMvc.perform(post("/api/models")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "主战 OpenAI",
                                "baseUrl", "https://api.example.com/v1",
                                "apiKey", rawKey,
                                "modelName", "gpt-4o-mini",
                                "samplingParams", Map.of("temperature", 0.8),
                                "isDefault", true
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.name").value("主战 OpenAI"))
                .andExpect(jsonPath("$.data.apiKeyMasked").value("sk-c****abcd"))
                .andExpect(jsonPath("$.data.hasApiKey").value(true))
                .andExpect(jsonPath("$.data.isBuiltinMock").value(false))
                .andExpect(jsonPath("$.data.isDefault").value(true))
                .andExpect(jsonPath("$.data.samplingParams.temperature").value(0.8))
                .andExpect(jsonPath("$.data.samplingParams.topP").value(0.9))
                .andExpect(jsonPath("$.data.samplingParams.maxTokens").value(2048))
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
                .andExpect(jsonPath("$.data.length()").value(3))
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
        keepKeyUpdate.put("name", "主战 OpenAI Pro");
        keepKeyUpdate.put("baseUrl", "https://api.example.com/v1");
        keepKeyUpdate.put("apiKey", "   ");
        keepKeyUpdate.put("modelName", "gpt-4o");
        keepKeyUpdate.put("samplingParams", Map.of("temperature", 1.1, "maxTokens", 4096));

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

        // PUT with isDefault=false on current default auto-promotes another config (preferring builtin mock)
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

        mockMvc.perform(get("/api/models/{id}", mockId)
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isDefault").value(true));

        // PATCH /{id}/default switches default to Model B
        MvcResult patchDefaultRes = mockMvc.perform(patch("/api/models/{id}/default", modelBId)
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(modelBId))
                .andExpect(jsonPath("$.data.isDefault").value(true))
                .andReturn();
        assertNoSecretDisclosure(patchDefaultRes.getResponse().getContentAsString(StandardCharsets.UTF_8), rawKey);

        // DELETE default Model B -> auto-promotes Demo Mock back to default
        mockMvc.perform(delete("/api/models/{id}", modelBId)
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/models/{id}", mockId)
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

        mockMvc.perform(post("/api/gateway/chat/stream")
                        .header("Authorization", bob.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "modelConfigId", aliceModelId,
                                "messages", List.of(Map.of("role", "user", "content", "hello"))
                        ))))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/gateway/workshop/draft")
                        .header("Authorization", bob.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "modelConfigId", aliceModelId,
                                "prompt", "窃取模型"
                        ))))
                .andExpect(status().isForbidden());

        // 404 Not Found for missing model ID across CRUD, default, test, and gateway endpoints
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

        mockMvc.perform(post("/api/gateway/chat/stream")
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "modelConfigId", missingId,
                                "messages", List.of(Map.of("role", "user", "content", "hello"))
                        ))))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/gateway/workshop/draft")
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "modelConfigId", missingId,
                                "prompt", "不存在的模型"
                        ))))
                .andExpect(status().isNotFound());
    }

    @Test
    void connectivityProbeCoversDemoMockAndAllWireMockPaths() throws Exception {
        TestUserSession user = registerUser("probe_user", "pass1234", "探活测试");
        WireMockServer wm = startWireMock();
        String baseUrl = wm.baseUrl() + "/v1";
        String apiKey = "sk-probe-wiremock-1234567890";

        // 1. Demo Mock connectivity test
        MvcResult listRes = mockMvc.perform(get("/api/models")
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andReturn();
        Long mockId = objectMapper.readTree(listRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").get(0).path("id").asLong();

        mockMvc.perform(post("/api/models/{id}/test", mockId)
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.success").value(true))
                .andExpect(jsonPath("$.data.elapsedMs").value(0))
                .andExpect(jsonPath("$.data.httpStatus").value(200))
                .andExpect(jsonPath("$.data.errorType").value("DEMO_MOCK"));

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
    void unifiedGatewaySupportsDemoMockAndWireMockSplitMarkerSseAndWorkshopDraft() throws Exception {
        TestUserSession user = registerUser("gateway_user", "pass1234", "网关旅人");

        // 1. Demo Mock SSE stream (default model when modelConfigId is omitted)
        Map<String, Object> demoStreamReq = Map.of(
                "characterName", "琥珀酒馆老板娘",
                "messages", List.of(
                        Map.of("role", "system", "content", "你是酒馆老板娘"),
                        Map.of("role", "user", "content", "我给你带了一份礼物和约定")
                ),
                "rpgSchema", Map.of(
                        "enabled", true,
                        "mode", "ROMANCE",
                        "stats", List.of(Map.of(
                                "key", "affection",
                                "label", "好感度",
                                "initialValue", 55,
                                "minValue", 0,
                                "maxValue", 100
                        )),
                        "triggerRules", List.of(Map.of(
                                "id", "rule_aff_60",
                                "name", "好感破冰",
                                "enabled", true,
                                "triggerMode", "ONCE",
                                "condition", Map.of(
                                        "type", "STAT_COMPARE",
                                        "statKey", "affection",
                                        "operator", ">=",
                                        "targetValue", 60
                                ),
                                "milestoneTitle", "心防松动：微光下的坦白",
                                "hiddenPersonaInjection", "语气更加温柔亲昵"
                        ))
                )
        );

        MvcResult demoAsync = mockMvc.perform(post("/api/gateway/chat/stream")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(demoStreamReq)))
                .andExpect(request().asyncStarted())
                .andReturn();
        demoAsync.getAsyncResult(10_000);

        MvcResult demoSseResult = mockMvc.perform(asyncDispatch(demoAsync))
                .andExpect(status().isOk())
                .andReturn();

        List<SseEventRecord> demoEvents = parseSseEvents(demoSseResult.getResponse().getContentAsString(StandardCharsets.UTF_8));
        List<SseEventRecord> demoChunks = demoEvents.stream().filter(e -> "chunk".equals(e.name())).toList();
        List<SseEventRecord> demoRpgStates = demoEvents.stream().filter(e -> "rpg_state".equals(e.name())).toList();
        List<SseEventRecord> demoDones = demoEvents.stream().filter(e -> "done".equals(e.name())).toList();

        assertThat(demoChunks).hasSizeGreaterThanOrEqualTo(4);
        StringBuilder demoProse = new StringBuilder();
        for (SseEventRecord chunk : demoChunks) {
            JsonNode data = objectMapper.readTree(chunk.data());
            String content = data.path("content").asText();
            assertThat(content).doesNotContain("<!--RPG_STATE_START-->");
            assertThat(content).doesNotContain("<!--RPG_STATE_END-->");
            demoProse.append(content);
        }
        assertThat(demoProse.toString()).contains("琥珀酒馆老板娘");

        assertThat(demoRpgStates).hasSize(1);
        JsonNode demoRpgPayload = objectMapper.readTree(demoRpgStates.get(0).data());
        assertThat(demoRpgPayload.path("rpgDelta").path("statChanges").path("affection").asInt()).isEqualTo(5);
        assertThat(demoRpgPayload.path("rpgDelta").path("emotion").asText()).isEqualTo("shy");
        assertThat(demoRpgPayload.path("rpgDelta").path("addTags").get(0).asText()).isEqualTo("心意微动");
        assertThat(demoRpgPayload.path("rpgDelta").path("triggeredMilestones").get(0).path("milestoneTitle").asText())
                .isEqualTo("心防松动：微光下的坦白");
        assertThat(demoRpgPayload.path("rawBlock").asText())
                .contains("<!--RPG_STATE_START-->")
                .contains("<!--RPG_STATE_END-->");
        assertThat(demoDones).hasSize(1);

        // 2. Demo Mock Workshop Draft (structured JSON)
        MvcResult demoDraftRes = mockMvc.perform(post("/api/gateway/workshop/draft")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "prompt", "银月森林的流浪魔药师",
                                "tags", List.of("奇幻", "炼金"),
                                "styleHint", "温柔治愈"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.characterCard.name").isNotEmpty())
                .andExpect(jsonPath("$.data.characterCard.rpgSchema.enabled").value(true))
                .andExpect(jsonPath("$.data.characterCard.rpgSchema.stats.length()").value(2))
                .andExpect(jsonPath("$.data.characterCard.rpgSchema.triggerRules.length()").value(1))
                .andExpect(jsonPath("$.data.worldbook.title").isNotEmpty())
                .andExpect(jsonPath("$.data.worldbook.entries.length()").value(2))
                .andReturn();
        assertThat(demoDraftRes.getResponse().getContentAsString(StandardCharsets.UTF_8)).contains("银月森林");

        // 3. WireMock OpenAI-compatible SSE stream with RPG markers split across delta boundaries
        WireMockServer wm = startWireMock();
        String apiKey = "sk-wiremock-gateway-key-778899";
        MvcResult wmModelRes = mockMvc.perform(post("/api/models")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "WireMock Gateway",
                                "baseUrl", wm.baseUrl() + "/v1",
                                "apiKey", apiKey,
                                "modelName", "gpt-4o-stub",
                                "samplingParams", Map.of("temperature", 0.65, "topP", 0.88, "maxTokens", 1500)
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        Long wmModelId = objectMapper.readTree(wmModelRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("id").asLong();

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
                                "modelConfigId", wmModelId,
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

        wm.verify(1, WireMock.postRequestedFor(WireMock.urlEqualTo("/v1/chat/completions"))
                .withHeader("Authorization", WireMock.equalTo("Bearer " + apiKey))
                .withRequestBody(WireMock.matchingJsonPath("$.model", WireMock.equalTo("gpt-4o-stub")))
                .withRequestBody(WireMock.matchingJsonPath("$.stream", WireMock.equalTo("true"))));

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
                                "modelConfigId", wmModelId,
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
                .withRequestBody(WireMock.matchingJsonPath("$.stream", WireMock.equalTo("false"))));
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
