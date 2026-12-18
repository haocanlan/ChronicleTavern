package com.chronicle.tavern.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.chronicle.tavern.common.BusinessException;
import com.chronicle.tavern.dto.*;
import com.chronicle.tavern.entity.CharacterCard;
import com.chronicle.tavern.mapper.CharacterCardMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;

@Service
public class CharacterCardService {

    private static final long MAX_IMPORT_BYTES = 5L * 1024 * 1024;
    private static final Pattern PRESET_FILENAME_PATTERN = Pattern.compile("^[a-zA-Z0-9_-]+\\.png$");

    private static final List<CharacterAvatarPreset> PRESETS = List.of(
            new CharacterAvatarPreset("knight", "银甲骑士", "/presets/preset-knight.png"),
            new CharacterAvatarPreset("mage", "星界法师", "/presets/preset-mage.png"),
            new CharacterAvatarPreset("bard", "吟游诗人", "/presets/preset-bard.png"),
            new CharacterAvatarPreset("detective", "夜雾侦探", "/presets/preset-detective.png"),
            new CharacterAvatarPreset("lady", "贵族千金", "/presets/preset-lady.png"),
            new CharacterAvatarPreset("alchemist", "炼金术士", "/presets/preset-alchemist.png")
    );

    private final CharacterCardMapper characterCardMapper;
    private final WorldbookService worldbookService;
    private final RpgTemplateService rpgTemplateService;
    private final PngSteganographyService pngSteganographyService;
    private final SillyTavernV2Service sillyTavernV2Service;
    private final FileStorageService fileStorageService;
    private final ObjectMapper objectMapper;

    public CharacterCardService(
            CharacterCardMapper characterCardMapper,
            WorldbookService worldbookService,
            RpgTemplateService rpgTemplateService,
            PngSteganographyService pngSteganographyService,
            SillyTavernV2Service sillyTavernV2Service,
            FileStorageService fileStorageService,
            ObjectMapper objectMapper
    ) {
        this.characterCardMapper = characterCardMapper;
        this.worldbookService = worldbookService;
        this.rpgTemplateService = rpgTemplateService;
        this.pngSteganographyService = pngSteganographyService;
        this.sillyTavernV2Service = sillyTavernV2Service;
        this.fileStorageService = fileStorageService;
        this.objectMapper = objectMapper;
    }

    public record ExportPayload(String cardName, byte[] bytes) {
    }

    public List<CharacterAvatarPreset> listPresets() {
        return PRESETS;
    }

    public List<CharacterCardResponse> listMyCards(Long currentUserId, String keyword, String tag) {
        List<CharacterCard> cards = characterCardMapper.selectList(
                new LambdaQueryWrapper<CharacterCard>()
                        .eq(CharacterCard::getUserId, currentUserId)
                        .orderByDesc(CharacterCard::getUpdatedAt)
                        .orderByDesc(CharacterCard::getId)
        );

        String trimmedKeyword = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        String trimmedTag = tag == null ? "" : tag.trim();

        Map<Long, String> wbTitles = worldbookService.resolveOwnedWorldbookTitles(
                currentUserId,
                cards.stream().map(CharacterCard::getDefaultWorldbookId).toList()
        );

        return cards.stream()
                .map(card -> toResponse(card, wbTitles.get(card.getDefaultWorldbookId())))
                .filter(card -> matchesTag(card, trimmedTag))
                .filter(card -> matchesKeyword(card, trimmedKeyword))
                .toList();
    }

    public CharacterCardResponse getById(Long id, Long currentUserId) {
        CharacterCard card = requireOwnedCard(id, currentUserId, "无权访问他人的角色卡");
        return toResponse(card);
    }

    @Transactional
    public CharacterCardResponse create(Long currentUserId, CharacterCardRequest request) {
        ValidatedCardPayload payload = validateAndPrepare(request);
        Long defaultWorldbookId = validateOwnedWorldbookBinding(request.getDefaultWorldbookId(), currentUserId);

        CharacterCard entity = new CharacterCard();
        entity.setUserId(currentUserId);
        entity.setName(payload.name());
        entity.setDescription(payload.description());
        entity.setPersonality(payload.personality());
        entity.setScenario(payload.scenario());
        entity.setFirstMessage(payload.firstMessage());
        entity.setExampleDialogue(payload.exampleDialogue());
        entity.setSystemPrompt(payload.systemPrompt());
        entity.setAvatarUrl(payload.avatarUrl());
        entity.setEmotionSpritesJson(payload.emotionSpritesJson());
        entity.setRpgSchemaJson(payload.rpgSchemaJson());
        entity.setDefaultWorldbookId(defaultWorldbookId);
        entity.setTagsJson(payload.tagsJson());
        entity.setIsPublic(false);
        entity.setCloneCount(0);
        entity.setSourceId(null);

        characterCardMapper.insert(entity);
        CharacterCard saved = characterCardMapper.selectById(entity.getId());
        return toResponse(saved);
    }

    @Transactional
    public CharacterCardResponse update(Long id, Long currentUserId, CharacterCardRequest request) {
        requireOwnedCard(id, currentUserId, "无权修改他人的角色卡");
        ValidatedCardPayload payload = validateAndPrepare(request);
        Long defaultWorldbookId = validateOwnedWorldbookBinding(request.getDefaultWorldbookId(), currentUserId);

        characterCardMapper.update(null, new LambdaUpdateWrapper<CharacterCard>()
                .eq(CharacterCard::getId, id)
                .eq(CharacterCard::getUserId, currentUserId)
                .set(CharacterCard::getName, payload.name())
                .set(CharacterCard::getDescription, payload.description())
                .set(CharacterCard::getPersonality, payload.personality())
                .set(CharacterCard::getScenario, payload.scenario())
                .set(CharacterCard::getFirstMessage, payload.firstMessage())
                .set(CharacterCard::getExampleDialogue, payload.exampleDialogue())
                .set(CharacterCard::getSystemPrompt, payload.systemPrompt())
                .set(CharacterCard::getAvatarUrl, payload.avatarUrl())
                .set(CharacterCard::getEmotionSpritesJson, payload.emotionSpritesJson())
                .set(CharacterCard::getRpgSchemaJson, payload.rpgSchemaJson())
                .set(CharacterCard::getDefaultWorldbookId, defaultWorldbookId)
                .set(CharacterCard::getTagsJson, payload.tagsJson()));

        CharacterCard updated = characterCardMapper.selectById(id);
        return toResponse(updated);
    }

    @Transactional
    public void delete(Long id, Long currentUserId) {
        requireOwnedCard(id, currentUserId, "无权删除他人的角色卡");
        characterCardMapper.deleteById(id);
    }

    @Transactional
    public CharacterCardResponse importFromJson(Long currentUserId, String rawJson) {
        CharacterCardRequest request = sillyTavernV2Service.parseToRequest(rawJson);
        request.setDefaultWorldbookId(
                worldbookService.findOwnedWorldbookIdOrNull(request.getDefaultWorldbookId(), currentUserId)
        );
        return create(currentUserId, request);
    }

    @Transactional
    public CharacterCardResponse importFromPng(Long currentUserId, MultipartFile file) {
        byte[] bytes = readUploadedFileBytes(file);
        return importFromPngBytes(currentUserId, bytes);
    }

    @Transactional
    public CharacterCardResponse importFromFile(Long currentUserId, MultipartFile file) {
        byte[] bytes = readUploadedFileBytes(file);
        String originalFilename = file.getOriginalFilename();
        String lowerName = originalFilename == null ? "" : originalFilename.trim().toLowerCase(Locale.ROOT);
        String contentType = file.getContentType() == null ? "" : file.getContentType().toLowerCase(Locale.ROOT);

        if (pngSteganographyService.hasPngSignature(bytes)
                || lowerName.endsWith(".png")
                || contentType.contains("image/png")) {
            return importFromPngBytes(currentUserId, bytes);
        }

        if (lowerName.endsWith(".json") || contentType.contains("json") || looksLikeJsonObject(bytes)) {
            return importFromJson(currentUserId, new String(bytes, StandardCharsets.UTF_8));
        }

        throw BusinessException.badRequest("仅支持导入 SillyTavern V2 格式的 PNG 或 JSON 文件");
    }

    public ExportPayload exportAsJson(Long id, Long currentUserId) {
        CharacterCard card = requireOwnedCard(id, currentUserId, "无权导出他人的角色卡");
        byte[] jsonBytes = sillyTavernV2Service.toV2JsonString(card).getBytes(StandardCharsets.UTF_8);
        return new ExportPayload(card.getName(), jsonBytes);
    }

    public ExportPayload exportAsPng(Long id, Long currentUserId) {
        CharacterCard card = requireOwnedCard(id, currentUserId, "无权导出他人的角色卡");
        String v2Json = sillyTavernV2Service.toV2JsonString(card);
        byte[] carrierPng = resolveCarrierPng(card.getAvatarUrl());
        byte[] embeddedPng = pngSteganographyService.embedCharaJson(carrierPng, v2Json);
        return new ExportPayload(card.getName(), embeddedPng);
    }

    private CharacterCardResponse importFromPngBytes(Long currentUserId, byte[] pngBytes) {
        String charaJson = pngSteganographyService.extractCharaJson(pngBytes);
        CharacterCardRequest request = sillyTavernV2Service.parseToRequest(charaJson);
        // Validate RPG schema before persisting the PNG file to avoid orphaned uploads
        rpgTemplateService.validateAndNormalize(request.getRpgSchema());
        request.setDefaultWorldbookId(
                worldbookService.findOwnedWorldbookIdOrNull(request.getDefaultWorldbookId(), currentUserId)
        );
        String storedAvatarUrl = fileStorageService.storeBytes(pngBytes, "cards", "png");
        request.setAvatarUrl(storedAvatarUrl);
        return create(currentUserId, request);
    }

    private byte[] readUploadedFileBytes(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw BusinessException.badRequest("请选择要导入的角色卡文件");
        }
        if (file.getSize() > MAX_IMPORT_BYTES) {
            throw BusinessException.badRequest("导入文件大小不能超过 5MB");
        }
        try {
            return file.getBytes();
        } catch (IOException ex) {
            throw new IllegalStateException("读取上传文件失败", ex);
        }
    }

    private boolean looksLikeJsonObject(byte[] bytes) {
        String text = new String(bytes, StandardCharsets.UTF_8);
        while (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }
        return text.trim().startsWith("{");
    }

    private byte[] resolveCarrierPng(String avatarUrl) {
        if (avatarUrl != null && !avatarUrl.isBlank()) {
            String trimmed = avatarUrl.trim();
            String uploadPrefix = fileStorageService.getNormalizedUrlPrefix() + "/";
            if (trimmed.startsWith(uploadPrefix)) {
                byte[] uploaded = fileStorageService.readUploadedBytes(trimmed);
                byte[] png = pngSteganographyService.toPngBytesOrNull(uploaded);
                if (png != null) {
                    return png;
                }
            } else if (trimmed.startsWith("/presets/")) {
                String filename = trimmed.substring("/presets/".length());
                if (PRESET_FILENAME_PATTERN.matcher(filename).matches()) {
                    ClassPathResource resource = new ClassPathResource("static/presets/" + filename);
                    if (resource.exists()) {
                        try (InputStream in = resource.getInputStream()) {
                            byte[] presetBytes = in.readAllBytes();
                            if (pngSteganographyService.isValidPng(presetBytes)) {
                                return presetBytes;
                            }
                        } catch (IOException ignored) {
                            // Fall back to default crest PNG below
                        }
                    }
                }
            }
        }
        return pngSteganographyService.createDefaultTavernCrestPng();
    }

    private ValidatedCardPayload validateAndPrepare(CharacterCardRequest request) {
        if (request == null || request.getName() == null || request.getName().trim().isEmpty()) {
            throw BusinessException.badRequest("角色名称不能为空");
        }
        String name = request.getName().trim();
        if (name.length() > 128) {
            throw BusinessException.badRequest("角色名称长度不能超过 128 个字符");
        }

        String avatarUrl = normalizeText(request.getAvatarUrl());
        if (avatarUrl != null && avatarUrl.length() > 512) {
            throw BusinessException.badRequest("头像地址长度不能超过 512 个字符");
        }

        List<String> normalizedTags = normalizeTags(request.getTags());
        Map<String, String> normalizedSprites = normalizeEmotionSprites(request.getEmotionSprites());
        RpgSchemaConfig rpgSchema = request.getRpgSchema();
        rpgTemplateService.validateAndNormalize(rpgSchema);

        String tagsJson = normalizedTags.isEmpty() ? null : writeJson(normalizedTags);
        String spritesJson = normalizedSprites.isEmpty() ? null : writeJson(normalizedSprites);
        String rpgSchemaJson = rpgSchema == null ? null : writeJson(rpgSchema);

        return new ValidatedCardPayload(
                name,
                normalizeText(request.getDescription()),
                normalizeText(request.getPersonality()),
                normalizeText(request.getScenario()),
                normalizeText(request.getFirstMessage()),
                normalizeText(request.getExampleDialogue()),
                normalizeText(request.getSystemPrompt()),
                avatarUrl,
                spritesJson,
                rpgSchemaJson,
                tagsJson
        );
    }

    private record ValidatedCardPayload(
            String name,
            String description,
            String personality,
            String scenario,
            String firstMessage,
            String exampleDialogue,
            String systemPrompt,
            String avatarUrl,
            String emotionSpritesJson,
            String rpgSchemaJson,
            String tagsJson
    ) {
    }

    private CharacterCard requireOwnedCard(Long id, Long currentUserId, String forbiddenMsg) {
        CharacterCard card = characterCardMapper.selectById(id);
        if (card == null) {
            throw BusinessException.notFound("角色卡不存在");
        }
        if (!card.getUserId().equals(currentUserId)) {
            throw BusinessException.forbidden(forbiddenMsg);
        }
        return card;
    }

    private Long validateOwnedWorldbookBinding(Long defaultWorldbookId, Long currentUserId) {
        if (defaultWorldbookId == null) {
            return null;
        }
        return worldbookService.requireOwnedWorldbookForBinding(defaultWorldbookId, currentUserId).getId();
    }

    private CharacterCardResponse toResponse(CharacterCard entity) {
        String wbTitle = null;
        if (entity.getDefaultWorldbookId() != null) {
            Map<Long, String> titles = worldbookService.resolveOwnedWorldbookTitles(
                    entity.getUserId(),
                    List.of(entity.getDefaultWorldbookId())
            );
            wbTitle = titles.get(entity.getDefaultWorldbookId());
        }
        return toResponse(entity, wbTitle);
    }

    private CharacterCardResponse toResponse(CharacterCard entity, String defaultWorldbookTitle) {
        return new CharacterCardResponse(
                entity.getId(),
                entity.getUserId(),
                entity.getName(),
                entity.getDescription(),
                entity.getPersonality(),
                entity.getScenario(),
                entity.getFirstMessage(),
                entity.getExampleDialogue(),
                entity.getSystemPrompt(),
                entity.getAvatarUrl(),
                sillyTavernV2Service.readEmotionSprites(entity.getEmotionSpritesJson()),
                sillyTavernV2Service.readRpgSchema(entity.getRpgSchemaJson()),
                entity.getDefaultWorldbookId(),
                defaultWorldbookTitle,
                sillyTavernV2Service.readTags(entity.getTagsJson()),
                Boolean.TRUE.equals(entity.getIsPublic()),
                entity.getCloneCount() != null ? entity.getCloneCount() : 0,
                entity.getSourceId(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }

    private boolean matchesTag(CharacterCardResponse card, String tag) {
        if (tag.isEmpty()) {
            return true;
        }
        return card.tags() != null && card.tags().contains(tag);
    }

    private boolean matchesKeyword(CharacterCardResponse card, String keyword) {
        if (keyword.isEmpty()) {
            return true;
        }
        if (containsIgnoreCase(card.name(), keyword)
                || containsIgnoreCase(card.description(), keyword)
                || containsIgnoreCase(card.personality(), keyword)
                || containsIgnoreCase(card.scenario(), keyword)) {
            return true;
        }
        if (card.tags() != null) {
            for (String tag : card.tags()) {
                if (containsIgnoreCase(tag, keyword)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean containsIgnoreCase(String value, String lowerKeyword) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(lowerKeyword);
    }

    private List<String> normalizeTags(List<String> tags) {
        if (tags == null || tags.isEmpty()) {
            return Collections.emptyList();
        }
        Set<String> deduped = new LinkedHashSet<>();
        for (String tag : tags) {
            if (tag != null) {
                String trimmed = tag.trim();
                if (!trimmed.isEmpty()) {
                    deduped.add(trimmed);
                }
            }
        }
        return new ArrayList<>(deduped);
    }

    private Map<String, String> normalizeEmotionSprites(Map<String, String> sprites) {
        if (sprites == null || sprites.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, String> normalized = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : sprites.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) {
                continue;
            }
            String key = entry.getKey().trim().toLowerCase(Locale.ROOT);
            String value = entry.getValue().trim();
            if (!key.isEmpty() && !value.isEmpty()) {
                normalized.put(key, value);
            }
        }
        return normalized;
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
