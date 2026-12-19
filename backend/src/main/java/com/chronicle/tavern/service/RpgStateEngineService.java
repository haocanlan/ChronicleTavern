package com.chronicle.tavern.service;

import com.chronicle.tavern.dto.*;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.util.*;

@Service
public class RpgStateEngineService {

    public static final String SOURCE_LLM = "LLM";
    public static final String SOURCE_MANUAL = "MANUAL";
    public static final String SOURCE_FALLBACK = "FALLBACK";
    public static final String SOURCE_INTERRUPTED = "INTERRUPTED";

    public static final String DEGRADE_MISSING_TAG = "MISSING_TAG";
    public static final String DEGRADE_MALFORMED_JSON = "MALFORMED_JSON";
    public static final String DEGRADE_INTERRUPTED = "INTERRUPTED";

    private static final TypeReference<Map<String, Object>> MAP_TYPE_REF = new TypeReference<>() {};

    private static final Map<String, String> EMOTION_ALIASES = Map.ofEntries(
            Map.entry("平静", "neutral"),
            Map.entry("默认", "neutral"),
            Map.entry("普通", "neutral"),
            Map.entry("开心", "happy"),
            Map.entry("高兴", "happy"),
            Map.entry("愉悦", "happy"),
            Map.entry("微笑", "happy"),
            Map.entry("害羞", "shy"),
            Map.entry("羞涩", "shy"),
            Map.entry("脸红", "shy"),
            Map.entry("愤怒", "angry"),
            Map.entry("生气", "angry"),
            Map.entry("恼怒", "angry"),
            Map.entry("悲伤", "sad"),
            Map.entry("难过", "sad"),
            Map.entry("忧伤", "sad"),
            Map.entry("失落", "sad"),
            Map.entry("惊讶", "surprised"),
            Map.entry("震惊", "surprised"),
            Map.entry("吃惊", "surprised")
    );

    private final ObjectMapper objectMapper;

    public RpgStateEngineService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public record StateTransitionResult(
            RpgStateSnapshot snapshot,
            RpgStateDelta delta,
            List<RpgUnlockedMilestone> activeMilestones
    ) {
    }

    public RpgSchemaConfig parseEnabledSchema(String rpgSchemaJson) {
        if (rpgSchemaJson == null || rpgSchemaJson.isBlank()) {
            return null;
        }
        try {
            RpgSchemaConfig schema = objectMapper.readValue(rpgSchemaJson, RpgSchemaConfig.class);
            if (schema == null || !schema.isEnabled()) {
                return null;
            }
            return schema;
        } catch (JsonProcessingException ex) {
            return null;
        }
    }

    public RpgStateSnapshot buildInitialSnapshot(RpgSchemaConfig schema) {
        if (schema == null || !schema.isEnabled()) {
            return null;
        }
        RpgStateSnapshot snapshot = new RpgStateSnapshot();
        snapshot.setEnabled(true);
        snapshot.setMode(schema.getMode() != null && !schema.getMode().isBlank() ? schema.getMode() : "CUSTOM");
        snapshot.setEmotion("neutral");

        Map<String, Integer> stats = new LinkedHashMap<>();
        if (schema.getStats() != null) {
            for (RpgStatDefinition def : schema.getStats()) {
                if (def != null && def.getKey() != null && !def.getKey().isBlank()) {
                    stats.put(def.getKey().trim(), clamp(def.getInitialValue(), def.getMinValue(), def.getMaxValue()));
                }
            }
        }
        snapshot.setStats(stats);
        snapshot.setStatusTags(normalizeUniqueList(schema.getStatusTags()));
        snapshot.setItems(normalizeUniqueList(schema.getInitialItems()));
        snapshot.setUnlockedRuleIds(new ArrayList<>());
        snapshot.setActiveRuleIds(new ArrayList<>());

        // Evaluate rules once so any initially-met rules are reflected cleanly
        RuleEvaluationResult eval = evaluateTriggerRules(schema, snapshot, Set.of(), Set.of());
        snapshot.setUnlockedRuleIds(eval.unlockedRuleIds());
        snapshot.setActiveRuleIds(eval.activeRuleIds());
        return snapshot;
    }

    public String buildInitialSnapshotJson(String rpgSchemaJson) {
        RpgSchemaConfig schema = parseEnabledSchema(rpgSchemaJson);
        if (schema == null) {
            return null;
        }
        return toJson(buildInitialSnapshot(schema));
    }

    public RpgStateSnapshot parseOrInitSnapshot(String snapshotJson, RpgSchemaConfig schema) {
        if (schema == null || !schema.isEnabled()) {
            return null;
        }
        RpgStateSnapshot base = buildInitialSnapshot(schema);
        if (snapshotJson == null || snapshotJson.isBlank()) {
            return base;
        }
        try {
            RpgStateSnapshot parsed = objectMapper.readValue(snapshotJson, RpgStateSnapshot.class);
            if (parsed == null) {
                return base;
            }
            RpgStateSnapshot normalized = new RpgStateSnapshot();
            normalized.setEnabled(true);
            normalized.setMode(schema.getMode() != null && !schema.getMode().isBlank() ? schema.getMode() : "CUSTOM");
            normalized.setEmotion(normalizeEmotion(parsed.getEmotion(), "neutral"));

            Map<String, Integer> normalizedStats = new LinkedHashMap<>();
            Map<String, Integer> parsedStats = parsed.getStats() != null ? parsed.getStats() : Collections.emptyMap();
            if (schema.getStats() != null) {
                for (RpgStatDefinition def : schema.getStats()) {
                    if (def == null || def.getKey() == null || def.getKey().isBlank()) {
                        continue;
                    }
                    String key = def.getKey().trim();
                    int rawVal = parsedStats.containsKey(key) && parsedStats.get(key) != null
                            ? parsedStats.get(key)
                            : def.getInitialValue();
                    normalizedStats.put(key, clamp(rawVal, def.getMinValue(), def.getMaxValue()));
                }
            }
            normalized.setStats(normalizedStats);
            normalized.setStatusTags(normalizeUniqueList(parsed.getStatusTags()));
            normalized.setItems(normalizeUniqueList(parsed.getItems()));

            Set<String> prevUnlocked = new LinkedHashSet<>(normalizeUniqueList(parsed.getUnlockedRuleIds()));
            Set<String> prevActive = parsed.getActiveRuleIds() != null && !parsed.getActiveRuleIds().isEmpty()
                    ? new LinkedHashSet<>(normalizeUniqueList(parsed.getActiveRuleIds()))
                    : prevUnlocked;

            RuleEvaluationResult eval = evaluateTriggerRules(schema, normalized, prevUnlocked, prevActive);
            normalized.setUnlockedRuleIds(eval.unlockedRuleIds());
            normalized.setActiveRuleIds(eval.activeRuleIds());
            return normalized;
        } catch (JsonProcessingException ex) {
            return base;
        }
    }

    public StateTransitionResult applyLlmDelta(
            RpgSchemaConfig schema,
            RpgStateSnapshot parentSnapshot,
            Map<String, Object> rawDeltaMap
    ) {
        RpgStateSnapshot base = parentSnapshot != null ? parentSnapshot.copy() : buildInitialSnapshot(schema);
        if (schema == null || !schema.isEnabled() || base == null) {
            return null;
        }
        if (rawDeltaMap == null) {
            return buildDegradedTransition(schema, base, DEGRADE_MISSING_TAG, SOURCE_FALLBACK);
        }

        RpgStateSnapshot next = base.copy();
        RpgStateDelta delta = new RpgStateDelta();
        delta.setApplied(true);
        delta.setDegraded(false);
        delta.setDegradeReason(null);
        delta.setSource(SOURCE_LLM);
        delta.setPreviousEmotion(base.getEmotion());

        // 1. Apply stat deltas with strict [minValue, maxValue] clamping
        Map<String, Integer> requestedStatDeltas = extractStatDeltas(rawDeltaMap);
        List<RpgStatChange> statChanges = new ArrayList<>();
        if (schema.getStats() != null) {
            for (RpgStatDefinition def : schema.getStats()) {
                if (def == null || def.getKey() == null || def.getKey().isBlank()) {
                    continue;
                }
                String key = def.getKey().trim();
                int before = next.getStats().getOrDefault(key, def.getInitialValue());
                Integer reqDelta = requestedStatDeltas.get(key);
                if (reqDelta == null || reqDelta == 0) {
                    continue;
                }
                long rawAfter = (long) before + reqDelta;
                int after = clampLong(rawAfter, def.getMinValue(), def.getMaxValue());
                boolean clamped = rawAfter != after;
                int actualDelta = after - before;
                next.getStats().put(key, after);
                statChanges.add(new RpgStatChange(
                        key,
                        def.getLabel() != null ? def.getLabel() : key,
                        before,
                        reqDelta,
                        actualDelta,
                        after,
                        def.getMinValue(),
                        def.getMaxValue(),
                        clamped
                ));
            }
        }
        delta.setStatChanges(statChanges);

        // 2. Apply emotion update
        String rawEmotion = extractStringField(rawDeltaMap, "emotion", "moodEmotion");
        String nextEmotion = (rawEmotion != null && !rawEmotion.isBlank())
                ? normalizeEmotion(rawEmotion, base.getEmotion())
                : base.getEmotion();
        next.setEmotion(nextEmotion);
        delta.setEmotion(nextEmotion);

        // 3. Apply status tag updates (deduplicated)
        ListUpdateResult tagUpdate = applyListChanges(
                base.getStatusTags(),
                rawDeltaMap,
                List.of("addTags", "addStatusTags", "add_tags"),
                List.of("removeTags", "removeStatusTags", "remove_tags"),
                "statusTags"
        );
        next.setStatusTags(tagUpdate.resultList());
        delta.setAddedTags(tagUpdate.added());
        delta.setRemovedTags(tagUpdate.removed());

        // 4. Apply inventory item updates (deduplicated)
        ListUpdateResult itemUpdate = applyListChanges(
                base.getItems(),
                rawDeltaMap,
                List.of("addItems", "addInventory", "add_items"),
                List.of("removeItems", "removeInventory", "remove_items"),
                "inventory"
        );
        next.setItems(itemUpdate.resultList());
        delta.setAddedItems(itemUpdate.added());
        delta.setRemovedItems(itemUpdate.removed());

        // 5. Extract change reason
        String reason = extractStringField(rawDeltaMap, "reason", "changeReason", "summary");
        if (reason != null && reason.length() > 200) {
            reason = reason.substring(0, 200);
        }
        delta.setReason(reason);

        // 6. Re-evaluate trigger rules & milestones
        Set<String> prevUnlocked = new LinkedHashSet<>(normalizeUniqueList(base.getUnlockedRuleIds()));
        Set<String> prevActive = new LinkedHashSet<>(normalizeUniqueList(base.getActiveRuleIds()));
        RuleEvaluationResult eval = evaluateTriggerRules(schema, next, prevUnlocked, prevActive);
        next.setUnlockedRuleIds(eval.unlockedRuleIds());
        next.setActiveRuleIds(eval.activeRuleIds());
        delta.setNewlyUnlockedMilestones(eval.newlyUnlockedMilestones());
        delta.setDeactivatedRuleIds(eval.deactivatedRuleIds());

        return new StateTransitionResult(next, delta, eval.activeMilestones());
    }

    public StateTransitionResult buildDegradedTransition(
            RpgSchemaConfig schema,
            RpgStateSnapshot parentSnapshot,
            String degradeReason,
            String source
    ) {
        RpgStateSnapshot preserved = parentSnapshot != null ? parentSnapshot.copy() : buildInitialSnapshot(schema);
        if (preserved == null) {
            return null;
        }
        RpgStateDelta delta = new RpgStateDelta();
        delta.setApplied(false);
        delta.setDegraded(true);
        delta.setDegradeReason(degradeReason);
        delta.setSource(source != null ? source : SOURCE_FALLBACK);
        delta.setEmotion(preserved.getEmotion());
        delta.setPreviousEmotion(preserved.getEmotion());
        delta.setReason(switch (degradeReason != null ? degradeReason : "") {
            case DEGRADE_MALFORMED_JSON -> "模型返回的状态标签 JSON 畸形，已平滑沿用上一节点状态快照";
            case DEGRADE_INTERRUPTED -> "生成已中断，状态快照保持不变";
            default -> "本回合未检测到状态更新标签，已平滑沿用上一节点状态快照";
        });

        List<RpgUnlockedMilestone> activeMilestones = resolveActiveMilestones(schema, preserved);
        return new StateTransitionResult(preserved, delta, activeMilestones);
    }

    public StateTransitionResult applyManualOverride(
            RpgSchemaConfig schema,
            RpgStateSnapshot currentSnapshot,
            UpdateRpgStateRequest request
    ) {
        RpgStateSnapshot base = currentSnapshot != null ? currentSnapshot.copy() : buildInitialSnapshot(schema);
        if (schema == null || !schema.isEnabled() || base == null) {
            return null;
        }

        RpgStateSnapshot next = base.copy();
        RpgStateDelta delta = new RpgStateDelta();
        delta.setApplied(true);
        delta.setDegraded(false);
        delta.setDegradeReason(null);
        delta.setSource(SOURCE_MANUAL);
        delta.setPreviousEmotion(base.getEmotion());

        // 1. Update stats with strict boundary clamping
        List<RpgStatChange> statChanges = new ArrayList<>();
        Map<String, Integer> requestedStats = request.getStats() != null ? request.getStats() : Collections.emptyMap();
        if (schema.getStats() != null) {
            for (RpgStatDefinition def : schema.getStats()) {
                if (def == null || def.getKey() == null || def.getKey().isBlank()) {
                    continue;
                }
                String key = def.getKey().trim();
                int before = next.getStats().getOrDefault(key, def.getInitialValue());
                if (!requestedStats.containsKey(key) || requestedStats.get(key) == null) {
                    continue;
                }
                int requestedValue = requestedStats.get(key);
                int clampedAfter = clamp(requestedValue, def.getMinValue(), def.getMaxValue());
                boolean clamped = requestedValue != clampedAfter;
                int requestedDelta = requestedValue - before;
                int actualDelta = clampedAfter - before;
                next.getStats().put(key, clampedAfter);
                if (actualDelta != 0 || clamped) {
                    statChanges.add(new RpgStatChange(
                            key,
                            def.getLabel() != null ? def.getLabel() : key,
                            before,
                            requestedDelta,
                            actualDelta,
                            clampedAfter,
                            def.getMinValue(),
                            def.getMaxValue(),
                            clamped
                    ));
                }
            }
        }
        delta.setStatChanges(statChanges);

        // 2. Update emotion if provided
        String nextEmotion = (request.getEmotion() != null && !request.getEmotion().isBlank())
                ? normalizeEmotion(request.getEmotion(), base.getEmotion())
                : base.getEmotion();
        next.setEmotion(nextEmotion);
        delta.setEmotion(nextEmotion);

        // 3. Replace status tags if provided
        if (request.getStatusTags() != null) {
            List<String> normalizedTags = normalizeUniqueList(request.getStatusTags());
            next.setStatusTags(normalizedTags);
            delta.setAddedTags(diffAdded(base.getStatusTags(), normalizedTags));
            delta.setRemovedTags(diffRemoved(base.getStatusTags(), normalizedTags));
        }

        // 4. Replace inventory items if provided
        if (request.getItems() != null) {
            List<String> normalizedItems = normalizeUniqueList(request.getItems());
            next.setItems(normalizedItems);
            delta.setAddedItems(diffAdded(base.getItems(), normalizedItems));
            delta.setRemovedItems(diffRemoved(base.getItems(), normalizedItems));
        }

        String reason = request.getReason() != null && !request.getReason().isBlank()
                ? request.getReason().trim()
                : "玩家手动纠偏";
        delta.setReason(reason);

        // 5. Re-evaluate trigger rules
        Set<String> prevUnlocked = new LinkedHashSet<>(normalizeUniqueList(base.getUnlockedRuleIds()));
        Set<String> prevActive = new LinkedHashSet<>(normalizeUniqueList(base.getActiveRuleIds()));
        RuleEvaluationResult eval = evaluateTriggerRules(schema, next, prevUnlocked, prevActive);
        next.setUnlockedRuleIds(eval.unlockedRuleIds());
        next.setActiveRuleIds(eval.activeRuleIds());
        delta.setNewlyUnlockedMilestones(eval.newlyUnlockedMilestones());
        delta.setDeactivatedRuleIds(eval.deactivatedRuleIds());

        return new StateTransitionResult(next, delta, eval.activeMilestones());
    }

    public List<RpgUnlockedMilestone> resolveActiveMilestones(RpgSchemaConfig schema, RpgStateSnapshot snapshot) {
        if (schema == null || !schema.isEnabled() || snapshot == null || schema.getTriggerRules() == null) {
            return Collections.emptyList();
        }
        Set<String> unlocked = new LinkedHashSet<>(normalizeUniqueList(snapshot.getUnlockedRuleIds()));
        Set<String> active = new LinkedHashSet<>(normalizeUniqueList(snapshot.getActiveRuleIds()));
        List<RpgUnlockedMilestone> result = new ArrayList<>();

        for (RpgTriggerRule rule : schema.getTriggerRules()) {
            if (rule == null || !rule.isEnabled() || rule.getId() == null || rule.getId().isBlank()) {
                continue;
            }
            String ruleId = rule.getId().trim();
            boolean isOnce = "ONCE".equalsIgnoreCase(rule.getTriggerMode());
            boolean isActive;
            if (isOnce) {
                isActive = unlocked.contains(ruleId) || active.contains(ruleId) || isConditionMet(rule.getCondition(), snapshot);
            } else {
                isActive = isConditionMet(rule.getCondition(), snapshot);
            }
            if (isActive) {
                result.add(toMilestone(rule));
            }
        }
        return result;
    }

    public Map<String, Object> snapshotToMap(RpgStateSnapshot snapshot) {
        if (snapshot == null) {
            return null;
        }
        return objectMapper.convertValue(snapshot, MAP_TYPE_REF);
    }

    public String toJson(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            return null;
        }
    }

    public JsonNode toJsonNode(Object value) {
        if (value == null) {
            return null;
        }
        return objectMapper.valueToTree(value);
    }

    // ---- Internal helpers ----

    private record RuleEvaluationResult(
            List<String> unlockedRuleIds,
            List<String> activeRuleIds,
            List<RpgUnlockedMilestone> newlyUnlockedMilestones,
            List<RpgUnlockedMilestone> activeMilestones,
            List<String> deactivatedRuleIds
    ) {
    }

    private RuleEvaluationResult evaluateTriggerRules(
            RpgSchemaConfig schema,
            RpgStateSnapshot snapshot,
            Set<String> prevUnlocked,
            Set<String> prevActive
    ) {
        LinkedHashSet<String> nextUnlocked = new LinkedHashSet<>(prevUnlocked);
        LinkedHashSet<String> nextActive = new LinkedHashSet<>();
        List<RpgUnlockedMilestone> newlyUnlocked = new ArrayList<>();
        List<RpgUnlockedMilestone> activeMilestones = new ArrayList<>();
        List<String> deactivated = new ArrayList<>();

        if (schema != null && schema.getTriggerRules() != null) {
            for (RpgTriggerRule rule : schema.getTriggerRules()) {
                if (rule == null || !rule.isEnabled() || rule.getId() == null || rule.getId().isBlank()) {
                    continue;
                }
                String ruleId = rule.getId().trim();
                boolean isOnce = "ONCE".equalsIgnoreCase(rule.getTriggerMode());
                boolean conditionMet = isConditionMet(rule.getCondition(), snapshot);

                if (isOnce) {
                    boolean wasUnlocked = prevUnlocked.contains(ruleId);
                    if (wasUnlocked || conditionMet) {
                        nextUnlocked.add(ruleId);
                        nextActive.add(ruleId);
                        RpgUnlockedMilestone milestone = toMilestone(rule);
                        activeMilestones.add(milestone);
                        if (!wasUnlocked && conditionMet) {
                            newlyUnlocked.add(milestone);
                        }
                    }
                } else {
                    // DYNAMIC rule
                    boolean wasActive = prevActive.contains(ruleId);
                    if (conditionMet) {
                        nextActive.add(ruleId);
                        RpgUnlockedMilestone milestone = toMilestone(rule);
                        activeMilestones.add(milestone);
                        if (!wasActive) {
                            newlyUnlocked.add(milestone);
                        }
                    } else if (wasActive) {
                        deactivated.add(ruleId);
                    }
                }
            }
        }

        return new RuleEvaluationResult(
                new ArrayList<>(nextUnlocked),
                new ArrayList<>(nextActive),
                newlyUnlocked,
                activeMilestones,
                deactivated
        );
    }

    private boolean isConditionMet(RpgTriggerCondition condition, RpgStateSnapshot snapshot) {
        if (condition == null || condition.getType() == null || snapshot == null) {
            return false;
        }
        String type = condition.getType().trim().toUpperCase(Locale.ROOT);
        if ("STAT_COMPARE".equals(type)) {
            if (condition.getStatKey() == null || condition.getOperator() == null || condition.getTargetValue() == null) {
                return false;
            }
            Integer actual = snapshot.getStats().get(condition.getStatKey().trim());
            if (actual == null) {
                return false;
            }
            int target = condition.getTargetValue();
            return switch (condition.getOperator().trim()) {
                case ">=" -> actual >= target;
                case ">" -> actual > target;
                case "<=" -> actual <= target;
                case "<" -> actual < target;
                case "==" -> actual == target;
                case "!=" -> actual != target;
                default -> false;
            };
        }
        if ("STATUS_HAS".equals(type)) {
            if (condition.getTagOrItem() == null || condition.getTagOrItem().isBlank()) {
                return false;
            }
            String expected = condition.getTagOrItem().trim();
            return snapshot.getStatusTags().stream().anyMatch(tag -> expected.equals(tag));
        }
        if ("ITEM_HAS".equals(type)) {
            if (condition.getTagOrItem() == null || condition.getTagOrItem().isBlank()) {
                return false;
            }
            String expected = condition.getTagOrItem().trim();
            return snapshot.getItems().stream().anyMatch(item -> expected.equals(item));
        }
        return false;
    }

    private RpgUnlockedMilestone toMilestone(RpgTriggerRule rule) {
        String id = rule.getId() != null ? rule.getId().trim() : "rule";
        String title = rule.getMilestoneTitle() != null && !rule.getMilestoneTitle().isBlank()
                ? rule.getMilestoneTitle().trim()
                : (rule.getName() != null ? rule.getName().trim() : id);
        String name = rule.getName() != null && !rule.getName().isBlank() ? rule.getName().trim() : title;
        String mode = rule.getTriggerMode() != null ? rule.getTriggerMode().trim().toUpperCase(Locale.ROOT) : "ONCE";
        String injection = rule.getHiddenPersonaInjection() != null ? rule.getHiddenPersonaInjection().trim() : "";
        return new RpgUnlockedMilestone(id, name, title, mode, injection);
    }

    private Map<String, Integer> extractStatDeltas(Map<String, Object> raw) {
        Map<String, Integer> result = new LinkedHashMap<>();
        List<String> keys = List.of("stats", "statChanges", "statDeltas", "stat_changes");
        for (String field : keys) {
            Object obj = raw.get(field);
            if (obj instanceof Map<?, ?> map) {
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    if (entry.getKey() == null) {
                        continue;
                    }
                    Integer parsed = parseIntegerLenient(entry.getValue());
                    if (parsed != null) {
                        result.put(entry.getKey().toString().trim(), parsed);
                    }
                }
            }
        }
        return result;
    }

    private Integer parseIntegerLenient(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number num) {
            return (int) Math.round(num.doubleValue());
        }
        if (value instanceof String str) {
            String trimmed = str.trim();
            if (trimmed.isEmpty()) {
                return null;
            }
            if (trimmed.startsWith("+")) {
                trimmed = trimmed.substring(1).trim();
            }
            try {
                return (int) Math.round(Double.parseDouble(trimmed));
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private record ListUpdateResult(List<String> resultList, List<String> added, List<String> removed) {
    }

    private ListUpdateResult applyListChanges(
            List<String> currentList,
            Map<String, Object> rawDelta,
            List<String> addFieldAliases,
            List<String> removeFieldAliases,
            String nestedObjectField
    ) {
        List<String> normalizedBefore = normalizeUniqueList(currentList);
        List<String> toAdd = new ArrayList<>();
        List<String> toRemove = new ArrayList<>();
        boolean sawExplicitDelta = false;

        for (String alias : addFieldAliases) {
            if (rawDelta.containsKey(alias)) {
                sawExplicitDelta = true;
                toAdd.addAll(extractStringList(rawDelta.get(alias)));
            }
        }
        for (String alias : removeFieldAliases) {
            if (rawDelta.containsKey(alias)) {
                sawExplicitDelta = true;
                toRemove.addAll(extractStringList(rawDelta.get(alias)));
            }
        }

        Object nested = rawDelta.get(nestedObjectField);
        if (nested instanceof Map<?, ?> nestedMap) {
            if (nestedMap.containsKey("add")) {
                sawExplicitDelta = true;
                toAdd.addAll(extractStringList(nestedMap.get("add")));
            }
            if (nestedMap.containsKey("remove")) {
                sawExplicitDelta = true;
                toRemove.addAll(extractStringList(nestedMap.get("remove")));
            }
        } else if (!sawExplicitDelta && nested instanceof List<?> fullReplaceList) {
            List<String> replaced = normalizeUniqueList(extractStringList(fullReplaceList));
            return new ListUpdateResult(
                    replaced,
                    diffAdded(normalizedBefore, replaced),
                    diffRemoved(normalizedBefore, replaced)
            );
        }

        LinkedHashSet<String> set = new LinkedHashSet<>(normalizedBefore);
        for (String add : normalizeUniqueList(toAdd)) {
            set.add(add);
        }
        for (String rem : normalizeUniqueList(toRemove)) {
            set.remove(rem);
        }

        List<String> resultList = new ArrayList<>(set);
        return new ListUpdateResult(
                resultList,
                diffAdded(normalizedBefore, resultList),
                diffRemoved(normalizedBefore, resultList)
        );
    }

    private List<String> extractStringList(Object obj) {
        if (obj == null) {
            return Collections.emptyList();
        }
        if (obj instanceof String str) {
            String trimmed = str.trim();
            return trimmed.isEmpty() ? Collections.emptyList() : List.of(trimmed);
        }
        if (obj instanceof Collection<?> col) {
            List<String> list = new ArrayList<>();
            for (Object item : col) {
                if (item != null) {
                    String trimmed = item.toString().trim();
                    if (!trimmed.isEmpty()) {
                        list.add(trimmed);
                    }
                }
            }
            return list;
        }
        return Collections.emptyList();
    }

    private String extractStringField(Map<String, Object> raw, String... aliases) {
        for (String alias : aliases) {
            Object val = raw.get(alias);
            if (val != null) {
                String text = val.toString().trim();
                if (!text.isEmpty()) {
                    return text;
                }
            }
        }
        return null;
    }

    public String normalizeEmotion(String rawEmotion, String fallback) {
        if (rawEmotion == null || rawEmotion.isBlank()) {
            return fallback != null && !fallback.isBlank() ? fallback : "neutral";
        }
        String trimmed = rawEmotion.trim();
        String mapped = EMOTION_ALIASES.get(trimmed);
        if (mapped != null) {
            return mapped;
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.length() > 32) {
            lower = lower.substring(0, 32);
        }
        return lower;
    }

    private List<String> normalizeUniqueList(List<String> input) {
        if (input == null || input.isEmpty()) {
            return new ArrayList<>();
        }
        LinkedHashSet<String> deduped = new LinkedHashSet<>();
        for (String s : input) {
            if (s != null) {
                String trimmed = s.trim();
                if (!trimmed.isEmpty()) {
                    deduped.add(trimmed);
                }
            }
        }
        return new ArrayList<>(deduped);
    }

    private List<String> diffAdded(List<String> before, List<String> after) {
        Set<String> beforeSet = new HashSet<>(normalizeUniqueList(before));
        List<String> added = new ArrayList<>();
        for (String item : normalizeUniqueList(after)) {
            if (!beforeSet.contains(item)) {
                added.add(item);
            }
        }
        return added;
    }

    private List<String> diffRemoved(List<String> before, List<String> after) {
        Set<String> afterSet = new HashSet<>(normalizeUniqueList(after));
        List<String> removed = new ArrayList<>();
        for (String item : normalizeUniqueList(before)) {
            if (!afterSet.contains(item)) {
                removed.add(item);
            }
        }
        return removed;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static int clampLong(long value, int min, int max) {
        if (value < min) {
            return min;
        }
        if (value > max) {
            return max;
        }
        return (int) value;
    }
}
