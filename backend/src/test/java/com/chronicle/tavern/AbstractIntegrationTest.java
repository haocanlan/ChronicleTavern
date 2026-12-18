package com.chronicle.tavern;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class AbstractIntegrationTest {

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected ObjectMapper objectMapper;

    @Autowired
    protected JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanDatabase() {
        jdbcTemplate.execute("DELETE FROM chat_message_node");
        jdbcTemplate.execute("DELETE FROM chat_session");
        jdbcTemplate.execute("DELETE FROM character_card");
        jdbcTemplate.execute("DELETE FROM worldbook_entry");
        jdbcTemplate.execute("DELETE FROM worldbook");
        jdbcTemplate.execute("DELETE FROM model_config");
        jdbcTemplate.execute("DELETE FROM user_persona");
        jdbcTemplate.execute("DELETE FROM sys_user");
    }

    protected record TestUserSession(Long userId, String username, String token) {
        public String bearerHeader() {
            return "Bearer " + token;
        }
    }

    protected TestUserSession registerUser(String username, String password, String nickname) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "username", username,
                "password", password,
                "nickname", nickname
        ));
        MvcResult result = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode root = objectMapper.readTree(result.getResponse().getContentAsString());
        String token = root.path("data").path("token").asText();
        Long userId = root.path("data").path("user").path("id").asLong();
        return new TestUserSession(userId, username, token);
    }
}
