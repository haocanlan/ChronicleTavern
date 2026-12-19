package com.chronicle.tavern;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ParallelUniverseTreeIntegrationTest extends AbstractIntegrationTest {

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
    void forkRegenerateEditForkAndCrossBranchRpgSnapshotIsolation() throws Exception {
        TestUserSession user = registerUser("tree_branch_user", "pass1234", "时空旅人");
        WireMockServer wm = startWireMock();
        Long wmModelId = createWireMockModel(user, "Tree WireMock", wm.baseUrl() + "/v1", "sk-tree-123456", "gpt-tree");

        Long charId = createCharacterWithRpg(
                user,
                "薇薇安",
                "琥珀酒馆的星象守密人",
                "夜风轻拂木窗，薇薇安合上星图望向你。",
                buildTestRpgSchema(20, 100)
        );
        JsonNode createdSession = createSession(user, charId, wmModelId);
        Long sessionId = createdSession.path("session").path("id").asLong();
        Long rootNodeId = createdSession.path("messages").get(0).path("id").asLong();

        assertThat(createdSession.path("activeRpgState").path("stats").path("affection").asInt()).isEqualTo(20);
        assertThat(createdSession.path("activeRpgState").path("stats").path("hp").asInt()).isEqualTo(100);

        // Turn 1 (Mainline): affection +50 -> 70 (unlocks rule_aff_60), hp -65 -> 35 (unlocks rule_hp_40)
        stubOpenAiStream(wm, List.of(
                "她微笑着接过信物，眼神柔软了许多。",
                "<rpg_state>{\"stats\":{\"affection\":50,\"hp\":-65},\"emotion\":\"shy\",\"reason\":\"温柔守候与共渡险境触发双重里程碑\"}</rpg_state>"
        ));
        List<SseEventRecord> turn1Events = performSsePost(
                user,
                "/api/chat/sessions/" + sessionId + "/messages/stream",
                Map.of("content", "我带着星图残页来找你了")
        );
        JsonNode turn1Done = getEventJson(turn1Events, "done");
        Long user1Id = turn1Done.path("userNode").path("id").asLong();
        Long ai1Id = turn1Done.path("assistantNode").path("id").asLong();
        assertThat(turn1Done.path("activeRpgState").path("stats").path("affection").asInt()).isEqualTo(70);
        assertThat(turn1Done.path("activeRpgState").path("stats").path("hp").asInt()).isEqualTo(35);
        assertThat(jsonArrayToStrings(turn1Done.path("activeRpgState").path("unlockedRuleIds")))
                .containsExactlyInAnyOrder("rule_aff_60", "rule_hp_40");

        // 1. Non-destructive Regenerate on ai1: creates sibling ai1_regen under user1 WITHOUT overwriting ai1!
        wm.resetAll();
        stubOpenAiStream(wm, List.of(
                "她微微蹙眉，退后半步保持警惕。",
                "<rpg_state>{\"stats\":{\"affection\":-10},\"emotion\":\"angry\",\"reason\":\"平行重生成走向了冷淡分支\"}</rpg_state>"
        ));
        List<SseEventRecord> regenEvents = performSsePost(
                user,
                "/api/chat/sessions/" + sessionId + "/nodes/" + ai1Id + "/regenerate/stream",
                Map.of("branchLabel", "冷淡重生成")
        );
        JsonNode regenDone = getEventJson(regenEvents, "done");
        Long ai1RegenId = regenDone.path("assistantNode").path("id").asLong();
        assertThat(ai1RegenId).isNotEqualTo(ai1Id);
        assertThat(regenDone.path("assistantNode").path("parentId").asLong()).isEqualTo(user1Id);
        assertThat(regenDone.path("assistantNode").path("branchLabel").asText()).isEqualTo("冷淡重生成");
        assertThat(regenDone.path("assistantNode").path("siblingCount").asInt()).isEqualTo(2);
        assertThat(regenDone.path("assistantNode").path("siblingIndex").asInt()).isEqualTo(2);
        // Inherited user1's pre-reply snapshot (affection=20, hp=100) -> affection=10, hp=100, no milestones!
        assertThat(regenDone.path("activeRpgState").path("stats").path("affection").asInt()).isEqualTo(10);
        assertThat(regenDone.path("activeRpgState").path("stats").path("hp").asInt()).isEqualTo(100);
        assertThat(regenDone.path("activeRpgState").path("emotion").asText()).isEqualTo("angry");
        assertThat(jsonArrayToStrings(regenDone.path("activeRpgState").path("unlockedRuleIds"))).isEmpty();

        // Checkout back to original ai1 -> exact RPG snapshot & milestones restored!
        JsonNode backToAi1 = checkoutNode(user, sessionId, ai1Id, false);
        assertThat(backToAi1.path("session").path("currentNodeId").asLong()).isEqualTo(ai1Id);
        assertThat(backToAi1.path("activeRpgState").path("stats").path("affection").asInt()).isEqualTo(70);
        assertThat(backToAi1.path("activeRpgState").path("stats").path("hp").asInt()).isEqualTo(35);
        assertThat(backToAi1.path("activeRpgState").path("emotion").asText()).isEqualTo("shy");
        assertThat(jsonArrayToStrings(backToAi1.path("activeRpgState").path("unlockedRuleIds")))
                .containsExactlyInAnyOrder("rule_aff_60", "rule_hp_40");
        // Verify sibling info on ai1 bubble
        JsonNode ai1Msg = backToAi1.path("messages").get(2);
        assertThat(ai1Msg.path("siblingIndex").asInt()).isEqualTo(1);
        assertThat(ai1Msg.path("siblingCount").asInt()).isEqualTo(2);
        assertThat(jsonArrayToLongs(ai1Msg.path("siblingIds"))).containsExactly(ai1Id, ai1RegenId);

        // 2. Fork from historical rootNode -> completely isolated parallel timeline!
        wm.resetAll();
        stubOpenAiStream(wm, List.of(
                "你拔出短刃的瞬间，酒馆空气骤然冻结。",
                "<rpg_state>{\"stats\":{\"affection\":-15,\"hp\":-30},\"emotion\":\"angry\",\"reason\":\"黑化线直接爆发冲突\"}</rpg_state>"
        ));
        List<SseEventRecord> forkEvents = performSsePost(
                user,
                "/api/chat/sessions/" + sessionId + "/nodes/" + rootNodeId + "/fork/stream",
                Map.of("content", "交出星图，否则别怪我不客气", "branchLabel", "黑化线")
        );
        JsonNode forkDone = getEventJson(forkEvents, "done");
        Long darkUserId = forkDone.path("userNode").path("id").asLong();
        Long darkAiId = forkDone.path("assistantNode").path("id").asLong();
        assertThat(forkDone.path("userNode").path("parentId").asLong()).isEqualTo(rootNodeId);
        assertThat(forkDone.path("userNode").path("branchLabel").asText()).isEqualTo("黑化线");
        // Inherited rootNode snapshot (affection=20, hp=100), NOT ai1's affection=70!
        assertThat(forkDone.path("activeRpgState").path("stats").path("affection").asInt()).isEqualTo(5);
        assertThat(forkDone.path("activeRpgState").path("stats").path("hp").asInt()).isEqualTo(70);
        assertThat(jsonArrayToStrings(forkDone.path("activeRpgState").path("unlockedRuleIds"))).isEmpty();

        // Confirm prompt sent to WireMock did NOT leak mainline dialogue or hidden personas
        String darkSystemPrompt = extractLastWireMockSystemPrompt(wm);
        assertThat(darkSystemPrompt).doesNotContain("HIDDEN_AFFECTION_SECRET").doesNotContain("HIDDEN_HP_SECRET");
        String darkRequestRaw = extractLastWireMockBody(wm);
        assertThat(darkRequestRaw).doesNotContain("我带着星图残页来找你了");

        // 3. Edit & Fork on historical USER message (user1) -> creates 3rd sibling under rootNode
        wm.resetAll();
        stubOpenAiStream(wm, List.of(
                "她听完你的诗句，眼中泛起温柔笑意。",
                "<rpg_state>{\"stats\":{\"affection\":25},\"emotion\":\"happy\",\"reason\":\"吟诗博得好感\"}</rpg_state>"
        ));
        List<SseEventRecord> editForkEvents = performSsePost(
                user,
                "/api/chat/sessions/" + sessionId + "/nodes/" + user1Id + "/edit-fork/stream",
                Map.of("content", "我为你写了一首星夜小诗", "branchLabel", "诗意路线")
        );
        JsonNode editForkDone = getEventJson(editForkEvents, "done");
        Long editedUserId = editForkDone.path("userNode").path("id").asLong();
        Long editedAiId = editForkDone.path("assistantNode").path("id").asLong();
        assertThat(editedUserId).isNotEqualTo(user1Id);
        assertThat(editForkDone.path("userNode").path("parentId").asLong()).isEqualTo(rootNodeId);
        assertThat(editForkDone.path("userNode").path("siblingCount").asInt()).isEqualTo(3);
        assertThat(editForkDone.path("activeRpgState").path("stats").path("affection").asInt()).isEqualTo(45);

        // 4. Synchronous Edit & Fork on ASSISTANT message (darkAi)
        MvcResult editAiRes = mockMvc.perform(post("/api/chat/sessions/{id}/nodes/{nodeId}/edit-fork", sessionId, darkAiId)
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "content", "她没有退缩，而是冷静地按住了桌上的法杖。",
                                "branchLabel", "改写结局"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode editAiDetail = objectMapper.readTree(editAiRes.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
        Long editedDarkAiId = editAiDetail.path("session").path("currentNodeId").asLong();
        assertThat(editedDarkAiId).isNotEqualTo(darkAiId);
        assertThat(editAiDetail.path("messages").get(2).path("siblingCount").asInt()).isEqualTo(2);
        assertThat(editAiDetail.path("messages").get(2).path("branchLabel").asText()).isEqualTo("改写结局");

        // 5. Switch sibling with followToLeaf=true on user1 -> lands on latest leaf under user1 (ai1RegenId)
        JsonNode switchedFollow = checkoutNode(user, sessionId, user1Id, true);
        assertThat(switchedFollow.path("session").path("currentNodeId").asLong()).isEqualTo(ai1RegenId);
        assertThat(switchedFollow.path("activeRpgState").path("stats").path("affection").asInt()).isEqualTo(10);

        // 6. Verify GET /tree returns entire universe graph with accurate counts, edges, and active path
        MvcResult treeRes = mockMvc.perform(get("/api/chat/sessions/{id}/tree", sessionId)
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode treeData = objectMapper.readTree(treeRes.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
        // Total nodes: root(1) + user1(1) + ai1(1) + ai1Regen(1) + darkUser(1) + darkAi(1) + editedDarkAi(1) + editedUser(1) + editedAi(1) = 9
        assertThat(treeData.path("totalNodes").asInt()).isEqualTo(9);
        assertThat(treeData.path("branchCount").asInt()).isEqualTo(5);
        assertThat(treeData.path("rootNodeId").asLong()).isEqualTo(rootNodeId);
        assertThat(treeData.path("currentNodeId").asLong()).isEqualTo(ai1RegenId);
        assertThat(jsonArrayToLongs(treeData.path("activePathNodeIds"))).containsExactly(rootNodeId, user1Id, ai1RegenId);
        assertThat(treeData.path("edges")).hasSize(8);
        assertThat(editedAiId).isPositive();
        assertThat(darkUserId).isPositive();
    }

    @Test
    void nodeLabelingSubtreeDeletePreviewCascadeDeleteAndPointerRollback() throws Exception {
        TestUserSession user = registerUser("tree_delete_user", "pass1234", "剪枝旅人");
        WireMockServer wm = startWireMock();
        Long wmModelId = createWireMockModel(user, "Tree Delete WM", wm.baseUrl() + "/v1", "sk-tree-delete-1234", "gpt-tree");
        Long charId = createCharacterWithRpg(
                user,
                "凯尔",
                "酒馆守夜人",
                "炉火正旺，凯尔向你点头致意。",
                buildTestRpgSchema(30, 100)
        );
        JsonNode created = createSession(user, charId, wmModelId);
        Long sessionId = created.path("session").path("id").asLong();
        Long rootId = created.path("messages").get(0).path("id").asLong();

        stubOpenAiStream(wm, List.of(
                "凯尔拨亮炉火，低声讲述着酒馆的旧事。",
                "<rpg_state>{\"statChanges\":{\"affection\":5},\"emotion\":\"happy\"}</rpg_state>"
        ));

        // Build branch A: root -> u1 -> a1 -> u2 -> a2 (4 nodes, 2 turns)
        JsonNode t1 = getEventJson(performSsePost(user, "/api/chat/sessions/" + sessionId + "/messages/stream",
                Map.of("content", "第一回合：聊聊酒馆传说")), "done");
        Long u1Id = t1.path("userNode").path("id").asLong();
        JsonNode t2 = getEventJson(performSsePost(user, "/api/chat/sessions/" + sessionId + "/messages/stream",
                Map.of("content", "第二回合：打听秘境入口")), "done");
        Long a2Id = t2.path("assistantNode").path("id").asLong();

        // Build parallel branch B from root: root -> u3 -> a3
        JsonNode t3 = getEventJson(performSsePost(user, "/api/chat/sessions/" + sessionId + "/nodes/" + rootId + "/fork/stream",
                Map.of("content", "平行分支：直接前往北境", "branchLabel", "北境线")), "done");
        Long u3Id = t3.path("userNode").path("id").asLong();

        // Checkout back to a2 (deep inside branch A)
        checkoutNode(user, sessionId, a2Id, false);

        // 1. Label u1 and then clear/update label
        mockMvc.perform(patch("/api/chat/sessions/{id}/nodes/{nodeId}", sessionId, u1Id)
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("branchLabel", "主线初章"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.branchLabel").value("主线初章"));

        mockMvc.perform(patch("/api/chat/sessions/{id}/nodes/{nodeId}", sessionId, u1Id)
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("branchLabel", "   "))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.branchLabel").isEmpty());

        // 2. Root node cannot be deleted
        mockMvc.perform(get("/api/chat/sessions/{id}/nodes/{nodeId}/delete-preview", sessionId, rootId)
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.canDelete").value(false));

        mockMvc.perform(delete("/api/chat/sessions/{id}/nodes/{nodeId}", sessionId, rootId)
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isBadRequest());

        // 3. Preview cascade delete on u1 while currentNodeId is a2
        mockMvc.perform(get("/api/chat/sessions/{id}/nodes/{nodeId}/delete-preview", sessionId, u1Id)
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.canDelete").value(true))
                .andExpect(jsonPath("$.data.totalNodesToDelete").value(4))
                .andExpect(jsonPath("$.data.userMessageCount").value(2))
                .andExpect(jsonPath("$.data.assistantMessageCount").value(2))
                .andExpect(jsonPath("$.data.turnCountToDelete").value(2))
                .andExpect(jsonPath("$.data.affectsCurrentNode").value(true))
                .andExpect(jsonPath("$.data.fallbackNodeId").value(rootId));

        // 4. Execute transactional cascade delete on u1 -> pointer auto-rolls back to rootId, restoring root RPG snapshot!
        MvcResult deleteRes = mockMvc.perform(delete("/api/chat/sessions/{id}/nodes/{nodeId}", sessionId, u1Id)
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deletedNodeId").value(u1Id))
                .andExpect(jsonPath("$.data.deletedNodeCount").value(4))
                .andExpect(jsonPath("$.data.deletedTurnCount").value(2))
                .andExpect(jsonPath("$.data.pointerRolledBack").value(true))
                .andExpect(jsonPath("$.data.newCurrentNodeId").value(rootId))
                .andExpect(jsonPath("$.data.sessionDetail.session.currentNodeId").value(rootId))
                .andExpect(jsonPath("$.data.sessionDetail.activeRpgState.stats.affection").value(30))
                .andReturn();
        JsonNode deletedPayload = objectMapper.readTree(deleteRes.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
        assertThat(deletedPayload.path("sessionDetail").path("messages")).hasSize(1);

        // Verify tree now only contains root + branch B (3 nodes)
        mockMvc.perform(get("/api/chat/sessions/{id}/tree", sessionId)
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalNodes").value(3))
                .andExpect(jsonPath("$.data.currentNodeId").value(rootId));

        // 5. Delete inactive branch B (u3) while currentNodeId == rootId -> pointer does NOT roll back
        mockMvc.perform(delete("/api/chat/sessions/{id}/nodes/{nodeId}", sessionId, u3Id)
                        .header("Authorization", user.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deletedNodeCount").value(2))
                .andExpect(jsonPath("$.data.pointerRolledBack").value(false))
                .andExpect(jsonPath("$.data.newCurrentNodeId").value(rootId));
    }

    @Test
    void removedMarkdownExportEndpointsStructuredRecapSuggestionsAndCrossUserIsolation() throws Exception {
        TestUserSession owner = registerUser("recap_owner", "pass1234", "吟游旅人");
        TestUserSession intruder = registerUser("recap_intruder", "pass1234", "越权访客");

        WireMockServer wm = startWireMock();
        Long wmModelId = createWireMockModel(owner, "Recap Suggest WM", wm.baseUrl() + "/v1", "sk-recap-123456", "gpt-recap");

        Long charId = createCharacterWithRpg(
                owner,
                "星见琉璃",
                "天文台见习占星师",
                "在流星雨结束前解开她的心结并许下星夜之约",
                "穹顶之下，星盘缓缓旋转，她回眸望向你。",
                buildTestRpgSchema(55, 100)
        );
        JsonNode created = createSession(owner, charId, wmModelId);
        Long sessionId = created.path("session").path("id").asLong();
        Long rootId = created.path("messages").get(0).path("id").asLong();

        // 1. Removed Markdown export & preview endpoints MUST be inaccessible (404/405)
        int exportStatus = mockMvc.perform(post("/api/chat/sessions/{id}/export/markdown", sessionId)
                        .header("Authorization", owner.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andReturn().getResponse().getStatus();
        assertThat(exportStatus).isIn(404, 405);

        int previewStatus = mockMvc.perform(post("/api/chat/sessions/{id}/export/markdown/preview", sessionId)
                        .header("Authorization", owner.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andReturn().getResponse().getStatus();
        assertThat(previewStatus).isIn(404, 405);

        // 2. Turn 1: Fragmented <rpg_state> with endingReached=true & endingTitle + milestone unlock
        stubOpenAiStream(wm, List.of(
                "星见琉璃轻抚着星盘边缘，",
                "眸光在流星微光下彻底柔和下来。",
                "<rpg",
                "_state>{\"stats\":{\"affection\":15,\"hp\":-10},\"emotion\":\"shy\",",
                "\"reason\":\"诚挚赴约并解开心结\",\"endingReached\":true,\"endingTitle\":\"星辉下的定约\"}</rpg_st",
                "ate>"
        ));
        List<SseEventRecord> turn1Events = performSsePost(owner, "/api/chat/sessions/" + sessionId + "/messages/stream",
                Map.of("content", "我带着星夜礼物来赴约，想听听你的心事", "branchLabel", "星夜定约"));

        JsonNode turn1State = getEventJson(turn1Events, "state");
        assertThat(turn1State.path("endingReached").asBoolean()).isTrue();
        assertThat(turn1State.path("endingTitle").asText()).isEqualTo("星辉下的定约");
        assertThat(turn1State.path("delta").path("endingReached").asBoolean()).isTrue();
        assertThat(turn1State.path("delta").path("endingTitle").asText()).isEqualTo("星辉下的定约");

        JsonNode turn1Done = getEventJson(turn1Events, "done");
        Long endingNodeId = turn1Done.path("assistantNode").path("id").asLong();
        assertThat(turn1Done.path("endingReached").asBoolean()).isTrue();
        assertThat(turn1Done.path("endingTitle").asText()).isEqualTo("星辉下的定约");
        assertThat(turn1Done.path("assistantNode").path("content").asText())
                .isEqualTo("星见琉璃轻抚着星盘边缘，眸光在流星微光下彻底柔和下来。")
                .doesNotContain("<rpg_state>")
                .doesNotContain("endingReached");
        assertThat(turn1Done.path("assistantNode").path("endingReached").asBoolean()).isTrue();
        assertThat(turn1Done.path("assistantNode").path("endingTitle").asText()).isEqualTo("星辉下的定约");

        // Verify persistence on GET /sessions/{id} and GET /sessions/{id}/tree
        mockMvc.perform(get("/api/chat/sessions/{id}", sessionId)
                        .header("Authorization", owner.bearerHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.messages[2].endingReached").value(true))
                .andExpect(jsonPath("$.data.messages[2].endingTitle").value("星辉下的定约"));

        MvcResult treeRes = mockMvc.perform(get("/api/chat/sessions/{id}/tree", sessionId)
                        .header("Authorization", owner.bearerHeader()))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode treeNodes = objectMapper.readTree(treeRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("nodes");
        boolean foundEndingInTree = false;
        for (JsonNode n : treeNodes) {
            if (n.path("id").asLong() == endingNodeId) {
                foundEndingInTree = n.path("endingReached").asBoolean()
                        && "星辉下的定约".equals(n.path("endingTitle").asText());
            }
        }
        assertThat(foundEndingInTree).isTrue();

        // Fork a second branch from root WITHOUT ending to verify branch-scoped targetNodeId recap
        wm.resetAll();
        stubOpenAiStream(wm, List.of(
                "她微微一怔，收回了望向星盘的视线。",
                "<rpg_state>{\"stats\":{\"affection\":-5},\"emotion\":\"neutral\",\"endingReached\":false}</rpg_state>"
        ));
        JsonNode altForkDone = getEventJson(performSsePost(
                owner,
                "/api/chat/sessions/" + sessionId + "/nodes/" + rootId + "/fork/stream",
                Map.of("content", "今夜星象似乎有些诡异", "branchLabel", "试探线")
        ), "done");
        Long altNodeId = altForkDone.path("assistantNode").path("id").asLong();
        assertThat(altForkDone.path("endingReached").asBoolean()).isFalse();
        assertThat(altForkDone.path("assistantNode").path("endingReached").asBoolean()).isFalse();

        // 3. Structured Story Recap API on explicit targetNodeId (endingNodeId)
        wm.resetAll();
        wm.stubFor(WireMock.post(WireMock.urlEqualTo("/v1/chat/completions"))
                .willReturn(WireMock.aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(objectMapper.writeValueAsString(Map.of(
                                "choices", List.of(Map.of(
                                        "message", Map.of(
                                                "role", "assistant",
                                                "content", "```json\n{\"title\":\"星辉下的定约 · 终章\",\"endingStatus\":\"ACHIEVED\",\"endingLabel\":\"达成结局\",\"summary\":\"在流星雨划过天文台穹顶的夜晚，你带着心意赴约，让星见琉璃彻底卸下心防。\",\"keyChoices\":[\"携带礼物真诚赴约并主动倾听她的心事\"],\"epilogue\":\"星盘仍在转动，而这一夜的誓言已被铭记。\"}\n```"
                                        )
                                ))
                        )))));

        MvcResult recapRes = mockMvc.perform(post("/api/chat/sessions/{id}/recap", sessionId)
                        .header("Authorization", owner.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("targetNodeId", endingNodeId))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sessionId").value(sessionId))
                .andExpect(jsonPath("$.data.targetNodeId").value(endingNodeId))
                .andExpect(jsonPath("$.data.title").value("星辉下的定约 · 终章"))
                .andExpect(jsonPath("$.data.endingStatus").value("ACHIEVED"))
                .andExpect(jsonPath("$.data.endingLabel").value("达成结局"))
                .andExpect(jsonPath("$.data.endingReached").value(true))
                .andExpect(jsonPath("$.data.endingTitle").value("星辉下的定约"))
                .andExpect(jsonPath("$.data.turnCount").value(1))
                .andExpect(jsonPath("$.data.finalEmotion").value("shy"))
                .andExpect(jsonPath("$.data.modelName").value("gpt-recap"))
                .andExpect(jsonPath("$.data.keyChoices.length()").value(1))
                .andExpect(jsonPath("$.data.unlockedMilestones[0]").value("心防松动：微光下的坦白"))
                .andReturn();
        JsonNode recapData = objectMapper.readTree(recapRes.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
        assertThat(recapData.path("statChanges")).hasSize(2);
        assertThat(recapData.path("statChanges").get(0).path("initialValue").asInt()).isEqualTo(55);
        assertThat(recapData.path("statChanges").get(0).path("finalValue").asInt()).isEqualTo(70);
        assertThat(recapData.path("statChanges").get(0).path("delta").asInt()).isEqualTo(15);
        assertThat(recapData.path("copyText").asText())
                .contains("星辉下的定约 · 终章")
                .contains("好感度：55 → 70 (+15)")
                .contains("心防松动：微光下的坦白");

        String recapPromptBody = extractLastWireMockBody(wm);
        assertThat(recapPromptBody)
                .contains("在流星雨结束前解开她的心结并许下星夜之约")
                .contains("我带着星夜礼物来赴约")
                .contains("心防松动：微光下的坦白")
                .doesNotContain("今夜星象似乎有些诡异");

        // 4. On-Demand Chat Suggestions API ("帮我想一句") on current branch (altNodeId)
        wm.resetAll();
        wm.stubFor(WireMock.post(WireMock.urlEqualTo("/v1/chat/completions"))
                .willReturn(WireMock.aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(objectMapper.writeValueAsString(Map.of(
                                "choices", List.of(Map.of(
                                        "message", Map.of(
                                                "role", "assistant",
                                                "content", "{\"suggestions\":[{\"tone\":\"advance\",\"label\":\"推进剧情\",\"text\":\"能带我看看星盘上那颗异常亮起的星吗？\"},{\"tone\":\"gentle\",\"label\":\"温和试探\",\"text\":\"你好像有心事，不介意的话我可以陪你坐一会儿。\"},{\"tone\":\"twist\",\"label\":\"制造转折\",\"text\":\"其实我早就见过这张星图，它少了最关键的一角。\"}]}"
                                        )
                                ))
                        )))));

        mockMvc.perform(post("/api/chat/sessions/{id}/suggestions", sessionId)
                        .header("Authorization", owner.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sessionId").value(sessionId))
                .andExpect(jsonPath("$.data.anchorNodeId").value(altNodeId))
                .andExpect(jsonPath("$.data.modelName").value("gpt-recap"))
                .andExpect(jsonPath("$.data.suggestions.length()").value(3))
                .andExpect(jsonPath("$.data.suggestions[0].tone").value("advance"))
                .andExpect(jsonPath("$.data.suggestions[0].label").value("推进剧情"))
                .andExpect(jsonPath("$.data.suggestions[1].tone").value("gentle"))
                .andExpect(jsonPath("$.data.suggestions[1].label").value("温和试探"))
                .andExpect(jsonPath("$.data.suggestions[2].tone").value("twist"))
                .andExpect(jsonPath("$.data.suggestions[2].label").value("制造转折"));

        String suggestPromptBody = extractLastWireMockBody(wm);
        assertThat(suggestPromptBody)
                .contains("在流星雨结束前解开她的心结并许下星夜之约")
                .contains("今夜星象似乎有些诡异")
                .contains("星见琉璃");

        // 5. Cross-user ownership guard checks (403 Forbidden for intruder)
        mockMvc.perform(get("/api/chat/sessions/{id}/tree", sessionId)
                        .header("Authorization", intruder.bearerHeader()))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/chat/sessions/{id}/nodes/{nodeId}/checkout", sessionId, rootId)
                        .header("Authorization", intruder.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/chat/sessions/{id}/nodes/{nodeId}", sessionId, endingNodeId)
                        .header("Authorization", intruder.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"branchLabel\":\"越权标签\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/chat/sessions/{id}/nodes/{nodeId}/delete-preview", sessionId, endingNodeId)
                        .header("Authorization", intruder.bearerHeader()))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/chat/sessions/{id}/nodes/{nodeId}", sessionId, endingNodeId)
                        .header("Authorization", intruder.bearerHeader()))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/chat/sessions/{id}/recap", sessionId)
                        .header("Authorization", intruder.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/chat/sessions/{id}/suggestions", sessionId)
                        .header("Authorization", intruder.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
    }

    // ---- Helpers ----

    private record SseEventRecord(String event, String data) {}

    private List<SseEventRecord> performSsePost(TestUserSession user, String path, Map<String, Object> body) throws Exception {
        MvcResult asyncResult = mockMvc.perform(post(path)
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.TEXT_EVENT_STREAM)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(request().asyncStarted())
                .andReturn();
        MvcResult finalResult = mockMvc.perform(asyncDispatch(asyncResult))
                .andExpect(status().isOk())
                .andReturn();
        return parseSse(finalResult.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private List<SseEventRecord> parseSse(String raw) {
        List<SseEventRecord> records = new ArrayList<>();
        for (String block : raw.split("\\r?\\n\\r?\\n")) {
            if (block.isBlank()) continue;
            String eventName = "message";
            StringBuilder data = new StringBuilder();
            for (String line : block.split("\\r?\\n")) {
                if (line.startsWith("event:")) {
                    eventName = line.substring(6).trim();
                } else if (line.startsWith("data:")) {
                    if (!data.isEmpty()) data.append('\n');
                    data.append(line.substring(5).trim());
                }
            }
            if (!data.isEmpty()) {
                records.add(new SseEventRecord(eventName, data.toString()));
            }
        }
        return records;
    }

    private JsonNode getEventJson(List<SseEventRecord> events, String eventName) throws Exception {
        for (SseEventRecord rec : events) {
            if (eventName.equals(rec.event())) {
                return objectMapper.readTree(rec.data());
            }
        }
        throw new AssertionError("Missing SSE event: " + eventName + ", got=" + events);
    }

    private void stubOpenAiStream(WireMockServer wm, List<String> chunks) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (String chunk : chunks) {
            String frame = objectMapper.writeValueAsString(Map.of(
                    "choices", List.of(Map.of("delta", Map.of("content", chunk)))
            ));
            sb.append("data: ").append(frame).append("\n\n");
        }
        sb.append("data: [DONE]\n\n");
        wm.stubFor(WireMock.post(WireMock.urlEqualTo("/v1/chat/completions"))
                .willReturn(WireMock.aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "text/event-stream; charset=UTF-8")
                        .withBody(sb.toString())));
    }

    private JsonNode checkoutNode(TestUserSession user, Long sessionId, Long nodeId, boolean followToLeaf) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/chat/sessions/{id}/nodes/{nodeId}/checkout", sessionId, nodeId)
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("followToLeaf", followToLeaf))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
    }

    private Long createWireMockModel(TestUserSession user, String name, String baseUrl, String apiKey, String modelName) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/models")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", name,
                                "baseUrl", baseUrl,
                                "apiKey", apiKey,
                                "modelName", modelName,
                                "isDefault", true
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("id").asLong();
    }

    private Map<String, Object> buildTestRpgSchema(int initAffection, int initHp) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("enabled", true);
        schema.put("mode", "ROMANCE");
        schema.put("stats", List.of(
                Map.of("key", "affection", "label", "好感度", "initialValue", initAffection, "minValue", 0, "maxValue", 100),
                Map.of("key", "hp", "label", "生命值", "initialValue", initHp, "minValue", 0, "maxValue", 100)
        ));
        schema.put("triggerRules", List.of(
                Map.of(
                        "id", "rule_aff_60",
                        "name", "好感度破冰",
                        "enabled", true,
                        "triggerMode", "ONCE",
                        "condition", Map.of("type", "STAT_COMPARE", "statKey", "affection", "operator", ">=", "targetValue", 60),
                        "milestoneTitle", "心防松动：微光下的坦白",
                        "hiddenPersonaInjection", "HIDDEN_AFFECTION_SECRET"
                ),
                Map.of(
                        "id", "rule_hp_40",
                        "name", "险境共渡",
                        "enabled", true,
                        "triggerMode", "ONCE",
                        "condition", Map.of("type", "STAT_COMPARE", "statKey", "hp", "operator", "<=", "targetValue", 40),
                        "milestoneTitle", "密室启封：真相入口",
                        "hiddenPersonaInjection", "HIDDEN_HP_SECRET"
                )
        ));
        return schema;
    }

    private Long createCharacterWithRpg(
            TestUserSession user,
            String name,
            String desc,
            String firstMessage,
            Map<String, Object> rpgSchema
    ) throws Exception {
        return createCharacterWithRpg(user, name, desc, null, firstMessage, rpgSchema);
    }

    private Long createCharacterWithRpg(
            TestUserSession user,
            String name,
            String desc,
            String storyGoal,
            String firstMessage,
            Map<String, Object> rpgSchema
    ) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("description", desc);
        body.put("personality", "外冷内热、观察敏锐");
        body.put("scenario", "琥珀酒馆壁炉旁");
        if (storyGoal != null) {
            body.put("storyGoal", storyGoal);
        }
        body.put("firstMessage", firstMessage);
        body.put("tags", List.of("奇幻", "剧情树"));
        body.put("rpgSchema", rpgSchema);

        MvcResult res = mockMvc.perform(post("/api/characters")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("id").asLong();
    }

    private JsonNode createSession(TestUserSession user, Long charId, Long modelId) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/chat/sessions")
                        .header("Authorization", user.bearerHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "characterCardId", charId,
                                "modelConfigId", modelId
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
    }

    private String extractLastWireMockBody(WireMockServer wm) {
        List<LoggedRequest> requests = wm.findAll(WireMock.postRequestedFor(WireMock.urlEqualTo("/v1/chat/completions")));
        assertThat(requests).isNotEmpty();
        return requests.get(requests.size() - 1).getBodyAsString();
    }

    private String extractLastWireMockSystemPrompt(WireMockServer wm) throws Exception {
        JsonNode body = objectMapper.readTree(extractLastWireMockBody(wm));
        for (JsonNode msg : body.path("messages")) {
            if ("system".equals(msg.path("role").asText())) {
                return msg.path("content").asText();
            }
        }
        return "";
    }

    private List<String> jsonArrayToStrings(JsonNode arr) {
        List<String> list = new ArrayList<>();
        if (arr != null && arr.isArray()) {
            arr.forEach(n -> list.add(n.asText()));
        }
        return list;
    }

    private List<Long> jsonArrayToLongs(JsonNode arr) {
        List<Long> list = new ArrayList<>();
        if (arr != null && arr.isArray()) {
            arr.forEach(n -> list.add(n.asLong()));
        }
        return list;
    }
}
