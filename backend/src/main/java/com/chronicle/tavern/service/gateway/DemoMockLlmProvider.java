package com.chronicle.tavern.service.gateway;

import com.chronicle.tavern.entity.ModelConfig;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

@Component
public class DemoMockLlmProvider {

    private static final String RPG_START_MARKER = "<!--RPG_STATE_START-->";
    private static final String RPG_END_MARKER = "<!--RPG_STATE_END-->";

    private final ObjectMapper objectMapper;

    public DemoMockLlmProvider(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public void streamChat(ModelConfig config, LlmChatRequest request, Consumer<LlmStreamEvent> eventConsumer) {
        String characterName = normalizeCharacterName(request != null ? request.characterName() : null);
        String lastUserMessage = extractLastUserMessage(request);
        String snippet = abbreviate(sanitizeMarkers(lastUserMessage), 36);

        List<String> chunks = List.of(
                "酒馆壁炉里的松木轻轻噼啪作响，",
                characterName + "抬起眼眸望向你，杯沿琥珀色的微光映在眉梢。",
                "「你刚才提到的『" + snippet + "』，",
                "倒让我想起了旧日手记里的一段往事。」",
                "话音落下时，木桌上的黄铜风铃微不可察地晃了一下。"
        );

        for (String chunk : chunks) {
            eventConsumer.accept(LlmStreamEvent.chunk(chunk));
        }

        Map<String, Object> rpgDelta = buildDeterministicRpgDelta(request, lastUserMessage);
        String rawBlock = formatRawBlock(rpgDelta);
        eventConsumer.accept(LlmStreamEvent.rpgState(rpgDelta, rawBlock));
        eventConsumer.accept(LlmStreamEvent.done());
    }

    public JsonNode generateWorkshopDraft(ModelConfig config, LlmWorkshopRequest request) {
        String rawPrompt = request != null && request.prompt() != null && !request.prompt().isBlank()
                ? request.prompt().trim()
                : "琥珀酒馆里的神秘占星师";
        String styleHint = request != null && request.styleHint() != null && !request.styleHint().isBlank()
                ? request.styleHint().trim()
                : "细腻奇幻叙事";
        List<String> tags = normalizeTags(request != null ? request.tags() : null);

        String shortTitle = abbreviate(rawPrompt, 12);
        String charName = "艾琳·" + (shortTitle.isEmpty() ? "星语者" : shortTitle);

        ObjectNode root = objectMapper.createObjectNode();

        ObjectNode card = root.putObject("characterCard");
        card.put("name", charName);
        card.put("description", "围绕「" + rawPrompt + "」构思的角色卡草稿，擅长以" + styleHint + "的方式推进剧情与情绪互动。");
        card.put("personality", "外冷内热、观察敏锐，在熟稔之后会流露出温柔而坚定的守护欲。");
        card.put("scenario", "暮色降临的琥珀酒馆二楼露台，桌上摊开着泛黄星图与半盏红茶。");
        card.put("firstMessage", "夜风推开雕花木窗时，我正好收起最后一页手稿。「看来，关于" + shortTitle + "的传闻把你也引来了。」");
        card.put("exampleDialogue", "<START>\n{{user}}: 你一直在这里等什么人吗？\n{{char}}: *指尖轻敲杯壁，嘴角扬起一抹浅笑* \"与其说在等人，不如说在等一个能读懂星象的人。\"");
        card.put("systemPrompt", "请严格以" + charName + "的身份进行沉浸式角色扮演，文风保持" + styleHint + "，并在回复末尾附带 RPG 状态块。");

        ArrayNode cardTags = card.putArray("tags");
        tags.forEach(cardTags::add);

        ObjectNode rpgSchema = card.putObject("rpgSchema");
        rpgSchema.put("enabled", true);
        rpgSchema.put("mode", "ROMANCE");
        rpgSchema.put("templateKey", "romance_sim");

        ArrayNode stats = rpgSchema.putArray("stats");
        stats.add(createStatNode("affection", "好感度", 20, 0, 100));
        stats.add(createStatNode("trust", "信赖度", 15, 0, 100));

        ArrayNode statusTags = rpgSchema.putArray("statusTags");
        statusTags.add("初识旅人");

        ArrayNode initialItems = rpgSchema.putArray("initialItems");
        initialItems.add("星纹怀表");

        ArrayNode triggerRules = rpgSchema.putArray("triggerRules");
        ObjectNode rule = triggerRules.addObject();
        rule.put("id", "draft_rule_1");
        rule.put("name", "好感度破冰");
        rule.put("enabled", true);
        rule.put("triggerMode", "ONCE");
        ObjectNode cond = rule.putObject("condition");
        cond.put("type", "STAT_COMPARE");
        cond.put("statKey", "affection");
        cond.put("operator", ">=");
        cond.put("targetValue", 60);
        rule.put("milestoneTitle", "心防松动：微光下的坦白");
        rule.put("hiddenPersonaInjection", "你已经对旅人产生了深厚好感，愿意主动分享隐藏多年的秘密。");

        ObjectNode worldbook = root.putObject("worldbook");
        worldbook.put("title", shortTitle + "·世界观设定集");
        worldbook.put("description", "基于灵感「" + rawPrompt + "」生成的 Demo Mock 世界书草稿。");
        ArrayNode wbTags = worldbook.putArray("tags");
        tags.forEach(wbTags::add);

        ArrayNode entries = worldbook.putArray("entries");
        ObjectNode entry1 = entries.addObject();
        entry1.put("title", "核心舞台与法则");
        entry1.put("triggerMode", "CONSTANT");
        entry1.putArray("keywords");
        entry1.put("content", "故事核心围绕「" + rawPrompt + "」展开，所有契约与记忆都会在琥珀灯火下留下痕迹。");
        entry1.put("priority", 100);
        entry1.put("enabled", true);

        ObjectNode entry2 = entries.addObject();
        entry2.put("title", "关键线索与信物");
        entry2.put("triggerMode", "KEYWORD");
        ArrayNode kw = entry2.putArray("keywords");
        kw.add("怀表");
        kw.add("约定");
        kw.add(shortTitle);
        entry2.put("content", "当对话触及信物或约定，角色会回忆起最初的誓言并触发隐秘剧情分支。");
        entry2.put("priority", 90);
        entry2.put("enabled", true);

        return root;
    }

    private ObjectNode createStatNode(String key, String label, int initial, int min, int max) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("key", key);
        node.put("label", label);
        node.put("initialValue", initial);
        node.put("minValue", min);
        node.put("maxValue", max);
        return node;
    }

    private Map<String, Object> buildDeterministicRpgDelta(LlmChatRequest request, String lastUserMessage) {
        JsonNode rpgSchema = request != null ? request.rpgSchema() : null;
        String firstStatKey = "affection";
        int initialStatValue = 20;

        if (rpgSchema != null && rpgSchema.has("stats") && rpgSchema.get("stats").isArray() && !rpgSchema.get("stats").isEmpty()) {
            JsonNode firstStat = rpgSchema.get("stats").get(0);
            if (firstStat.hasNonNull("key") && !firstStat.get("key").asText().isBlank()) {
                firstStatKey = firstStat.get("key").asText().trim();
            }
            if (firstStat.hasNonNull("initialValue") && firstStat.get("initialValue").isNumber()) {
                initialStatValue = firstStat.get("initialValue").asInt();
            }
        }

        Map<String, Integer> statChanges = new LinkedHashMap<>();
        statChanges.put(firstStatKey, 5);

        String emotion = (lastUserMessage.contains("礼物") || lastUserMessage.contains("约定")) ? "shy" : "happy";
        List<String> addTags = List.of("心意微动");
        List<String> removeTags = List.of();
        List<String> addItems = List.of();
        List<String> removeItems = List.of();

        List<Map<String, Object>> triggeredMilestones = evaluateMilestones(
                rpgSchema,
                request != null ? request.rpgState() : null,
                firstStatKey,
                initialStatValue,
                statChanges,
                addTags,
                lastUserMessage
        );

        Map<String, Object> delta = new LinkedHashMap<>();
        delta.put("statChanges", statChanges);
        delta.put("addTags", addTags);
        delta.put("removeTags", removeTags);
        delta.put("addItems", addItems);
        delta.put("removeItems", removeItems);
        delta.put("emotion", emotion);
        delta.put("triggeredMilestones", triggeredMilestones);
        return delta;
    }

    private List<Map<String, Object>> evaluateMilestones(
            JsonNode rpgSchema,
            Map<String, Object> rpgState,
            String firstStatKey,
            int initialStatValue,
            Map<String, Integer> statChanges,
            List<String> addTags,
            String lastUserMessage
    ) {
        List<Map<String, Object>> milestones = new ArrayList<>();
        Map<String, Integer> effectiveStats = new LinkedHashMap<>();
        effectiveStats.put(firstStatKey, initialStatValue);

        if (rpgSchema != null && rpgSchema.has("stats") && rpgSchema.get("stats").isArray()) {
            for (JsonNode stat : rpgSchema.get("stats")) {
                if (stat.hasNonNull("key")) {
                    String key = stat.get("key").asText().trim();
                    int val = stat.hasNonNull("initialValue") ? stat.get("initialValue").asInt() : 0;
                    effectiveStats.put(key, val);
                }
            }
        }
        if (rpgState != null) {
            Object stateStats = rpgState.get("stats");
            if (stateStats instanceof Map<?, ?> map) {
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    if (entry.getKey() != null && entry.getValue() instanceof Number num) {
                        effectiveStats.put(entry.getKey().toString(), num.intValue());
                    }
                }
            }
            for (Map.Entry<String, Object> entry : rpgState.entrySet()) {
                if (entry.getValue() instanceof Number num) {
                    effectiveStats.put(entry.getKey(), num.intValue());
                }
            }
        }
        for (Map.Entry<String, Integer> change : statChanges.entrySet()) {
            effectiveStats.merge(change.getKey(), change.getValue(), Integer::sum);
        }

        List<String> effectiveTags = new ArrayList<>(addTags);
        if (rpgState != null && rpgState.get("statusTags") instanceof List<?> existingTags) {
            for (Object tag : existingTags) {
                if (tag != null) {
                    effectiveTags.add(tag.toString());
                }
            }
        }

        List<String> effectiveItems = new ArrayList<>();
        if (rpgState != null && rpgState.get("items") instanceof List<?> existingItems) {
            for (Object item : existingItems) {
                if (item != null) {
                    effectiveItems.add(item.toString());
                }
            }
        }

        if (rpgSchema != null && rpgSchema.has("triggerRules") && rpgSchema.get("triggerRules").isArray()) {
            for (JsonNode rule : rpgSchema.get("triggerRules")) {
                boolean enabled = !rule.has("enabled") || rule.get("enabled").asBoolean(true);
                if (!enabled) {
                    continue;
                }
                JsonNode cond = rule.get("condition");
                if (cond == null || !cond.hasNonNull("type")) {
                    continue;
                }
                String type = cond.get("type").asText();
                boolean matched = false;
                if ("STAT_COMPARE".equals(type) && cond.hasNonNull("statKey") && cond.hasNonNull("operator") && cond.hasNonNull("targetValue")) {
                    int actual = effectiveStats.getOrDefault(cond.get("statKey").asText(), 0);
                    int target = cond.get("targetValue").asInt();
                    matched = compare(actual, cond.get("operator").asText(), target);
                } else if ("STATUS_HAS".equals(type) && cond.hasNonNull("tagOrItem")) {
                    matched = effectiveTags.contains(cond.get("tagOrItem").asText());
                } else if ("ITEM_HAS".equals(type) && cond.hasNonNull("tagOrItem")) {
                    matched = effectiveItems.contains(cond.get("tagOrItem").asText());
                }

                if (matched) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("ruleId", rule.hasNonNull("id") ? rule.get("id").asText() : "rule");
                    m.put("name", rule.hasNonNull("name") ? rule.get("name").asText() : "阶段触发");
                    m.put("milestoneTitle", rule.hasNonNull("milestoneTitle") ? rule.get("milestoneTitle").asText() : "命运阶段触发");
                    if (rule.hasNonNull("hiddenPersonaInjection")) {
                        m.put("hiddenPersonaInjection", rule.get("hiddenPersonaInjection").asText());
                    }
                    milestones.add(m);
                }
            }
        }

        if (milestones.isEmpty() && (lastUserMessage.contains("礼物") || lastUserMessage.contains("约定") || lastUserMessage.contains("里程碑"))) {
            Map<String, Object> demoMilestone = new LinkedHashMap<>();
            demoMilestone.put("ruleId", "demo_phase_milestone");
            demoMilestone.put("name", "Demo Mock 阶段触发");
            demoMilestone.put("milestoneTitle", "微光共振：珍藏的约定");
            demoMilestone.put("hiddenPersonaInjection", "角色记下了这份心意与约定，回应语气更加柔和真诚。");
            milestones.add(demoMilestone);
        }

        return milestones;
    }

    private boolean compare(int actual, String op, int target) {
        return switch (op) {
            case ">=" -> actual >= target;
            case ">" -> actual > target;
            case "<=" -> actual <= target;
            case "<" -> actual < target;
            case "==" -> actual == target;
            case "!=" -> actual != target;
            default -> false;
        };
    }

    private String formatRawBlock(Map<String, Object> rpgDelta) {
        try {
            String json = objectMapper.writeValueAsString(rpgDelta);
            return RPG_START_MARKER + "\n" + json + "\n" + RPG_END_MARKER;
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("序列化 Demo Mock RPG 状态块失败", ex);
        }
    }

    private String normalizeCharacterName(String characterName) {
        if (characterName == null || characterName.isBlank()) {
            return "琥珀旅伴";
        }
        return characterName.trim();
    }

    private String extractLastUserMessage(LlmChatRequest request) {
        if (request == null || request.messages() == null || request.messages().isEmpty()) {
            return "你好，酒馆今晚的风真温柔";
        }
        for (int i = request.messages().size() - 1; i >= 0; i--) {
            LlmChatMessage msg = request.messages().get(i);
            if (msg != null && "user".equalsIgnoreCase(msg.role()) && msg.content() != null && !msg.content().isBlank()) {
                return msg.content().trim();
            }
        }
        LlmChatMessage last = request.messages().get(request.messages().size() - 1);
        return last != null && last.content() != null && !last.content().isBlank()
                ? last.content().trim()
                : "你好";
    }

    private String sanitizeMarkers(String text) {
        return text.replace(RPG_START_MARKER, "").replace(RPG_END_MARKER, "").trim();
    }

    private String abbreviate(String text, int maxLen) {
        if (text == null) {
            return "";
        }
        String clean = text.replaceAll("\\s+", " ").trim();
        if (clean.length() <= maxLen) {
            return clean;
        }
        return clean.substring(0, maxLen) + "…";
    }

    private List<String> normalizeTags(List<String> input) {
        if (input == null || input.isEmpty()) {
            return List.of("奇幻", "酒馆", "剧情");
        }
        List<String> result = new ArrayList<>();
        for (String tag : input) {
            if (tag != null && !tag.isBlank()) {
                result.add(tag.trim());
            }
        }
        return result.isEmpty() ? List.of("奇幻", "酒馆") : result;
    }
}
