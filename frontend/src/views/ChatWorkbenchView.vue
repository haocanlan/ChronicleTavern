<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox, ElNotification } from 'element-plus'
import { Operation, Reading } from '@element-plus/icons-vue'
import ChatLeftSidebar from '@/components/chat/ChatLeftSidebar.vue'
import ChatMessageStream from '@/components/chat/ChatMessageStream.vue'
import ChatRightSidebar from '@/components/chat/ChatRightSidebar.vue'
import NewSessionDialog from '@/components/chat/NewSessionDialog.vue'
import RpgStateAdjustDialog from '@/components/chat/RpgStateAdjustDialog.vue'
import {
  createChatSessionApi,
  deleteChatSessionApi,
  getChatSessionApi,
  listChatSessionsApi,
  stopChatStreamApi,
  streamChatMessageApi,
  toggleSessionWorldbookEntryApi,
  updateChatSessionApi,
  updateSessionRpgStateApi,
  updateSessionWorldbooksApi
} from '@/api/chat'
import { listCharactersApi } from '@/api/character'
import { listModelsApi } from '@/api/model'
import { listPersonasApi } from '@/api/persona'
import { listWorldbooksApi } from '@/api/worldbook'
import type { Persona } from '@/types/api'
import type { CharacterCardResponse } from '@/types/character'
import type {
  ChatMessageNode,
  ChatSessionDetail,
  ChatSessionSummary,
  CreateChatSessionPayload,
  MatchedWorldbookEntryInfo,
  RpgStateDelta,
  RpgUnlockedMilestone,
  UpdateRpgStatePayload
} from '@/types/chat'
import type { ModelConfigResponse } from '@/types/model'
import type { WorldbookResponse } from '@/types/worldbook'

const route = useRoute()
const router = useRouter()

// Reference data
const sessions = ref<ChatSessionSummary[]>([])
const activeDetail = ref<ChatSessionDetail | null>(null)
const characters = ref<CharacterCardResponse[]>([])
const personas = ref<Persona[]>([])
const models = ref<ModelConfigResponse[]>([])
const worldbooks = ref<WorldbookResponse[]>([])

// UI states
const loadingSessions = ref(false)
const loadingDetail = ref(false)
const updatingSession = ref(false)
const creatingSession = ref(false)
const newSessionVisible = ref(false)
const initialCharacterId = ref<number | null>(null)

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

// Last-turn context orchestration & RPG state telemetry
const lastMatchedEntries = ref<MatchedWorldbookEntryInfo[]>([])
const lastTrimmedHistoryCount = ref(0)
const lastEstimatedTokens = ref<number | null>(null)
const lastEffectiveBudget = ref<number | null>(null)
const lastRpgDelta = ref<RpgStateDelta | null>(null)
const highlightedItems = ref<string[]>([])
const rpgAdjustVisible = ref(false)
const savingRpgAdjust = ref(false)
let highlightItemsTimer: ReturnType<typeof setTimeout> | null = null

const activeSessionId = computed(() => activeDetail.value?.session.id ?? null)

function generateStreamId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID()
  }
  return `stream-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`
}

function resetTelemetry() {
  lastMatchedEntries.value = []
  lastTrimmedHistoryCount.value = 0
  lastEstimatedTokens.value = null
  lastEffectiveBudget.value = null
  lastRpgDelta.value = null
  highlightedItems.value = []
  if (highlightItemsTimer) {
    clearTimeout(highlightItemsTimer)
    highlightItemsTimer = null
  }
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

function flashAddedItems(addedItems: string[] | undefined) {
  if (!addedItems || addedItems.length === 0) return
  if (highlightItemsTimer) {
    clearTimeout(highlightItemsTimer)
  }
  highlightedItems.value = [...addedItems]
  highlightItemsTimer = setTimeout(() => {
    highlightedItems.value = []
    highlightItemsTimer = null
  }, 3200)
}

function notifyUnlockedMilestones(milestones: RpgUnlockedMilestone[] | undefined) {
  if (!milestones || milestones.length === 0) return
  for (const ms of milestones) {
    const modeHint = ms.triggerMode === 'ONCE' ? '永久解锁' : '动态触发'
    ElNotification({
      title: `🏆 里程碑解锁：${ms.milestoneTitle}`,
      message: `【${modeHint}】${ms.name} — 隐藏人设已激活，将在后续对话中自动生效。`,
      type: 'success',
      duration: 6500,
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

async function loadBootstrapData() {
  loadingSessions.value = true
  try {
    const [sessionList, charList, personaList, modelList, wbList] = await Promise.all([
      listChatSessionsApi(),
      listCharactersApi(),
      listPersonasApi(),
      listModelsApi(),
      listWorldbooksApi()
    ])
    sessions.value = sessionList
    characters.value = charList
    personas.value = personaList
    models.value = modelList
    worldbooks.value = wbList

    // Handle direct entry from Character Library or Workshop (?characterId=...)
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
  resetTelemetry()
  try {
    activeDetail.value = await getChatSessionApi(sessionId)
    syncLastRpgDeltaFromDetail(activeDetail.value)
    mobilePanel.value = 'chat'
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
    const created = await createChatSessionApi(payload)
    activeDetail.value = created
    resetTelemetry()
    syncLastRpgDeltaFromDetail(created)
    newSessionVisible.value = false
    mobilePanel.value = 'chat'
    ElMessage.success(`已开启「${created.session.title}」`)
    await refreshSessionsQuietly()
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
      resetTelemetry()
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

async function handleHotSwapModel(modelConfigId: number) {
  if (!activeDetail.value || !modelConfigId) return
  updatingSession.value = true
  try {
    activeDetail.value = await updateChatSessionApi(activeDetail.value.session.id, {
      modelConfigId
    })
    ElMessage.success('已切换会话模型，后续回复立即生效')
    await refreshSessionsQuietly()
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '切换模型失败')
  } finally {
    updatingSession.value = false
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
      personaId !== null ? '已切换玩家人设，后续回复立即生效' : '已取消绑定玩家人设，将使用账号昵称'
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
    ElMessage.success('已临时挂载世界书，将在后续上下文中生效')
    await refreshSessionsQuietly()
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '挂载世界书失败')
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
    ElMessage.success('已卸载该世界书')
    await refreshSessionsQuietly()
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '卸载世界书失败')
  } finally {
    updatingSession.value = false
  }
}

async function handleToggleWorldbookEntry(entryId: number, enabled: boolean) {
  if (!activeDetail.value) return
  updatingSession.value = true
  try {
    activeDetail.value = await toggleSessionWorldbookEntryApi(
      activeDetail.value.session.id,
      entryId,
      enabled
    )
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '更新词条开关失败')
  } finally {
    updatingSession.value = false
  }
}

async function handleSendMessage(content: string) {
  if (!activeDetail.value || streaming.value) return
  const sessionId = activeDetail.value.session.id
  const streamId = generateStreamId()

  streaming.value = true
  stopping.value = false
  streamingContent.value = ''
  pendingUserContent.value = content
  activeStreamId.value = streamId
  abortController = new AbortController()

  let doneHandled = false

  try {
    await streamChatMessageApi(
      sessionId,
      { content, streamId },
      {
        onStart: (evt) => {
          upsertMessageNode(evt.userNode)
          lastMatchedEntries.value = evt.matchedWorldbookEntries || []
          lastTrimmedHistoryCount.value = evt.trimmedHistoryCount || 0
          lastEstimatedTokens.value = evt.estimatedPromptTokens ?? null
          lastEffectiveBudget.value = evt.effectivePromptBudget ?? null
        },
        onToken: (delta) => {
          streamingContent.value += delta
        },
        onState: (evt) => {
          if (activeDetail.value && activeDetail.value.session.id === evt.sessionId) {
            activeDetail.value.activeRpgState = evt.snapshot
          }
          lastRpgDelta.value = evt.delta
          flashAddedItems(evt.delta?.addedItems)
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
          lastMatchedEntries.value = evt.matchedWorldbookEntries || lastMatchedEntries.value
          lastTrimmedHistoryCount.value = evt.trimmedHistoryCount ?? lastTrimmedHistoryCount.value
          lastEstimatedTokens.value = evt.estimatedPromptTokens ?? lastEstimatedTokens.value
          lastEffectiveBudget.value = evt.effectivePromptBudget ?? lastEffectiveBudget.value

          const wasInterrupted = evt.status === 'INTERRUPTED'
          clearStreamRefs()
          if (wasInterrupted) {
            ElMessage.info(
              evt.assistantNode
                ? '已停止生成并保留已输出的半段文本'
                : '已停止生成'
            )
          }
          refreshSessionsQuietly()
        },
        onError: (message, assistantNode) => {
          doneHandled = true
          if (assistantNode) {
            upsertMessageNode(assistantNode)
          }
          clearStreamRefs()
          ElMessage.error(message)
          refreshSessionsQuietly()
        }
      },
      abortController.signal
    )

    // Stream closed cleanly without explicit done frame (e.g. abrupt stop)
    if (!doneHandled && streaming.value) {
      clearStreamRefs()
      if (activeSessionId.value === sessionId) {
        activeDetail.value = await getChatSessionApi(sessionId)
      }
      refreshSessionsQuietly()
    }
  } catch (err) {
    const isAbortError = err instanceof DOMException && err.name === 'AbortError'
    clearStreamRefs()
    if (!isAbortError && !doneHandled) {
      ElMessage.error(err instanceof Error ? err.message : '流式对话请求失败')
    }
    // Sync persisted state from backend to guarantee partial interrupted text is displayed
    try {
      if (activeSessionId.value === sessionId) {
        activeDetail.value = await getChatSessionApi(sessionId)
      }
      await refreshSessionsQuietly()
    } catch {
      // ignore fallback reload failure
    }
  }
}

async function handleStopGeneration() {
  if (!activeDetail.value || !streaming.value || stopping.value) return
  const sessionId = activeDetail.value.session.id
  const streamId = activeStreamId.value
  stopping.value = true

  // Safety fallback abort if SSE doesn't close shortly after /stop
  stopFallbackTimer = setTimeout(() => {
    abortController?.abort()
  }, 1500)

  try {
    const res = await stopChatStreamApi(sessionId, streamId)
    if (res.assistantNode) {
      upsertMessageNode(res.assistantNode)
    }
  } catch {
    // Fallback to transport abort so server cancels immediately
    abortController?.abort()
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
    flashAddedItems(res.delta?.addedItems)
    notifyUnlockedMilestones(res.newlyUnlockedMilestones)
    rpgAdjustVisible.value = false
    ElMessage.success('当前节点 RPG 状态快照已更新')
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '保存 RPG 状态纠偏失败')
  } finally {
    savingRpgAdjust.value = false
  }
}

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
  if (highlightItemsTimer) {
    clearTimeout(highlightItemsTimer)
    highlightItemsTimer = null
  }
  if (streaming.value && activeDetail.value) {
    stopChatStreamApi(activeDetail.value.session.id, activeStreamId.value).catch(() => {})
    abortController?.abort()
  }
  clearStreamRefs()
})
</script>

<template>
  <div class="flex-1 h-full flex flex-col gap-3 min-h-0 overflow-hidden">
    <!-- Mobile / Tablet Panel Switcher (< xl) -->
    <div
      class="xl:hidden flex items-center justify-between gap-2 px-2 py-1.5 rounded-xl tavern-glass-soft shrink-0"
    >
      <el-button
        size="small"
        :type="mobilePanel === 'left' ? 'primary' : 'default'"
        :icon="Operation"
        @click="mobilePanel = mobilePanel === 'left' ? 'chat' : 'left'"
      >
        会话与世界书
      </el-button>
      <el-button
        size="small"
        :type="mobilePanel === 'chat' ? 'primary' : 'default'"
        @click="mobilePanel = 'chat'"
      >
        对话流
      </el-button>
      <el-button
        size="small"
        :type="mobilePanel === 'right' ? 'primary' : 'default'"
        :icon="Reading"
        @click="mobilePanel = mobilePanel === 'right' ? 'chat' : 'right'"
      >
        角色状态
      </el-button>
    </div>

    <!-- Three-Column Glassmorphic Workbench -->
    <div
      class="flex-1 min-h-0 grid grid-cols-1 xl:grid-cols-[300px_minmax(0,1fr)_295px] gap-3.5 overflow-hidden"
      data-testid="chat-workbench-grid"
    >
      <!-- Column 1: Left Sidebar -->
      <div
        class="h-full min-h-0 overflow-hidden"
        :class="mobilePanel === 'left' ? 'block' : 'hidden xl:block'"
      >
        <ChatLeftSidebar
          :sessions="sessions"
          :active-detail="activeDetail"
          :models="models"
          :personas="personas"
          :all-worldbooks="worldbooks"
          :last-matched-entries="lastMatchedEntries"
          :loading-sessions="loadingSessions"
          :updating-session="updatingSession"
          :streaming="streaming"
          @create-new="openNewSessionDialog"
          @select-session="selectSession"
          @rename-session="handleRenameSession"
          @delete-session="handleDeleteSession"
          @change-model="handleHotSwapModel"
          @change-persona="handleHotSwapPersona"
          @mount-worldbook="handleMountWorldbook"
          @unmount-worldbook="handleUnmountWorldbook"
          @toggle-entry="handleToggleWorldbookEntry"
        />
      </div>

      <!-- Column 2: Center Immersive Stream -->
      <div
        class="h-full min-h-0 overflow-hidden"
        :class="mobilePanel === 'chat' ? 'block' : 'hidden xl:block'"
      >
        <ChatMessageStream
          :detail="activeDetail"
          :loading-detail="loadingDetail"
          :streaming="streaming"
          :stopping="stopping"
          :streaming-content="streamingContent"
          :pending-user-content="pendingUserContent"
          :last-matched-entries="lastMatchedEntries"
          :last-trimmed-history-count="lastTrimmedHistoryCount"
          :last-estimated-tokens="lastEstimatedTokens"
          :last-effective-budget="lastEffectiveBudget"
          @create-new="openNewSessionDialog"
          @rename-current="handleRenameCurrent"
          @send-message="handleSendMessage"
          @stop-generation="handleStopGeneration"
        />
      </div>

      <!-- Column 3: Right Character Portrait & Basic Status -->
      <div
        class="h-full min-h-0 overflow-hidden"
        :class="mobilePanel === 'right' ? 'block' : 'hidden xl:block'"
      >
        <ChatRightSidebar
          :detail="activeDetail"
          :last-matched-entries="lastMatchedEntries"
          :last-trimmed-history-count="lastTrimmedHistoryCount"
          :last-estimated-tokens="lastEstimatedTokens"
          :last-effective-budget="lastEffectiveBudget"
          :last-rpg-delta="lastRpgDelta"
          :highlighted-items="highlightedItems"
          :streaming="streaming"
          @open-rpg-adjust="openRpgAdjustDialog"
        />
      </div>
    </div>

    <!-- New Session Modal -->
    <NewSessionDialog
      v-model:visible="newSessionVisible"
      :characters="characters"
      :personas="personas"
      :models="models"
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
  </div>
</template>
