<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox, ElNotification } from 'element-plus'
import ChatLeftSidebar from '@/components/chat/ChatLeftSidebar.vue'
import ChatMessageStream from '@/components/chat/ChatMessageStream.vue'
import ChatRightSidebar from '@/components/chat/ChatRightSidebar.vue'
import DeleteBranchDialog from '@/components/chat/DeleteBranchDialog.vue'
import EditForkDialog from '@/components/chat/EditForkDialog.vue'
import NewSessionDialog from '@/components/chat/NewSessionDialog.vue'
import RpgStateAdjustDialog from '@/components/chat/RpgStateAdjustDialog.vue'
import StoryRecapDialog from '@/components/chat/StoryRecapDialog.vue'
import {
  checkoutChatNodeApi,
  createChatSessionApi,
  deleteBranchApi,
  deleteChatSessionApi,
  editForkAssistantNodeApi,
  generateChatSuggestionsApi,
  generateStoryRecapApi,
  getChatSessionApi,
  getChatTreeApi,
  listChatSessionsApi,
  previewDeleteBranchApi,
  stopChatStreamApi,
  streamChatMessageApi,
  streamEditForkUserNodeApi,
  streamForkFromNodeApi,
  streamRegenerateNodeApi,
  updateChatNodeLabelApi,
  updateChatSessionApi,
  updateSessionRpgStateApi,
  updateSessionWorldbooksApi,
  type StreamChatMessageCallbacks
} from '@/api/chat'
import { listCharactersApi } from '@/api/character'
import { isModelNotConfiguredError } from '@/api/http'
import { listPersonasApi } from '@/api/persona'
import { listWorldbooksApi } from '@/api/worldbook'
import { useModelSetupStore } from '@/stores/modelSetup'
import type { Persona } from '@/types/api'
import type { CharacterCardResponse } from '@/types/character'
import type {
  ChatMessageNode,
  ChatSessionDetail,
  ChatSessionSummary,
  ChatSuggestionItem,
  ChatTreeResponse,
  CreateChatSessionPayload,
  DeleteBranchPreview,
  RpgStateDelta,
  RpgUnlockedMilestone,
  StoryRecapResponse,
  UpdateRpgStatePayload
} from '@/types/chat'
import type { WorldbookResponse } from '@/types/worldbook'

const route = useRoute()
const router = useRouter()
const modelSetupStore = useModelSetupStore()

// Reference data
const sessions = ref<ChatSessionSummary[]>([])
const activeDetail = ref<ChatSessionDetail | null>(null)
const treeData = ref<ChatTreeResponse | null>(null)
const characters = ref<CharacterCardResponse[]>([])
const personas = ref<Persona[]>([])
const worldbooks = ref<WorldbookResponse[]>([])

// UI states
const loadingSessions = ref(false)
const loadingDetail = ref(false)
const loadingTree = ref(false)
const updatingSession = ref(false)
const creatingSession = ref(false)
const switchingBranch = ref(false)
const newSessionVisible = ref(false)
const initialCharacterId = ref<number | null>(null)
const centerViewMode = ref<'stream' | 'graph'>('stream')

// Responsive panel toggles for smaller viewports (< xl)
const mobilePanel = ref<'chat' | 'left' | 'right'>('chat')

// Streaming state
const streaming = ref(false)
const stopping = ref(false)
const streamingContent = ref('')
const pendingUserContent = ref('')
const activeStreamId = ref<string | null>(null)
let abortController: AbortController | null = null
let stopFallbackTimer: ReturnType<typeof setTimeout> | null = null

// Parallel universe branching states
const forkTargetNode = ref<ChatMessageNode | null>(null)
const editForkVisible = ref(false)
const editForkTargetNode = ref<ChatMessageNode | null>(null)
const submittingEditFork = ref(false)

const deleteBranchVisible = ref(false)
const deleteBranchTargetNode = ref<ChatMessageNode | null>(null)
const deleteBranchPreview = ref<DeleteBranchPreview | null>(null)
const loadingDeletePreview = ref(false)
const deletingBranch = ref(false)

// RPG state
const lastRpgDelta = ref<RpgStateDelta | null>(null)
const rpgAdjustVisible = ref(false)
const savingRpgAdjust = ref(false)

// Story Recap Sheet state
const recapVisible = ref(false)
const recapData = ref<StoryRecapResponse | null>(null)
const loadingRecap = ref(false)
const recapError = ref<string | null>(null)
const recapTargetNodeId = ref<number | null>(null)

// On-demand Chat Suggestions state (never auto-fired)
const suggestions = ref<ChatSuggestionItem[]>([])
const loadingSuggestions = ref(false)

const activeSessionId = computed(() => activeDetail.value?.session.id ?? null)

function generateStreamId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID()
  }
  return `stream-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`
}

function resetTurnTransientState() {
  lastRpgDelta.value = null
  forkTargetNode.value = null
  suggestions.value = []
  loadingSuggestions.value = false
}

function syncLastRpgDeltaFromDetail(detail: ChatSessionDetail | null) {
  if (!detail || !detail.messages?.length) {
    lastRpgDelta.value = null
    return
  }
  for (let i = detail.messages.length - 1; i >= 0; i--) {
    const delta = detail.messages[i].rpgStateDelta
    if (delta) {
      lastRpgDelta.value = delta
      return
    }
  }
  lastRpgDelta.value = null
}

function notifyUnlockedMilestones(milestones: RpgUnlockedMilestone[] | undefined) {
  if (!milestones || milestones.length === 0) return
  for (const ms of milestones) {
    const modeHint = ms.triggerMode === 'ONCE' ? '永久解锁' : '动态触发'
    ElNotification({
      title: `里程碑解锁：${ms.milestoneTitle}`,
      message: `【${modeHint}】${ms.name} — 隐藏剧情转折已激活。`,
      type: 'success',
      duration: 6000,
      position: 'top-right'
    })
  }
}

function clearStreamRefs() {
  if (stopFallbackTimer) {
    clearTimeout(stopFallbackTimer)
    stopFallbackTimer = null
  }
  abortController = null
  activeStreamId.value = null
  streaming.value = false
  stopping.value = false
  streamingContent.value = ''
  pendingUserContent.value = ''
}

function upsertMessageNode(node: ChatMessageNode | null | undefined) {
  if (!node || !activeDetail.value) return
  if (activeDetail.value.session.id !== node.sessionId) return
  const existingIdx = activeDetail.value.messages.findIndex((m) => m.id === node.id)
  if (existingIdx >= 0) {
    activeDetail.value.messages.splice(existingIdx, 1, node)
  } else {
    activeDetail.value.messages.push(node)
  }
  activeDetail.value.session.currentNodeId = node.id
  activeDetail.value.session.messageCount = activeDetail.value.messages.length
  activeDetail.value.session.lastMessageStatus = node.status
}

async function refreshTreeQuietly(sessionId?: number | null) {
  const sid = sessionId ?? activeSessionId.value
  if (!sid) {
    treeData.value = null
    return
  }
  loadingTree.value = true
  try {
    const tree = await getChatTreeApi(sid)
    if (activeSessionId.value === sid) {
      treeData.value = tree
    }
  } catch {
    // non-fatal tree refresh error
  } finally {
    loadingTree.value = false
  }
}

async function reloadSessionAndTree(sessionId: number) {
  try {
    const [detail, tree] = await Promise.all([
      getChatSessionApi(sessionId),
      getChatTreeApi(sessionId)
    ])
    if (activeSessionId.value === sessionId || !activeDetail.value) {
      activeDetail.value = detail
      treeData.value = tree
      syncLastRpgDeltaFromDetail(detail)
    }
  } catch {
    // fallback ignore
  }
}

async function loadBootstrapData() {
  loadingSessions.value = true
  try {
    const [sessionList, charList, personaList, wbList] = await Promise.all([
      listChatSessionsApi(),
      listCharactersApi(),
      listPersonasApi(),
      listWorldbooksApi()
    ])
    sessions.value = sessionList
    characters.value = charList
    personas.value = personaList
    worldbooks.value = wbList

    const queryCharId = Number(route.query.characterId)
    if (Number.isFinite(queryCharId) && queryCharId > 0) {
      initialCharacterId.value = queryCharId
      newSessionVisible.value = true
      router.replace({ path: '/chat', query: {} })
    }

    if (sessionList.length > 0 && !activeDetail.value) {
      await selectSession(sessionList[0].id)
    }
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '加载对话工作台数据失败')
  } finally {
    loadingSessions.value = false
  }
}

async function refreshSessionsQuietly() {
  try {
    sessions.value = await listChatSessionsApi()
  } catch {
    // non-fatal sidebar refresh failure
  }
}

async function selectSession(sessionId: number) {
  if (streaming.value) {
    ElMessage.warning('请先停止或等待当前回复生成完成后再切换会话')
    return
  }
  if (activeSessionId.value === sessionId) {
    mobilePanel.value = 'chat'
    return
  }
  loadingDetail.value = true
  resetTurnTransientState()
  try {
    const detail = await getChatSessionApi(sessionId)
    activeDetail.value = detail
    syncLastRpgDeltaFromDetail(detail)
    mobilePanel.value = 'chat'
    await refreshTreeQuietly(sessionId)
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '加载会话详情失败')
  } finally {
    loadingDetail.value = false
  }
}

function openNewSessionDialog() {
  if (streaming.value) {
    ElMessage.warning('请先停止当前生成后再开启新会话')
    return
  }
  initialCharacterId.value = null
  newSessionVisible.value = true
}

async function handleCreateSession(payload: CreateChatSessionPayload) {
  creatingSession.value = true
  try {
    const guarded = await modelSetupStore.runWithModelGuard(
      () => createChatSessionApi(payload),
      {
        heading: '先配置一个可用模型',
        subtitle: '只需两步粘贴 API Key，校验通过后将自动为你开启新对话。'
      }
    )
    if (!guarded.executed || !guarded.result) return
    const created = guarded.result
    activeDetail.value = created
    centerViewMode.value = 'stream'
    resetTurnTransientState()
    syncLastRpgDeltaFromDetail(created)
    newSessionVisible.value = false
    mobilePanel.value = 'chat'
    ElMessage.success(`已开启「${created.session.title}」`)
    await Promise.all([refreshSessionsQuietly(), refreshTreeQuietly(created.session.id)])
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '创建会话失败')
  } finally {
    creatingSession.value = false
  }
}

async function handleRenameSession(target: ChatSessionSummary) {
  try {
    const { value } = await ElMessageBox.prompt('请输入新的会话标题', '重命名会话', {
      inputValue: target.title,
      confirmButtonText: '保存',
      cancelButtonText: '取消',
      inputValidator: (val) => {
        if (!val || !val.trim()) return '会话标题不能为空'
        if (val.trim().length > 200) return '会话标题不能超过 200 个字符'
        return true
      }
    })
    const updated = await updateChatSessionApi(target.id, { title: value.trim() })
    if (activeSessionId.value === target.id) {
      activeDetail.value = updated
    }
    ElMessage.success('会话标题已更新')
    await refreshSessionsQuietly()
  } catch (err) {
    if (err !== 'cancel' && err !== 'close') {
      ElMessage.error(err instanceof Error ? err.message : '重命名会话失败')
    }
  }
}

async function handleRenameCurrent() {
  if (!activeDetail.value) return
  await handleRenameSession(activeDetail.value.session)
}

async function handleDeleteSession(target: ChatSessionSummary) {
  try {
    await ElMessageBox.confirm(
      `确定删除会话「${target.title}」及其全部对话记录吗？删除后无法恢复。`,
      '删除会话确认',
      {
        confirmButtonText: '确认删除',
        cancelButtonText: '取消',
        type: 'warning'
      }
    )
    await deleteChatSessionApi(target.id)
    ElMessage.success('会话已删除')
    sessions.value = sessions.value.filter((s) => s.id !== target.id)
    if (activeSessionId.value === target.id) {
      activeDetail.value = null
      treeData.value = null
      resetTurnTransientState()
      if (sessions.value.length > 0) {
        await selectSession(sessions.value[0].id)
      }
    }
  } catch (err) {
    if (err !== 'cancel' && err !== 'close') {
      ElMessage.error(err instanceof Error ? err.message : '删除会话失败')
    }
  }
}

async function handleHotSwapPersona(personaId: number | null) {
  if (!activeDetail.value) return
  updatingSession.value = true
  try {
    activeDetail.value = await updateChatSessionApi(
      activeDetail.value.session.id,
      personaId !== null ? { userPersonaId: personaId } : { clearUserPersona: true }
    )
    ElMessage.success(
      personaId !== null ? '已切换玩家人设，后续回复立即生效' : '已切换为使用账号昵称'
    )
    await refreshSessionsQuietly()
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '切换玩家人设失败')
  } finally {
    updatingSession.value = false
  }
}

async function handleMountWorldbook(worldbookId: number) {
  if (!activeDetail.value) return
  const currentIds = activeDetail.value.mountedWorldbooks.map((wb) => wb.id)
  if (currentIds.includes(worldbookId)) return

  updatingSession.value = true
  try {
    activeDetail.value = await updateSessionWorldbooksApi(activeDetail.value.session.id, {
      mountedWorldbookIds: [...currentIds, worldbookId]
    })
    ElMessage.success('已挂载世界观，后续对话自动生效')
    await refreshSessionsQuietly()
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '挂载世界观失败')
  } finally {
    updatingSession.value = false
  }
}

async function handleUnmountWorldbook(worldbookId: number) {
  if (!activeDetail.value) return
  const nextIds = activeDetail.value.mountedWorldbooks
    .map((wb) => wb.id)
    .filter((id) => id !== worldbookId)

  updatingSession.value = true
  try {
    activeDetail.value = await updateSessionWorldbooksApi(activeDetail.value.session.id, {
      mountedWorldbookIds: nextIds
    })
    ElMessage.success('已取消挂载该世界观')
    await refreshSessionsQuietly()
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '取消挂载世界观失败')
  } finally {
    updatingSession.value = false
  }
}

async function runStreamingOperation(
  sessionId: number,
  optimisticUserContent: string,
  executor: (streamId: string, callbacks: StreamChatMessageCallbacks, signal: AbortSignal) => Promise<void>,
  allowOnboardingRetry = true
) {
  const streamId = generateStreamId()
  streaming.value = true
  stopping.value = false
  streamingContent.value = ''
  pendingUserContent.value = optimisticUserContent
  activeStreamId.value = streamId
  abortController = new AbortController()

  let doneHandled = false

  try {
    await executor(
      streamId,
      {
        onStart: (evt) => {
          upsertMessageNode(evt.userNode)
        },
        onToken: (delta) => {
          streamingContent.value += delta
        },
        onState: (evt) => {
          if (activeDetail.value && activeDetail.value.session.id === evt.sessionId) {
            activeDetail.value.activeRpgState = evt.snapshot
          }
          lastRpgDelta.value = evt.delta
          notifyUnlockedMilestones(evt.newlyUnlockedMilestones)
        },
        onDone: (evt) => {
          doneHandled = true
          upsertMessageNode(evt.userNode)
          if (evt.assistantNode) {
            upsertMessageNode(evt.assistantNode)
          }
          if (activeDetail.value && activeDetail.value.session.id === evt.sessionId) {
            const nextState = evt.activeRpgState ?? evt.assistantNode?.rpgStateSnapshot
            if (nextState) {
              activeDetail.value.activeRpgState = nextState
            }
          }
          if (evt.rpgStateDelta) {
            lastRpgDelta.value = evt.rpgStateDelta
          }

          const wasInterrupted = evt.status === 'INTERRUPTED'
          clearStreamRefs()
          if (wasInterrupted) {
            ElMessage.info(
              evt.assistantNode ? '已停止生成并保留已输出的半段文本' : '已停止生成'
            )
          }
          reloadSessionAndTree(sessionId)
          refreshSessionsQuietly()
        },
        onError: (message, assistantNode) => {
          doneHandled = true
          if (assistantNode) {
            upsertMessageNode(assistantNode)
          }
          clearStreamRefs()
          ElMessage.error(message)
          reloadSessionAndTree(sessionId)
          refreshSessionsQuietly()
        }
      },
      abortController.signal
    )

    if (!doneHandled && streaming.value) {
      clearStreamRefs()
      await reloadSessionAndTree(sessionId)
      refreshSessionsQuietly()
    }
  } catch (err) {
    const isAbortError = err instanceof DOMException && err.name === 'AbortError'
    clearStreamRefs()
    if (allowOnboardingRetry && !isAbortError && !doneHandled && isModelNotConfiguredError(err)) {
      const configured = await modelSetupStore.openOnboardingModal({
        heading: '先配置一个可用模型',
        subtitle: '只需两步粘贴 API Key，校验通过后将自动继续发送你的消息。'
      })
      if (configured) {
        await runStreamingOperation(sessionId, optimisticUserContent, executor, false)
        return
      }
      await reloadSessionAndTree(sessionId)
      return
    }
    if (!isAbortError && !doneHandled) {
      ElMessage.error(err instanceof Error ? err.message : '流式对话请求失败')
    }
    await reloadSessionAndTree(sessionId)
    await refreshSessionsQuietly()
  }
}

async function handleSendMessage(payload: {
  content: string
  parentNodeId?: number | null
  branchLabel?: string | null
}) {
  if (!activeDetail.value || streaming.value) return
  const sessionId = activeDetail.value.session.id
  const targetParentId = payload.parentNodeId ?? null
  forkTargetNode.value = null
  suggestions.value = []

  await runStreamingOperation(sessionId, payload.content, (streamId, callbacks, signal) => {
    if (targetParentId !== null) {
      return streamForkFromNodeApi(
        sessionId,
        targetParentId,
        {
          content: payload.content,
          streamId,
          branchLabel: payload.branchLabel ?? undefined
        },
        callbacks,
        signal
      )
    }
    return streamChatMessageApi(
      sessionId,
      { content: payload.content, streamId },
      callbacks,
      signal
    )
  })
}

async function handleStopGeneration() {
  if (!activeDetail.value || !streaming.value || stopping.value) return
  const sessionId = activeDetail.value.session.id
  const streamId = activeStreamId.value
  stopping.value = true

  stopFallbackTimer = setTimeout(() => {
    abortController?.abort()
  }, 1500)

  try {
    const res = await stopChatStreamApi(sessionId, streamId)
    if (res.assistantNode) {
      upsertMessageNode(res.assistantNode)
    }
  } catch {
    abortController?.abort()
  }
}

// ---- Parallel Universe Branching Actions ----

async function performCheckout(nodeId: number, followToLeaf: boolean, toastText?: string) {
  if (!activeDetail.value || streaming.value || switchingBranch.value) return
  const sessionId = activeDetail.value.session.id
  switchingBranch.value = true
  try {
    const detail = await checkoutChatNodeApi(sessionId, nodeId, followToLeaf)
    activeDetail.value = detail
    forkTargetNode.value = null
    suggestions.value = []
    syncLastRpgDeltaFromDetail(detail)
    await refreshTreeQuietly(sessionId)
    refreshSessionsQuietly()
    if (toastText) {
      ElMessage.success(toastText)
    }
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '切换分支失败')
  } finally {
    switchingBranch.value = false
  }
}

async function handleSwitchSibling(siblingNodeId: number) {
  await performCheckout(siblingNodeId, true)
}

async function handleCheckoutFromGraph(nodeId: number) {
  await performCheckout(nodeId, false, `已回溯至节点 #${nodeId}`)
}

async function handleJumpToStream(nodeId: number) {
  if (activeDetail.value && activeDetail.value.session.currentNodeId !== nodeId) {
    await performCheckout(nodeId, false)
  }
  centerViewMode.value = 'stream'
}

async function handleStartFork(node: ChatMessageNode) {
  if (!activeDetail.value || streaming.value) return
  if (activeDetail.value.session.currentNodeId !== node.id) {
    await performCheckout(node.id, false)
  }
  forkTargetNode.value =
    activeDetail.value.messages.find((m) => m.id === node.id) ?? node
  centerViewMode.value = 'stream'
  ElMessage.info(`已定位至节点 #${node.id}，输入下一条消息即可开启新平行分支`)
}

function handleCancelFork() {
  forkTargetNode.value = null
}

async function handleRegenerateNode(node: ChatMessageNode) {
  if (!activeDetail.value || streaming.value) return
  if (node.role === 'ASSISTANT' && node.parentId === null) {
    ElMessage.warning('开场白根节点暂不支持重新生成')
    return
  }
  const sessionId = activeDetail.value.session.id
  centerViewMode.value = 'stream'
  forkTargetNode.value = null

  const parentId = node.role === 'ASSISTANT' ? node.parentId : node.id
  if (parentId !== null) {
    const parentIdx = activeDetail.value.messages.findIndex((m) => m.id === parentId)
    if (parentIdx >= 0) {
      activeDetail.value.messages = activeDetail.value.messages.slice(0, parentIdx + 1)
      const parentMsg = activeDetail.value.messages[parentIdx]
      if (parentMsg?.rpgStateSnapshot) {
        activeDetail.value.activeRpgState = parentMsg.rpgStateSnapshot
      }
    }
  }

  await runStreamingOperation(sessionId, '', (streamId, callbacks, signal) =>
    streamRegenerateNodeApi(sessionId, node.id, { streamId }, callbacks, signal)
  )
}

function handleOpenEditFork(node: ChatMessageNode) {
  if (!activeDetail.value || streaming.value) return
  if (node.parentId === null) {
    ElMessage.warning('开场白根节点暂不支持编辑分叉')
    return
  }
  editForkTargetNode.value = node
  editForkVisible.value = true
}

async function handleSubmitEditFork(payload: {
  node: ChatMessageNode
  content: string
  branchLabel: string
}) {
  if (!activeDetail.value || streaming.value) return
  const sessionId = activeDetail.value.session.id
  const { node, content, branchLabel } = payload

  if (node.role === 'USER') {
    editForkVisible.value = false
    editForkTargetNode.value = null
    centerViewMode.value = 'stream'
    forkTargetNode.value = null

    if (node.parentId !== null) {
      const parentIdx = activeDetail.value.messages.findIndex((m) => m.id === node.parentId)
      if (parentIdx >= 0) {
        activeDetail.value.messages = activeDetail.value.messages.slice(0, parentIdx + 1)
        const parentMsg = activeDetail.value.messages[parentIdx]
        if (parentMsg?.rpgStateSnapshot) {
          activeDetail.value.activeRpgState = parentMsg.rpgStateSnapshot
        }
      }
    }

    await runStreamingOperation(sessionId, content, (streamId, callbacks, signal) =>
      streamEditForkUserNodeApi(
        sessionId,
        node.id,
        {
          content,
          streamId,
          branchLabel: branchLabel || undefined
        },
        callbacks,
        signal
      )
    )
    return
  }

  submittingEditFork.value = true
  try {
    const detail = await editForkAssistantNodeApi(sessionId, node.id, {
      content,
      branchLabel: branchLabel || undefined
    })
    activeDetail.value = detail
    syncLastRpgDeltaFromDetail(detail)
    editForkVisible.value = false
    editForkTargetNode.value = null
    centerViewMode.value = 'stream'
    ElMessage.success('已创建改写后的平行分支，原回复完整保留')
    await refreshTreeQuietly(sessionId)
    refreshSessionsQuietly()
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '编辑并分叉失败')
  } finally {
    submittingEditFork.value = false
  }
}

async function handleLabelNode(node: ChatMessageNode) {
  if (!activeDetail.value || streaming.value) return
  const sessionId = activeDetail.value.session.id
  try {
    const { value } = await ElMessageBox.prompt(
      '为该分支节点命名（留空则清除名称）',
      `命名分支 #${node.id}`,
      {
        inputValue: node.branchLabel || '',
        inputPlaceholder: '例如：黑化线、告白结局、真相路线',
        confirmButtonText: '保存',
        cancelButtonText: '取消',
        inputValidator: (val) => {
          if (val && val.trim().length > 128) return '分支标签不能超过 128 个字符'
          return true
        }
      }
    )
    const updated = await updateChatNodeLabelApi(sessionId, node.id, value?.trim() || null)
    if (activeDetail.value) {
      const idx = activeDetail.value.messages.findIndex((m) => m.id === updated.id)
      if (idx >= 0) {
        activeDetail.value.messages.splice(idx, 1, updated)
      }
    }
    await refreshTreeQuietly(sessionId)
    ElMessage.success(updated.branchLabel ? `已命名分支「${updated.branchLabel}」` : '已清除分支名称')
  } catch (err) {
    if (err !== 'cancel' && err !== 'close') {
      ElMessage.error(err instanceof Error ? err.message : '更新分支标签失败')
    }
  }
}

async function handleOpenDeleteBranch(node: ChatMessageNode) {
  if (!activeDetail.value || streaming.value) return
  const sessionId = activeDetail.value.session.id
  deleteBranchTargetNode.value = node
  deleteBranchPreview.value = null
  deleteBranchVisible.value = true
  loadingDeletePreview.value = true
  try {
    deleteBranchPreview.value = await previewDeleteBranchApi(sessionId, node.id)
  } catch (err) {
    deleteBranchVisible.value = false
    ElMessage.error(err instanceof Error ? err.message : '获取子树删除预览失败')
  } finally {
    loadingDeletePreview.value = false
  }
}

async function handleConfirmDeleteBranch() {
  if (!activeDetail.value || !deleteBranchTargetNode.value || deletingBranch.value) return
  const sessionId = activeDetail.value.session.id
  const targetId = deleteBranchTargetNode.value.id
  deletingBranch.value = true
  try {
    const res = await deleteBranchApi(sessionId, targetId)
    activeDetail.value = res.sessionDetail
    forkTargetNode.value = null
    syncLastRpgDeltaFromDetail(res.sessionDetail)
    deleteBranchVisible.value = false
    deleteBranchTargetNode.value = null
    deleteBranchPreview.value = null
    ElMessage.success(
      res.pointerRolledBack
        ? `已删除 ${res.deletedNodeCount} 个节点（${res.deletedTurnCount} 回合），指针已回退至父节点 #${res.newCurrentNodeId}`
        : `已删除 ${res.deletedNodeCount} 个节点（${res.deletedTurnCount} 回合）`
    )
    await refreshTreeQuietly(sessionId)
    refreshSessionsQuietly()
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '删除分支子树失败')
  } finally {
    deletingBranch.value = false
  }
}

function openRpgAdjustDialog() {
  if (!activeDetail.value || streaming.value) return
  rpgAdjustVisible.value = true
}

async function handleSubmitRpgAdjust(payload: UpdateRpgStatePayload) {
  if (!activeDetail.value) return
  savingRpgAdjust.value = true
  try {
    const res = await updateSessionRpgStateApi(activeDetail.value.session.id, payload)
    activeDetail.value.activeRpgState = res.activeRpgState
    upsertMessageNode(res.node)
    lastRpgDelta.value = res.delta
    notifyUnlockedMilestones(res.newlyUnlockedMilestones)
    rpgAdjustVisible.value = false
    ElMessage.success('当前节点状态已更新')
    await refreshTreeQuietly(activeDetail.value.session.id)
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '保存状态微调失败')
  } finally {
    savingRpgAdjust.value = false
  }
}

// ---- Story Recap Sheet & On-Demand Suggestions ----

async function fetchStoryRecap(sessionId: number, targetNodeId: number | null) {
  recapVisible.value = true
  recapTargetNodeId.value = targetNodeId
  recapData.value = null
  recapError.value = null
  loadingRecap.value = true
  try {
    const guarded = await modelSetupStore.runWithModelGuard(
      () =>
        generateStoryRecapApi(
          sessionId,
          targetNodeId != null ? { targetNodeId } : {}
        ),
      {
        heading: '先配置一个可用模型',
        subtitle: '只需两步粘贴 API Key，校验通过后将自动为你生成本局剧情小结。'
      }
    )
    if (!guarded.executed) {
      recapVisible.value = false
      return
    }
    recapData.value = guarded.result ?? null
  } catch (err) {
    recapError.value = err instanceof Error ? err.message : '生成本局剧情小结失败'
  } finally {
    loadingRecap.value = false
  }
}

async function handleOpenRecap(targetNodeId?: number | null) {
  if (!activeDetail.value || streaming.value) return
  const resolvedNodeId = targetNodeId ?? activeDetail.value.session.currentNodeId ?? null
  await fetchStoryRecap(activeDetail.value.session.id, resolvedNodeId)
}

async function handleRegenerateRecap() {
  if (!activeDetail.value || loadingRecap.value) return
  await fetchStoryRecap(
    activeDetail.value.session.id,
    recapTargetNodeId.value ?? activeDetail.value.session.currentNodeId ?? null
  )
}

function handleOpenGraphFromRecap() {
  centerViewMode.value = 'graph'
}

async function handleRequestSuggestions() {
  if (!activeDetail.value || streaming.value || loadingSuggestions.value) return
  const sessionId = activeDetail.value.session.id
  const anchorNodeId = forkTargetNode.value?.id ?? activeDetail.value.session.currentNodeId ?? null
  loadingSuggestions.value = true
  try {
    const guarded = await modelSetupStore.runWithModelGuard(
      () =>
        generateChatSuggestionsApi(
          sessionId,
          anchorNodeId != null ? { targetNodeId: anchorNodeId } : {}
        ),
      {
        heading: '先配置一个可用模型',
        subtitle: '只需两步粘贴 API Key，校验通过后将立即为你构思 3 条回复建议。'
      }
    )
    if (!guarded.executed || !guarded.result) return
    if (activeSessionId.value === sessionId) {
      suggestions.value = guarded.result.suggestions || []
    }
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '生成灵感建议失败')
  } finally {
    loadingSuggestions.value = false
  }
}

function handleClearSuggestions() {
  suggestions.value = []
}

watch(centerViewMode, (mode) => {
  if (mode === 'graph' && activeSessionId.value) {
    refreshTreeQuietly(activeSessionId.value)
  }
})

watch(
  () => route.query.characterId,
  (val) => {
    const id = Number(val)
    if (Number.isFinite(id) && id > 0 && characters.value.length > 0) {
      initialCharacterId.value = id
      newSessionVisible.value = true
      router.replace({ path: '/chat', query: {} })
    }
  }
)

onMounted(() => {
  loadBootstrapData()
})

onBeforeUnmount(() => {
  if (streaming.value && activeDetail.value) {
    stopChatStreamApi(activeDetail.value.session.id, activeStreamId.value).catch(() => {})
    abortController?.abort()
  }
  clearStreamRefs()
})
</script>

<template>
  <div
    class="flex-1 h-full flex flex-col min-h-0 overflow-hidden"
    style="background: var(--tavern-bg-base)"
  >
    <!-- Mobile / Tablet Compact Segmented Panel Switcher (< xl) -->
    <div
      class="xl:hidden h-11 px-3 border-b flex items-center justify-center shrink-0"
      style="background: var(--tavern-bg-sidebar); border-color: var(--tavern-border-subtle)"
    >
      <div class="apple-segmented !p-[2px] !rounded-[9px]">
        <button
          type="button"
          class="apple-segmented-btn !px-3 !py-1 !text-[12px] !rounded-[7px]"
          :class="{ 'is-active': mobilePanel === 'left' }"
          @click="mobilePanel = mobilePanel === 'left' ? 'chat' : 'left'"
        >
          会话与世界观
        </button>
        <button
          type="button"
          class="apple-segmented-btn !px-3 !py-1 !text-[12px] !rounded-[7px]"
          :class="{ 'is-active': mobilePanel === 'chat' }"
          @click="mobilePanel = 'chat'"
        >
          {{ centerViewMode === 'graph' ? '剧情宇宙' : '对话流' }}
        </button>
        <button
          type="button"
          class="apple-segmented-btn !px-3 !py-1 !text-[12px] !rounded-[7px]"
          :class="{ 'is-active': mobilePanel === 'right' }"
          @click="mobilePanel = mobilePanel === 'right' ? 'chat' : 'right'"
        >
          角色状态
        </button>
      </div>
    </div>

    <!-- Seamless Apple Pro App Fixed 3-Column Midnight Theater (Hairline Separated) -->
    <div
      class="flex-1 min-h-0 grid grid-cols-1 xl:grid-cols-[248px_minmax(0,1fr)_288px] gap-0 overflow-hidden"
      data-testid="chat-workbench-grid"
    >
      <!-- Column 1: Minimal Left Sidebar (Sessions + Collapsible Mounted Worldbooks) -->
      <div
        class="h-full min-h-0 overflow-hidden xl:border-r"
        style="border-color: var(--tavern-border-subtle)"
        :class="mobilePanel === 'left' ? 'block' : 'hidden xl:block'"
      >
        <ChatLeftSidebar
          :sessions="sessions"
          :active-detail="activeDetail"
          :all-worldbooks="worldbooks"
          :loading-sessions="loadingSessions"
          :updating-session="updatingSession"
          :streaming="streaming"
          @create-new="openNewSessionDialog"
          @select-session="selectSession"
          @rename-session="handleRenameSession"
          @delete-session="handleDeleteSession"
          @mount-worldbook="handleMountWorldbook"
          @unmount-worldbook="handleUnmountWorldbook"
        />
      </div>

      <!-- Column 2: Center Frameless Theater Stream / Midnight Star-Map Graph -->
      <div
        class="h-full min-h-0 overflow-hidden"
        :class="mobilePanel === 'chat' ? 'block' : 'hidden xl:block'"
      >
        <ChatMessageStream
          v-model:center-view-mode="centerViewMode"
          :detail="activeDetail"
          :personas="personas"
          :tree-data="treeData"
          :loading-tree="loadingTree"
          :loading-detail="loadingDetail"
          :updating-session="updatingSession"
          :streaming="streaming"
          :stopping="stopping"
          :switching-branch="switchingBranch"
          :streaming-content="streamingContent"
          :pending-user-content="pendingUserContent"
          :fork-target-node="forkTargetNode"
          :suggestions="suggestions"
          :loading-suggestions="loadingSuggestions"
          @create-new="openNewSessionDialog"
          @rename-current="handleRenameCurrent"
          @change-persona="handleHotSwapPersona"
          @open-recap="handleOpenRecap"
          @request-suggestions="handleRequestSuggestions"
          @clear-suggestions="handleClearSuggestions"
          @send-message="handleSendMessage"
          @stop-generation="handleStopGeneration"
          @switch-sibling="handleSwitchSibling"
          @checkout-node="handleCheckoutFromGraph"
          @jump-to-stream="handleJumpToStream"
          @start-fork="handleStartFork"
          @cancel-fork="handleCancelFork"
          @regenerate-node="handleRegenerateNode"
          @edit-fork-node="handleOpenEditFork"
          @label-node="handleLabelNode"
          @delete-node="handleOpenDeleteBranch"
          @refresh-tree="refreshTreeQuietly()"
        />
      </div>

      <!-- Column 3: Right Solid 4-Layer Hairline Character & RPG Inspector -->
      <div
        class="h-full min-h-0 overflow-hidden xl:border-l"
        style="border-color: var(--tavern-border-subtle)"
        :class="mobilePanel === 'right' ? 'block' : 'hidden xl:block'"
      >
        <ChatRightSidebar
          :detail="activeDetail"
          :last-rpg-delta="lastRpgDelta"
          :streaming="streaming"
          @open-rpg-adjust="openRpgAdjustDialog"
        />
      </div>
    </div>

    <!-- New Session Modal (Preserves Persona Selection) -->
    <NewSessionDialog
      v-model:visible="newSessionVisible"
      :characters="characters"
      :personas="personas"
      :initial-character-id="initialCharacterId"
      :submitting="creatingSession"
      @submit="handleCreateSession"
    />

    <!-- Manual RPG State Adjustment Modal -->
    <RpgStateAdjustDialog
      v-model:visible="rpgAdjustVisible"
      :character="activeDetail?.character ?? null"
      :rpg-schema="activeDetail?.character?.rpgSchema ?? null"
      :snapshot="activeDetail?.activeRpgState ?? null"
      :submitting="savingRpgAdjust"
      @submit="handleSubmitRpgAdjust"
    />

    <!-- Edit & Fork Historical Message Modal -->
    <EditForkDialog
      v-model:visible="editForkVisible"
      :node="editForkTargetNode"
      :submitting="submittingEditFork"
      @submit="handleSubmitEditFork"
    />

    <!-- Cascade Delete Branch Confirmation Modal -->
    <DeleteBranchDialog
      v-model:visible="deleteBranchVisible"
      :node="deleteBranchTargetNode"
      :preview="deleteBranchPreview"
      :loading-preview="loadingDeletePreview"
      :deleting="deletingBranch"
      @confirm="handleConfirmDeleteBranch"
    />

    <!-- Structured Story Recap Sheet Modal -->
    <StoryRecapDialog
      v-model:visible="recapVisible"
      :recap="recapData"
      :loading="loadingRecap"
      :error="recapError"
      :character-name="activeDetail?.character?.name || activeDetail?.session.characterName"
      :session-title="activeDetail?.session.title"
      @regenerate="handleRegenerateRecap"
      @open-graph="handleOpenGraphFromRecap"
    />
  </div>
</template>
