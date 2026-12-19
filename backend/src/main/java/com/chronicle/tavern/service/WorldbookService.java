package com.chronicle.tavern.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.chronicle.tavern.common.BusinessException;
import com.chronicle.tavern.dto.*;
import com.chronicle.tavern.entity.CharacterCard;
import com.chronicle.tavern.entity.ModelConfig;
import com.chronicle.tavern.entity.Worldbook;
import com.chronicle.tavern.entity.WorldbookEntry;
import com.chronicle.tavern.mapper.CharacterCardMapper;
import com.chronicle.tavern.mapper.WorldbookEntryMapper;
import com.chronicle.tavern.mapper.WorldbookMapper;
import com.chronicle.tavern.service.gateway.LlmGateway;
import com.chronicle.tavern.service.gateway.LlmWorldbookExpandRequest;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class WorldbookService {

    public static final String TRIGGER_MODE_CONSTANT = "CONSTANT";
    public static final String TRIGGER_MODE_KEYWORD = "KEYWORD";
    private static final int DEFAULT_PRIORITY = 100;
    private static final int MIN_PRIORITY = 0;
    private static final int MAX_PRIORITY = 9999;

    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {};

    private final WorldbookMapper worldbookMapper;
    private final WorldbookEntryMapper worldbookEntryMapper;
    private final CharacterCardMapper characterCardMapper;
    private final ModelConfigService modelConfigService;
    private final LlmGateway llmGateway;
    private final WorkshopJsonParser workshopJsonParser;
    private final ObjectMapper objectMapper;

    public WorldbookService(
            WorldbookMapper worldbookMapper,
            WorldbookEntryMapper worldbookEntryMapper,
            CharacterCardMapper characterCardMapper,
            ModelConfigService modelConfigService,
            LlmGateway llmGateway,
            WorkshopJsonParser workshopJsonParser,
            ObjectMapper objectMapper
    ) {
        this.worldbookMapper = worldbookMapper;
        this.worldbookEntryMapper = worldbookEntryMapper;
        this.characterCardMapper = characterCardMapper;
        this.modelConfigService = modelConfigService;
        this.llmGateway = llmGateway;
        this.workshopJsonParser = workshopJsonParser;
        this.objectMapper = objectMapper;
    }

    public List<WorldbookResponse> listMyWorldbooks(Long currentUserId, String keyword, String tag) {
        List<Worldbook> worldbooks = worldbookMapper.selectList(
                new LambdaQueryWrapper<Worldbook>()
                        .eq(Worldbook::getUserId, currentUserId)
                        .orderByDesc(Worldbook::getUpdatedAt)
                        .orderByDesc(Worldbook::getId)
        );
        if (worldbooks.isEmpty()) {
            return Collections.emptyList();
        }

        List<Long> wbIds = worldbooks.stream().map(Worldbook::getId).toList();
        List<WorldbookEntry> allEntries = worldbookEntryMapper.selectList(
                new LambdaQueryWrapper<WorldbookEntry>()
                        .in(WorldbookEntry::getWorldbookId, wbIds)
        );
        Map<Long, List<WorldbookEntry>> entriesByWb = allEntries.stream()
                .collect(Collectors.groupingBy(WorldbookEntry::getWorldbookId));

        String trimmedKeyword = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        String trimmedTag = tag == null ? "" : tag.trim();

        return worldbooks.stream()
                .map(wb -> toSummaryResponse(wb, entriesByWb.getOrDefault(wb.getId(), Collections.emptyList())))
                .filter(resp -> matchesTag(resp, trimmedTag))
                .filter(resp -> matchesKeyword(resp, trimmedKeyword))
                .toList();
    }

    public WorldbookDetailResponse getById(Long id, Long currentUserId) {
        Worldbook worldbook = requireOwnedWorldbook(id, currentUserId, "无权访问他人的世界书");
        List<WorldbookEntry> entries = loadOrderedEntries(id);
        return toDetailResponse(worldbook, entries);
    }

    @Transactional
    public WorldbookDetailResponse create(Long currentUserId, WorldbookRequest request) {
        ValidatedWorldbookPayload payload = validateWorldbook(request);

        Worldbook entity = new Worldbook();
        entity.setUserId(currentUserId);
        entity.setTitle(payload.title());
        entity.setDescription(payload.description());
        entity.setTagsJson(payload.tagsJson());
        entity.setIsPublic(false);
        entity.setCloneCount(0);
        entity.setSourceId(null);

        worldbookMapper.insert(entity);
        Worldbook saved = worldbookMapper.selectById(entity.getId());
        return toDetailResponse(saved, Collections.emptyList());
    }

    @Transactional
    public WorldbookDetailResponse update(Long id, Long currentUserId, WorldbookRequest request) {
        requireOwnedWorldbook(id, currentUserId, "无权修改他人的世界书");
        ValidatedWorldbookPayload payload = validateWorldbook(request);

        worldbookMapper.update(null, new LambdaUpdateWrapper<Worldbook>()
                .eq(Worldbook::getId, id)
                .eq(Worldbook::getUserId, currentUserId)
                .set(Worldbook::getTitle, payload.title())
                .set(Worldbook::getDescription, payload.description())
                .set(Worldbook::getTagsJson, payload.tagsJson())
                .set(Worldbook::getUpdatedAt, LocalDateTime.now()));

        Worldbook updated = worldbookMapper.selectById(id);
        List<WorldbookEntry> entries = loadOrderedEntries(id);
        return toDetailResponse(updated, entries);
    }

    @Transactional
    public void delete(Long id, Long currentUserId) {
        requireOwnedWorldbook(id, currentUserId, "无权删除他人的世界书");

        // Unbind any character cards owned by this user that reference this worldbook
        characterCardMapper.update(null, new LambdaUpdateWrapper<CharacterCard>()
                .eq(CharacterCard::getUserId, currentUserId)
                .eq(CharacterCard::getDefaultWorldbookId, id)
                .set(CharacterCard::getDefaultWorldbookId, null));

        worldbookEntryMapper.delete(new LambdaQueryWrapper<WorldbookEntry>()
                .eq(WorldbookEntry::getWorldbookId, id));
        worldbookMapper.deleteById(id);
    }

    public List<WorldbookEntryResponse> listEntries(
            Long worldbookId,
            Long currentUserId,
            String triggerMode,
            Boolean enabled,
            String keyword
    ) {
        requireOwnedWorldbook(worldbookId, currentUserId, "无权访问他人的世界书词条");

        String normalizedMode = null;
        if (triggerMode != null && !triggerMode.isBlank()) {
            normalizedMode = validateTriggerMode(triggerMode);
        }
        String lowerKeyword = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);

        List<WorldbookEntry> entries = loadOrderedEntries(worldbookId);
        final String modeFilter = normalizedMode;
        return entries.stream()
                .map(this::toEntryResponse)
                .filter(entry -> modeFilter == null || modeFilter.equals(entry.triggerMode()))
                .filter(entry -> enabled == null || entry.enabled() == enabled)
                .filter(entry -> matchesEntryKeyword(entry, lowerKeyword))
                .toList();
    }

    public WorldbookEntryResponse getEntry(Long worldbookId, Long entryId, Long currentUserId) {
        requireOwnedWorldbook(worldbookId, currentUserId, "无权访问他人的世界书词条");
        WorldbookEntry entry = requireEntryInWorldbook(worldbookId, entryId);
        return toEntryResponse(entry);
    }

    @Transactional
    public WorldbookEntryResponse createEntry(Long worldbookId, Long currentUserId, WorldbookEntryRequest request) {
        requireOwnedWorldbook(worldbookId, currentUserId, "无权向他人的世界书添加词条");
        ValidatedEntryPayload payload = validateEntryForCreate(request);

        WorldbookEntry entity = new WorldbookEntry();
        entity.setWorldbookId(worldbookId);
        entity.setTitle(payload.title());
        entity.setTriggerMode(payload.triggerMode());
        entity.setKeywordsJson(payload.keywordsJson());
        entity.setContent(payload.content());
        entity.setPriority(payload.priority());
        entity.setEnabled(payload.enabled());

        worldbookEntryMapper.insert(entity);
        touchWorldbook(worldbookId, currentUserId);
        WorldbookEntry saved = worldbookEntryMapper.selectById(entity.getId());
        return toEntryResponse(saved);
    }

    @Transactional
    public GenerateWorldbookEntriesResponse generateEntriesByPrompt(
            Long worldbookId,
            Long currentUserId,
            GenerateWorldbookEntriesRequest request
    ) {
        Worldbook worldbook = requireOwnedWorldbook(worldbookId, currentUserId, "无权向他人的世界书生成设定");
        String userPrompt = request != null && request.getPrompt() != null ? request.getPrompt().trim() : "";
        if (userPrompt.isEmpty()) {
            throw BusinessException.badRequest("请先输入一句话设定灵感");
        }

        ModelConfig modelConfig = modelConfigService.requireDefaultOrFallback(currentUserId);
        List<String> existingTitles = loadOrderedEntries(worldbookId).stream()
                .map(WorldbookEntry::getTitle)
                .filter(Objects::nonNull)
                .limit(20)
                .toList();

        String rawContent = llmGateway.generateWorldbookEntriesRaw(
                modelConfig,
                new LlmWorldbookExpandRequest(
                        worldbook.getTitle(),
                        worldbook.getDescription(),
                        existingTitles,
                        userPrompt
                )
        );

        WorkshopJsonParser.ParsedJsonResult parsed = workshopJsonParser.parseObject(rawContent);
        List<ValidatedEntryPayload> generatedPayloads = parseGeneratedEntries(parsed.root(), userPrompt);
        if (generatedPayloads.isEmpty()) {
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "模型未返回有效的世界观设定条目，请重试");
        }

        List<WorldbookEntryResponse> created = new ArrayList<>(generatedPayloads.size());
        for (ValidatedEntryPayload payload : generatedPayloads) {
            WorldbookEntry entity = new WorldbookEntry();
            entity.setWorldbookId(worldbookId);
            entity.setTitle(payload.title());
            entity.setTriggerMode(payload.triggerMode());
            entity.setKeywordsJson(payload.keywordsJson());
            entity.setContent(payload.content());
            entity.setPriority(payload.priority());
            entity.setEnabled(payload.enabled());
            worldbookEntryMapper.insert(entity);
            WorldbookEntry saved = worldbookEntryMapper.selectById(entity.getId());
            created.add(toEntryResponse(saved));
        }

        touchWorldbook(worldbookId, currentUserId);
        return new GenerateWorldbookEntriesResponse(
                worldbookId,
                modelConfig.getModelName(),
                parsed.repaired(),
                created
        );
    }

    @Transactional
    public WorldbookEntryResponse updateEntry(
            Long worldbookId,
            Long entryId,
            Long currentUserId,
            WorldbookEntryRequest request
    ) {
        requireOwnedWorldbook(worldbookId, currentUserId, "无权修改他人的世界书词条");
        WorldbookEntry existing = requireEntryInWorldbook(worldbookId, entryId);
        ValidatedEntryPayload payload = validateEntryForUpdate(existing, request);

        worldbookEntryMapper.update(null, new LambdaUpdateWrapper<WorldbookEntry>()
                .eq(WorldbookEntry::getId, entryId)
                .eq(WorldbookEntry::getWorldbookId, worldbookId)
                .set(WorldbookEntry::getTitle, payload.title())
                .set(WorldbookEntry::getTriggerMode, payload.triggerMode())
                .set(WorldbookEntry::getKeywordsJson, payload.keywordsJson())
                .set(WorldbookEntry::getContent, payload.content())
                .set(WorldbookEntry::getPriority, payload.priority())
                .set(WorldbookEntry::getEnabled, payload.enabled())
                .set(WorldbookEntry::getUpdatedAt, LocalDateTime.now()));

        touchWorldbook(worldbookId, currentUserId);
        WorldbookEntry updated = worldbookEntryMapper.selectById(entryId);
        return toEntryResponse(updated);
    }

    @Transactional
    public WorldbookEntryResponse toggleEntryEnabled(
            Long worldbookId,
            Long entryId,
            Long currentUserId,
            boolean enabled
    ) {
        requireOwnedWorldbook(worldbookId, currentUserId, "无权修改他人的世界书词条");
        requireEntryInWorldbook(worldbookId, entryId);

        worldbookEntryMapper.update(null, new LambdaUpdateWrapper<WorldbookEntry>()
                .eq(WorldbookEntry::getId, entryId)
                .eq(WorldbookEntry::getWorldbookId, worldbookId)
                .set(WorldbookEntry::getEnabled, enabled)
                .set(WorldbookEntry::getUpdatedAt, LocalDateTime.now()));

        touchWorldbook(worldbookId, currentUserId);
        WorldbookEntry updated = worldbookEntryMapper.selectById(entryId);
        return toEntryResponse(updated);
    }

    @Transactional
    public void deleteEntry(Long worldbookId, Long entryId, Long currentUserId) {
        requireOwnedWorldbook(worldbookId, currentUserId, "无权删除他人的世界书词条");
        requireEntryInWorldbook(worldbookId, entryId);
        worldbookEntryMapper.deleteById(entryId);
        touchWorldbook(worldbookId, currentUserId);
    }

    public Worldbook requireOwnedWorldbookForBinding(Long worldbookId, Long currentUserId) {
        return requireOwnedWorldbook(worldbookId, currentUserId, "无权绑定他人的世界书");
    }

    public Long findOwnedWorldbookIdOrNull(Long worldbookId, Long currentUserId) {
        if (worldbookId == null) {
            return null;
        }
        Worldbook worldbook = worldbookMapper.selectById(worldbookId);
        if (worldbook == null || !worldbook.getUserId().equals(currentUserId)) {
            return null;
        }
        return worldbook.getId();
    }

    public Map<Long, String> resolveOwnedWorldbookTitles(Long currentUserId, Collection<Long> worldbookIds) {
        if (worldbookIds == null || worldbookIds.isEmpty()) {
            return Collections.emptyMap();
        }
        Set<Long> uniqueIds = worldbookIds.stream()
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (uniqueIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<Worldbook> worldbooks = worldbookMapper.selectList(
                new LambdaQueryWrapper<Worldbook>()
                        .eq(Worldbook::getUserId, currentUserId)
                        .in(Worldbook::getId, uniqueIds)
        );
        Map<Long, String> result = new HashMap<>();
        for (Worldbook wb : worldbooks) {
            result.put(wb.getId(), wb.getTitle());
        }
        return result;
    }

    private Worldbook requireOwnedWorldbook(Long id, Long currentUserId, String forbiddenMsg) {
        Worldbook worldbook = worldbookMapper.selectById(id);
        if (worldbook == null) {
            throw BusinessException.notFound("世界书不存在");
        }
        if (!worldbook.getUserId().equals(currentUserId)) {
            throw BusinessException.forbidden(forbiddenMsg);
        }
        return worldbook;
    }

    private WorldbookEntry requireEntryInWorldbook(Long worldbookId, Long entryId) {
        WorldbookEntry entry = worldbookEntryMapper.selectById(entryId);
        if (entry == null || !entry.getWorldbookId().equals(worldbookId)) {
            throw BusinessException.notFound("世界书词条不存在");
        }
        return entry;
    }

    private List<WorldbookEntry> loadOrderedEntries(Long worldbookId) {
        return worldbookEntryMapper.selectList(
                new LambdaQueryWrapper<WorldbookEntry>()
                        .eq(WorldbookEntry::getWorldbookId, worldbookId)
                        .orderByDesc(WorldbookEntry::getPriority)
                        .orderByAsc(WorldbookEntry::getId)
        );
    }

    private void touchWorldbook(Long worldbookId, Long currentUserId) {
        worldbookMapper.update(null, new LambdaUpdateWrapper<Worldbook>()
                .eq(Worldbook::getId, worldbookId)
                .eq(Worldbook::getUserId, currentUserId)
                .set(Worldbook::getUpdatedAt, LocalDateTime.now()));
    }

    private ValidatedWorldbookPayload validateWorldbook(WorldbookRequest request) {
        if (request == null || request.getTitle() == null || request.getTitle().trim().isEmpty()) {
            throw BusinessException.badRequest("世界书标题不能为空");
        }
        String title = request.getTitle().trim();
        if (title.length() > 128) {
            throw BusinessException.badRequest("世界书标题长度不能超过 128 个字符");
        }
        String description = normalizeText(request.getDescription());
        if (description != null && description.length() > 10000) {
            throw BusinessException.badRequest("世界书简介长度不能超过 10000 个字符");
        }
        List<String> normalizedTags = normalizeStringList(request.getTags());
        String tagsJson = normalizedTags.isEmpty() ? null : writeJson(normalizedTags);
        return new ValidatedWorldbookPayload(title, description, tagsJson);
    }

    private ValidatedEntryPayload validateEntryForCreate(WorldbookEntryRequest request) {
        if (request == null || request.getTitle() == null || request.getTitle().trim().isEmpty()) {
            throw BusinessException.badRequest("词条标题不能为空");
        }
        String title = request.getTitle().trim();
        if (title.length() > 128) {
            throw BusinessException.badRequest("词条标题长度不能超过 128 个字符");
        }

        if (request.getContent() == null || request.getContent().trim().isEmpty()) {
            throw BusinessException.badRequest("词条内容不能为空");
        }
        String content = request.getContent().trim();
        if (content.length() > 50000) {
            throw BusinessException.badRequest("词条内容长度不能超过 50000 个字符");
        }

        List<String> normalizedKeywords = normalizeStringList(request.getKeywords());
        String triggerMode;
        if (request.getTriggerMode() == null || request.getTriggerMode().isBlank()) {
            // Simplified manual entry creation: omit triggerMode/keywords -> default to CONSTANT
            triggerMode = normalizedKeywords.isEmpty() ? TRIGGER_MODE_CONSTANT : TRIGGER_MODE_KEYWORD;
        } else {
            triggerMode = validateTriggerMode(request.getTriggerMode());
        }

        if (TRIGGER_MODE_KEYWORD.equals(triggerMode) && normalizedKeywords.isEmpty()) {
            throw BusinessException.badRequest("关键词动态触发模式至少需要配置一个触发关键词");
        }
        if (TRIGGER_MODE_CONSTANT.equals(triggerMode)) {
            normalizedKeywords = Collections.emptyList();
        }

        int priority = request.getPriority() != null ? request.getPriority() : DEFAULT_PRIORITY;
        if (priority < MIN_PRIORITY || priority > MAX_PRIORITY) {
            throw BusinessException.badRequest("优先级必须在 " + MIN_PRIORITY + " 到 " + MAX_PRIORITY + " 之间");
        }

        boolean enabled = request.getEnabled() == null || request.getEnabled();
        String keywordsJson = normalizedKeywords.isEmpty() ? null : writeJson(normalizedKeywords);

        return new ValidatedEntryPayload(title, triggerMode, keywordsJson, content, priority, enabled);
    }

    private ValidatedEntryPayload validateEntryForUpdate(WorldbookEntry existing, WorldbookEntryRequest request) {
        if (request == null || request.getTitle() == null || request.getTitle().trim().isEmpty()) {
            throw BusinessException.badRequest("词条标题不能为空");
        }
        String title = request.getTitle().trim();
        if (title.length() > 128) {
            throw BusinessException.badRequest("词条标题长度不能超过 128 个字符");
        }

        if (request.getContent() == null || request.getContent().trim().isEmpty()) {
            throw BusinessException.badRequest("词条内容不能为空");
        }
        String content = request.getContent().trim();
        if (content.length() > 50000) {
            throw BusinessException.badRequest("词条内容长度不能超过 50000 个字符");
        }

        String triggerMode;
        if (request.getTriggerMode() != null && !request.getTriggerMode().isBlank()) {
            triggerMode = validateTriggerMode(request.getTriggerMode());
        } else {
            triggerMode = existing.getTriggerMode() != null && !existing.getTriggerMode().isBlank()
                    ? existing.getTriggerMode()
                    : TRIGGER_MODE_CONSTANT;
        }

        List<String> normalizedKeywords;
        if (TRIGGER_MODE_CONSTANT.equals(triggerMode)) {
            normalizedKeywords = Collections.emptyList();
        } else if (request.getKeywords() != null) {
            normalizedKeywords = normalizeStringList(request.getKeywords());
            if (normalizedKeywords.isEmpty()) {
                throw BusinessException.badRequest("关键词动态触发模式至少需要配置一个触发关键词");
            }
        } else {
            // Omitted keywords during simplified edit: preserve existing hidden keywords
            normalizedKeywords = readStringList(existing.getKeywordsJson());
            if (normalizedKeywords.isEmpty()) {
                triggerMode = TRIGGER_MODE_CONSTANT;
            }
        }

        int priority;
        if (request.getPriority() != null) {
            priority = request.getPriority();
            if (priority < MIN_PRIORITY || priority > MAX_PRIORITY) {
                throw BusinessException.badRequest("优先级必须在 " + MIN_PRIORITY + " 到 " + MAX_PRIORITY + " 之间");
            }
        } else {
            priority = existing.getPriority() != null ? existing.getPriority() : DEFAULT_PRIORITY;
        }

        boolean enabled = request.getEnabled() != null
                ? request.getEnabled()
                : Boolean.TRUE.equals(existing.getEnabled());
        String keywordsJson = normalizedKeywords.isEmpty() ? null : writeJson(normalizedKeywords);

        return new ValidatedEntryPayload(title, triggerMode, keywordsJson, content, priority, enabled);
    }

    private List<ValidatedEntryPayload> parseGeneratedEntries(JsonNode root, String fallbackPrompt) {
        if (root == null || !root.isObject()) {
            return Collections.emptyList();
        }
        List<JsonNode> rawNodes = new ArrayList<>();
        JsonNode entriesNode = root.get("entries");
        if (entriesNode != null && entriesNode.isArray()) {
            for (JsonNode item : entriesNode) {
                if (item != null && item.isObject()) {
                    rawNodes.add(item);
                }
            }
        } else if (root.has("content") || root.has("title")) {
            rawNodes.add(root);
        }

        List<ValidatedEntryPayload> results = new ArrayList<>();
        for (JsonNode node : rawNodes) {
            if (results.size() >= 5) {
                break;
            }
            String content = textField(node, "content");
            if (content == null || content.isBlank()) {
                continue;
            }
            if (content.length() > 50000) {
                content = content.substring(0, 50000);
            }

            String title = textField(node, "title");
            if (title == null || title.isBlank()) {
                title = fallbackPrompt.length() > 24 ? fallbackPrompt.substring(0, 24) : fallbackPrompt;
            }
            if (title.length() > 128) {
                title = title.substring(0, 128);
            }

            String rawMode = textField(node, "triggerMode");
            String triggerMode = TRIGGER_MODE_CONSTANT.equalsIgnoreCase(rawMode)
                    ? TRIGGER_MODE_CONSTANT
                    : TRIGGER_MODE_KEYWORD;

            List<String> keywords = new ArrayList<>();
            JsonNode kwNode = node.get("keywords");
            if (kwNode != null && kwNode.isArray()) {
                for (JsonNode kw : kwNode) {
                    if (kw != null && kw.isTextual()) {
                        String trimmed = kw.asText().trim();
                        if (!trimmed.isEmpty()) {
                            keywords.add(trimmed);
                        }
                    }
                }
            } else if (kwNode != null && kwNode.isTextual()) {
                for (String part : kwNode.asText().split("[,，、;；\\n]")) {
                    String trimmed = part.trim();
                    if (!trimmed.isEmpty()) {
                        keywords.add(trimmed);
                    }
                }
            }
            keywords = normalizeStringList(keywords);

            if (TRIGGER_MODE_CONSTANT.equals(triggerMode)) {
                keywords = Collections.emptyList();
            } else if (keywords.isEmpty()) {
                // Derive fallback keyword from title so KEYWORD mode stays valid
                String titleKw = title.replaceAll("[·：:（）()【】《》\\s]+", " ").trim();
                if (!titleKw.isEmpty()) {
                    String[] parts = titleKw.split("\\s+");
                    keywords = normalizeStringList(Arrays.asList(parts));
                }
                if (keywords.isEmpty()) {
                    triggerMode = TRIGGER_MODE_CONSTANT;
                }
            }

            int defaultPriority = TRIGGER_MODE_CONSTANT.equals(triggerMode) ? 120 : DEFAULT_PRIORITY;
            int priority = defaultPriority;
            JsonNode priorityNode = node.get("priority");
            if (priorityNode != null && priorityNode.isNumber()) {
                priority = Math.max(MIN_PRIORITY, Math.min(MAX_PRIORITY, priorityNode.asInt(defaultPriority)));
            }

            String keywordsJson = keywords.isEmpty() ? null : writeJson(keywords);
            results.add(new ValidatedEntryPayload(title, triggerMode, keywordsJson, content, priority, true));
        }
        return results;
    }

    private String textField(JsonNode obj, String field) {
        JsonNode node = obj.get(field);
        if (node == null || node.isNull() || !node.isTextual()) {
            return null;
        }
        String trimmed = node.asText().trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String validateTriggerMode(String rawMode) {
        String normalized = rawMode.trim().toUpperCase(Locale.ROOT);
        if (!TRIGGER_MODE_CONSTANT.equals(normalized) && !TRIGGER_MODE_KEYWORD.equals(normalized)) {
            throw BusinessException.badRequest("触发模式必须为 CONSTANT（常驻生效）或 KEYWORD（关键词动态触发）");
        }
        return normalized;
    }

    private record ValidatedWorldbookPayload(String title, String description, String tagsJson) {
    }

    private record ValidatedEntryPayload(
            String title,
            String triggerMode,
            String keywordsJson,
            String content,
            int priority,
            boolean enabled
    ) {
    }

    private WorldbookResponse toSummaryResponse(Worldbook entity, List<WorldbookEntry> entries) {
        int total = entries.size();
        int enabledCount = 0;
        int constantCount = 0;
        for (WorldbookEntry entry : entries) {
            if (Boolean.TRUE.equals(entry.getEnabled())) {
                enabledCount++;
            }
            if (TRIGGER_MODE_CONSTANT.equals(entry.getTriggerMode())) {
                constantCount++;
            }
        }
        return new WorldbookResponse(
                entity.getId(),
                entity.getUserId(),
                entity.getTitle(),
                entity.getDescription(),
                readStringList(entity.getTagsJson()),
                Boolean.TRUE.equals(entity.getIsPublic()),
                entity.getCloneCount() != null ? entity.getCloneCount() : 0,
                entity.getSourceId(),
                total,
                enabledCount,
                constantCount,
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }

    private WorldbookDetailResponse toDetailResponse(Worldbook entity, List<WorldbookEntry> entries) {
        List<WorldbookEntryResponse> entryResponses = entries.stream()
                .map(this::toEntryResponse)
                .toList();
        int enabledCount = 0;
        int constantCount = 0;
        for (WorldbookEntryResponse entry : entryResponses) {
            if (entry.enabled()) {
                enabledCount++;
            }
            if (TRIGGER_MODE_CONSTANT.equals(entry.triggerMode())) {
                constantCount++;
            }
        }
        return new WorldbookDetailResponse(
                entity.getId(),
                entity.getUserId(),
                entity.getTitle(),
                entity.getDescription(),
                readStringList(entity.getTagsJson()),
                Boolean.TRUE.equals(entity.getIsPublic()),
                entity.getCloneCount() != null ? entity.getCloneCount() : 0,
                entity.getSourceId(),
                entryResponses.size(),
                enabledCount,
                constantCount,
                entryResponses,
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }

    private WorldbookEntryResponse toEntryResponse(WorldbookEntry entity) {
        return new WorldbookEntryResponse(
                entity.getId(),
                entity.getWorldbookId(),
                entity.getTitle(),
                entity.getTriggerMode() != null ? entity.getTriggerMode() : TRIGGER_MODE_KEYWORD,
                readStringList(entity.getKeywordsJson()),
                entity.getContent(),
                entity.getPriority() != null ? entity.getPriority() : DEFAULT_PRIORITY,
                Boolean.TRUE.equals(entity.getEnabled()),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }

    private boolean matchesTag(WorldbookResponse wb, String tag) {
        if (tag.isEmpty()) {
            return true;
        }
        return wb.tags() != null && wb.tags().contains(tag);
    }

    private boolean matchesKeyword(WorldbookResponse wb, String lowerKeyword) {
        if (lowerKeyword.isEmpty()) {
            return true;
        }
        if (containsIgnoreCase(wb.title(), lowerKeyword)
                || containsIgnoreCase(wb.description(), lowerKeyword)) {
            return true;
        }
        if (wb.tags() != null) {
            for (String tag : wb.tags()) {
                if (containsIgnoreCase(tag, lowerKeyword)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean matchesEntryKeyword(WorldbookEntryResponse entry, String lowerKeyword) {
        if (lowerKeyword.isEmpty()) {
            return true;
        }
        if (containsIgnoreCase(entry.title(), lowerKeyword)
                || containsIgnoreCase(entry.content(), lowerKeyword)) {
            return true;
        }
        if (entry.keywords() != null) {
            for (String kw : entry.keywords()) {
                if (containsIgnoreCase(kw, lowerKeyword)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean containsIgnoreCase(String value, String lowerKeyword) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(lowerKeyword);
    }

    private List<String> normalizeStringList(List<String> values) {
        if (values == null || values.isEmpty()) {
            return Collections.emptyList();
        }
        Set<String> deduped = new LinkedHashSet<>();
        for (String item : values) {
            if (item != null) {
                String trimmed = item.trim();
                if (!trimmed.isEmpty()) {
                    deduped.add(trimmed);
                }
            }
        }
        return new ArrayList<>(deduped);
    }

    private List<String> readStringList(String json) {
        if (json == null || json.isBlank()) {
            return Collections.emptyList();
        }
        try {
            List<String> parsed = objectMapper.readValue(json, STRING_LIST_TYPE);
            return parsed != null ? parsed : Collections.emptyList();
        } catch (JsonProcessingException ex) {
            return Collections.emptyList();
        }
    }

    private String normalizeText(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("序列化 JSON 字段失败", ex);
        }
    }
}
