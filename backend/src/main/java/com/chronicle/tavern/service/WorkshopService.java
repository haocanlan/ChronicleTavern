package com.chronicle.tavern.service;

import com.chronicle.tavern.common.BusinessException;
import com.chronicle.tavern.dto.*;
import com.chronicle.tavern.entity.ModelConfig;
import com.chronicle.tavern.service.gateway.LlmGateway;
import com.chronicle.tavern.service.gateway.LlmWorkshopFullDraftRequest;
import com.chronicle.tavern.service.gateway.LlmWorkshopPolishRequest;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
public class WorkshopService {

    private static final Set<String> VALID_OPERATORS = Set.of(">=", ">", "<=", "<", "==", "!=");

    private final ModelConfigService modelConfigService;
    private final RpgTemplateService rpgTemplateService;
    private final CharacterCardService characterCardService;
    private final WorldbookService worldbookService;
    private final LlmGateway llmGateway;
    private final WorkshopJsonParser workshopJsonParser;

    public WorkshopService(
            ModelConfigService modelConfigService,
            RpgTemplateService rpgTemplateService,
            CharacterCardService characterCardService,
            WorldbookService worldbookService,
            LlmGateway llmGateway,
            WorkshopJsonParser workshopJsonParser
    ) {
        this.modelConfigService = modelConfigService;
        this.rpgTemplateService = rpgTemplateService;
        this.characterCardService = characterCardService;
        this.worldbookService = worldbookService;
        this.llmGateway = llmGateway;
        this.workshopJsonParser = workshopJsonParser;
    }

    public WorkshopDraftResponse generateDraft(Long currentUserId, WorkshopGenerateRequest request) {
        if (request == null || request.getIdea() == null || request.getIdea().trim().isEmpty()) {
            throw BusinessException.badRequest("请输入一句话脑洞或核心创意");
        }

        ModelConfig config = modelConfigService.resolveOwnedOrDefault(request.getModelConfigId(), currentUserId);
        String idea = request.getIdea().trim();
        List<String> tags = normalizeStringList(request.getTags());
        List<String> personalityKeywords = normalizeStringList(request.getPersonalityKeywords());
        String styleHint = normalizeNullableText(request.getStyleHint());
        String templateKey = normalizeTemplateKey(request.getRpgTemplateKey());
        RpgTemplatePreset template = findTemplateByKey(templateKey);

        LlmWorkshopFullDraftRequest llmRequest = new LlmWorkshopFullDraftRequest(
                idea,
                tags,
                personalityKeywords,
                templateKey,
                styleHint,
                template
        );

        String rawContent = llmGateway.generateWorkshopDraftRaw(config, llmRequest);
        WorkshopJsonParser.ParsedJsonResult parsed = workshopJsonParser.parseObject(rawContent);

        WorkshopCharacterDraft characterDraft = normalizeCharacterDraft(
                parsed.root(),
                idea,
                tags,
                personalityKeywords,
                templateKey,
                template
        );
        WorkshopWorldbookDraft worldbookDraft = normalizeWorldbookDraft(
                parsed.root(),
                characterDraft,
                idea,
                tags
        );

        return new WorkshopDraftResponse(
                characterDraft,
                worldbookDraft,
                config.getId(),
                config.getName(),
                Boolean.TRUE.equals(config.getIsBuiltinMock()),
                parsed.repaired()
        );
    }

    public WorkshopPolishResponse polishField(Long currentUserId, WorkshopPolishRequest request) {
        if (request == null || request.getFieldPath() == null || request.getFieldPath().trim().isEmpty()) {
            throw BusinessException.badRequest("待润色字段标识不能为空");
        }

        ModelConfig config = modelConfigService.resolveOwnedOrDefault(request.getModelConfigId(), currentUserId);
        String fieldPath = request.getFieldPath().trim();
        String fieldLabel = normalizeNullableText(request.getFieldLabel());
        String originalValue = request.getCurrentValue() != null ? request.getCurrentValue() : "";
        String instruction = normalizeNullableText(request.getInstruction());

        LlmWorkshopPolishRequest llmRequest = new LlmWorkshopPolishRequest(
                fieldPath,
                fieldLabel != null ? fieldLabel : fieldPath,
                originalValue,
                instruction,
                request.getContext()
        );

        String rawPolished = llmGateway.polishWorkshopField(config, llmRequest);
        String polished = workshopJsonParser.cleanPlainTextOutput(rawPolished);
        if (polished.isBlank()) {
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "上游模型未返回有效的润色内容，请重试");
        }

        return new WorkshopPolishResponse(
                fieldPath,
                originalValue,
                polished,
                config.getId(),
                config.getName(),
                Boolean.TRUE.equals(config.getIsBuiltinMock())
        );
    }

    @Transactional
    public WorkshopCommitResponse commitDraft(Long currentUserId, WorkshopCommitRequest request) {
        if (request == null || request.getCharacterCard() == null) {
            throw BusinessException.badRequest("角色卡草稿不能为空");
        }

        WorkshopCharacterDraft cardDraft = request.getCharacterCard();
        if (cardDraft.getName() == null || cardDraft.getName().trim().isEmpty()) {
            throw BusinessException.badRequest("角色名称不能为空");
        }

        boolean shouldCreateWorldbook = !Boolean.FALSE.equals(request.getCreateWorldbook())
                && request.getWorldbook() != null;

        WorldbookDetailResponse createdWorldbook = null;
        Long boundWorldbookId = null;

        if (shouldCreateWorldbook) {
            WorkshopWorldbookDraft wbDraft = request.getWorldbook();
            WorldbookRequest wbRequest = new WorldbookRequest();
            wbRequest.setTitle(wbDraft.getTitle());
            wbRequest.setDescription(wbDraft.getDescription());
            wbRequest.setTags(wbDraft.getTags());

            WorldbookDetailResponse wbBase = worldbookService.create(currentUserId, wbRequest);
            boundWorldbookId = wbBase.id();

            List<WorkshopWorldbookEntryDraft> entryDrafts = wbDraft.getEntries() != null
                    ? wbDraft.getEntries()
                    : Collections.emptyList();
            for (WorkshopWorldbookEntryDraft entryDraft : entryDrafts) {
                if (entryDraft == null) {
                    throw BusinessException.badRequest("世界书词条草稿不能为空");
                }
                WorldbookEntryRequest entryReq = new WorldbookEntryRequest();
                entryReq.setTitle(entryDraft.getTitle());
                entryReq.setTriggerMode(entryDraft.getTriggerMode());
                entryReq.setKeywords(entryDraft.getKeywords());
                entryReq.setContent(entryDraft.getContent());
                entryReq.setPriority(entryDraft.getPriority());
                entryReq.setEnabled(entryDraft.getEnabled());
                worldbookService.createEntry(boundWorldbookId, currentUserId, entryReq);
            }

            createdWorldbook = worldbookService.getById(boundWorldbookId, currentUserId);
        }

        CharacterCardRequest cardReq = new CharacterCardRequest();
        cardReq.setName(cardDraft.getName());
        cardReq.setDescription(cardDraft.getDescription());
        cardReq.setPersonality(cardDraft.getPersonality());
        cardReq.setScenario(cardDraft.getScenario());
        cardReq.setFirstMessage(cardDraft.getFirstMessage());
        cardReq.setExampleDialogue(cardDraft.getExampleDialogue());
        cardReq.setSystemPrompt(cardDraft.getSystemPrompt());
        cardReq.setAvatarUrl(cardDraft.getAvatarUrl());
        cardReq.setTags(cardDraft.getTags());
        cardReq.setRpgSchema(cardDraft.getRpgSchema());
        cardReq.setDefaultWorldbookId(boundWorldbookId);

        CharacterCardResponse createdCard = characterCardService.create(currentUserId, cardReq);
        return new WorkshopCommitResponse(createdCard, createdWorldbook);
    }

    private WorkshopCharacterDraft normalizeCharacterDraft(
            JsonNode root,
            String idea,
            List<String> inputTags,
            List<String> personalityKeywords,
            String templateKey,
            RpgTemplatePreset template
    ) {
        JsonNode cardNode = firstPresentObject(root, "characterCard", "character_card", "character");
        if (cardNode == null) {
            cardNode = root;
        }

        WorkshopCharacterDraft draft = new WorkshopCharacterDraft();
        String name = firstText(cardNode, "name", "characterName", "character_name");
        if (name == null) {
            name = "未命名旅伴";
        }
        draft.setName(truncateLength(name, 128));
        draft.setDescription(firstText(cardNode, "description", "bio", "background"));
        draft.setPersonality(firstText(cardNode, "personality", "traits"));
        if (draft.getPersonality() == null && !personalityKeywords.isEmpty()) {
            draft.setPersonality("核心性格关键词：" + String.join("、", personalityKeywords));
        }
        draft.setScenario(firstText(cardNode, "scenario", "setting"));
        draft.setFirstMessage(firstText(cardNode, "firstMessage", "first_message", "first_mes", "greeting"));
        draft.setExampleDialogue(firstText(cardNode, "exampleDialogue", "example_dialogue", "mes_example"));
        draft.setSystemPrompt(firstText(cardNode, "systemPrompt", "system_prompt"));

        String rawAvatar = firstText(cardNode, "avatarUrl", "avatar_url");
        draft.setAvatarUrl(sanitizeAvatarUrl(rawAvatar, idea, inputTags));

        List<String> parsedTags = readStringList(cardNode.get("tags"));
        Set<String> mergedTags = new LinkedHashSet<>();
        mergedTags.addAll(parsedTags);
        mergedTags.addAll(inputTags);
        draft.setTags(new ArrayList<>(mergedTags));

        JsonNode rpgNode = firstPresentObject(cardNode, "rpgSchema", "rpg_schema", "rpg");
        if (rpgNode == null) {
            rpgNode = firstPresentObject(root, "rpgSchema", "rpg_schema");
        }
        draft.setRpgSchema(normalizeRpgSchema(rpgNode, templateKey, template));

        return draft;
    }

    private RpgSchemaConfig normalizeRpgSchema(
            JsonNode rpgNode,
            String templateKey,
            RpgTemplatePreset template
    ) {
        if ("none".equals(templateKey)) {
            RpgSchemaConfig disabled = new RpgSchemaConfig();
            disabled.setEnabled(false);
            disabled.setMode("NONE");
            disabled.setTemplateKey(null);
            return disabled;
        }

        if (rpgNode == null || !rpgNode.isObject()) {
            return buildFallbackRpgSchema(templateKey, template);
        }

        boolean enabled = !rpgNode.has("enabled") || rpgNode.get("enabled").asBoolean(true);
        if (!enabled) {
            RpgSchemaConfig disabled = new RpgSchemaConfig();
            disabled.setEnabled(false);
            disabled.setMode("NONE");
            disabled.setTemplateKey(null);
            return disabled;
        }

        RpgSchemaConfig schema = new RpgSchemaConfig();
        schema.setEnabled(true);

        String mode = firstText(rpgNode, "mode");
        if (mode == null || "NONE".equalsIgnoreCase(mode)) {
            mode = template != null ? template.mode() : "CUSTOM";
        }
        schema.setMode(mode.toUpperCase(Locale.ROOT));

        String resolvedTemplateKey = firstText(rpgNode, "templateKey", "template_key");
        if (resolvedTemplateKey == null && template != null) {
            resolvedTemplateKey = template.templateKey();
        }
        schema.setTemplateKey(resolvedTemplateKey);

        // Stats
        List<RpgStatDefinition> stats = new ArrayList<>();
        Set<String> seenKeys = new LinkedHashSet<>();
        JsonNode statsNode = firstPresentArray(rpgNode, "stats", "attributes");
        if (statsNode != null) {
            int idx = 1;
            for (JsonNode s : statsNode) {
                if (!s.isObject()) {
                    continue;
                }
                String key = firstText(s, "key", "id", "name");
                if (key == null) {
                    key = "stat_" + idx;
                }
                key = key.replaceAll("\\s+", "_");
                if (!seenKeys.add(key)) {
                    key = key + "_" + idx;
                    seenKeys.add(key);
                }
                String label = firstText(s, "label", "displayName", "title");
                if (label == null) {
                    label = key;
                }
                int minVal = readInt(s, 0, "minValue", "min_value", "min");
                int maxVal = readInt(s, 100, "maxValue", "max_value", "max");
                if (minVal > maxVal) {
                    int tmp = minVal;
                    minVal = maxVal;
                    maxVal = tmp;
                }
                int initVal = readInt(s, Math.max(minVal, Math.min(maxVal, 20)), "initialValue", "initial_value", "initial", "value");
                initVal = Math.max(minVal, Math.min(maxVal, initVal));
                stats.add(new RpgStatDefinition(key, label, initVal, minVal, maxVal));
                idx++;
            }
        }
        if (stats.isEmpty() && template != null && template.schema() != null) {
            for (RpgStatDefinition st : template.schema().getStats()) {
                stats.add(new RpgStatDefinition(st.getKey(), st.getLabel(), st.getInitialValue(), st.getMinValue(), st.getMaxValue()));
                seenKeys.add(st.getKey());
            }
        }
        schema.setStats(stats);

        List<String> statusTags = readStringList(firstPresentNode(rpgNode, "statusTags", "status_tags"));
        if (statusTags.isEmpty() && template != null && template.schema() != null) {
            statusTags = new ArrayList<>(template.schema().getStatusTags());
        }
        schema.setStatusTags(statusTags);

        List<String> initialItems = readStringList(firstPresentNode(rpgNode, "initialItems", "initial_items", "items"));
        if (initialItems.isEmpty() && template != null && template.schema() != null) {
            initialItems = new ArrayList<>(template.schema().getInitialItems());
        }
        schema.setInitialItems(initialItems);

        // Trigger rules
        List<RpgTriggerRule> rules = new ArrayList<>();
        JsonNode rulesNode = firstPresentArray(rpgNode, "triggerRules", "trigger_rules", "rules");
        String defaultStatKey = stats.isEmpty() ? "affection" : stats.get(0).getKey();
        if (rulesNode != null) {
            int rIdx = 1;
            for (JsonNode r : rulesNode) {
                if (!r.isObject()) {
                    continue;
                }
                RpgTriggerRule normalizedRule = normalizeTriggerRule(r, rIdx, defaultStatKey);
                if (normalizedRule != null) {
                    rules.add(normalizedRule);
                    rIdx++;
                }
            }
        }
        if (rules.isEmpty() && template != null && template.schema() != null) {
            rules = cloneTriggerRules(template.schema().getTriggerRules());
        }
        schema.setTriggerRules(rules);

        rpgTemplateService.validateAndNormalize(schema);
        return schema;
    }

    private RpgTriggerRule normalizeTriggerRule(JsonNode r, int index, String defaultStatKey) {
        String id = firstText(r, "id");
        if (id == null) {
            id = "ws_rule_" + index;
        }
        String triggerMode = firstText(r, "triggerMode", "trigger_mode");
        if (triggerMode == null || (!"ONCE".equalsIgnoreCase(triggerMode) && !"DYNAMIC".equalsIgnoreCase(triggerMode))) {
            triggerMode = "ONCE";
        } else {
            triggerMode = triggerMode.toUpperCase(Locale.ROOT);
        }
        boolean enabled = !r.has("enabled") || r.get("enabled").asBoolean(true);

        JsonNode condNode = firstPresentObject(r, "condition");
        RpgTriggerCondition condition;
        if (condNode != null) {
            String rawType = firstText(condNode, "type");
            String condType = rawType != null ? rawType.toUpperCase(Locale.ROOT) : "STAT_COMPARE";
            if ("STATUS_HAS".equals(condType)) {
                String tag = firstText(condNode, "tagOrItem", "tag_or_item", "tag", "value");
                condition = RpgTriggerCondition.statusHas(tag != null ? tag : "信赖");
            } else if ("ITEM_HAS".equals(condType)) {
                String item = firstText(condNode, "tagOrItem", "tag_or_item", "item", "value");
                condition = RpgTriggerCondition.itemHas(item != null ? item : "关键信物");
            } else {
                String statKey = firstText(condNode, "statKey", "stat_key", "key");
                if (statKey == null) {
                    statKey = defaultStatKey;
                }
                String op = firstText(condNode, "operator", "op");
                if (op == null || !VALID_OPERATORS.contains(op)) {
                    op = ">=";
                }
                int targetVal = readInt(condNode, 60, "targetValue", "target_value", "threshold", "value");
                condition = RpgTriggerCondition.statCompare(statKey, op, targetVal);
            }
        } else {
            condition = RpgTriggerCondition.statCompare(defaultStatKey, ">=", 60);
        }

        String milestoneTitle = firstText(r, "milestoneTitle", "milestone_title", "title");
        String name = firstText(r, "name");
        if (milestoneTitle == null) {
            milestoneTitle = name != null ? name : ("命运阶段解锁 #" + index);
        }
        if (name == null) {
            name = milestoneTitle;
        }

        String hiddenPersona = firstText(r, "hiddenPersonaInjection", "hidden_persona_injection", "injection", "description");
        if (hiddenPersona == null) {
            hiddenPersona = "达成「" + milestoneTitle + "」后，角色对玩家的态度发生关键转变并揭示隐藏伏笔。";
        }

        return new RpgTriggerRule(id, name, enabled, triggerMode, condition, hiddenPersona, milestoneTitle);
    }

    private WorkshopWorldbookDraft normalizeWorldbookDraft(
            JsonNode root,
            WorkshopCharacterDraft cardDraft,
            String idea,
            List<String> inputTags
    ) {
        JsonNode wbNode = firstPresentObject(root, "worldbook", "world_book", "lorebook");

        WorkshopWorldbookDraft draft = new WorkshopWorldbookDraft();
        String title = wbNode != null ? firstText(wbNode, "title", "name") : null;
        if (title == null) {
            title = cardDraft.getName() + "·世界观设定集";
        }
        draft.setTitle(truncateLength(title, 128));

        String description = wbNode != null ? firstText(wbNode, "description", "summary") : null;
        if (description == null) {
            description = "围绕「" + idea + "」自动构建的配套世界观设定集。";
        }
        draft.setDescription(description);

        Set<String> mergedTags = new LinkedHashSet<>();
        if (wbNode != null) {
            mergedTags.addAll(readStringList(wbNode.get("tags")));
        }
        mergedTags.addAll(inputTags);
        mergedTags.addAll(cardDraft.getTags());
        draft.setTags(new ArrayList<>(mergedTags));

        List<WorkshopWorldbookEntryDraft> entries = new ArrayList<>();
        JsonNode entriesNode = wbNode != null ? firstPresentArray(wbNode, "entries", "items") : null;
        if (entriesNode != null) {
            int idx = 1;
            for (JsonNode e : entriesNode) {
                if (!e.isObject()) {
                    continue;
                }
                String entryTitle = firstText(e, "title", "name");
                String entryContent = firstText(e, "content", "description", "text");
                if (entryContent == null) {
                    continue;
                }
                if (entryTitle == null) {
                    entryTitle = "世界设定词条 #" + idx;
                }
                String rawMode = firstText(e, "triggerMode", "trigger_mode", "mode");
                String triggerMode = "CONSTANT".equalsIgnoreCase(rawMode) ? "CONSTANT" : "KEYWORD";

                List<String> keywords = readStringList(firstPresentNode(e, "keywords", "keys"));
                if ("CONSTANT".equals(triggerMode)) {
                    keywords = new ArrayList<>();
                } else if (keywords.isEmpty()) {
                    keywords = new ArrayList<>();
                    keywords.add(truncateLength(entryTitle, 24));
                    if (!inputTags.isEmpty()) {
                        keywords.add(inputTags.get(0));
                    }
                }

                int priority = readInt(e, Math.max(10, 110 - idx * 10), "priority", "order");
                priority = Math.max(0, Math.min(9999, priority));
                boolean enabled = !e.has("enabled") || e.get("enabled").asBoolean(true);

                WorkshopWorldbookEntryDraft entryDraft = new WorkshopWorldbookEntryDraft();
                entryDraft.setTitle(truncateLength(entryTitle, 128));
                entryDraft.setTriggerMode(triggerMode);
                entryDraft.setKeywords(keywords);
                entryDraft.setContent(entryContent);
                entryDraft.setPriority(priority);
                entryDraft.setEnabled(enabled);
                entries.add(entryDraft);
                idx++;
            }
        }

        draft.setEntries(entries);
        return draft;
    }

    private RpgSchemaConfig buildFallbackRpgSchema(String templateKey, RpgTemplatePreset template) {
        if (template != null && template.schema() != null) {
            RpgSchemaConfig src = template.schema();
            RpgSchemaConfig copy = new RpgSchemaConfig();
            copy.setEnabled(true);
            copy.setMode(src.getMode());
            copy.setTemplateKey(template.templateKey());
            List<RpgStatDefinition> stats = new ArrayList<>();
            for (RpgStatDefinition s : src.getStats()) {
                stats.add(new RpgStatDefinition(s.getKey(), s.getLabel(), s.getInitialValue(), s.getMinValue(), s.getMaxValue()));
            }
            copy.setStats(stats);
            copy.setStatusTags(new ArrayList<>(src.getStatusTags()));
            copy.setInitialItems(new ArrayList<>(src.getInitialItems()));
            copy.setTriggerRules(cloneTriggerRules(src.getTriggerRules()));
            return copy;
        }
        RpgSchemaConfig custom = new RpgSchemaConfig();
        custom.setEnabled(true);
        custom.setMode("CUSTOM");
        custom.setTemplateKey(null);
        custom.setStats(new ArrayList<>(List.of(
                new RpgStatDefinition("affection", "好感度", 20, 0, 100),
                new RpgStatDefinition("trust", "信赖度", 15, 0, 100)
        )));
        custom.setStatusTags(new ArrayList<>(List.of("初识旅人")));
        custom.setInitialItems(new ArrayList<>(List.of("旧日信物")));
        custom.setTriggerRules(new ArrayList<>(List.of(
                new RpgTriggerRule(
                        "ws_fallback_1",
                        "好感度升温",
                        true,
                        "ONCE",
                        RpgTriggerCondition.statCompare("affection", ">=", 60),
                        "角色对玩家放下防备，开始吐露隐藏心声。",
                        "心防松动"
                ),
                new RpgTriggerRule(
                        "ws_fallback_2",
                        "深度信赖达成",
                        true,
                        "ONCE",
                        RpgTriggerCondition.statCompare("trust", ">=", 70),
                        "角色完全信任玩家，愿意揭示尘封秘密与关键线索。",
                        "秘密托付"
                )
        )));
        return custom;
    }

    private List<RpgTriggerRule> cloneTriggerRules(List<RpgTriggerRule> source) {
        List<RpgTriggerRule> result = new ArrayList<>();
        if (source == null) {
            return result;
        }
        for (RpgTriggerRule rule : source) {
            RpgTriggerCondition c = rule.getCondition();
            RpgTriggerCondition condCopy = new RpgTriggerCondition();
            if (c != null) {
                condCopy.setType(c.getType());
                condCopy.setStatKey(c.getStatKey());
                condCopy.setOperator(c.getOperator());
                condCopy.setTargetValue(c.getTargetValue());
                condCopy.setTagOrItem(c.getTagOrItem());
            }
            result.add(new RpgTriggerRule(
                    rule.getId(),
                    rule.getName(),
                    rule.isEnabled(),
                    rule.getTriggerMode(),
                    condCopy,
                    rule.getHiddenPersonaInjection(),
                    rule.getMilestoneTitle()
            ));
        }
        return result;
    }

    private RpgTemplatePreset findTemplateByKey(String templateKey) {
        if ("none".equals(templateKey) || "custom".equals(templateKey)) {
            return null;
        }
        for (RpgTemplatePreset preset : rpgTemplateService.listTemplates()) {
            if (preset.templateKey().equalsIgnoreCase(templateKey)) {
                return preset;
            }
        }
        return null;
    }

    private String normalizeTemplateKey(String raw) {
        if (raw == null || raw.isBlank()) {
            return "romance_sim";
        }
        return raw.trim().toLowerCase(Locale.ROOT);
    }

    private String sanitizeAvatarUrl(String rawAvatar, String idea, List<String> tags) {
        if (rawAvatar != null) {
            String trimmed = rawAvatar.trim();
            if (trimmed.startsWith("/presets/") || trimmed.startsWith("/uploads/")) {
                return trimmed;
            }
        }
        String combined = (idea + " " + String.join(" ", tags)).toLowerCase(Locale.ROOT);
        if (combined.contains("骑士") || combined.contains("剑")) {
            return "/presets/preset-knight.png";
        }
        if (combined.contains("侦探") || combined.contains("悬疑") || combined.contains("赛博")) {
            return "/presets/preset-detective.png";
        }
        if (combined.contains("炼金") || combined.contains("魔药")) {
            return "/presets/preset-alchemist.png";
        }
        if (combined.contains("诗人") || combined.contains("酒馆")) {
            return "/presets/preset-bard.png";
        }
        if (combined.contains("恋爱") || combined.contains("贵族") || combined.contains("校园")) {
            return "/presets/preset-lady.png";
        }
        return "/presets/preset-mage.png";
    }

    private JsonNode firstPresentObject(JsonNode parent, String... fieldNames) {
        if (parent == null || !parent.isObject()) {
            return null;
        }
        for (String name : fieldNames) {
            JsonNode node = parent.get(name);
            if (node != null && node.isObject()) {
                return node;
            }
        }
        return null;
    }

    private JsonNode firstPresentArray(JsonNode parent, String... fieldNames) {
        if (parent == null || !parent.isObject()) {
            return null;
        }
        for (String name : fieldNames) {
            JsonNode node = parent.get(name);
            if (node != null && node.isArray()) {
                return node;
            }
        }
        return null;
    }

    private JsonNode firstPresentNode(JsonNode parent, String... fieldNames) {
        if (parent == null || !parent.isObject()) {
            return null;
        }
        for (String name : fieldNames) {
            JsonNode node = parent.get(name);
            if (node != null && !node.isNull()) {
                return node;
            }
        }
        return null;
    }

    private String firstText(JsonNode parent, String... fieldNames) {
        if (parent == null || !parent.isObject()) {
            return null;
        }
        for (String name : fieldNames) {
            JsonNode node = parent.get(name);
            if (node != null && !node.isNull()) {
                String text = node.isTextual() ? node.asText() : node.asText(null);
                if (text != null && !text.trim().isEmpty()) {
                    return text.trim();
                }
            }
        }
        return null;
    }

    private int readInt(JsonNode parent, int defaultValue, String... fieldNames) {
        if (parent == null || !parent.isObject()) {
            return defaultValue;
        }
        for (String name : fieldNames) {
            JsonNode node = parent.get(name);
            if (node != null && !node.isNull()) {
                if (node.isNumber()) {
                    return node.asInt();
                }
                if (node.isTextual()) {
                    try {
                        return Integer.parseInt(node.asText().trim());
                    } catch (NumberFormatException ignored) {
                        // continue trying next candidate
                    }
                }
            }
        }
        return defaultValue;
    }

    private List<String> readStringList(JsonNode node) {
        if (node == null || node.isNull()) {
            return new ArrayList<>();
        }
        Set<String> deduped = new LinkedHashSet<>();
        if (node.isArray()) {
            for (JsonNode item : node) {
                if (item != null && !item.isNull()) {
                    String val = item.asText().trim();
                    if (!val.isEmpty()) {
                        deduped.add(val);
                    }
                }
            }
        } else if (node.isTextual()) {
            for (String part : node.asText().split("[,，、;；\\n]")) {
                String val = part.trim();
                if (!val.isEmpty()) {
                    deduped.add(val);
                }
            }
        }
        return new ArrayList<>(deduped);
    }

    private List<String> normalizeStringList(List<String> input) {
        if (input == null || input.isEmpty()) {
            return Collections.emptyList();
        }
        Set<String> deduped = new LinkedHashSet<>();
        for (String item : input) {
            if (item != null) {
                String trimmed = item.trim();
                if (!trimmed.isEmpty()) {
                    deduped.add(trimmed);
                }
            }
        }
        return new ArrayList<>(deduped);
    }

    private String normalizeNullableText(String text) {
        if (text == null) {
            return null;
        }
        String trimmed = text.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String truncateLength(String text, int maxLen) {
        if (text == null || text.length() <= maxLen) {
            return text;
        }
        return text.substring(0, maxLen);
    }
}
