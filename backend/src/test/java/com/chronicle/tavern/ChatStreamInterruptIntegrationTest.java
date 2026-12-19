package com.chronicle.tavern;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ChatStreamInterruptIntegrationTest {

    @LocalServerPort
    private int serverPort;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private HttpServer upstreamStubServer;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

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

    @AfterEach
    void stopUpstream() {
        if (upstreamStubServer != null) {
            upstreamStubServer.stop(0);
            upstreamStubServer = null;
        }
    }

    @Test
    void stopEndpointAbortsSlowUpstreamImmediatelyAndPersistsInterruptedPartialText() throws Exception {
        CountDownLatch upstreamAborted = new CountDownLatch(1);
        AtomicBoolean sentForbiddenTailChunk = new AtomicBoolean(false);

        upstreamStubServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        upstreamStubServer.setExecutor(Executors.newCachedThreadPool());
        upstreamStubServer.createContext("/v1/chat/completions", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "text/event-stream; charset=UTF-8");
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream out = exchange.getResponseBody()) {
                writeSseDelta(out, "琥珀炉火轻轻跃动，");
                writeSseDelta(out, "她垂眸翻开了手记的第一页。");
                // Stall and send periodic chunks to detect client abort quickly
                for (int i = 0; i < 40; i++) {
                    Thread.sleep(100);
                    if (i == 35) {
                        sentForbiddenTailChunk.set(true);
                        writeSseDelta(out, "SHOULD_NEVER_REACH_CLIENT");
                    } else {
                        out.write(": heartbeat\n\n".getBytes(StandardCharsets.UTF_8));
                        out.flush();
                    }
                }
            } catch (IOException | InterruptedException ex) {
                upstreamAborted.countDown();
            } finally {
                exchange.close();
            }
        });
        upstreamStubServer.start();
        int upstreamPort = upstreamStubServer.getAddress().getPort();

        String token = registerUser("interrupt_stop_user", "pass1234", "中断测试员");
        Long modelId = createModel(token, "http://127.0.0.1:" + upstreamPort + "/v1", "sk-stop-test-key", "gpt-slow");
        Long charId = createCharacter(token, "艾琳", "酒馆老板娘", "夜色已深，欢迎光临。");
        Long sessionId = createSession(token, charId, modelId);

        long startNanos = System.nanoTime();
        HttpRequest streamReq = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl() + "/api/chat/sessions/" + sessionId + "/messages/stream"))
                .timeout(Duration.ofSeconds(15))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(
                        objectMapper.writeValueAsString(Map.of("content", "讲个漫长的故事吧")),
                        StandardCharsets.UTF_8
                ))
                .build();

        HttpResponse<InputStream> response = httpClient.send(streamReq, HttpResponse.BodyHandlers.ofInputStream());
        assertThat(response.statusCode()).isEqualTo(200);

        StringBuilder receivedProse = new StringBuilder();
        String streamId = null;
        String doneStatus = null;

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
            String line;
            String currentEvent = "message";
            boolean stopCalled = false;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("event:")) {
                    currentEvent = line.substring("event:".length()).trim();
                } else if (line.startsWith("data:")) {
                    String data = line.substring("data:".length()).trim();
                    JsonNode json = objectMapper.readTree(data);
                    if ("start".equals(currentEvent)) {
                        streamId = json.path("streamId").asText();
                    } else if ("token".equals(currentEvent)) {
                        receivedProse.append(json.path("content").asText());
                        if (!stopCalled && receivedProse.toString().contains("她垂眸翻开了手记的第一页。")) {
                            stopCalled = true;
                            JsonNode stopRes = postJson(
                                    "/api/chat/sessions/" + sessionId + "/stop",
                                    token,
                                    Map.of("streamId", streamId != null ? streamId : "")
                            );
                            assertThat(stopRes.path("data").path("stopped").asBoolean()).isTrue();
                            assertThat(stopRes.path("data").path("status").asText()).isEqualTo("INTERRUPTED");
                            assertThat(stopRes.path("data").path("assistantNode").path("status").asText()).isEqualTo("INTERRUPTED");
                            assertThat(stopRes.path("data").path("assistantNode").path("content").asText())
                                    .isEqualTo("琥珀炉火轻轻跃动，她垂眸翻开了手记的第一页。");
                        }
                    } else if ("done".equals(currentEvent)) {
                        doneStatus = json.path("status").asText();
                        break;
                    }
                }
            }
        }

        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
        assertThat(elapsedMs).isLessThan(2800L);
        assertThat(sentForbiddenTailChunk.get()).isFalse();
        assertThat(upstreamAborted.await(2, TimeUnit.SECONDS)).isTrue();
        assertThat(doneStatus).isEqualTo("INTERRUPTED");
        assertThat(receivedProse.toString()).isEqualTo("琥珀炉火轻轻跃动，她垂眸翻开了手记的第一页。");

        // Verify persisted DB state via GET session detail
        JsonNode sessionDetail = getJson("/api/chat/sessions/" + sessionId, token);
        JsonNode messages = sessionDetail.path("data").path("messages");
        assertThat(messages).hasSize(3);
        JsonNode lastMsg = messages.get(2);
        assertThat(lastMsg.path("role").asText()).isEqualTo("ASSISTANT");
        assertThat(lastMsg.path("status").asText()).isEqualTo("INTERRUPTED");
        assertThat(lastMsg.path("content").asText()).isEqualTo("琥珀炉火轻轻跃动，她垂眸翻开了手记的第一页。");
        assertThat(sessionDetail.path("data").path("session").path("currentNodeId").asLong())
                .isEqualTo(lastMsg.path("id").asLong());
    }

    @Test
    void rawClientDisconnectAbortsUpstreamAndPersistsInterruptedPartialText() throws Exception {
        CountDownLatch upstreamAborted = new CountDownLatch(1);

        upstreamStubServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        upstreamStubServer.setExecutor(Executors.newCachedThreadPool());
        upstreamStubServer.createContext("/v1/chat/completions", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "text/event-stream; charset=UTF-8");
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream out = exchange.getResponseBody()) {
                writeSseDelta(out, "冷雨打湿了窗棂，");
                writeSseDelta(out, "桌角蜡烛晃了晃。");
                for (int i = 0; i < 40; i++) {
                    Thread.sleep(60);
                    writeSseDelta(out, "后续片段" + i + "。");
                }
            } catch (IOException | InterruptedException ex) {
                upstreamAborted.countDown();
            } finally {
                exchange.close();
            }
        });
        upstreamStubServer.start();
        int upstreamPort = upstreamStubServer.getAddress().getPort();

        String token = registerUser("disconnect_user", "pass1234", "断连测试员");
        Long modelId = createModel(token, "http://127.0.0.1:" + upstreamPort + "/v1", "sk-disc-test-key", "gpt-slow-2");
        Long charId = createCharacter(token, "赛琳", "侦探", "进来吧，外面冷。");
        Long sessionId = createSession(token, charId, modelId);

        HttpRequest streamReq = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl() + "/api/chat/sessions/" + sessionId + "/messages/stream"))
                .timeout(Duration.ofSeconds(15))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(
                        objectMapper.writeValueAsString(Map.of("content", "描述一下窗外的雨")),
                        StandardCharsets.UTF_8
                ))
                .build();

        HttpResponse<InputStream> response = httpClient.send(streamReq, HttpResponse.BodyHandlers.ofInputStream());
        assertThat(response.statusCode()).isEqualTo(200);

        StringBuilder receivedProse = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
            String line;
            String currentEvent = "message";
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("event:")) {
                    currentEvent = line.substring("event:".length()).trim();
                } else if (line.startsWith("data:")) {
                    if ("token".equals(currentEvent)) {
                        JsonNode json = objectMapper.readTree(line.substring("data:".length()).trim());
                        receivedProse.append(json.path("content").asText());
                        if (receivedProse.toString().contains("桌角蜡烛晃了晃。")) {
                            // Abruptly close client socket/stream without calling /stop
                            break;
                        }
                    }
                }
            }
        }

        // Upstream must be aborted once server detects client disconnect
        assertThat(upstreamAborted.await(3, TimeUnit.SECONDS)).isTrue();

        // Poll briefly for async DB persistence after disconnect
        JsonNode persistedAssistant = null;
        for (int attempt = 0; attempt < 30; attempt++) {
            JsonNode detail = getJson("/api/chat/sessions/" + sessionId, token);
            JsonNode msgs = detail.path("data").path("messages");
            if (msgs.size() == 3) {
                persistedAssistant = msgs.get(2);
                break;
            }
            Thread.sleep(100);
        }

        assertThat(persistedAssistant).isNotNull();
        assertThat(persistedAssistant.path("role").asText()).isEqualTo("ASSISTANT");
        assertThat(persistedAssistant.path("status").asText()).isEqualTo("INTERRUPTED");
        assertThat(persistedAssistant.path("content").asText()).startsWith("冷雨打湿了窗棂，桌角蜡烛晃了晃。");
    }

    private void writeSseDelta(OutputStream out, String content) throws IOException {
        Map<String, Object> chunk = Map.of(
                "id", "chatcmpl-slow",
                "object", "chat.completion.chunk",
                "choices", List.of(Map.of("index", 0, "delta", Map.of("content", content)))
        );
        String frame = "data: " + objectMapper.writeValueAsString(chunk) + "\n\n";
        out.write(frame.getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    private String baseUrl() {
        return "http://127.0.0.1:" + serverPort;
    }

    private String registerUser(String username, String password, String nickname) throws Exception {
        JsonNode res = postJson("/api/auth/register", null, Map.of(
                "username", username,
                "password", password,
                "nickname", nickname
        ));
        return res.path("data").path("token").asText();
    }

    private Long createModel(String token, String baseUrl, String apiKey, String modelName) throws Exception {
        JsonNode res = postJson("/api/models", token, Map.of(
                "name", "Slow Upstream",
                "baseUrl", baseUrl,
                "apiKey", apiKey,
                "modelName", modelName
        ));
        return res.path("data").path("id").asLong();
    }

    private Long createCharacter(String token, String name, String desc, String firstMsg) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("description", desc);
        body.put("firstMessage", firstMsg);
        JsonNode res = postJson("/api/characters", token, body);
        return res.path("data").path("id").asLong();
    }

    private Long createSession(String token, Long characterId, Long modelId) throws Exception {
        JsonNode res = postJson("/api/chat/sessions", token, Map.of(
                "characterCardId", characterId,
                "modelConfigId", modelId
        ));
        return res.path("data").path("session").path("id").asLong();
    }

    private JsonNode postJson(String path, String token, Object body) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl() + path))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body), StandardCharsets.UTF_8));
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertThat(response.statusCode()).isBetween(200, 299);
        return objectMapper.readTree(response.body());
    }

    private JsonNode getJson(String path, String token) throws Exception {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl() + path))
                .timeout(Duration.ofSeconds(10))
                .header("Authorization", "Bearer " + token)
                .GET()
                .build();
        HttpResponse<String> response = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertThat(response.statusCode()).isEqualTo(200);
        return objectMapper.readTree(response.body());
    }
}
