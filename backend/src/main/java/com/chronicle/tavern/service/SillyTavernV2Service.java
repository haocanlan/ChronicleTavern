package com.chronicle.tavern.service;

import com.chronicle.tavern.common.BusinessException;
import com.chronicle.tavern.dto.CharacterCardRequest;
import com.chronicle.tavern.dto.RpgSchemaConfig;
import com.chronicle.tavern.dto.SillyTavernV2Card;
import com.chronicle.tavern.entity.CharacterCard;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.Map;

@Service
public class SillyTavernV2Service {

    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {};
    private static final TypeReference<Map<String, String>> STRING_MAP_TYPE = new TypeReference<>() {};

    private final ObjectMapper objectMapper;

    public SillyTavernV2Service(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public SillyTavernV2Card toV2Card(CharacterCard entity) {
        List<String> tags = readTags(entity.getTagsJson());
        Map<String, String> emotionSprites = readEmotionSprites(entity.getEmotionSpritesJson());
        RpgSchemaConfig rpgSchema = readRpgSchema(entity.getRpgSchemaJson());

        SillyTavernV2Card.ChronicleTavernExtension ext = new SillyTavernV2Card.ChronicleTavernExtension();
        ext.setSchemaVersion(1);
        ext.setEmotionSprites(emotionSprites);
        ext.setRpgSchema(rpgSchema);
        ext.setDefaultWorldbookId(entity.getDefaultWorldbookId());

        SillyTavernV2Card.V2Extensions extensions = new SillyTavernV2Card.V2Extensions();
        extensions.setChronicleTavern(ext);

        SillyTavernV2Card.V2Data data = new SillyTavernV2Card.V2Data();
        data.setName(nullToEmpty(entity.getName()));
        data.setDescription(nullToEmpty(entity.getDescription()));
        data.setPersonality(nullToEmpty(entity.getPersonality()));
        data.setScenario(nullToEmpty(entity.getScenario()));
        data.setFirstMes(nullToEmpty(entity.getFirstMessage()));
        data.setMesExample(nullToEmpty(entity.getExampleDialogue()));
        data.setCreatorNotes("");
        data.setSystemPrompt(nullToEmpty(entity.getSystemPrompt()));
        data.setPostHistoryInstructions("");
        data.setAlternateGreetings(Collections.emptyList());
        data.setTags(tags);
        data.setCreator("ChronicleTavern");
        data.setCharacterVersion("1.0");
        data.setExtensions(extensions);

        SillyTavernV2Card card = new SillyTavernV2Card();
        card.setSpec("chara_card_v2");
        card.setSpecVersion("2.0");
        card.setData(data);
        return card;
    }

    public String toV2JsonString(CharacterCard entity) {
        try {
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(toV2Card(entity));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("序列化 SillyTavern V2 JSON 失败", ex);
        }
    }

    public CharacterCardRequest parseToRequest(String rawJson) {
        if (rawJson == null || rawJson.isBlank()) {
            throw BusinessException.badRequest("角色卡 JSON 内容不能为空");
        }

        String cleaned = rawJson;
        while (cleaned.startsWith("\uFEFF")) {
            cleaned = cleaned.substring(1);
        }
        cleaned = cleaned.trim();
        if (cleaned.isEmpty()) {
            throw BusinessException.badRequest("角色卡 JSON 内容不能为空");
        }

        JsonNode root;
        try {
            root = objectMapper.readTree(cleaned);
        } catch (JsonProcessingException ex) {
            throw BusinessException.badRequest("角色卡 JSON 格式无效");
        }

        if (root == null || !root.isObject()) {
            throw BusinessException.badRequest("角色卡 JSON 根节点必须为对象");
        }

        SillyTavernV2Card.V2Data data;
        try {
            if (root.has("data") && root.get("data").isObject()) {
                SillyTavernV2Card v2Card = objectMapper.treeToValue(root, SillyTavernV2Card.class);
                data = v2Card != null ? v2Card.getData() : null;
            } else {
                // SillyTavern V1 flat JSON fallback
                data = objectMapper.treeToValue(root, SillyTavernV2Card.V2Data.class);
            }
        } catch (JsonProcessingException ex) {
            throw BusinessException.badRequest("角色卡 JSON 字段解析失败");
        }

        if (data == null || data.getName() == null || data.getName().trim().isEmpty()) {
            throw BusinessException.badRequest("角色卡缺少有效的角色名称 (name)");
        }
        String trimmedName = data.getName().trim();
        if (trimmedName.length() > 128) {
            throw BusinessException.badRequest("角色名称长度不能超过 128 个字符");
        }

        CharacterCardRequest request = new CharacterCardRequest();
        request.setName(trimmedName);
        request.setDescription(data.getDescription());
        request.setPersonality(data.getPersonality());
        request.setScenario(data.getScenario());
        request.setFirstMessage(data.getFirstMes());
        request.setExampleDialogue(data.getMesExample());
        request.setSystemPrompt(data.getSystemPrompt());
        request.setTags(data.getTags());

        if (data.getExtensions() != null && data.getExtensions().getChronicleTavern() != null) {
            SillyTavernV2Card.ChronicleTavernExtension ext = data.getExtensions().getChronicleTavern();
            request.setEmotionSprites(ext.getEmotionSprites());
            request.setRpgSchema(ext.getRpgSchema());
            request.setDefaultWorldbookId(ext.getDefaultWorldbookId());
        }

        return request;
    }

    public List<String> readTags(String tagsJson) {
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

    public Map<String, String> readEmotionSprites(String emotionSpritesJson) {
        if (emotionSpritesJson == null || emotionSpritesJson.isBlank()) {
            return Collections.emptyMap();
        }
        try {
            Map<String, String> parsed = objectMapper.readValue(emotionSpritesJson, STRING_MAP_TYPE);
            return parsed != null ? parsed : Collections.emptyMap();
        } catch (JsonProcessingException ex) {
            return Collections.emptyMap();
        }
    }

    public RpgSchemaConfig readRpgSchema(String rpgSchemaJson) {
        if (rpgSchemaJson == null || rpgSchemaJson.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(rpgSchemaJson, RpgSchemaConfig.class);
        } catch (JsonProcessingException ex) {
            return null;
        }
    }

    private String nullToEmpty(String value) {
        return value != null ? value : "";
    }
}
