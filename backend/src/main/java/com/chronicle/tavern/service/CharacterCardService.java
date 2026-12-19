package com.chronicle.tavern.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.chronicle.tavern.common.BusinessException;
import com.chronicle.tavern.dto.*;
import com.chronicle.tavern.entity.CharacterCard;
import com.chronicle.tavern.mapper.CharacterCardMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
public class CharacterCardService {

    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {};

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
    private final ObjectMapper objectMapper;

    public CharacterCardService(
            CharacterCardMapper characterCardMapper,
            WorldbookService worldbookService,
            RpgTemplateService rpgTemplateService,
            ObjectMapper objectMapper
    ) {
        this.characterCardMapper = characterCardMapper;
        this.worldbookService = worldbookService;
        this.rpgTemplateService = rpgTemplateService;
        this.objectMapper = objectMapper;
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
        entity.setStoryGoal(payload.storyGoal());
        entity.setFirstMessage(payload.firstMessage());
        entity.setAvatarUrl(payload.avatarUrl());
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
                .set(CharacterCard::getStoryGoal, payload.storyGoal())
                .set(CharacterCard::getFirstMessage, payload.firstMessage())
                .set(CharacterCard::getAvatarUrl, payload.avatarUrl())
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

    private ValidatedCardPayload validateAndPrepare(CharacterCardRequest request) {
        if (request == null || request.getName() == null || request.getName().trim().isEmpty()) {
            throw BusinessException.badRequest("角色名称不能为空");
        }
        String name = request.getName().trim();
        if (name.length() > 128) {
            throw BusinessException.badRequest("角色名称长度不能超过 128 个字符");
        }

        String storyGoal = normalizeText(request.getStoryGoal());
        if (storyGoal != null && storyGoal.length() > 500) {
            throw BusinessException.badRequest("本局小目标长度不能超过 500 个字符");
        }

        String avatarUrl = normalizeText(request.getAvatarUrl());
        if (avatarUrl != null && avatarUrl.length() > 512) {
            throw BusinessException.badRequest("头像地址长度不能超过 512 个字符");
        }

        List<String> normalizedTags = normalizeTags(request.getTags());
        RpgSchemaConfig rpgSchema = request.getRpgSchema();
        rpgTemplateService.validateAndNormalize(rpgSchema);

        String tagsJson = normalizedTags.isEmpty() ? null : writeJson(normalizedTags);
        String rpgSchemaJson = rpgSchema == null ? null : writeJson(rpgSchema);

        return new ValidatedCardPayload(
                name,
                normalizeText(request.getDescription()),
                normalizeText(request.getPersonality()),
                normalizeText(request.getScenario()),
                storyGoal,
                normalizeText(request.getFirstMessage()),
                avatarUrl,
                rpgSchemaJson,
                tagsJson
        );
    }

    private record ValidatedCardPayload(
            String name,
            String description,
            String personality,
            String scenario,
            String storyGoal,
            String firstMessage,
            String avatarUrl,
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
                entity.getStoryGoal(),
                entity.getFirstMessage(),
                entity.getAvatarUrl(),
                readRpgSchema(entity.getRpgSchemaJson()),
                entity.getDefaultWorldbookId(),
                defaultWorldbookTitle,
                readTags(entity.getTagsJson()),
                Boolean.TRUE.equals(entity.getIsPublic()),
                entity.getCloneCount() != null ? entity.getCloneCount() : 0,
                entity.getSourceId(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }

    private List<String> readTags(String tagsJson) {
        if (tagsJson == null || tagsJson.isBlank()) {
            return Collections.emptyList();
        }
        try {
            List<String> parsed = objectMapper.readValue(tagsJson, STRING_LIST_TYPE);
            return parsed != null ? parsed : Collections.emptyList();
        } catch (JsonProcessingException ex) {
            return Collections.emptyList();
        }
    }

    private RpgSchemaConfig readRpgSchema(String rpgSchemaJson) {
        if (rpgSchemaJson == null || rpgSchemaJson.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(rpgSchemaJson, RpgSchemaConfig.class);
        } catch (JsonProcessingException ex) {
            return null;
        }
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
                || containsIgnoreCase(card.scenario(), keyword)
                || containsIgnoreCase(card.storyGoal(), keyword)) {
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
