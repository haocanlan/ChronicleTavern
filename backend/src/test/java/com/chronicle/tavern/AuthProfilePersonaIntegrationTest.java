package com.chronicle.tavern;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class AuthProfilePersonaIntegrationTest extends AbstractIntegrationTest {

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
    void healthEndpointShouldBePubliclyAccessible() throws Exception {
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.status").value("UP"));
    }

    @Test
    void registerHashesPasswordWithBcryptAndLoginIssuesValidJwt() throws Exception {
        TestUserSession alice = registerUser("tavern_alice", "secret123", "酒馆旅人爱丽丝");

        // Verify password is stored as BCrypt hash in MySQL, never plaintext
        String storedHash = jdbcTemplate.queryForObject(
                "SELECT password_hash FROM sys_user WHERE id = ?",
                String.class,
                alice.userId()
        );
        assertThat(storedHash).isNotNull();
        assertThat(storedHash).doesNotContain("secret123");
        assertThat(storedHash).startsWith("$2");

        // Duplicate username registration should be rejected with 409
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", "tavern_alice",
                                "password", "anotherpass"
                        ))))
                .andExpect(status().isConflict());

        // Login with wrong password should fail with 401
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", "tavern_alice",
                                "password", "wrongpass"
                        ))))
                .andExpect(status().isUnauthorized());

        // Login with right password should return JWT Bearer token
        MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", "tavern_alice",
                                "password", "secret123"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.token").isNotEmpty())
                .andExpect(jsonPath("$.data.user.username").value("tavern_alice"))
                .andExpect(jsonPath("$.data.user.nickname").value("酒馆旅人爱丽丝"))
                .andReturn();

        String loginToken = objectMapper.readTree(loginResult.getResponse().getContentAsString())
                .path("data").path("token").asText();

        // Session hydration via JWT Bearer Token
        mockMvc.perform(get("/api/users/me")
                        .header("Authorization", "Bearer " + loginToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(alice.userId()))
                .andExpect(jsonPath("$.data.nickname").value("酒馆旅人爱丽丝"));

        // Missing or invalid token should be rejected with 401
        mockMvc.perform(get("/api/users/me"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/users/me").header("Authorization", "Bearer invalid.jwt.token"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void profileUpdateAndLocalAvatarUploadRoundTrip() throws Exception {
        TestUserSession user = registerUser("uploader_user", "pass1234", "初来乍到");

        MockMultipartFile imageFile = new MockMultipartFile(
                "file", "avatar.png", "image/png", SAMPLE_PNG
        );
        MvcResult uploadResult = mockMvc.perform(multipart("/api/files/upload")
                        .file(imageFile)
                        .param("category", "avatars")
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.url").isNotEmpty())
                .andReturn();

        String avatarUrl = objectMapper.readTree(uploadResult.getResponse().getContentAsString())
                .path("data").path("url").asText();
        assertThat(avatarUrl).startsWith("/uploads/avatars/");

        // Uploaded image should be statically served back with exact bytes
        mockMvc.perform(get(avatarUrl))
                .andExpect(status().isOk())
                .andExpect(content().bytes(SAMPLE_PNG));

        // Reject non-image file upload
        MockMultipartFile textFile = new MockMultipartFile(
                "file", "hack.txt", "text/plain", "not-an-image".getBytes()
        );
        mockMvc.perform(multipart("/api/files/upload")
                        .file(textFile)
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isBadRequest());

        // Update profile nickname & avatar
        mockMvc.perform(put("/api/users/me")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "nickname", "琥珀酒馆掌柜",
                                "avatarUrl", avatarUrl
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nickname").value("琥珀酒馆掌柜"))
                .andExpect(jsonPath("$.data.avatarUrl").value(avatarUrl));

        // Verify persisted on subsequent read
        mockMvc.perform(get("/api/auth/me")
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nickname").value("琥珀酒馆掌柜"))
                .andExpect(jsonPath("$.data.avatarUrl").value(avatarUrl));
    }

    @Test
    void personaCrudAndDefaultSwitching() throws Exception {
        TestUserSession player = registerUser("rpg_player", "pass1234", "跑团玩家");

        // 1. Create first persona (automatically becomes default when isDefault omitted)
        MvcResult p1Res = mockMvc.perform(post("/api/personas")
                        .header("Authorization", player.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "流浪吟游诗人",
                                "description", "背着鲁特琴游历诸国的半精灵学者",
                                "avatarUrl", "/uploads/avatars/bard.png"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.name").value("流浪吟游诗人"))
                .andExpect(jsonPath("$.data.isDefault").value(true))
                .andReturn();
        Long p1Id = objectMapper.readTree(p1Res.getResponse().getContentAsString())
                .path("data").path("id").asLong();

        // 2. Create second persona (non-default)
        MvcResult p2Res = mockMvc.perform(post("/api/personas")
                        .header("Authorization", player.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "霓虹义体侦探",
                                "description", "雨夜中追查失落记忆芯片的赛博私家侦探",
                                "isDefault", false
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.isDefault").value(false))
                .andReturn();
        Long p2Id = objectMapper.readTree(p2Res.getResponse().getContentAsString())
                .path("data").path("id").asLong();

        // 3. Edit second persona
        mockMvc.perform(put("/api/personas/{id}", p2Id)
                        .header("Authorization", player.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "赛博夜行侦探",
                                "description", "升级版义体侦探",
                                "avatarUrl", "/uploads/avatars/cyber.png"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("赛博夜行侦探"))
                .andExpect(jsonPath("$.data.description").value("升级版义体侦探"))
                .andExpect(jsonPath("$.data.isDefault").value(false));

        // 4. Switch default to second persona
        mockMvc.perform(patch("/api/personas/{id}/default", p2Id)
                        .header("Authorization", player.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(p2Id))
                .andExpect(jsonPath("$.data.isDefault").value(true));

        // 5. Verify list returns default first and only one default exists
        MvcResult listRes = mockMvc.perform(get("/api/personas")
                        .header("Authorization", player.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].id").value(p2Id))
                .andExpect(jsonPath("$.data[0].isDefault").value(true))
                .andExpect(jsonPath("$.data[1].id").value(p1Id))
                .andExpect(jsonPath("$.data[1].isDefault").value(false))
                .andReturn();
        JsonNode listData = objectMapper.readTree(listRes.getResponse().getContentAsString()).path("data");
        assertThat(listData).hasSize(2);

        // 6. Delete default persona -> remaining persona becomes default
        mockMvc.perform(delete("/api/personas/{id}", p2Id)
                        .header("Authorization", player.bearerHeader()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/personas")
                        .header("Authorization", player.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(p1Id))
                .andExpect(jsonPath("$.data[0].isDefault").value(true));
    }

    @Test
    void crossUserAccessToProfileAndPersonasMustBeRejected() throws Exception {
        TestUserSession alice = registerUser("owner_alice", "pass1234", "爱丽丝");
        TestUserSession bob = registerUser("attacker_bob", "pass1234", "鲍勃");

        // Alice creates a private persona
        MvcResult pRes = mockMvc.perform(post("/api/personas")
                        .header("Authorization", alice.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "爱丽丝的秘密身份",
                                "description", "仅供爱丽丝使用"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        Long alicePersonaId = objectMapper.readTree(pRes.getResponse().getContentAsString())
                .path("data").path("id").asLong();

        // Bob cannot view or modify Alice's profile by ID
        mockMvc.perform(get("/api/users/{id}", alice.userId())
                        .header("Authorization", bob.bearerHeader()))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/users/{id}", alice.userId())
                        .header("Authorization", bob.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "nickname", "被篡改的昵称"
                        ))))
                .andExpect(status().isForbidden());

        // Bob cannot view, modify, set-default, or delete Alice's persona
        mockMvc.perform(get("/api/personas/{id}", alicePersonaId)
                        .header("Authorization", bob.bearerHeader()))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/personas/{id}", alicePersonaId)
                        .header("Authorization", bob.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "篡改人设",
                                "description", "越权修改"
                        ))))
                .andExpect(status().isForbidden());

        mockMvc.perform(patch("/api/personas/{id}/default", alicePersonaId)
                        .header("Authorization", bob.bearerHeader()))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/personas/{id}", alicePersonaId)
                        .header("Authorization", bob.bearerHeader()))
                .andExpect(status().isForbidden());

        // Bob's persona list must NOT contain Alice's persona
        mockMvc.perform(get("/api/personas")
                        .header("Authorization", bob.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));

        // Alice's profile and persona remain completely intact
        mockMvc.perform(get("/api/users/me")
                        .header("Authorization", alice.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nickname").value("爱丽丝"));

        mockMvc.perform(get("/api/personas/{id}", alicePersonaId)
                        .header("Authorization", alice.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("爱丽丝的秘密身份"));
    }
}
