package com.chronicle.tavern.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.chronicle.tavern.common.BusinessException;
import com.chronicle.tavern.config.TavernProperties;
import com.chronicle.tavern.dto.*;
import com.chronicle.tavern.entity.*;
import com.chronicle.tavern.mapper.*;
import com.chronicle.tavern.service.gateway.LlmGateway;
import com.chronicle.tavern.service.gateway.LlmStoryPolishRequest;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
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

    private static final DateTimeFormatter EXPORT_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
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
    private final LlmGateway llmGateway;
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
            LlmGateway llmGateway,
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
        this.llmGateway = llmGateway;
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
            ContextOrchestratorService.AssembledPrompt assembledPrompt,
            String assistantBranchLabel,
            int variationIndex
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
        ModelConfig modelConfig = request.getModelConfigId() != null
                ? modelConfigService.resolveOwnedOrDefault(request.getModelConfigId(), currentUserId)
                : modelConfigService.getDefaultOrFallback(currentUserId);

        List<Long> mountedWorldbookIds = resolveInitialMountedWorldbooks(currentUserId, character, request.getMountedWorldbookIds());
        SessionWorldbookBindings bindings = new SessionWorldbookBindings(mountedWorldbookIds, new LinkedHashMap<>());

        String title = (request.getTitle() != null && !request.getTitle().isBlank())
                ? request.getTitle().trim()
                : buildDefaultSessionTitle(character.getName());

        ChatSession session = new ChatSession();
        session.setUserId(currentUserId);
        session.setCharacterCardId(character.getId());
        session.setUserPersonaId(persona != null ? persona.getId() : null);
        session.setModelConfigId(modelConfig != null ? modelConfig.getId() : null);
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
        ModelConfig modelConfig = requireEffectiveModelConfig(session.getModelConfigId(), currentUserId);

        List<ChatMessageNode> allNodes = chatMessageNodeMapper.selectList(
                new LambdaQueryWrapper<ChatMessageNode>()
                        .eq(ChatMessageNode::getSessionId, sessionId)
        );
        Long anchorNodeId = session.getCurrentNodeId();
        if (request.getParentNodeId() != null) {
            boolean exists = allNodes.stream().anyMatch(n -> request.getParentNodeId().equals(n.getId()));
            if (!exists) {
                throw BusinessException.notFound("指定的分叉父节点不存在或不属于当前会话");
            }
            anchorNodeId = request.getParentNodeId();
        }
        List<ChatMessageNode> linearHistory = buildLinearHistory(allNodes, anchorNodeId);
        ChatMessageNode parentNode = linearHistory.isEmpty() ? null : linearHistory.get(linearHistory.size() - 1);
        Long parentNodeId = parentNode != null ? parentNode.getId() : null;
        RpgSchemaConfig rpgSchema = rpgStateEngineService.parseEnabledSchema(character.getRpgSchemaJson());
        RpgStateSnapshot inheritedSnapshot = rpgSchema != null
                ? rpgStateEngineService.parseOrInitSnapshot(parentNode != null ? parentNode.getRpgStateSnapshotJson() : null, rpgSchema)
                : null;
        String inheritedRpgSnapshot = inheritedSnapshot != null ? rpgStateEngineService.toJson(inheritedSnapshot) : null;
        List<RpgUnlockedMilestone> activeMilestones = rpgStateEngineService.resolveActiveMilestones(rpgSchema, inheritedSnapshot);

        int userSiblingOrder = nextSiblingOrder(allNodes, parentNodeId);
        ChatMessageNode userNode = new ChatMessageNode();
        userNode.setSessionId(sessionId);
        userNode.setParentId(parentNodeId);
        userNode.setRole(ROLE_USER);
        userNode.setContent(userContent);
        userNode.setStatus(STATUS_COMPLETED);
        userNode.setBranchLabel(normalizeOptionalLabel(request.getBranchLabel()));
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
                toSingleMessageNodeResponse(persistedUserNode),
                rpgSchema,
                inheritedSnapshot,
                inheritedRpgSnapshot,
                activeMilestones,
                assembled,
                null,
                0
        );
    }

    @Transactional
    public PreparedChatTurn prepareRegenerateTurn(
            Long sessionId,
            Long targetNodeId,
            Long currentUserId,
            RegenerateNodeRequest request
    ) {
        ChatSession session = requireOwnedSession(sessionId, currentUserId, "无权在该会话重新生成回复");
        CharacterCard character = characterCardMapper.selectById(session.getCharacterCardId());
        if (character == null || !character.getUserId().equals(currentUserId)) {
            throw BusinessException.notFound("该会话关联的角色卡不存在或已被删除");
        }

        UserPersona persona = resolveEffectivePersona(session.getUserPersonaId(), currentUserId);
        ModelConfig modelConfig = requireEffectiveModelConfig(session.getModelConfigId(), currentUserId);

        List<ChatMessageNode> allNodes = chatMessageNodeMapper.selectList(
                new LambdaQueryWrapper<ChatMessageNode>()
                        .eq(ChatMessageNode::getSessionId, sessionId)
        );
        Map<Long, ChatMessageNode> byId = allNodes.stream()
                .collect(Collectors.toMap(ChatMessageNode::getId, n -> n));
        ChatMessageNode targetNode = byId.get(targetNodeId);
        if (targetNode == null) {
            throw BusinessException.notFound("目标消息节点不存在或不属于当前会话");
        }

        ChatMessageNode parentNode;
        if (ROLE_ASSISTANT.equalsIgnoreCase(targetNode.getRole())) {
            if (targetNode.getParentId() == null) {
                throw BusinessException.badRequest("开场白根节点暂不支持重新生成，请对后续回复节点执行重新生成或创建平行分支");
            }
            parentNode = byId.get(targetNode.getParentId());
            if (parentNode == null) {
                throw BusinessException.notFound("目标回复的父节点不存在");
            }
        } else if (ROLE_USER.equalsIgnoreCase(targetNode.getRole())) {
            parentNode = targetNode;
        } else {
            throw BusinessException.badRequest("仅支持对 AI 回复或玩家消息节点触发重新生成");
        }

        List<ChatMessageNode> linearHistory = buildLinearHistory(allNodes, parentNode.getId());
        RpgSchemaConfig rpgSchema = rpgStateEngineService.parseEnabledSchema(character.getRpgSchemaJson());
        RpgStateSnapshot inheritedSnapshot = rpgSchema != null
                ? rpgStateEngineService.parseOrInitSnapshot(parentNode.getRpgStateSnapshotJson(), rpgSchema)
                : null;
        String inheritedRpgSnapshot = inheritedSnapshot != null ? rpgStateEngineService.toJson(inheritedSnapshot) : null;
        List<RpgUnlockedMilestone> activeMilestones = rpgStateEngineService.resolveActiveMilestones(rpgSchema, inheritedSnapshot);

        chatSessionMapper.update(null, new LambdaUpdateWrapper<ChatSession>()
                .eq(ChatSession::getId, sessionId)
                .eq(ChatSession::getUserId, currentUserId)
                .set(ChatSession::getCurrentNodeId, parentNode.getId())
                .set(ChatSession::getUpdatedAt, LocalDateTime.now()));

        SessionWorldbookBindings bindings = parseBindings(session.getWorldbookBindingsJson());
        List<SessionWorldbookResponse> mountedWorldbooks = resolveMountedWorldbooks(
                currentUserId,
                bindings,
                character.getDefaultWorldbookId()
        );

        int effectivePromptBudget = resolveEffectivePromptBudget(request != null ? request.getContextTokenBudget() : null);
        int keywordScanDepth = properties.getChat() != null ? properties.getChat().getKeywordScanDepth() : 6;
        String fallbackUserName = resolveUserDisplayName(currentUserId);

        ContextOrchestratorService.AssembledPrompt assembled = contextOrchestratorService.assemble(
                character,
                persona,
                fallbackUserName,
                mountedWorldbooks,
                linearHistory,
                effectivePromptBudget,
                keywordScanDepth,
                rpgSchema,
                inheritedSnapshot,
                activeMilestones
        );

        int existingReplyCount = (int) allNodes.stream()
                .filter(n -> Objects.equals(n.getParentId(), parentNode.getId()))
                .count();
        String branchLabel = request != null ? normalizeOptionalLabel(request.getBranchLabel()) : null;

        return new PreparedChatTurn(
                sessionId,
                character,
                modelConfig,
                toSingleMessageNodeResponse(parentNode),
                rpgSchema,
                inheritedSnapshot,
                inheritedRpgSnapshot,
                activeMilestones,
                assembled,
                branchLabel,
                Math.max(1, existingReplyCount)
        );
    }

    @Transactional
    public PreparedChatTurn prepareEditForkStreamTurn(
            Long sessionId,
            Long targetNodeId,
            Long currentUserId,
            EditForkNodeRequest request
    ) {
        ChatSession session = requireOwnedSession(sessionId, currentUserId, "无权在该会话编辑并分叉消息");
        String editedContent = request != null && request.getContent() != null ? request.getContent().trim() : "";
        if (editedContent.isEmpty()) {
            throw BusinessException.badRequest("消息内容不能为空");
        }

        CharacterCard character = characterCardMapper.selectById(session.getCharacterCardId());
        if (character == null || !character.getUserId().equals(currentUserId)) {
            throw BusinessException.notFound("该会话关联的角色卡不存在或已被删除");
        }

        UserPersona persona = resolveEffectivePersona(session.getUserPersonaId(), currentUserId);
        ModelConfig modelConfig = requireEffectiveModelConfig(session.getModelConfigId(), currentUserId);

        List<ChatMessageNode> allNodes = chatMessageNodeMapper.selectList(
                new LambdaQueryWrapper<ChatMessageNode>()
                        .eq(ChatMessageNode::getSessionId, sessionId)
        );
        Map<Long, ChatMessageNode> byId = allNodes.stream()
                .collect(Collectors.toMap(ChatMessageNode::getId, n -> n));
        ChatMessageNode targetNode = byId.get(targetNodeId);
        if (targetNode == null) {
            throw BusinessException.notFound("目标消息节点不存在或不属于当前会话");
        }
        if (!ROLE_USER.equalsIgnoreCase(targetNode.getRole())) {
            throw BusinessException.badRequest("流式编辑并分叉仅适用于玩家消息节点，AI 回复请使用 AI 编辑分叉接口");
        }

        Long parentNodeId = targetNode.getParentId();
        List<ChatMessageNode> linearHistory = parentNodeId != null
                ? buildLinearHistory(allNodes, parentNodeId)
                : Collections.emptyList();
        ChatMessageNode parentNode = linearHistory.isEmpty() ? null : linearHistory.get(linearHistory.size() - 1);

        RpgSchemaConfig rpgSchema = rpgStateEngineService.parseEnabledSchema(character.getRpgSchemaJson());
        RpgStateSnapshot inheritedSnapshot = rpgSchema != null
                ? rpgStateEngineService.parseOrInitSnapshot(parentNode != null ? parentNode.getRpgStateSnapshotJson() : null, rpgSchema)
                : null;
        String inheritedRpgSnapshot = inheritedSnapshot != null ? rpgStateEngineService.toJson(inheritedSnapshot) : null;
        List<RpgUnlockedMilestone> activeMilestones = rpgStateEngineService.resolveActiveMilestones(rpgSchema, inheritedSnapshot);

        int siblingOrder = nextSiblingOrder(allNodes, parentNodeId);
        ChatMessageNode forkedUserNode = new ChatMessageNode();
        forkedUserNode.setSessionId(sessionId);
        forkedUserNode.setParentId(parentNodeId);
        forkedUserNode.setRole(ROLE_USER);
        forkedUserNode.setContent(editedContent);
        forkedUserNode.setStatus(STATUS_COMPLETED);
        forkedUserNode.setBranchLabel(normalizeOptionalLabel(request.getBranchLabel()));
        forkedUserNode.setSummary(abbreviate(editedContent, 80));
        forkedUserNode.setModelName(null);
        forkedUserNode.setRpgStateSnapshotJson(inheritedRpgSnapshot);
        forkedUserNode.setRpgStateDeltaJson(null);
        forkedUserNode.setSiblingOrder(siblingOrder);
        chatMessageNodeMapper.insert(forkedUserNode);

        ChatMessageNode persistedUserNode = chatMessageNodeMapper.selectById(forkedUserNode.getId());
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
                toSingleMessageNodeResponse(persistedUserNode),
                rpgSchema,
                inheritedSnapshot,
                inheritedRpgSnapshot,
                activeMilestones,
                assembled,
                null,
                0
        );
    }

    @Transactional
    public ChatSessionDetailResponse editForkAssistantNode(
            Long sessionId,
            Long targetNodeId,
            Long currentUserId,
            EditForkNodeRequest request
    ) {
        ChatSession session = requireOwnedSession(sessionId, currentUserId, "无权在该会话编辑并分叉消息");
        if (chatStreamRegistry.getActive(sessionId) != null) {
            throw new BusinessException(HttpStatus.CONFLICT, "当前会话正在生成回复，请等待完成后再编辑分叉");
        }
        String editedContent = request != null && request.getContent() != null ? request.getContent().trim() : "";
        if (editedContent.isEmpty()) {
            throw BusinessException.badRequest("消息内容不能为空");
        }

        List<ChatMessageNode> allNodes = chatMessageNodeMapper.selectList(
                new LambdaQueryWrapper<ChatMessageNode>()
                        .eq(ChatMessageNode::getSessionId, sessionId)
        );
        ChatMessageNode targetNode = allNodes.stream()
                .filter(n -> targetNodeId.equals(n.getId()))
                .findFirst()
                .orElseThrow(() -> BusinessException.notFound("目标消息节点不存在或不属于当前会话"));

        if (!ROLE_ASSISTANT.equalsIgnoreCase(targetNode.getRole())) {
            throw BusinessException.badRequest("该接口仅用于编辑分叉 AI 回复节点");
        }
        if (targetNode.getParentId() == null) {
            throw BusinessException.badRequest("开场白根节点不支持同级分叉，请从后续消息节点操作");
        }

        int siblingOrder = nextSiblingOrder(allNodes, targetNode.getParentId());
        ChatMessageNode forked = new ChatMessageNode();
        forked.setSessionId(sessionId);
        forked.setParentId(targetNode.getParentId());
        forked.setRole(ROLE_ASSISTANT);
        forked.setContent(editedContent);
        forked.setStatus(STATUS_COMPLETED);
        forked.setBranchLabel(normalizeOptionalLabel(request.getBranchLabel()));
        forked.setSummary(abbreviate(editedContent, 80));
        forked.setModelName(targetNode.getModelName());
        forked.setRpgStateSnapshotJson(targetNode.getRpgStateSnapshotJson());
        forked.setRpgStateDeltaJson(targetNode.getRpgStateDeltaJson());
        forked.setSiblingOrder(siblingOrder);
        chatMessageNodeMapper.insert(forked);

        chatSessionMapper.update(null, new LambdaUpdateWrapper<ChatSession>()
                .eq(ChatSession::getId, sessionId)
                .eq(ChatSession::getUserId, currentUserId)
                .set(ChatSession::getCurrentNodeId, forked.getId())
                .set(ChatSession::getUpdatedAt, LocalDateTime.now()));

        ChatSession updated = chatSessionMapper.selectById(sessionId);
        return buildSessionDetail(updated, currentUserId);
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
            String rpgStateDeltaJson,
            String branchLabel
    ) {
        int siblingOrder = nextSiblingOrderFromDb(sessionId, parentUserNodeId);
        ChatMessageNode assistantNode = new ChatMessageNode();
        assistantNode.setSessionId(sessionId);
        assistantNode.setParentId(parentUserNodeId);
        assistantNode.setRole(ROLE_ASSISTANT);
        assistantNode.setContent(content);
        assistantNode.setStatus(status);
        assistantNode.setBranchLabel(normalizeOptionalLabel(branchLabel));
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

        return toSingleMessageNodeResponse(saved);
    }

    public ChatTreeResponse getSessionTree(Long sessionId, Long currentUserId) {
        ChatSession session = requireOwnedSession(sessionId, currentUserId, "无权访问他人的剧情宇宙图");
        List<ChatMessageNode> allNodes = chatMessageNodeMapper.selectList(
                new LambdaQueryWrapper<ChatMessageNode>()
                        .eq(ChatMessageNode::getSessionId, sessionId)
        );
        if (allNodes.isEmpty()) {
            return new ChatTreeResponse(
                    session.getId(),
                    session.getTitle(),
                    null,
                    session.getCurrentNodeId(),
                    0,
                    0,
                    List.of(),
                    List.of(),
                    List.of()
            );
        }

        List<ChatMessageNode> activePath = buildLinearHistory(allNodes, session.getCurrentNodeId());
        List<Long> activePathIds = activePath.stream().map(ChatMessageNode::getId).toList();
        Set<Long> activePathSet = new HashSet<>(activePathIds);
        Long effectiveCurrentId = activePath.isEmpty() ? session.getCurrentNodeId() : activePath.get(activePath.size() - 1).getId();

        Map<Long, List<ChatMessageNode>> childrenByParent = groupChildrenSorted(allNodes);
        List<ChatMessageNode> roots = childrenByParent.getOrDefault(null, Collections.emptyList());
        Long rootNodeId = !roots.isEmpty() ? roots.get(0).getId() : activePathIds.get(0);

        Map<Long, Integer> depthMap = new HashMap<>(allNodes.size());
        Deque<ChatMessageNode> queue = new ArrayDeque<>();
        for (ChatMessageNode root : roots) {
            depthMap.put(root.getId(), 0);
            queue.add(root);
        }
        while (!queue.isEmpty()) {
            ChatMessageNode curr = queue.poll();
            int nextDepth = depthMap.getOrDefault(curr.getId(), 0) + 1;
            for (ChatMessageNode child : childrenByParent.getOrDefault(curr.getId(), Collections.emptyList())) {
                if (!depthMap.containsKey(child.getId())) {
                    depthMap.put(child.getId(), nextDepth);
                    queue.add(child);
                }
            }
        }
        for (ChatMessageNode node : allNodes) {
            depthMap.putIfAbsent(node.getId(), 0);
        }

        List<ChatMessageNode> orderedNodes = new ArrayList<>(allNodes);
        orderedNodes.sort(Comparator
                .comparingInt((ChatMessageNode n) -> depthMap.getOrDefault(n.getId(), 0))
                .thenComparingInt(n -> n.getSiblingOrder() != null ? n.getSiblingOrder() : 0)
                .thenComparing(ChatMessageNode::getId));

        int leafCount = 0;
        List<ChatTreeNodeResponse> treeNodes = new ArrayList<>(orderedNodes.size());
        List<ChatTreeEdgeResponse> treeEdges = new ArrayList<>();

        for (ChatMessageNode node : orderedNodes) {
            List<ChatMessageNode> siblings = childrenByParent.getOrDefault(node.getParentId(), List.of(node));
            List<Long> siblingIds = siblings.stream().map(ChatMessageNode::getId).toList();
            int siblingIdx = Math.max(1, siblingIds.indexOf(node.getId()) + 1);
            int childCount = childrenByParent.getOrDefault(node.getId(), Collections.emptyList()).size();
            if (childCount == 0) {
                leafCount++;
            }
            boolean onActive = activePathSet.contains(node.getId());
            boolean isCurrent = Objects.equals(node.getId(), effectiveCurrentId);

            treeNodes.add(new ChatTreeNodeResponse(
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
                    siblingIdx,
                    Math.max(1, siblingIds.size()),
                    siblingIds,
                    childCount,
                    depthMap.getOrDefault(node.getId(), 0),
                    onActive,
                    isCurrent,
                    node.getCreatedAt()
            ));

            if (node.getParentId() != null) {
                boolean edgeActive = activePathSet.contains(node.getParentId()) && onActive;
                treeEdges.add(new ChatTreeEdgeResponse(
                        "e-" + node.getParentId() + "-" + node.getId(),
                        node.getParentId(),
                        node.getId(),
                        edgeActive
                ));
            }
        }

        return new ChatTreeResponse(
                session.getId(),
                session.getTitle(),
                rootNodeId,
                effectiveCurrentId,
                treeNodes.size(),
                Math.max(1, leafCount),
                activePathIds,
                treeNodes,
                treeEdges
        );
    }

    @Transactional
    public ChatSessionDetailResponse checkoutNode(
            Long sessionId,
            Long nodeId,
            Long currentUserId,
            boolean followToLeaf
    ) {
        ChatSession session = requireOwnedSession(sessionId, currentUserId, "无权切换他人的剧情分支");
        if (chatStreamRegistry.getActive(sessionId) != null) {
            throw new BusinessException(HttpStatus.CONFLICT, "当前会话正在生成回复，请等待或停止后再切换分支");
        }

        List<ChatMessageNode> allNodes = chatMessageNodeMapper.selectList(
                new LambdaQueryWrapper<ChatMessageNode>()
                        .eq(ChatMessageNode::getSessionId, sessionId)
        );
        Map<Long, ChatMessageNode> byId = allNodes.stream()
                .collect(Collectors.toMap(ChatMessageNode::getId, n -> n));
        ChatMessageNode target = byId.get(nodeId);
        if (target == null) {
            throw BusinessException.notFound("目标剧情节点不存在或不属于当前会话");
        }

        ChatMessageNode resolvedTarget = target;
        if (followToLeaf) {
            Map<Long, List<ChatMessageNode>> childrenByParent = groupChildrenSorted(allNodes);
            Set<Long> visited = new HashSet<>();
            visited.add(resolvedTarget.getId());
            while (true) {
                List<ChatMessageNode> children = childrenByParent.getOrDefault(resolvedTarget.getId(), Collections.emptyList());
                if (children.isEmpty()) {
                    break;
                }
                ChatMessageNode next = children.get(children.size() - 1);
                if (!visited.add(next.getId())) {
                    break;
                }
                resolvedTarget = next;
            }
        }

        chatSessionMapper.update(null, new LambdaUpdateWrapper<ChatSession>()
                .eq(ChatSession::getId, sessionId)
                .eq(ChatSession::getUserId, currentUserId)
                .set(ChatSession::getCurrentNodeId, resolvedTarget.getId())
                .set(ChatSession::getUpdatedAt, LocalDateTime.now()));

        ChatSession updated = chatSessionMapper.selectById(sessionId);
        return buildSessionDetail(updated, currentUserId);
    }

    @Transactional
    public ChatMessageNodeResponse updateNodeLabel(
            Long sessionId,
            Long nodeId,
            Long currentUserId,
            UpdateChatNodeRequest request
    ) {
        requireOwnedSession(sessionId, currentUserId, "无权修改他人的分支节点标签");
        ChatMessageNode target = chatMessageNodeMapper.selectById(nodeId);
        if (target == null || !sessionId.equals(target.getSessionId())) {
            throw BusinessException.notFound("目标消息节点不存在或不属于当前会话");
        }

        String normalizedLabel = normalizeOptionalLabel(request != null ? request.getBranchLabel() : null);
        chatMessageNodeMapper.update(null, new LambdaUpdateWrapper<ChatMessageNode>()
                .eq(ChatMessageNode::getId, nodeId)
                .eq(ChatMessageNode::getSessionId, sessionId)
                .set(ChatMessageNode::getBranchLabel, normalizedLabel));

        chatSessionMapper.update(null, new LambdaUpdateWrapper<ChatSession>()
                .eq(ChatSession::getId, sessionId)
                .eq(ChatSession::getUserId, currentUserId)
                .set(ChatSession::getUpdatedAt, LocalDateTime.now()));

        ChatMessageNode updated = chatMessageNodeMapper.selectById(nodeId);
        return toSingleMessageNodeResponse(updated);
    }

    public DeleteBranchPreviewResponse previewDeleteBranch(Long sessionId, Long nodeId, Long currentUserId) {
        ChatSession session = requireOwnedSession(sessionId, currentUserId, "无权查看他人的分支删除预览");
        List<ChatMessageNode> allNodes = chatMessageNodeMapper.selectList(
                new LambdaQueryWrapper<ChatMessageNode>()
                        .eq(ChatMessageNode::getSessionId, sessionId)
        );
        Map<Long, ChatMessageNode> byId = allNodes.stream()
                .collect(Collectors.toMap(ChatMessageNode::getId, n -> n));
        ChatMessageNode target = byId.get(nodeId);
        if (target == null) {
            throw BusinessException.notFound("目标消息节点不存在或不属于当前会话");
        }

        List<ChatMessageNode> subtree = collectSubtree(allNodes, target);
        int userCount = (int) subtree.stream().filter(n -> ROLE_USER.equalsIgnoreCase(n.getRole())).count();
        int assistantCount = (int) subtree.stream().filter(n -> ROLE_ASSISTANT.equalsIgnoreCase(n.getRole())).count();
        int turnCount = Math.max(1, Math.max(userCount, assistantCount));
        Set<Long> subtreeIds = subtree.stream().map(ChatMessageNode::getId).collect(Collectors.toSet());
        boolean affectsCurrent = session.getCurrentNodeId() != null && subtreeIds.contains(session.getCurrentNodeId());

        if (target.getParentId() == null) {
            return new DeleteBranchPreviewResponse(
                    target.getId(),
                    null,
                    false,
                    "开场白根节点不可删除，如需清理请删除整个会话",
                    subtree.size(),
                    userCount,
                    assistantCount,
                    turnCount,
                    affectsCurrent,
                    null
            );
        }

        return new DeleteBranchPreviewResponse(
                target.getId(),
                target.getParentId(),
                true,
                null,
                subtree.size(),
                userCount,
                assistantCount,
                turnCount,
                affectsCurrent,
                target.getParentId()
        );
    }

    @Transactional
    public DeleteBranchResponse deleteBranch(Long sessionId, Long nodeId, Long currentUserId) {
        ChatSession session = requireOwnedSession(sessionId, currentUserId, "无权删除他人的剧情分支");
        if (chatStreamRegistry.getActive(sessionId) != null) {
            throw new BusinessException(HttpStatus.CONFLICT, "当前会话正在生成回复，请等待或停止后再删除分支");
        }

        List<ChatMessageNode> allNodes = chatMessageNodeMapper.selectList(
                new LambdaQueryWrapper<ChatMessageNode>()
                        .eq(ChatMessageNode::getSessionId, sessionId)
        );
        Map<Long, ChatMessageNode> byId = allNodes.stream()
                .collect(Collectors.toMap(ChatMessageNode::getId, n -> n));
        ChatMessageNode target = byId.get(nodeId);
        if (target == null) {
            throw BusinessException.notFound("目标消息节点不存在或不属于当前会话");
        }
        if (target.getParentId() == null) {
            throw BusinessException.badRequest("开场白根节点不可删除，如需清理请删除整个会话");
        }

        List<ChatMessageNode> subtree = collectSubtree(allNodes, target);
        List<Long> subtreeIds = subtree.stream().map(ChatMessageNode::getId).toList();
        Set<Long> subtreeIdSet = new HashSet<>(subtreeIds);
        int userCount = (int) subtree.stream().filter(n -> ROLE_USER.equalsIgnoreCase(n.getRole())).count();
        int assistantCount = (int) subtree.stream().filter(n -> ROLE_ASSISTANT.equalsIgnoreCase(n.getRole())).count();
        int turnCount = Math.max(1, Math.max(userCount, assistantCount));

        boolean pointerRolledBack = session.getCurrentNodeId() != null && subtreeIdSet.contains(session.getCurrentNodeId());
        Long newCurrentNodeId = pointerRolledBack ? target.getParentId() : session.getCurrentNodeId();

        chatSessionMapper.update(null, new LambdaUpdateWrapper<ChatSession>()
                .eq(ChatSession::getId, sessionId)
                .eq(ChatSession::getUserId, currentUserId)
                .set(ChatSession::getCurrentNodeId, newCurrentNodeId)
                .set(ChatSession::getUpdatedAt, LocalDateTime.now()));

        chatMessageNodeMapper.deleteBatchIds(subtreeIds);

        ChatSession updated = chatSessionMapper.selectById(sessionId);
        ChatSessionDetailResponse detail = buildSessionDetail(updated, currentUserId);
        return new DeleteBranchResponse(
                nodeId,
                subtreeIds.size(),
                turnCount,
                pointerRolledBack,
                newCurrentNodeId,
                detail
        );
    }

    public ExportMarkdownResponse exportMarkdownReport(
            Long sessionId,
            Long currentUserId,
            ExportMarkdownRequest request
    ) {
        ChatSession session = requireOwnedSession(sessionId, currentUserId, "无权导出他人的剧情战报");
        CharacterCard character = characterCardMapper.selectById(session.getCharacterCardId());
        UserPersona persona = resolveEffectivePersona(session.getUserPersonaId(), currentUserId);
        String characterName = character != null && character.getName() != null && !character.getName().isBlank()
                ? character.getName().trim()
                : "酒馆角色";
        String playerName = persona != null && persona.getName() != null && !persona.getName().isBlank()
                ? persona.getName().trim()
                : resolveUserDisplayName(currentUserId);

        List<ChatMessageNode> allNodes = chatMessageNodeMapper.selectList(
                new LambdaQueryWrapper<ChatMessageNode>()
                        .eq(ChatMessageNode::getSessionId, sessionId)
        );

        Long targetNodeId = session.getCurrentNodeId();
        if (request != null && request.getTargetNodeId() != null) {
            boolean exists = allNodes.stream().anyMatch(n -> request.getTargetNodeId().equals(n.getId()));
            if (!exists) {
                throw BusinessException.notFound("指定的导出目标节点不存在或不属于当前会话");
            }
            targetNodeId = request.getTargetNodeId();
        }

        List<ChatMessageNode> linearPath = buildLinearHistory(allNodes, targetNodeId);
        ChatMessageNode tailNode = linearPath.isEmpty() ? null : linearPath.get(linearPath.size() - 1);

        RpgSchemaConfig rpgSchema = character != null
                ? rpgStateEngineService.parseEnabledSchema(character.getRpgSchemaJson())
                : null;
        RpgStateSnapshot finalSnapshot = (rpgSchema != null && tailNode != null)
                ? rpgStateEngineService.parseOrInitSnapshot(tailNode.getRpgStateSnapshotJson(), rpgSchema)
                : null;
        List<RpgUnlockedMilestone> finalMilestones = (rpgSchema != null && finalSnapshot != null)
                ? rpgStateEngineService.resolveActiveMilestones(rpgSchema, finalSnapshot)
                : List.of();

        // Collect all unique milestones unlocked along this timeline (both currently active & historical ONCE unlocks)
        LinkedHashMap<String, RpgUnlockedMilestone> milestoneByRuleId = new LinkedHashMap<>();
        for (RpgUnlockedMilestone m : finalMilestones) {
            milestoneByRuleId.put(m.ruleId(), m);
        }
        for (ChatMessageNode node : linearPath) {
            JsonNode deltaNode = parseJsonOrNull(node.getRpgStateDeltaJson());
            if (deltaNode != null && deltaNode.has("newlyUnlockedMilestones") && deltaNode.get("newlyUnlockedMilestones").isArray()) {
                for (JsonNode ms : deltaNode.get("newlyUnlockedMilestones")) {
                    String ruleId = ms.path("ruleId").asText("");
                    if (!ruleId.isBlank() && !milestoneByRuleId.containsKey(ruleId)) {
                        milestoneByRuleId.put(ruleId, new RpgUnlockedMilestone(
                                ruleId,
                                ms.path("name").asText(""),
                                ms.path("milestoneTitle").asText(ruleId),
                                ms.path("triggerMode").asText("ONCE"),
                                ms.path("hiddenPersonaInjection").asText("")
                        ));
                    }
                }
            }
        }
        List<RpgUnlockedMilestone> timelineMilestones = new ArrayList<>(milestoneByRuleId.values());

        int turnCount = countTurnsInLinearPath(linearPath);
        boolean includeRpgSummary = request == null || !Boolean.FALSE.equals(request.getIncludeRpgSummary());
        String rawMarkdown = renderChronicleMarkdown(
                session,
                characterName,
                playerName,
                linearPath,
                tailNode,
                rpgSchema,
                finalSnapshot,
                timelineMilestones,
                turnCount,
                includeRpgSummary
        );

        boolean polishWithAi = request != null && Boolean.TRUE.equals(request.getPolishWithAi());
        String finalMarkdown = rawMarkdown;
        String usedModelName = null;

        if (polishWithAi) {
            ModelConfig modelConfig = (request.getModelConfigId() != null)
                    ? modelConfigService.resolveOwnedOrDefault(request.getModelConfigId(), currentUserId)
                    : requireEffectiveModelConfig(session.getModelConfigId(), currentUserId);
            usedModelName = modelConfig != null ? modelConfig.getModelName() : null;
            List<String> milestoneTitles = timelineMilestones.stream()
                    .map(RpgUnlockedMilestone::milestoneTitle)
                    .filter(t -> t != null && !t.isBlank())
                    .toList();
            String polished = llmGateway.polishStoryReport(
                    modelConfig,
                    new LlmStoryPolishRequest(
                            session.getTitle(),
                            characterName,
                            playerName,
                            rawMarkdown,
                            milestoneTitles,
                            turnCount
                    )
            );
            if (polished != null && !polished.isBlank()) {
                finalMarkdown = polished.trim() + "\n";
            }
        }

        String safeTitle = session.getTitle() != null && !session.getTitle().isBlank()
                ? session.getTitle().trim().replaceAll("[\\\\/:*?\"<>|]", "_")
                : "chronicle-story";
        String filename = safeTitle + (polishWithAi ? "-轻小说润色战报.md" : "-剧情战报.md");

        return new ExportMarkdownResponse(
                filename,
                finalMarkdown,
                polishWithAi,
                usedModelName,
                linearPath.size(),
                turnCount,
                timelineMilestones.size()
        );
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
                toSingleMessageNodeResponse(updatedNode),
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
        Map<Long, List<ChatMessageNode>> childrenByParent = groupChildrenSorted(allNodes);
        List<ChatMessageNode> linearHistory = buildLinearHistory(allNodes, session.getCurrentNodeId());
        List<ChatMessageNodeResponse> messageResponses = linearHistory.stream()
                .map(node -> toMessageNodeResponse(node, childrenByParent))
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
                session.getCurrentNodeId(),
                tailNode != null ? abbreviate(tailNode.getContent(), 72) : "",
                tailNode != null ? tailNode.getStatus() : STATUS_COMPLETED,
                messageCount,
                bindings.getMountedWorldbookIds().size(),
                session.getCreatedAt(),
                session.getUpdatedAt()
        );
    }

    private ChatMessageNodeResponse toSingleMessageNodeResponse(ChatMessageNode node) {
        LambdaQueryWrapper<ChatMessageNode> sibQuery = new LambdaQueryWrapper<ChatMessageNode>()
                .eq(ChatMessageNode::getSessionId, node.getSessionId());
        if (node.getParentId() == null) {
            sibQuery.isNull(ChatMessageNode::getParentId);
        } else {
            sibQuery.eq(ChatMessageNode::getParentId, node.getParentId());
        }
        List<ChatMessageNode> siblings = chatMessageNodeMapper.selectList(sibQuery);
        siblings.sort(Comparator
                .comparingInt((ChatMessageNode n) -> n.getSiblingOrder() != null ? n.getSiblingOrder() : 0)
                .thenComparing(ChatMessageNode::getId));
        List<Long> siblingIds = siblings.stream().map(ChatMessageNode::getId).toList();
        if (siblingIds.isEmpty()) {
            siblingIds = List.of(node.getId());
        }
        int siblingIdx = Math.max(1, siblingIds.indexOf(node.getId()) + 1);
        int childCount = countChildren(node.getSessionId(), node.getId());
        return toMessageNodeResponse(node, siblingIds, siblingIdx, childCount);
    }

    private ChatMessageNodeResponse toMessageNodeResponse(
            ChatMessageNode node,
            Map<Long, List<ChatMessageNode>> childrenByParent
    ) {
        List<ChatMessageNode> siblings = childrenByParent.getOrDefault(node.getParentId(), List.of(node));
        List<Long> siblingIds = siblings.stream().map(ChatMessageNode::getId).toList();
        int siblingIdx = Math.max(1, siblingIds.indexOf(node.getId()) + 1);
        int childCount = childrenByParent.getOrDefault(node.getId(), Collections.emptyList()).size();
        return toMessageNodeResponse(node, siblingIds, siblingIdx, childCount);
    }

    private ChatMessageNodeResponse toMessageNodeResponse(
            ChatMessageNode node,
            List<Long> siblingIds,
            int siblingIndex,
            int childCount
    ) {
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
                siblingIndex,
                Math.max(1, siblingIds.size()),
                siblingIds,
                childCount,
                node.getCreatedAt()
        );
    }

    private Map<Long, List<ChatMessageNode>> groupChildrenSorted(List<ChatMessageNode> allNodes) {
        Map<Long, List<ChatMessageNode>> grouped = new HashMap<>();
        for (ChatMessageNode node : allNodes) {
            grouped.computeIfAbsent(node.getParentId(), k -> new ArrayList<>()).add(node);
        }
        Comparator<ChatMessageNode> comparator = Comparator
                .comparingInt((ChatMessageNode n) -> n.getSiblingOrder() != null ? n.getSiblingOrder() : 0)
                .thenComparing(ChatMessageNode::getId);
        for (List<ChatMessageNode> list : grouped.values()) {
            list.sort(comparator);
        }
        return grouped;
    }

    private int nextSiblingOrder(List<ChatMessageNode> allNodes, Long parentNodeId) {
        int maxOrder = -1;
        for (ChatMessageNode node : allNodes) {
            if (Objects.equals(node.getParentId(), parentNodeId)) {
                int ord = node.getSiblingOrder() != null ? node.getSiblingOrder() : 0;
                if (ord > maxOrder) {
                    maxOrder = ord;
                }
            }
        }
        return maxOrder + 1;
    }

    private int nextSiblingOrderFromDb(Long sessionId, Long parentNodeId) {
        LambdaQueryWrapper<ChatMessageNode> wrapper = new LambdaQueryWrapper<ChatMessageNode>()
                .eq(ChatMessageNode::getSessionId, sessionId);
        if (parentNodeId == null) {
            wrapper.isNull(ChatMessageNode::getParentId);
        } else {
            wrapper.eq(ChatMessageNode::getParentId, parentNodeId);
        }
        List<ChatMessageNode> existing = chatMessageNodeMapper.selectList(wrapper);
        int maxOrder = -1;
        for (ChatMessageNode node : existing) {
            int ord = node.getSiblingOrder() != null ? node.getSiblingOrder() : 0;
            if (ord > maxOrder) {
                maxOrder = ord;
            }
        }
        return maxOrder + 1;
    }

    private List<ChatMessageNode> collectSubtree(List<ChatMessageNode> allNodes, ChatMessageNode root) {
        Map<Long, List<ChatMessageNode>> childrenByParent = groupChildrenSorted(allNodes);
        List<ChatMessageNode> result = new ArrayList<>();
        Set<Long> visited = new HashSet<>();
        Deque<ChatMessageNode> queue = new ArrayDeque<>();
        queue.add(root);
        visited.add(root.getId());
        while (!queue.isEmpty()) {
            ChatMessageNode curr = queue.poll();
            result.add(curr);
            for (ChatMessageNode child : childrenByParent.getOrDefault(curr.getId(), Collections.emptyList())) {
                if (visited.add(child.getId())) {
                    queue.add(child);
                }
            }
        }
        return result;
    }

    private int countTurnsInLinearPath(List<ChatMessageNode> linearPath) {
        int userCount = 0;
        int assistantAfterRoot = 0;
        for (int i = 0; i < linearPath.size(); i++) {
            ChatMessageNode node = linearPath.get(i);
            if (ROLE_USER.equalsIgnoreCase(node.getRole())) {
                userCount++;
            } else if (ROLE_ASSISTANT.equalsIgnoreCase(node.getRole()) && i > 0) {
                assistantAfterRoot++;
            }
        }
        return Math.max(userCount, assistantAfterRoot);
    }

    private String renderChronicleMarkdown(
            ChatSession session,
            String characterName,
            String playerName,
            List<ChatMessageNode> linearPath,
            ChatMessageNode tailNode,
            RpgSchemaConfig rpgSchema,
            RpgStateSnapshot finalSnapshot,
            List<RpgUnlockedMilestone> timelineMilestones,
            int turnCount,
            boolean includeRpgSummary
    ) {
        StringBuilder md = new StringBuilder();
        md.append("# 《").append(session.getTitle()).append("》—— 编年史酒馆剧情战报\n\n");

        StringBuilder meta = new StringBuilder();
        meta.append("> **登场角色**：").append(characterName);
        meta.append("  |  **玩家身份**：").append(playerName);
        if (tailNode != null) {
            meta.append("  |  **终点节点**：`#").append(tailNode.getId()).append("`");
            if (tailNode.getBranchLabel() != null && !tailNode.getBranchLabel().isBlank()) {
                meta.append("（").append(tailNode.getBranchLabel().trim()).append("）");
            }
        }
        meta.append("  |  **对话回合**：").append(turnCount).append(" 轮");
        meta.append("  |  **导出时间**：").append(LocalDateTime.now().format(EXPORT_TIME_FORMATTER));
        md.append(meta).append("\n\n---\n\n");

        if (includeRpgSummary && rpgSchema != null && rpgSchema.isEnabled() && finalSnapshot != null) {
            md.append("## 📜 命运档案（当前分支最终 RPG 状态）\n\n");
            md.append("- **当前情绪**：`").append(formatEmotionLabel(finalSnapshot.getEmotion())).append("`\n");
            if (rpgSchema.getStats() != null && !rpgSchema.getStats().isEmpty()) {
                List<String> statParts = new ArrayList<>();
                Map<String, Integer> stats = finalSnapshot.getStats() != null ? finalSnapshot.getStats() : Collections.emptyMap();
                for (RpgStatDefinition def : rpgSchema.getStats()) {
                    if (def == null || def.getKey() == null) continue;
                    int val = stats.getOrDefault(def.getKey(), def.getInitialValue());
                    statParts.add(def.getLabel() + " `" + val + "/" + def.getMaxValue() + "`");
                }
                if (!statParts.isEmpty()) {
                    md.append("- **核心属性**：").append(String.join(" · ", statParts)).append("\n");
                }
            }
            if (finalSnapshot.getStatusTags() != null && !finalSnapshot.getStatusTags().isEmpty()) {
                md.append("- **状态标签**：")
                        .append(finalSnapshot.getStatusTags().stream().map(t -> "`" + t + "`").collect(Collectors.joining("、")))
                        .append("\n");
            }
            if (finalSnapshot.getItems() != null && !finalSnapshot.getItems().isEmpty()) {
                md.append("- **随身物品**：")
                        .append(finalSnapshot.getItems().stream().map(i -> "`" + i + "`").collect(Collectors.joining("、")))
                        .append("\n");
            }
            md.append("\n");
        }

        if (!timelineMilestones.isEmpty()) {
            md.append("## 🏆 已解锁命运里程碑\n\n");
            for (RpgUnlockedMilestone ms : timelineMilestones) {
                String mode = "ONCE".equalsIgnoreCase(ms.triggerMode()) ? "永久解锁" : "动态生效";
                md.append("- **").append(ms.milestoneTitle()).append("**（").append(mode).append("）");
                if (ms.name() != null && !ms.name().isBlank()) {
                    md.append(" —— *").append(ms.name()).append("*");
                }
                md.append("\n");
            }
            md.append("\n---\n\n");
        } else if (includeRpgSummary && rpgSchema != null && rpgSchema.isEnabled()) {
            md.append("---\n\n");
        }

        md.append("## 📖 剧情正篇\n\n");
        int actNumber = 0;
        for (int i = 0; i < linearPath.size(); i++) {
            ChatMessageNode node = linearPath.get(i);
            String labelSuffix = (node.getBranchLabel() != null && !node.getBranchLabel().isBlank())
                    ? " · " + node.getBranchLabel().trim()
                    : "";

            if (i == 0 && ROLE_ASSISTANT.equalsIgnoreCase(node.getRole())) {
                md.append("### 序幕 · 初遇").append(labelSuffix).append("\n\n");
                md.append("**").append(characterName).append("**：\n\n");
                md.append(node.getContent() != null ? node.getContent().trim() : "").append("\n\n");
                continue;
            }

            if (ROLE_USER.equalsIgnoreCase(node.getRole())) {
                actNumber++;
                md.append("### 第 ").append(actNumber).append(" 幕").append(labelSuffix).append("\n\n");
                md.append("**").append(playerName).append("**：\n\n");
                md.append(node.getContent() != null ? node.getContent().trim() : "").append("\n\n");
            } else {
                if (actNumber == 0) {
                    actNumber++;
                    md.append("### 第 ").append(actNumber).append(" 幕").append(labelSuffix).append("\n\n");
                } else if (!labelSuffix.isEmpty()) {
                    md.append("> *分支标记：").append(node.getBranchLabel().trim()).append("*\n\n");
                }
                md.append("**").append(characterName).append("**");
                if (STATUS_INTERRUPTED.equalsIgnoreCase(node.getStatus())) {
                    md.append(" *(已中断)*");
                }
                md.append("：\n\n");
                md.append(node.getContent() != null ? node.getContent().trim() : "").append("\n\n");

                if (includeRpgSummary) {
                    String deltaSummary = formatDeltaMarkdownLine(parseJsonOrNull(node.getRpgStateDeltaJson()));
                    if (!deltaSummary.isEmpty()) {
                        md.append("> ").append(deltaSummary).append("\n\n");
                    }
                }
            }
        }

        return md.toString().trim() + "\n";
    }

    private String formatDeltaMarkdownLine(JsonNode delta) {
        if (delta == null || !delta.path("applied").asBoolean(false)) {
            return "";
        }
        List<String> parts = new ArrayList<>();
        JsonNode statChanges = delta.path("statChanges");
        if (statChanges.isArray()) {
            for (JsonNode sc : statChanges) {
                int actual = sc.path("actualDelta").asInt(0);
                String label = sc.path("label").asText(sc.path("key").asText(""));
                int after = sc.path("after").asInt(0);
                if (!label.isBlank()) {
                    parts.add(label + " " + (actual >= 0 ? "+" + actual : actual) + " (" + after + ")");
                }
            }
        }
        JsonNode addedItems = delta.path("addedItems");
        if (addedItems.isArray()) {
            for (JsonNode item : addedItems) {
                if (item.isTextual() && !item.asText().isBlank()) {
                    parts.add("+ 道具「" + item.asText() + "」");
                }
            }
        }
        JsonNode removedItems = delta.path("removedItems");
        if (removedItems.isArray()) {
            for (JsonNode item : removedItems) {
                if (item.isTextual() && !item.asText().isBlank()) {
                    parts.add("- 道具「" + item.asText() + "」");
                }
            }
        }
        JsonNode milestones = delta.path("newlyUnlockedMilestones");
        if (milestones.isArray()) {
            for (JsonNode ms : milestones) {
                String title = ms.path("milestoneTitle").asText("");
                if (!title.isBlank()) {
                    parts.add("🏆 解锁里程碑「" + title + "」");
                }
            }
        }
        if (parts.isEmpty()) {
            return "";
        }
        return "*【状态变动】" + String.join(" · ", parts) + "*";
    }

    private static String formatEmotionLabel(String emotion) {
        if (emotion == null || emotion.isBlank()) {
            return "平静";
        }
        return switch (emotion.trim().toLowerCase(Locale.ROOT)) {
            case "happy" -> "愉悦";
            case "shy" -> "害羞";
            case "angry" -> "愤怒";
            case "sad" -> "悲伤";
            case "surprised" -> "惊讶";
            default -> "平静";
        };
    }

    private static String normalizeOptionalLabel(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? null : trimmed;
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

    private ModelConfig requireEffectiveModelConfig(Long modelConfigId, Long currentUserId) {
        ModelConfig config = resolveEffectiveModelConfig(modelConfigId, currentUserId);
        if (config == null) {
            throw BusinessException.badRequest(ModelConfigService.NO_MODEL_CONFIGURED_MESSAGE);
        }
        return config;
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
