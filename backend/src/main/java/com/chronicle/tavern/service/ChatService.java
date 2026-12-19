package com.chronicle.tavern.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.chronicle.tavern.common.BusinessException;
import com.chronicle.tavern.config.TavernProperties;
import com.chronicle.tavern.dto.*;
import com.chronicle.tavern.entity.*;
import com.chronicle.tavern.mapper.*;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

@Service
public class ChatService {

    public static final String ROLE_USER = "USER";
    public static final String ROLE_ASSISTANT = "ASSISTANT";
    public static final String ROLE_SYSTEM = "SYSTEM";

    public static final String STATUS_COMPLETED = "COMPLETED";
    public static final String STATUS_INTERRUPTED = "INTERRUPTED";
    public static final String STATUS_ERROR = "ERROR";

    private static final int MIN_CONTEXT_BUDGET = 256;
    private static final int MAX_CONTEXT_BUDGET = 32768;

    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {};

    private final ChatSessionMapper chatSessionMapper;
    private final ChatMessageNodeMapper chatMessageNodeMapper;
    private final CharacterCardMapper characterCardMapper;
    private final CharacterCardService characterCardService;
    private final UserPersonaMapper userPersonaMapper;
    private final ModelConfigMapper modelConfigMapper;
    private final ModelConfigService modelConfigService;
    private final WorldbookMapper worldbookMapper;
    private final WorldbookEntryMapper worldbookEntryMapper;
    private final SysUserMapper sysUserMapper;
    private final ContextOrchestratorService contextOrchestratorService;
    private final RpgStateEngineService rpgStateEngineService;
    private final ChatStreamRegistry chatStreamRegistry;
    private final TavernProperties properties;
    private final ObjectMapper objectMapper;

    public ChatService(
            ChatSessionMapper chatSessionMapper,
            ChatMessageNodeMapper chatMessageNodeMapper,
            CharacterCardMapper characterCardMapper,
            CharacterCardService characterCardService,
            UserPersonaMapper userPersonaMapper,
            ModelConfigMapper modelConfigMapper,
            ModelConfigService modelConfigService,
            WorldbookMapper worldbookMapper,
            WorldbookEntryMapper worldbookEntryMapper,
            SysUserMapper sysUserMapper,
            ContextOrchestratorService contextOrchestratorService,
            RpgStateEngineService rpgStateEngineService,
            ChatStreamRegistry chatStreamRegistry,
            TavernProperties properties,
            ObjectMapper objectMapper
    ) {
        this.chatSessionMapper = chatSessionMapper;
        this.chatMessageNodeMapper = chatMessageNodeMapper;
        this.characterCardMapper = characterCardMapper;
        this.characterCardService = characterCardService;
        this.userPersonaMapper = userPersonaMapper;
        this.modelConfigMapper = modelConfigMapper;
        this.modelConfigService = modelConfigService;
        this.worldbookMapper = worldbookMapper;
        this.worldbookEntryMapper = worldbookEntryMapper;
        this.sysUserMapper = sysUserMapper;
        this.contextOrchestratorService = contextOrchestratorService;
        this.rpgStateEngineService = rpgStateEngineService;
        this.chatStreamRegistry = chatStreamRegistry;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    public record PreparedChatTurn(
            Long sessionId,
            CharacterCard character,
            ModelConfig modelConfig,
            ChatMessageNodeResponse userNode,
            RpgSchemaConfig rpgSchema,
            RpgStateSnapshot inheritedSnapshot,
            String inheritedRpgStateSnapshotJson,
            List<RpgUnlockedMilestone> activeMilestones,
            ContextOrchestratorService.AssembledPrompt assembledPrompt
    ) {
    }

    public List<ChatSessionSummaryResponse> listMySessions(Long currentUserId) {
        List<ChatSession> sessions = chatSessionMapper.selectList(
                new LambdaQueryWrapper<ChatSession>()
                        .eq(ChatSession::getUserId, currentUserId)
                        .orderByDesc(ChatSession::getUpdatedAt)
                        .orderByDesc(ChatSession::getId)
        );
        if (sessions.isEmpty()) {
            return Collections.emptyList();
        }

        Set<Long> charIds = sessions.stream().map(ChatSession::getCharacterCardId).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> personaIds = sessions.stream().map(ChatSession::getUserPersonaId).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> modelIds = sessions.stream().map(ChatSession::getModelConfigId).filter(Objects::nonNull).collect(Collectors.toSet());
        List<Long> sessionIds = sessions.stream().map(ChatSession::getId).toList();

        Map<Long, CharacterCard> charMap = charIds.isEmpty() ? Collections.emptyMap()
                : characterCardMapper.selectBatchIds(charIds).stream()
                .collect(Collectors.toMap(CharacterCard::getId, c -> c));
        Map<Long, UserPersona> personaMap = personaIds.isEmpty() ? Collections.emptyMap()
                : userPersonaMapper.selectBatchIds(personaIds).stream()
                .collect(Collectors.toMap(UserPersona::getId, p -> p));
        Map<Long, ModelConfig> modelMap = modelIds.isEmpty() ? Collections.emptyMap()
                : modelConfigMapper.selectBatchIds(modelIds).stream()
                .collect(Collectors.toMap(ModelConfig::getId, m -> m));

        List<ChatMessageNode> allNodes = chatMessageNodeMapper.selectList(
                new LambdaQueryWrapper<ChatMessageNode>()
                        .in(ChatMessageNode::getSessionId, sessionIds)
        );
        Map<Long, List<ChatMessageNode>> nodesBySession = allNodes.stream()
                .collect(Collectors.groupingBy(ChatMessageNode::getSessionId));

        ModelConfig fallbackModel = modelConfigService.getDefaultOrFallback(currentUserId);

        List<ChatSessionSummaryResponse> result = new ArrayList<>(sessions.size());
        for (ChatSession session : sessions) {
            CharacterCard card = charMap.get(session.getCharacterCardId());
            UserPersona persona = session.getUserPersonaId() != null ? personaMap.get(session.getUserPersonaId()) : null;
            ModelConfig model = session.getModelConfigId() != null ? modelMap.get(session.getModelConfigId()) : null;
            if (model == null) {
                model = fallbackModel;
            }
            List<ChatMessageNode> sessionNodes = nodesBySession.getOrDefault(session.getId(), Collections.emptyList());
            List<ChatMessageNode> activePath = buildLinearHistory(sessionNodes, session.getCurrentNodeId());
            ChatMessageNode tailNode = activePath.isEmpty() ? null : activePath.get(activePath.size() - 1);
            SessionWorldbookBindings bindings = parseBindings(session.getWorldbookBindingsJson());

            result.add(toSummaryResponse(session, card, persona, model, tailNode, activePath.size(), bindings));
        }
        return result;
    }

    @Transactional
    public ChatSessionDetailResponse createSession(Long currentUserId, CreateChatSessionRequest request) {
        CharacterCard character = requireOwnedCharacter(request.getCharacterCardId(), currentUserId);

        UserPersona persona = resolvePersonaForCreate(currentUserId, request.getUserPersonaId(), request.getUseDefaultPersona());
        ModelConfig modelConfig = modelConfigService.resolveOwnedOrDefault(request.getModelConfigId(), currentUserId);

        List<Long> mountedWorldbookIds = resolveInitialMountedWorldbooks(currentUserId, character, request.getMountedWorldbookIds());
        SessionWorldbookBindings bindings = new SessionWorldbookBindings(mountedWorldbookIds, new LinkedHashMap<>());

        String title = (request.getTitle() != null && !request.getTitle().isBlank())
                ? request.getTitle().trim()
                : buildDefaultSessionTitle(character.getName());

        ChatSession session = new ChatSession();
        session.setUserId(currentUserId);
        session.setCharacterCardId(character.getId());
        session.setUserPersonaId(persona != null ? persona.getId() : null);
        session.setModelConfigId(modelConfig.getId());
        session.setCurrentNodeId(null);
        session.setWorldbookBindingsJson(writeJson(bindings));
        session.setTitle(title);

        chatSessionMapper.insert(session);

        // Create root ASSISTANT opening message node from character's firstMessage
        String fallbackUserName = resolveUserDisplayName(currentUserId);
        String activeUserName = persona != null ? persona.getName() : fallbackUserName;
        String rawGreeting = (character.getFirstMessage() != null && !character.getFirstMessage().isBlank())
                ? character.getFirstMessage().trim()
                : "*暖琥珀色的灯火在木桌间轻轻摇曳，" + character.getName() + "抬眸望向推门而入的你。*\n「欢迎来到编年史酒馆，今晚想开启怎样的故事？」";
        String openingContent = contextOrchestratorService.replacePlaceholders(rawGreeting, character.getName(), activeUserName);
        String initialRpgSnapshotJson = rpgStateEngineService.buildInitialSnapshotJson(character.getRpgSchemaJson());

        ChatMessageNode rootNode = new ChatMessageNode();
        rootNode.setSessionId(session.getId());
        rootNode.setParentId(null);
        rootNode.setRole(ROLE_ASSISTANT);
        rootNode.setContent(openingContent);
        rootNode.setStatus(STATUS_COMPLETED);
        rootNode.setBranchLabel(null);
        rootNode.setSummary(abbreviate(openingContent, 80));
        rootNode.setModelName(null);
        rootNode.setRpgStateSnapshotJson(initialRpgSnapshotJson);
        rootNode.setRpgStateDeltaJson(null);
        rootNode.setSiblingOrder(0);
        chatMessageNodeMapper.insert(rootNode);

        chatSessionMapper.update(null, new LambdaUpdateWrapper<ChatSession>()
                .eq(ChatSession::getId, session.getId())
                .eq(ChatSession::getUserId, currentUserId)
                .set(ChatSession::getCurrentNodeId, rootNode.getId())
                .set(ChatSession::getUpdatedAt, LocalDateTime.now()));

        return getSessionDetail(session.getId(), currentUserId);
    }

    public ChatSessionDetailResponse getSessionDetail(Long sessionId, Long currentUserId) {
        ChatSession session = requireOwnedSession(sessionId, currentUserId, "无权访问他人的对话会话");
        return buildSessionDetail(session, currentUserId);
    }

    @Transactional
    public ChatSessionDetailResponse updateSession(Long sessionId, Long currentUserId, UpdateChatSessionRequest request) {
        ChatSession session = requireOwnedSession(sessionId, currentUserId, "无权修改他人的对话会话");

        LambdaUpdateWrapper<ChatSession> update = new LambdaUpdateWrapper<ChatSession>()
                .eq(ChatSession::getId, sessionId)
                .eq(ChatSession::getUserId, currentUserId);

        boolean changed = false;
        if (request.getTitle() != null) {
            String trimmedTitle = request.getTitle().trim();
            if (trimmedTitle.isEmpty()) {
                throw BusinessException.badRequest("会话标题不能为空");
            }
            update.set(ChatSession::getTitle, trimmedTitle);
            changed = true;
        }
        if (request.getModelConfigId() != null) {
            ModelConfig model = modelConfigService.resolveOwnedOrDefault(request.getModelConfigId(), currentUserId);
            update.set(ChatSession::getModelConfigId, model.getId());
            changed = true;
        }
        if (Boolean.TRUE.equals(request.getClearUserPersona())) {
            update.set(ChatSession::getUserPersonaId, null);
            changed = true;
        } else if (request.getUserPersonaId() != null) {
            UserPersona persona = requireOwnedPersona(request.getUserPersonaId(), currentUserId);
            update.set(ChatSession::getUserPersonaId, persona.getId());
            changed = true;
        }

        if (changed) {
            update.set(ChatSession::getUpdatedAt, LocalDateTime.now());
            chatSessionMapper.update(null, update);
        }

        ChatSession updated = chatSessionMapper.selectById(session.getId());
        return buildSessionDetail(updated, currentUserId);
    }

    @Transactional
    public ChatSessionDetailResponse updateSessionWorldbooks(
            Long sessionId,
            Long currentUserId,
            UpdateSessionWorldbooksRequest request
    ) {
        ChatSession session = requireOwnedSession(sessionId, currentUserId, "无权修改他人的会话世界书配置");
        SessionWorldbookBindings currentBindings = parseBindings(session.getWorldbookBindingsJson());

        List<Long> newMountedIds = currentBindings.getMountedWorldbookIds();
        if (request.getMountedWorldbookIds() != null) {
            newMountedIds = validateAndDedupeOwnedWorldbookIds(request.getMountedWorldbookIds(), currentUserId);
        }

        Map<Long, Boolean> newOverrides = new LinkedHashMap<>(currentBindings.getEntryOverrides());
        if (request.getEntryOverrides() != null) {
            newOverrides = new LinkedHashMap<>();
            if (!request.getEntryOverrides().isEmpty()) {
                validateOwnedEntryIds(request.getEntryOverrides().keySet(), currentUserId);
                for (Map.Entry<Long, Boolean> entry : request.getEntryOverrides().entrySet()) {
                    if (entry.getKey() != null && entry.getValue() != null) {
                        newOverrides.put(entry.getKey(), entry.getValue());
                    }
                }
            }
        }

        SessionWorldbookBindings updatedBindings = new SessionWorldbookBindings(newMountedIds, newOverrides);
        chatSessionMapper.update(null, new LambdaUpdateWrapper<ChatSession>()
                .eq(ChatSession::getId, sessionId)
                .eq(ChatSession::getUserId, currentUserId)
                .set(ChatSession::getWorldbookBindingsJson, writeJson(updatedBindings))
                .set(ChatSession::getUpdatedAt, LocalDateTime.now()));

        ChatSession updated = chatSessionMapper.selectById(sessionId);
        return buildSessionDetail(updated, currentUserId);
    }

    @Transactional
    public ChatSessionDetailResponse toggleSessionWorldbookEntry(
            Long sessionId,
            Long entryId,
            Long currentUserId,
            boolean enabled
    ) {
        ChatSession session = requireOwnedSession(sessionId, currentUserId, "无权修改他人的会话词条开关");
        WorldbookEntry entry = worldbookEntryMapper.selectById(entryId);
        if (entry == null) {
            throw BusinessException.notFound("世界书词条不存在");
        }
        Worldbook wb = worldbookMapper.selectById(entry.getWorldbookId());
        if (wb == null) {
            throw BusinessException.notFound("世界书不存在");
        }
        if (!wb.getUserId().equals(currentUserId)) {
            throw BusinessException.forbidden("无权操作他人的世界书词条");
        }

        SessionWorldbookBindings bindings = parseBindings(session.getWorldbookBindingsJson());
        if (!bindings.getMountedWorldbookIds().contains(wb.getId())) {
            throw BusinessException.badRequest("该词条所属世界书尚未挂载到当前会话");
        }

        bindings.getEntryOverrides().put(entryId, enabled);
        chatSessionMapper.update(null, new LambdaUpdateWrapper<ChatSession>()
                .eq(ChatSession::getId, sessionId)
                .eq(ChatSession::getUserId, currentUserId)
                .set(ChatSession::getWorldbookBindingsJson, writeJson(bindings))
                .set(ChatSession::getUpdatedAt, LocalDateTime.now()));

        ChatSession updated = chatSessionMapper.selectById(sessionId);
        return buildSessionDetail(updated, currentUserId);
    }

    @Transactional
    public void deleteSession(Long sessionId, Long currentUserId) {
        requireOwnedSession(sessionId, currentUserId, "无权删除他人的对话会话");
        ChatStreamRegistry.ActiveStreamHandle active = chatStreamRegistry.cancel(sessionId, null);
        if (active != null) {
            active.awaitFinished(1500, TimeUnit.MILLISECONDS);
        }
        chatMessageNodeMapper.delete(new LambdaQueryWrapper<ChatMessageNode>()
                .eq(ChatMessageNode::getSessionId, sessionId));
        chatSessionMapper.deleteById(sessionId);
    }

    @Transactional
    public PreparedChatTurn prepareStreamTurn(Long sessionId, Long currentUserId, SendChatMessageRequest request) {
        ChatSession session = requireOwnedSession(sessionId, currentUserId, "无权在该会话发送消息");
        String userContent = request.getContent() != null ? request.getContent().trim() : "";
        if (userContent.isEmpty()) {
            throw BusinessException.badRequest("消息内容不能为空");
        }

        CharacterCard character = characterCardMapper.selectById(session.getCharacterCardId());
        if (character == null || !character.getUserId().equals(currentUserId)) {
            throw BusinessException.notFound("该会话关联的角色卡不存在或已被删除");
        }

        UserPersona persona = resolveEffectivePersona(session.getUserPersonaId(), currentUserId);
        ModelConfig modelConfig = resolveEffectiveModelConfig(session.getModelConfigId(), currentUserId);

        List<ChatMessageNode> allNodes = chatMessageNodeMapper.selectList(
                new LambdaQueryWrapper<ChatMessageNode>()
                        .eq(ChatMessageNode::getSessionId, sessionId)
        );
        List<ChatMessageNode> linearHistory = buildLinearHistory(allNodes, session.getCurrentNodeId());
        ChatMessageNode parentNode = linearHistory.isEmpty() ? null : linearHistory.get(linearHistory.size() - 1);
        Long parentNodeId = parentNode != null ? parentNode.getId() : null;
        RpgSchemaConfig rpgSchema = rpgStateEngineService.parseEnabledSchema(character.getRpgSchemaJson());
        RpgStateSnapshot inheritedSnapshot = rpgSchema != null
                ? rpgStateEngineService.parseOrInitSnapshot(parentNode != null ? parentNode.getRpgStateSnapshotJson() : null, rpgSchema)
                : null;
        String inheritedRpgSnapshot = inheritedSnapshot != null ? rpgStateEngineService.toJson(inheritedSnapshot) : null;
        List<RpgUnlockedMilestone> activeMilestones = rpgStateEngineService.resolveActiveMilestones(rpgSchema, inheritedSnapshot);

        int userSiblingOrder = countChildren(sessionId, parentNodeId);
        ChatMessageNode userNode = new ChatMessageNode();
        userNode.setSessionId(sessionId);
        userNode.setParentId(parentNodeId);
        userNode.setRole(ROLE_USER);
        userNode.setContent(userContent);
        userNode.setStatus(STATUS_COMPLETED);
        userNode.setSummary(abbreviate(userContent, 80));
        userNode.setModelName(null);
        userNode.setRpgStateSnapshotJson(inheritedRpgSnapshot);
        userNode.setRpgStateDeltaJson(null);
        userNode.setSiblingOrder(userSiblingOrder);
        chatMessageNodeMapper.insert(userNode);

        ChatMessageNode persistedUserNode = chatMessageNodeMapper.selectById(userNode.getId());
        chatSessionMapper.update(null, new LambdaUpdateWrapper<ChatSession>()
                .eq(ChatSession::getId, sessionId)
                .eq(ChatSession::getUserId, currentUserId)
                .set(ChatSession::getCurrentNodeId, persistedUserNode.getId())
                .set(ChatSession::getUpdatedAt, LocalDateTime.now()));

        List<ChatMessageNode> historyWithUser = new ArrayList<>(linearHistory.size() + 1);
        historyWithUser.addAll(linearHistory);
        historyWithUser.add(persistedUserNode);

        SessionWorldbookBindings bindings = parseBindings(session.getWorldbookBindingsJson());
        List<SessionWorldbookResponse> mountedWorldbooks = resolveMountedWorldbooks(
                currentUserId,
                bindings,
                character.getDefaultWorldbookId()
        );

        int effectivePromptBudget = resolveEffectivePromptBudget(request.getContextTokenBudget());
        int keywordScanDepth = properties.getChat() != null ? properties.getChat().getKeywordScanDepth() : 6;
        String fallbackUserName = resolveUserDisplayName(currentUserId);

        ContextOrchestratorService.AssembledPrompt assembled = contextOrchestratorService.assemble(
                character,
                persona,
                fallbackUserName,
                mountedWorldbooks,
                historyWithUser,
                effectivePromptBudget,
                keywordScanDepth,
                rpgSchema,
                inheritedSnapshot,
                activeMilestones
        );

        return new PreparedChatTurn(
                sessionId,
                character,
                modelConfig,
                toMessageNodeResponse(persistedUserNode),
                rpgSchema,
                inheritedSnapshot,
                inheritedRpgSnapshot,
                activeMilestones,
                assembled
        );
    }

    @Transactional
    public ChatMessageNodeResponse persistAssistantTurn(
            Long sessionId,
            Long currentUserId,
            Long parentUserNodeId,
            String content,
            String status,
            String modelName,
            String rpgStateSnapshotJson,
            String rpgStateDeltaJson
    ) {
        int siblingOrder = countChildren(sessionId, parentUserNodeId);
        ChatMessageNode assistantNode = new ChatMessageNode();
        assistantNode.setSessionId(sessionId);
        assistantNode.setParentId(parentUserNodeId);
        assistantNode.setRole(ROLE_ASSISTANT);
        assistantNode.setContent(content);
        assistantNode.setStatus(status);
        assistantNode.setSummary(abbreviate(content, 80));
        assistantNode.setModelName(modelName);
        assistantNode.setRpgStateSnapshotJson(rpgStateSnapshotJson);
        assistantNode.setRpgStateDeltaJson(rpgStateDeltaJson);
        assistantNode.setSiblingOrder(siblingOrder);
        chatMessageNodeMapper.insert(assistantNode);

        ChatMessageNode saved = chatMessageNodeMapper.selectById(assistantNode.getId());
        chatSessionMapper.update(null, new LambdaUpdateWrapper<ChatSession>()
                .eq(ChatSession::getId, sessionId)
                .eq(ChatSession::getUserId, currentUserId)
                .set(ChatSession::getCurrentNodeId, saved.getId())
                .set(ChatSession::getUpdatedAt, LocalDateTime.now()));

        return toMessageNodeResponse(saved);
    }

    @Transactional
    public UpdateRpgStateResponse updateNodeRpgState(
            Long sessionId,
            Long currentUserId,
            UpdateRpgStateRequest request
    ) {
        ChatSession session = requireOwnedSession(sessionId, currentUserId, "无权修改他人的会话 RPG 状态");
        if (chatStreamRegistry.getActive(sessionId) != null) {
            throw new BusinessException(HttpStatus.CONFLICT, "当前会话正在生成回复，请等待完成后再手动微调状态");
        }

        CharacterCard character = characterCardMapper.selectById(session.getCharacterCardId());
        if (character == null || !character.getUserId().equals(currentUserId)) {
            throw BusinessException.notFound("该会话关联的角色卡不存在或已被删除");
        }

        RpgSchemaConfig rpgSchema = rpgStateEngineService.parseEnabledSchema(character.getRpgSchemaJson());
        if (rpgSchema == null || !rpgSchema.isEnabled()) {
            throw BusinessException.badRequest("该角色未启用 RPG 状态引擎，无法手动微调状态");
        }

        Long targetNodeId = (request != null && request.getNodeId() != null)
                ? request.getNodeId()
                : session.getCurrentNodeId();
        if (targetNodeId == null) {
            throw BusinessException.badRequest("当前会话暂无可修改的消息节点");
        }

        ChatMessageNode targetNode = chatMessageNodeMapper.selectById(targetNodeId);
        if (targetNode == null || !sessionId.equals(targetNode.getSessionId())) {
            throw BusinessException.notFound("目标消息节点不存在或不属于当前会话");
        }

        RpgStateSnapshot currentSnapshot = rpgStateEngineService.parseOrInitSnapshot(
                targetNode.getRpgStateSnapshotJson(),
                rpgSchema
        );
        RpgStateEngineService.StateTransitionResult result = rpgStateEngineService.applyManualOverride(
                rpgSchema,
                currentSnapshot,
                request != null ? request : new UpdateRpgStateRequest()
        );

        String updatedSnapshotJson = rpgStateEngineService.toJson(result.snapshot());
        String updatedDeltaJson = rpgStateEngineService.toJson(result.delta());

        chatMessageNodeMapper.update(null, new LambdaUpdateWrapper<ChatMessageNode>()
                .eq(ChatMessageNode::getId, targetNode.getId())
                .eq(ChatMessageNode::getSessionId, sessionId)
                .set(ChatMessageNode::getRpgStateSnapshotJson, updatedSnapshotJson)
                .set(ChatMessageNode::getRpgStateDeltaJson, updatedDeltaJson));

        chatSessionMapper.update(null, new LambdaUpdateWrapper<ChatSession>()
                .eq(ChatSession::getId, sessionId)
                .eq(ChatSession::getUserId, currentUserId)
                .set(ChatSession::getUpdatedAt, LocalDateTime.now()));

        ChatMessageNode updatedNode = chatMessageNodeMapper.selectById(targetNode.getId());
        RpgStateSnapshot activeSnapshot = result.snapshot();
        if (session.getCurrentNodeId() != null && !session.getCurrentNodeId().equals(targetNode.getId())) {
            ChatMessageNode currentNode = chatMessageNodeMapper.selectById(session.getCurrentNodeId());
            if (currentNode != null) {
                activeSnapshot = rpgStateEngineService.parseOrInitSnapshot(
                        currentNode.getRpgStateSnapshotJson(),
                        rpgSchema
                );
            }
        }

        return new UpdateRpgStateResponse(
                sessionId,
                targetNode.getId(),
                result.snapshot(),
                result.delta(),
                result.delta().getNewlyUnlockedMilestones(),
                result.activeMilestones(),
                toMessageNodeResponse(updatedNode),
                activeSnapshot
        );
    }

    public StopChatStreamResponse stopActiveStream(Long sessionId, Long currentUserId, String streamId) {
        requireOwnedSession(sessionId, currentUserId, "无权停止他人的对话生成");
        ChatStreamRegistry.ActiveStreamHandle handle = chatStreamRegistry.cancel(sessionId, streamId);
        if (handle == null) {
            return new StopChatStreamResponse(false, streamId, "IDLE", null);
        }
        handle.awaitFinished(2500, TimeUnit.MILLISECONDS);
        return new StopChatStreamResponse(
                true,
                handle.getStreamId(),
                handle.getFinalStatus(),
                handle.getPersistedAssistantNode()
        );
    }

    public void verifySessionOwnershipForStream(Long sessionId, Long currentUserId) {
        requireOwnedSession(sessionId, currentUserId, "无权访问他人的对话会话");
    }

    private ChatSessionDetailResponse buildSessionDetail(ChatSession session, Long currentUserId) {
        CharacterCard characterEntity = characterCardMapper.selectById(session.getCharacterCardId());
        CharacterCardResponse characterResp = null;
        if (characterEntity != null && characterEntity.getUserId().equals(currentUserId)) {
            characterResp = characterCardService.getById(characterEntity.getId(), currentUserId);
        }

        UserPersona personaEntity = resolveEffectivePersona(session.getUserPersonaId(), currentUserId);
        PersonaResponse personaResp = personaEntity != null ? PersonaResponse.from(personaEntity) : null;

        ModelConfig modelEntity = resolveEffectiveModelConfig(session.getModelConfigId(), currentUserId);
        ModelConfigResponse modelResp = modelEntity != null ? ModelConfigResponse.from(modelEntity, objectMapper) : null;

        SessionWorldbookBindings bindings = parseBindings(session.getWorldbookBindingsJson());
        List<SessionWorldbookResponse> mountedWorldbooks = resolveMountedWorldbooks(
                currentUserId,
                bindings,
                characterEntity != null ? characterEntity.getDefaultWorldbookId() : null
        );

        List<ChatMessageNode> allNodes = chatMessageNodeMapper.selectList(
                new LambdaQueryWrapper<ChatMessageNode>()
                        .eq(ChatMessageNode::getSessionId, session.getId())
        );
        List<ChatMessageNode> linearHistory = buildLinearHistory(allNodes, session.getCurrentNodeId());
        List<ChatMessageNodeResponse> messageResponses = linearHistory.stream()
                .map(this::toMessageNodeResponse)
                .toList();

        ChatMessageNode tailNode = linearHistory.isEmpty() ? null : linearHistory.get(linearHistory.size() - 1);
        JsonNode activeRpgState = null;
        if (characterEntity != null) {
            RpgSchemaConfig enabledSchema = rpgStateEngineService.parseEnabledSchema(characterEntity.getRpgSchemaJson());
            if (enabledSchema != null) {
                RpgStateSnapshot normalized = rpgStateEngineService.parseOrInitSnapshot(
                        tailNode != null ? tailNode.getRpgStateSnapshotJson() : null,
                        enabledSchema
                );
                activeRpgState = rpgStateEngineService.toJsonNode(normalized);
            }
        }
        if (activeRpgState == null && tailNode != null) {
            activeRpgState = parseJsonOrNull(tailNode.getRpgStateSnapshotJson());
        }

        ChatSessionSummaryResponse summary = toSummaryResponse(
                session,
                characterEntity,
                personaEntity,
                modelEntity,
                tailNode,
                linearHistory.size(),
                bindings
        );

        TavernProperties.Chat chatProps = properties.getChat();
        ChatSessionDetailResponse.ContextBudgetInfo budgetInfo = new ChatSessionDetailResponse.ContextBudgetInfo(
                chatProps != null ? chatProps.getContextTokenBudget() : 4096,
                chatProps != null ? chatProps.getReservedOutputTokens() : 512,
                chatProps != null ? chatProps.getKeywordScanDepth() : 6
        );

        return new ChatSessionDetailResponse(
                summary,
                bindings,
                characterResp,
                personaResp,
                modelResp,
                mountedWorldbooks,
                messageResponses,
                activeRpgState,
                budgetInfo
        );
    }

    private List<SessionWorldbookResponse> resolveMountedWorldbooks(
            Long currentUserId,
            SessionWorldbookBindings bindings,
            Long characterDefaultWorldbookId
    ) {
        List<Long> mountedIds = bindings.getMountedWorldbookIds();
        if (mountedIds == null || mountedIds.isEmpty()) {
            return Collections.emptyList();
        }

        List<Worldbook> ownedWorldbooks = worldbookMapper.selectList(
                new LambdaQueryWrapper<Worldbook>()
                        .eq(Worldbook::getUserId, currentUserId)
                        .in(Worldbook::getId, mountedIds)
        );
        if (ownedWorldbooks.isEmpty()) {
            return Collections.emptyList();
        }
        Map<Long, Worldbook> wbMap = ownedWorldbooks.stream()
                .collect(Collectors.toMap(Worldbook::getId, wb -> wb));

        List<Long> validIds = mountedIds.stream().filter(wbMap::containsKey).distinct().toList();
        if (validIds.isEmpty()) {
            return Collections.emptyList();
        }

        List<WorldbookEntry> allEntries = worldbookEntryMapper.selectList(
                new LambdaQueryWrapper<WorldbookEntry>()
                        .in(WorldbookEntry::getWorldbookId, validIds)
                        .orderByDesc(WorldbookEntry::getPriority)
                        .orderByAsc(WorldbookEntry::getId)
        );
        Map<Long, List<WorldbookEntry>> entriesByWb = allEntries.stream()
                .collect(Collectors.groupingBy(WorldbookEntry::getWorldbookId));

        Map<Long, Boolean> overrides = bindings.getEntryOverrides();
        List<SessionWorldbookResponse> result = new ArrayList<>(validIds.size());
        for (Long wbId : validIds) {
            Worldbook wb = wbMap.get(wbId);
            List<WorldbookEntry> entries = entriesByWb.getOrDefault(wbId, Collections.emptyList());
            List<SessionWorldbookEntryResponse> entryResps = new ArrayList<>(entries.size());
            int enabledCount = 0;
            for (WorldbookEntry entry : entries) {
                boolean defaultEnabled = Boolean.TRUE.equals(entry.getEnabled());
                boolean overridden = overrides.containsKey(entry.getId());
                boolean effectiveEnabled = overridden ? Boolean.TRUE.equals(overrides.get(entry.getId())) : defaultEnabled;
                if (effectiveEnabled) {
                    enabledCount++;
                }
                entryResps.add(new SessionWorldbookEntryResponse(
                        entry.getId(),
                        entry.getWorldbookId(),
                        entry.getTitle(),
                        entry.getTriggerMode() != null ? entry.getTriggerMode() : WorldbookService.TRIGGER_MODE_KEYWORD,
                        readStringList(entry.getKeywordsJson()),
                        entry.getContent(),
                        entry.getPriority() != null ? entry.getPriority() : 100,
                        defaultEnabled,
                        effectiveEnabled,
                        overridden
                ));
            }
            result.add(new SessionWorldbookResponse(
                    wb.getId(),
                    wb.getTitle(),
                    wb.getDescription(),
                    readStringList(wb.getTagsJson()),
                    characterDefaultWorldbookId != null && characterDefaultWorldbookId.equals(wb.getId()),
                    entryResps.size(),
                    enabledCount,
                    entryResps
            ));
        }
        return result;
    }

    private List<ChatMessageNode> buildLinearHistory(List<ChatMessageNode> allNodes, Long currentNodeId) {
        if (allNodes == null || allNodes.isEmpty()) {
            return Collections.emptyList();
        }
        Map<Long, ChatMessageNode> byId = new HashMap<>(allNodes.size());
        for (ChatMessageNode node : allNodes) {
            byId.put(node.getId(), node);
        }

        ChatMessageNode cursor = currentNodeId != null ? byId.get(currentNodeId) : null;
        if (cursor == null) {
            // Fallback to most recently created node if pointer is missing
            cursor = allNodes.stream()
                    .max(Comparator.comparing(ChatMessageNode::getId))
                    .orElse(null);
        }
        if (cursor == null) {
            return Collections.emptyList();
        }

        LinkedList<ChatMessageNode> chain = new LinkedList<>();
        Set<Long> visited = new HashSet<>();
        while (cursor != null && visited.add(cursor.getId())) {
            chain.addFirst(cursor);
            Long parentId = cursor.getParentId();
            cursor = parentId != null ? byId.get(parentId) : null;
        }
        return chain;
    }

    private int countChildren(Long sessionId, Long parentNodeId) {
        LambdaQueryWrapper<ChatMessageNode> wrapper = new LambdaQueryWrapper<ChatMessageNode>()
                .eq(ChatMessageNode::getSessionId, sessionId);
        if (parentNodeId == null) {
            wrapper.isNull(ChatMessageNode::getParentId);
        } else {
            wrapper.eq(ChatMessageNode::getParentId, parentNodeId);
        }
        Long count = chatMessageNodeMapper.selectCount(wrapper);
        return count != null ? count.intValue() : 0;
    }

    private ChatSessionSummaryResponse toSummaryResponse(
            ChatSession session,
            CharacterCard card,
            UserPersona persona,
            ModelConfig model,
            ChatMessageNode tailNode,
            int messageCount,
            SessionWorldbookBindings bindings
    ) {
        return new ChatSessionSummaryResponse(
                session.getId(),
                session.getTitle(),
                session.getCharacterCardId(),
                card != null ? card.getName() : "已删除角色",
                card != null ? card.getAvatarUrl() : null,
                persona != null ? persona.getId() : null,
                persona != null ? persona.getName() : null,
                model != null ? model.getId() : session.getModelConfigId(),
                model != null ? model.getName() : null,
                model != null ? model.getModelName() : null,
                model != null && Boolean.TRUE.equals(model.getIsBuiltinMock()),
                session.getCurrentNodeId(),
                tailNode != null ? abbreviate(tailNode.getContent(), 72) : "",
                tailNode != null ? tailNode.getStatus() : STATUS_COMPLETED,
                messageCount,
                bindings.getMountedWorldbookIds().size(),
                session.getCreatedAt(),
                session.getUpdatedAt()
        );
    }

    private ChatMessageNodeResponse toMessageNodeResponse(ChatMessageNode node) {
        return new ChatMessageNodeResponse(
                node.getId(),
                node.getSessionId(),
                node.getParentId(),
                node.getRole(),
                node.getContent(),
                node.getStatus(),
                node.getBranchLabel(),
                node.getSummary(),
                node.getModelName(),
                parseJsonOrNull(node.getRpgStateSnapshotJson()),
                parseJsonOrNull(node.getRpgStateDeltaJson()),
                node.getSiblingOrder() != null ? node.getSiblingOrder() : 0,
                node.getCreatedAt()
        );
    }

    private ChatSession requireOwnedSession(Long sessionId, Long currentUserId, String forbiddenMsg) {
        ChatSession session = chatSessionMapper.selectById(sessionId);
        if (session == null) {
            throw BusinessException.notFound("对话会话不存在");
        }
        if (!session.getUserId().equals(currentUserId)) {
            throw BusinessException.forbidden(forbiddenMsg);
        }
        return session;
    }

    private CharacterCard requireOwnedCharacter(Long characterId, Long currentUserId) {
        CharacterCard card = characterCardMapper.selectById(characterId);
        if (card == null) {
            throw BusinessException.notFound("角色卡不存在");
        }
        if (!card.getUserId().equals(currentUserId)) {
            throw BusinessException.forbidden("无权使用他人的角色卡开启会话");
        }
        return card;
    }

    private UserPersona requireOwnedPersona(Long personaId, Long currentUserId) {
        UserPersona persona = userPersonaMapper.selectById(personaId);
        if (persona == null) {
            throw BusinessException.notFound("玩家人设不存在");
        }
        if (!persona.getUserId().equals(currentUserId)) {
            throw BusinessException.forbidden("无权使用他人的玩家人设");
        }
        return persona;
    }

    private UserPersona resolvePersonaForCreate(Long currentUserId, Long requestedPersonaId, Boolean useDefaultPersona) {
        if (requestedPersonaId != null) {
            return requireOwnedPersona(requestedPersonaId, currentUserId);
        }
        if (Boolean.FALSE.equals(useDefaultPersona)) {
            return null;
        }
        return userPersonaMapper.selectOne(
                new LambdaQueryWrapper<UserPersona>()
                        .eq(UserPersona::getUserId, currentUserId)
                        .eq(UserPersona::getIsDefault, true)
                        .last("LIMIT 1")
        );
    }

    private UserPersona resolveEffectivePersona(Long personaId, Long currentUserId) {
        if (personaId == null) {
            return null;
        }
        UserPersona persona = userPersonaMapper.selectById(personaId);
        if (persona == null || !persona.getUserId().equals(currentUserId)) {
            return null;
        }
        return persona;
    }

    private ModelConfig resolveEffectiveModelConfig(Long modelConfigId, Long currentUserId) {
        if (modelConfigId != null) {
            ModelConfig config = modelConfigMapper.selectById(modelConfigId);
            if (config != null && config.getUserId().equals(currentUserId)) {
                return config;
            }
        }
        return modelConfigService.getDefaultOrFallback(currentUserId);
    }

    private List<Long> resolveInitialMountedWorldbooks(
            Long currentUserId,
            CharacterCard character,
            List<Long> requestedWorldbookIds
    ) {
        if (requestedWorldbookIds != null) {
            return validateAndDedupeOwnedWorldbookIds(requestedWorldbookIds, currentUserId);
        }
        Long defaultWbId = character.getDefaultWorldbookId();
        if (defaultWbId == null) {
            return new ArrayList<>();
        }
        Worldbook wb = worldbookMapper.selectById(defaultWbId);
        if (wb != null && wb.getUserId().equals(currentUserId)) {
            return new ArrayList<>(List.of(wb.getId()));
        }
        return new ArrayList<>();
    }

    private List<Long> validateAndDedupeOwnedWorldbookIds(List<Long> rawIds, Long currentUserId) {
        if (rawIds == null || rawIds.isEmpty()) {
            return new ArrayList<>();
        }
        LinkedHashSet<Long> deduped = new LinkedHashSet<>();
        for (Long id : rawIds) {
            if (id != null) {
                deduped.add(id);
            }
        }
        if (deduped.isEmpty()) {
            return new ArrayList<>();
        }
        List<Worldbook> found = worldbookMapper.selectBatchIds(deduped);
        Map<Long, Worldbook> foundMap = found.stream()
                .collect(Collectors.toMap(Worldbook::getId, wb -> wb));
        for (Long id : deduped) {
            Worldbook wb = foundMap.get(id);
            if (wb == null) {
                throw BusinessException.notFound("世界书不存在（ID=" + id + "）");
            }
            if (!wb.getUserId().equals(currentUserId)) {
                throw BusinessException.forbidden("无权挂载他人的世界书");
            }
        }
        return new ArrayList<>(deduped);
    }

    private void validateOwnedEntryIds(Set<Long> entryIds, Long currentUserId) {
        if (entryIds == null || entryIds.isEmpty()) {
            return;
        }
        List<Long> ids = entryIds.stream().filter(Objects::nonNull).toList();
        if (ids.isEmpty()) {
            return;
        }
        List<WorldbookEntry> entries = worldbookEntryMapper.selectBatchIds(ids);
        Map<Long, WorldbookEntry> entryMap = entries.stream()
                .collect(Collectors.toMap(WorldbookEntry::getId, e -> e));
        Set<Long> wbIds = entries.stream().map(WorldbookEntry::getWorldbookId).collect(Collectors.toSet());
        Map<Long, Worldbook> wbMap = wbIds.isEmpty() ? Collections.emptyMap()
                : worldbookMapper.selectBatchIds(wbIds).stream()
                .collect(Collectors.toMap(Worldbook::getId, w -> w));

        for (Long id : ids) {
            WorldbookEntry entry = entryMap.get(id);
            if (entry == null) {
                throw BusinessException.notFound("世界书词条不存在（ID=" + id + "）");
            }
            Worldbook wb = wbMap.get(entry.getWorldbookId());
            if (wb == null || !wb.getUserId().equals(currentUserId)) {
                throw BusinessException.forbidden("无权修改他人的世界书词条开关");
            }
        }
    }

    private int resolveEffectivePromptBudget(Integer requestedBudget) {
        if (requestedBudget != null) {
            return Math.max(MIN_CONTEXT_BUDGET, Math.min(MAX_CONTEXT_BUDGET, requestedBudget));
        }
        TavernProperties.Chat chatProps = properties.getChat();
        int totalBudget = chatProps != null ? chatProps.getContextTokenBudget() : 4096;
        int reservedOutput = chatProps != null ? chatProps.getReservedOutputTokens() : 512;
        return Math.max(MIN_CONTEXT_BUDGET, totalBudget - Math.min(reservedOutput, totalBudget / 2));
    }

    private String resolveUserDisplayName(Long userId) {
        SysUser user = sysUserMapper.selectById(userId);
        if (user == null) {
            return "旅人";
        }
        if (user.getNickname() != null && !user.getNickname().isBlank()) {
            return user.getNickname().trim();
        }
        return user.getUsername() != null && !user.getUsername().isBlank() ? user.getUsername().trim() : "旅人";
    }

    private SessionWorldbookBindings parseBindings(String json) {
        if (json == null || json.isBlank()) {
            return SessionWorldbookBindings.empty();
        }
        try {
            SessionWorldbookBindings parsed = objectMapper.readValue(json, SessionWorldbookBindings.class);
            return parsed != null ? parsed : SessionWorldbookBindings.empty();
        } catch (JsonProcessingException ex) {
            return SessionWorldbookBindings.empty();
        }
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

    private JsonNode parseJsonOrNull(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(json);
        } catch (JsonProcessingException ex) {
            return null;
        }
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR, "序列化会话配置失败");
        }
    }

    private static String buildDefaultSessionTitle(String characterName) {
        String name = (characterName != null && !characterName.isBlank()) ? characterName.trim() : "酒馆角色";
        return "与 " + name + " 的冒险";
    }

    private static String abbreviate(String text, int maxLen) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String clean = text.replaceAll("\\s+", " ").trim();
        if (clean.length() <= maxLen) {
            return clean;
        }
        return clean.substring(0, maxLen) + "...";
    }
}
