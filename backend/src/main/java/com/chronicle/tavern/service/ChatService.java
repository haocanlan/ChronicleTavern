package com.chronicle.tavern.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.chronicle.tavern.common.BusinessException;
import com.chronicle.tavern.config.TavernProperties;
import com.chronicle.tavern.dto.*;
import com.chronicle.tavern.entity.*;
import com.chronicle.tavern.mapper.*;
import com.chronicle.tavern.service.gateway.LlmChatSuggestionsRequest;
import com.chronicle.tavern.service.gateway.LlmGateway;
import com.chronicle.tavern.service.gateway.LlmStoryRecapRequest;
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
    private static final int SUGGESTION_RECENT_TURNS = 8;

    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {};

    private final ChatSessionMapper chatSessionMapper;
    private final ChatMessageNodeMapper chatMessageNodeMapper;
    private final CharacterCardMapper characterCardMapper;
    private final CharacterCardService characterCardService;
    private final UserPersonaMapper userPersonaMapper;
    private final ModelConfigService modelConfigService;
    private final WorldbookMapper worldbookMapper;
    private final WorldbookEntryMapper worldbookEntryMapper;
    private final SysUserMapper sysUserMapper;
    private final ContextOrchestratorService contextOrchestratorService;
    private final RpgStateEngineService rpgStateEngineService;
    private final ChatStreamRegistry chatStreamRegistry;
    private final LlmGateway llmGateway;
    private final WorkshopJsonParser workshopJsonParser;
    private final TavernProperties properties;
    private final ObjectMapper objectMapper;

    public ChatService(
            ChatSessionMapper chatSessionMapper,
            ChatMessageNodeMapper chatMessageNodeMapper,
            CharacterCardMapper characterCardMapper,
            CharacterCardService characterCardService,
            UserPersonaMapper userPersonaMapper,
            ModelConfigService modelConfigService,
            WorldbookMapper worldbookMapper,
            WorldbookEntryMapper worldbookEntryMapper,
            SysUserMapper sysUserMapper,
            ContextOrchestratorService contextOrchestratorService,
            RpgStateEngineService rpgStateEngineService,
            ChatStreamRegistry chatStreamRegistry,
            LlmGateway llmGateway,
            WorkshopJsonParser workshopJsonParser,
            TavernProperties properties,
            ObjectMapper objectMapper
    ) {
        this.chatSessionMapper = chatSessionMapper;
        this.chatMessageNodeMapper = chatMessageNodeMapper;
        this.characterCardMapper = characterCardMapper;
        this.characterCardService = characterCardService;
        this.userPersonaMapper = userPersonaMapper;
        this.modelConfigService = modelConfigService;
        this.worldbookMapper = worldbookMapper;
        this.worldbookEntryMapper = worldbookEntryMapper;
        this.sysUserMapper = sysUserMapper;
        this.contextOrchestratorService = contextOrchestratorService;
        this.rpgStateEngineService = rpgStateEngineService;
        this.chatStreamRegistry = chatStreamRegistry;
        this.llmGateway = llmGateway;
        this.workshopJsonParser = workshopJsonParser;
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
        List<Long> sessionIds = sessions.stream().map(ChatSession::getId).toList();

        Map<Long, CharacterCard> charMap = charIds.isEmpty() ? Collections.emptyMap()
                : characterCardMapper.selectBatchIds(charIds).stream()
                .collect(Collectors.toMap(CharacterCard::getId, c -> c));
        Map<Long, UserPersona> personaMap = personaIds.isEmpty() ? Collections.emptyMap()
                : userPersonaMapper.selectBatchIds(personaIds).stream()
                .collect(Collectors.toMap(UserPersona::getId, p -> p));

        List<ChatMessageNode> allNodes = chatMessageNodeMapper.selectList(
                new LambdaQueryWrapper<ChatMessageNode>()
                        .in(ChatMessageNode::getSessionId, sessionIds)
        );
        Map<Long, List<ChatMessageNode>> nodesBySession = allNodes.stream()
                .collect(Collectors.groupingBy(ChatMessageNode::getSessionId));

        ModelConfig activeModel = modelConfigService.getDefaultOrFallback(currentUserId);

        List<ChatSessionSummaryResponse> result = new ArrayList<>(sessions.size());
        for (ChatSession session : sessions) {
            CharacterCard card = charMap.get(session.getCharacterCardId());
            UserPersona persona = session.getUserPersonaId() != null ? personaMap.get(session.getUserPersonaId()) : null;
            List<ChatMessageNode> sessionNodes = nodesBySession.getOrDefault(session.getId(), Collections.emptyList());
            List<ChatMessageNode> activePath = buildLinearHistory(sessionNodes, session.getCurrentNodeId());
            ChatMessageNode tailNode = activePath.isEmpty() ? null : activePath.get(activePath.size() - 1);
            SessionWorldbookBindings bindings = parseBindings(session.getWorldbookBindingsJson());

            result.add(toSummaryResponse(session, card, persona, activeModel, tailNode, activePath.size(), bindings));
        }
        return result;
    }

    @Transactional
    public ChatSessionDetailResponse createSession(Long currentUserId, CreateChatSessionRequest request) {
        CharacterCard character = requireOwnedCharacter(request.getCharacterCardId(), currentUserId);
        // Ensure user has at least one configured model before starting a conversation
        modelConfigService.requireDefaultOrFallback(currentUserId);

        UserPersona persona = resolvePersonaForCreate(currentUserId, request.getUserPersonaId(), request.getUseDefaultPersona());

        List<Long> mountedWorldbookIds = resolveInitialMountedWorldbooks(currentUserId, character, request.getMountedWorldbookIds());
        SessionWorldbookBindings bindings = new SessionWorldbookBindings(mountedWorldbookIds);

        String title = (request.getTitle() != null && !request.getTitle().isBlank())
                ? request.getTitle().trim()
                : buildDefaultSessionTitle(character.getName());

        ChatSession session = new ChatSession();
        session.setUserId(currentUserId);
        session.setCharacterCardId(character.getId());
        session.setUserPersonaId(persona != null ? persona.getId() : null);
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
        rootNode.setEndingReached(false);
        rootNode.setEndingTitle(null);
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
        if (request != null && request.getMountedWorldbookIds() != null) {
            newMountedIds = validateAndDedupeOwnedWorldbookIds(request.getMountedWorldbookIds(), currentUserId);
        }

        SessionWorldbookBindings updatedBindings = new SessionWorldbookBindings(newMountedIds);
        chatSessionMapper.update(null, new LambdaUpdateWrapper<ChatSession>()
                .eq(ChatSession::getId, sessionId)
                .eq(ChatSession::getUserId, currentUserId)
                .set(ChatSession::getWorldbookBindingsJson, writeJson(updatedBindings))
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
        ModelConfig modelConfig = modelConfigService.requireDefaultOrFallback(currentUserId);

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
        userNode.setEndingReached(false);
        userNode.setEndingTitle(null);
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
        ModelConfig modelConfig = modelConfigService.requireDefaultOrFallback(currentUserId);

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
        ModelConfig modelConfig = modelConfigService.requireDefaultOrFallback(currentUserId);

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
        forkedUserNode.setEndingReached(false);
        forkedUserNode.setEndingTitle(null);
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
        forked.setEndingReached(Boolean.TRUE.equals(targetNode.getEndingReached()));
        forked.setEndingTitle(targetNode.getEndingTitle());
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
            String branchLabel,
            boolean endingReached,
            String endingTitle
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
        assistantNode.setEndingReached(endingReached);
        assistantNode.setEndingTitle(endingReached ? normalizeOptionalLabel(endingTitle) : null);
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
                    Boolean.TRUE.equals(node.getEndingReached()),
                    node.getEndingTitle(),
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

    public StoryRecapResponse generateStoryRecap(
            Long sessionId,
            Long currentUserId,
            StoryRecapRequest request
    ) {
        ChatSession session = requireOwnedSession(sessionId, currentUserId, "无权查看他人的本局剧情小结");
        ModelConfig modelConfig = modelConfigService.requireDefaultOrFallback(currentUserId);

        CharacterCard character = characterCardMapper.selectById(session.getCharacterCardId());
        UserPersona persona = resolveEffectivePersona(session.getUserPersonaId(), currentUserId);
        String characterName = character != null && character.getName() != null && !character.getName().isBlank()
                ? character.getName().trim()
                : "酒馆角色";
        String playerName = persona != null && persona.getName() != null && !persona.getName().isBlank()
                ? persona.getName().trim()
                : resolveUserDisplayName(currentUserId);
        String storyGoal = character != null && character.getStoryGoal() != null
                ? character.getStoryGoal().trim()
                : "";

        List<ChatMessageNode> allNodes = chatMessageNodeMapper.selectList(
                new LambdaQueryWrapper<ChatMessageNode>()
                        .eq(ChatMessageNode::getSessionId, sessionId)
        );

        Long targetNodeId = session.getCurrentNodeId();
        if (request != null && request.getTargetNodeId() != null) {
            boolean exists = allNodes.stream().anyMatch(n -> request.getTargetNodeId().equals(n.getId()));
            if (!exists) {
                throw BusinessException.notFound("指定的目标节点不存在或不属于当前会话");
            }
            targetNodeId = request.getTargetNodeId();
        }

        List<ChatMessageNode> linearPath = buildLinearHistory(allNodes, targetNodeId);
        ChatMessageNode rootNode = linearPath.isEmpty() ? null : linearPath.get(0);
        ChatMessageNode tailNode = linearPath.isEmpty() ? null : linearPath.get(linearPath.size() - 1);
        Long resolvedTargetNodeId = tailNode != null ? tailNode.getId() : targetNodeId;

        boolean endingReached = false;
        String endingTitle = null;
        for (int i = linearPath.size() - 1; i >= 0; i--) {
            ChatMessageNode node = linearPath.get(i);
            if (Boolean.TRUE.equals(node.getEndingReached())) {
                endingReached = true;
                endingTitle = normalizeOptionalLabel(node.getEndingTitle());
                if (endingTitle == null) {
                    endingTitle = "本线结局达成";
                }
                break;
            }
        }

        RpgSchemaConfig rpgSchema = character != null
                ? rpgStateEngineService.parseEnabledSchema(character.getRpgSchemaJson())
                : null;
        RpgStateSnapshot initialSnapshot = (rpgSchema != null && rootNode != null)
                ? rpgStateEngineService.parseOrInitSnapshot(rootNode.getRpgStateSnapshotJson(), rpgSchema)
                : (rpgSchema != null ? rpgStateEngineService.buildInitialSnapshot(rpgSchema) : null);
        RpgStateSnapshot finalSnapshot = (rpgSchema != null && tailNode != null)
                ? rpgStateEngineService.parseOrInitSnapshot(tailNode.getRpgStateSnapshotJson(), rpgSchema)
                : initialSnapshot;

        List<StoryRecapStatChange> statChanges = buildRecapStatChanges(rpgSchema, initialSnapshot, finalSnapshot);
        List<String> statSummaryLines = statChanges.stream()
                .map(sc -> sc.label() + "：" + sc.initialValue() + " → " + sc.finalValue()
                        + "（" + (sc.delta() >= 0 ? "+" + sc.delta() : sc.delta()) + "）")
                .toList();

        String finalEmotion = finalSnapshot != null ? finalSnapshot.getEmotion() : null;
        String finalEmotionLabel = finalEmotion != null ? formatEmotionLabel(finalEmotion) : "";

        List<RpgUnlockedMilestone> finalMilestones = (rpgSchema != null && finalSnapshot != null)
                ? rpgStateEngineService.resolveActiveMilestones(rpgSchema, finalSnapshot)
                : List.of();
        LinkedHashSet<String> milestoneTitles = new LinkedHashSet<>();
        for (RpgUnlockedMilestone m : finalMilestones) {
            if (m.milestoneTitle() != null && !m.milestoneTitle().isBlank()) {
                milestoneTitles.add(m.milestoneTitle().trim());
            }
        }
        for (ChatMessageNode node : linearPath) {
            JsonNode deltaNode = parseJsonOrNull(node.getRpgStateDeltaJson());
            if (deltaNode != null && deltaNode.has("newlyUnlockedMilestones") && deltaNode.get("newlyUnlockedMilestones").isArray()) {
                for (JsonNode ms : deltaNode.get("newlyUnlockedMilestones")) {
                    String msTitle = ms.path("milestoneTitle").asText("").trim();
                    if (!msTitle.isBlank()) {
                        milestoneTitles.add(msTitle);
                    }
                }
            }
        }
        List<String> unlockedMilestones = new ArrayList<>(milestoneTitles);

        int turnCount = countTurnsInLinearPath(linearPath);
        String transcript = buildLinearTranscript(linearPath, characterName, playerName, 24, 520);

        String rawJson = llmGateway.generateStoryRecapRaw(
                modelConfig,
                new LlmStoryRecapRequest(
                        session.getTitle(),
                        characterName,
                        playerName,
                        storyGoal,
                        endingReached,
                        endingTitle,
                        turnCount,
                        finalEmotionLabel,
                        statSummaryLines,
                        unlockedMilestones,
                        transcript
                )
        );

        JsonNode parsed = workshopJsonParser.parseObject(rawJson).root();

        String recapTitle = readNonBlankText(parsed, "title", "recapTitle", "heading");
        if (recapTitle == null) {
            recapTitle = endingTitle != null ? endingTitle : session.getTitle() + " · 剧情小结";
        }

        String endingStatus = normalizeEndingStatus(
                readNonBlankText(parsed, "endingStatus", "status", "outcome"),
                endingReached
        );
        String endingLabel = readNonBlankText(parsed, "endingLabel", "statusLabel");
        if (endingLabel == null) {
            endingLabel = switch (endingStatus) {
                case "ACHIEVED" -> "达成结局";
                case "FAILED" -> "未达目标";
                default -> "阶段小结";
            };
        }

        String summary = readNonBlankText(parsed, "summary", "recap", "overview");
        if (summary == null) {
            summary = "在「" + session.getTitle() + "」的 " + turnCount + " 轮互动中，你与" + characterName + "共同推进了一段独特分支。";
        }

        List<String> keyChoices = readTextArray(parsed, "keyChoices", "choices", "highlights");
        if (keyChoices.size() > 4) {
            keyChoices = keyChoices.subList(0, 4);
        }

        String epilogue = readNonBlankText(parsed, "epilogue", "closingNote", "closing");
        if (epilogue == null) {
            epilogue = endingReached
                    ? "这一幕暂且落幕，而平行宇宙中仍留有未竟的可能。"
                    : "故事仍在继续，下一次抉择将改写未来的走向。";
        }

        String copyText = formatRecapCopyText(
                recapTitle,
                endingLabel,
                endingReached ? endingTitle : null,
                turnCount,
                summary,
                keyChoices,
                statChanges,
                unlockedMilestones,
                epilogue
        );

        return new StoryRecapResponse(
                sessionId,
                resolvedTargetNodeId,
                recapTitle,
                endingStatus,
                endingLabel,
                endingReached,
                endingTitle,
                summary,
                keyChoices,
                epilogue,
                turnCount,
                finalEmotion,
                statChanges,
                unlockedMilestones,
                modelConfig.getModelName(),
                copyText
        );
    }

    public ChatSuggestionsResponse generateChatSuggestions(
            Long sessionId,
            Long currentUserId,
            ChatSuggestionsRequest request
    ) {
        ChatSession session = requireOwnedSession(sessionId, currentUserId, "无权获取他人的对话灵感建议");
        ModelConfig modelConfig = modelConfigService.requireDefaultOrFallback(currentUserId);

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

        Long anchorNodeId = session.getCurrentNodeId();
        if (request != null && request.getTargetNodeId() != null) {
            boolean exists = allNodes.stream().anyMatch(n -> request.getTargetNodeId().equals(n.getId()));
            if (!exists) {
                throw BusinessException.notFound("指定的目标节点不存在或不属于当前会话");
            }
            anchorNodeId = request.getTargetNodeId();
        }

        List<ChatMessageNode> linearPath = buildLinearHistory(allNodes, anchorNodeId);
        ChatMessageNode tailNode = linearPath.isEmpty() ? null : linearPath.get(linearPath.size() - 1);
        Long resolvedAnchorId = tailNode != null ? tailNode.getId() : anchorNodeId;

        RpgSchemaConfig rpgSchema = character != null
                ? rpgStateEngineService.parseEnabledSchema(character.getRpgSchemaJson())
                : null;
        RpgStateSnapshot activeSnapshot = (rpgSchema != null && tailNode != null)
                ? rpgStateEngineService.parseOrInitSnapshot(tailNode.getRpgStateSnapshotJson(), rpgSchema)
                : null;

        String rpgSummary = buildCompactRpgStateSummary(rpgSchema, activeSnapshot);
        String recentTranscript = buildLinearTranscript(linearPath, characterName, playerName, SUGGESTION_RECENT_TURNS, 360);

        String rawJson = llmGateway.generateChatSuggestionsRaw(
                modelConfig,
                new LlmChatSuggestionsRequest(
                        characterName,
                        character != null ? character.getDescription() : null,
                        character != null ? character.getPersonality() : null,
                        character != null ? character.getScenario() : null,
                        character != null ? character.getStoryGoal() : null,
                        playerName,
                        persona != null ? persona.getDescription() : null,
                        rpgSummary,
                        recentTranscript
                )
        );

        JsonNode parsed = workshopJsonParser.parseObject(rawJson).root();
        List<ChatSuggestionItem> suggestions = parseChatSuggestions(parsed);
        if (suggestions.isEmpty()) {
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "模型未返回有效的对话建议，请重试");
        }

        return new ChatSuggestionsResponse(
                sessionId,
                resolvedAnchorId,
                modelConfig.getModelName(),
                suggestions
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

        ModelConfig modelEntity = modelConfigService.getDefaultOrFallback(currentUserId);
        ModelConfigResponse modelResp = modelConfigService.toResponse(modelEntity);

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

        List<SessionWorldbookResponse> result = new ArrayList<>(validIds.size());
        for (Long wbId : validIds) {
            Worldbook wb = wbMap.get(wbId);
            List<WorldbookEntry> entries = entriesByWb.getOrDefault(wbId, Collections.emptyList());
            List<SessionWorldbookEntryResponse> entryResps = new ArrayList<>(entries.size());
            int enabledCount = 0;
            for (WorldbookEntry entry : entries) {
                boolean enabled = Boolean.TRUE.equals(entry.getEnabled());
                if (enabled) {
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
                        enabled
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
                Boolean.TRUE.equals(node.getEndingReached()),
                node.getEndingTitle(),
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

    private List<StoryRecapStatChange> buildRecapStatChanges(
            RpgSchemaConfig rpgSchema,
            RpgStateSnapshot initialSnapshot,
            RpgStateSnapshot finalSnapshot
    ) {
        if (rpgSchema == null || !rpgSchema.isEnabled() || rpgSchema.getStats() == null || rpgSchema.getStats().isEmpty()) {
            return List.of();
        }
        Map<String, Integer> initStats = initialSnapshot != null && initialSnapshot.getStats() != null
                ? initialSnapshot.getStats()
                : Collections.emptyMap();
        Map<String, Integer> endStats = finalSnapshot != null && finalSnapshot.getStats() != null
                ? finalSnapshot.getStats()
                : Collections.emptyMap();

        List<StoryRecapStatChange> result = new ArrayList<>();
        for (RpgStatDefinition def : rpgSchema.getStats()) {
            if (def == null || def.getKey() == null || def.getKey().isBlank()) {
                continue;
            }
            String key = def.getKey().trim();
            String label = def.getLabel() != null && !def.getLabel().isBlank() ? def.getLabel().trim() : key;
            int initVal = initStats.getOrDefault(key, def.getInitialValue());
            int endVal = endStats.getOrDefault(key, initVal);
            result.add(new StoryRecapStatChange(
                    key,
                    label,
                    initVal,
                    endVal,
                    endVal - initVal,
                    def.getMinValue(),
                    def.getMaxValue()
            ));
        }
        return result;
    }

    private String buildCompactRpgStateSummary(RpgSchemaConfig rpgSchema, RpgStateSnapshot snapshot) {
        if (rpgSchema == null || !rpgSchema.isEnabled() || snapshot == null) {
            return "";
        }
        List<String> parts = new ArrayList<>();
        if (snapshot.getEmotion() != null && !snapshot.getEmotion().isBlank()) {
            parts.add("当前情绪：" + formatEmotionLabel(snapshot.getEmotion()));
        }
        if (rpgSchema.getStats() != null && snapshot.getStats() != null) {
            for (RpgStatDefinition def : rpgSchema.getStats()) {
                if (def == null || def.getKey() == null || def.getKey().isBlank()) {
                    continue;
                }
                int val = snapshot.getStats().getOrDefault(def.getKey().trim(), def.getInitialValue());
                String label = def.getLabel() != null ? def.getLabel() : def.getKey();
                parts.add(label + " " + val + "/" + def.getMaxValue());
            }
        }
        return String.join(" · ", parts);
    }

    private String buildLinearTranscript(
            List<ChatMessageNode> linearPath,
            String characterName,
            String playerName,
            int maxMessages,
            int maxCharsPerMessage
    ) {
        if (linearPath == null || linearPath.isEmpty()) {
            return "（暂无对话记录）";
        }
        int startIdx = Math.max(0, linearPath.size() - Math.max(1, maxMessages));
        StringBuilder sb = new StringBuilder();
        if (startIdx > 0) {
            sb.append("（前面省略 ").append(startIdx).append(" 条较早对话）\n");
        }
        for (int i = startIdx; i < linearPath.size(); i++) {
            ChatMessageNode node = linearPath.get(i);
            String speaker = ROLE_USER.equalsIgnoreCase(node.getRole()) ? playerName : characterName;
            String content = node.getContent() != null ? node.getContent().trim() : "";
            if (content.length() > maxCharsPerMessage) {
                content = content.substring(0, maxCharsPerMessage) + "…";
            }
            sb.append("[").append(speaker).append("] ").append(content).append("\n");
        }
        return sb.toString().trim();
    }

    private List<ChatSuggestionItem> parseChatSuggestions(JsonNode root) {
        if (root == null) {
            return List.of();
        }
        String[] defaultTones = {"advance", "gentle", "twist"};
        String[] defaultLabels = {"推进剧情", "温和试探", "制造转折"};

        JsonNode arrayNode = root.path("suggestions");
        if (!arrayNode.isArray()) {
            arrayNode = root.path("items");
        }
        if (!arrayNode.isArray()) {
            arrayNode = root.path("replies");
        }

        List<ChatSuggestionItem> result = new ArrayList<>();
        if (arrayNode.isArray()) {
            int idx = 0;
            for (JsonNode item : arrayNode) {
                if (result.size() >= 3) {
                    break;
                }
                String text;
                String rawTone = null;
                String rawLabel = null;
                if (item.isTextual()) {
                    text = item.asText();
                } else {
                    text = readNonBlankText(item, "text", "content", "reply", "suggestion", "message");
                    rawTone = readNonBlankText(item, "tone", "type", "style", "direction");
                    rawLabel = readNonBlankText(item, "label", "title", "tag", "category");
                }
                String cleanedText = cleanSuggestionText(text);
                if (cleanedText == null) {
                    continue;
                }
                int fallbackSlot = Math.min(idx, 2);
                String normalizedTone = normalizeSuggestionTone(rawTone, rawLabel, defaultTones[fallbackSlot]);
                String normalizedLabel = (rawLabel != null && rawLabel.length() <= 16)
                        ? rawLabel
                        : switch (normalizedTone) {
                            case "advance" -> "推进剧情";
                            case "gentle" -> "温和试探";
                            case "twist" -> "制造转折";
                            default -> defaultLabels[fallbackSlot];
                        };
                result.add(new ChatSuggestionItem(normalizedTone, normalizedLabel, cleanedText));
                idx++;
            }
        }
        return result;
    }

    private static String normalizeSuggestionTone(String rawTone, String rawLabel, String fallback) {
        String probe = ((rawTone != null ? rawTone : "") + " " + (rawLabel != null ? rawLabel : "")).toLowerCase(Locale.ROOT);
        if (probe.contains("advance") || probe.contains("push") || probe.contains("推进") || probe.contains("行动")) {
            return "advance";
        }
        if (probe.contains("gentle") || probe.contains("soft") || probe.contains("温和") || probe.contains("试探") || probe.contains("安抚")) {
            return "gentle";
        }
        if (probe.contains("twist") || probe.contains("bold") || probe.contains("转折") || probe.contains("反转") || probe.contains("挑衅")) {
            return "twist";
        }
        return fallback;
    }

    private static String cleanSuggestionText(String raw) {
        if (raw == null) {
            return null;
        }
        String cleaned = raw.replaceAll("\\s+", " ").trim();
        if ((cleaned.startsWith("「") && cleaned.endsWith("」"))
                || (cleaned.startsWith("\"") && cleaned.endsWith("\""))) {
            cleaned = cleaned.substring(1, cleaned.length() - 1).trim();
        }
        if (cleaned.isEmpty()) {
            return null;
        }
        return cleaned.length() > 80 ? cleaned.substring(0, 80) : cleaned;
    }

    private static String normalizeEndingStatus(String raw, boolean endingReached) {
        if (raw != null && !raw.isBlank()) {
            String upper = raw.trim().toUpperCase(Locale.ROOT);
            if (upper.contains("ACHIEV") || upper.contains("SUCCESS") || upper.contains("WIN") || upper.contains("达成")) {
                return "ACHIEVED";
            }
            if (upper.contains("FAIL") || upper.contains("BAD") || upper.contains("MISS") || upper.contains("失败") || upper.contains("未达")) {
                return "FAILED";
            }
            if (upper.contains("PROGRESS") || upper.contains("ONGOING") || upper.contains("进行")) {
                return "IN_PROGRESS";
            }
        }
        return endingReached ? "ACHIEVED" : "IN_PROGRESS";
    }

    private static String readNonBlankText(JsonNode node, String... keys) {
        if (node == null || !node.isObject()) {
            return null;
        }
        for (String key : keys) {
            JsonNode val = node.get(key);
            if (val != null && val.isTextual()) {
                String trimmed = val.asText().trim();
                if (!trimmed.isEmpty()) {
                    return trimmed;
                }
            }
        }
        return null;
    }

    private static List<String> readTextArray(JsonNode node, String... keys) {
        if (node == null || !node.isObject()) {
            return List.of();
        }
        for (String key : keys) {
            JsonNode arr = node.get(key);
            if (arr != null && arr.isArray()) {
                List<String> out = new ArrayList<>();
                for (JsonNode item : arr) {
                    if (item != null && item.isTextual()) {
                        String trimmed = item.asText().trim();
                        if (!trimmed.isEmpty()) {
                            out.add(trimmed);
                        }
                    }
                }
                if (!out.isEmpty()) {
                    return out;
                }
            }
        }
        return List.of();
    }

    private String formatRecapCopyText(
            String title,
            String endingLabel,
            String endingTitle,
            int turnCount,
            String summary,
            List<String> keyChoices,
            List<StoryRecapStatChange> statChanges,
            List<String> unlockedMilestones,
            String epilogue
    ) {
        StringBuilder sb = new StringBuilder();
        sb.append("《").append(title).append("》\n");
        sb.append("【").append(endingLabel).append("】");
        if (endingTitle != null && !endingTitle.isBlank()) {
            sb.append(" · 结局：").append(endingTitle);
        }
        sb.append(" · 共 ").append(turnCount).append(" 轮\n\n");
        sb.append("核心历程\n").append(summary).append("\n");
        if (!keyChoices.isEmpty()) {
            sb.append("\n关键抉择\n");
            for (int i = 0; i < keyChoices.size(); i++) {
                sb.append(i + 1).append(". ").append(keyChoices.get(i)).append("\n");
            }
        }
        if (!statChanges.isEmpty()) {
            sb.append("\n数值变化\n");
            for (StoryRecapStatChange sc : statChanges) {
                String sign = sc.delta() >= 0 ? "+" + sc.delta() : String.valueOf(sc.delta());
                sb.append("- ").append(sc.label()).append("：")
                        .append(sc.initialValue()).append(" → ").append(sc.finalValue())
                        .append(" (").append(sign).append(")\n");
            }
        }
        if (!unlockedMilestones.isEmpty()) {
            sb.append("\n解锁里程碑：").append(String.join(" · ", unlockedMilestones)).append("\n");
        }
        if (epilogue != null && !epilogue.isBlank()) {
            sb.append("\n—— ").append(epilogue);
        }
        return sb.toString().trim();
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
