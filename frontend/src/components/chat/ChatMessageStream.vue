<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import {
  ArrowDown,
  ArrowLeft,
  ArrowRight,
  ChatDotRound,
  Check,
  Close,
  Delete,
  Document,
  Edit,
  EditPen,
  MagicStick,
  Plus,
  PriceTag,
  Promotion,
  RefreshRight,
  Share,
  User,
  VideoPause
} from '@element-plus/icons-vue'
import MarkdownContent from './MarkdownContent.vue'
import StoryUniverseGraph from './StoryUniverseGraph.vue'
import { resolveMediaUrl } from '@/api/http'
import { useAuthStore } from '@/stores/auth'
import { getEmotionMeta, resolveCharacterPortraitUrl } from '@/utils/rpgEmotion'
import type { Persona } from '@/types/api'
import type {
  ChatMessageNode,
  ChatSessionDetail,
  ChatSuggestionItem,
  ChatTreeNode,
  ChatTreeResponse,
  RpgStateDelta
} from '@/types/chat'

const props = defineProps<{
  detail: ChatSessionDetail | null
  personas: Persona[]
  treeData: ChatTreeResponse | null
  loadingTree?: boolean
  centerViewMode: 'stream' | 'graph'
  loadingDetail?: boolean
  updatingSession?: boolean
  streaming: boolean
  stopping: boolean
  switchingBranch?: boolean
  streamingContent: string
  pendingUserContent: string
  forkTargetNode: ChatMessageNode | null
  suggestions: ChatSuggestionItem[]
  loadingSuggestions?: boolean
}>()

const emit = defineEmits<{
  (e: 'update:centerViewMode', mode: 'stream' | 'graph'): void
  (e: 'create-new'): void
  (e: 'rename-current'): void
  (e: 'change-persona', personaId: number | null): void
  (e: 'open-recap', targetNodeId?: number | null): void
  (e: 'request-suggestions'): void
  (e: 'clear-suggestions'): void
  (e: 'send-message', payload: { content: string; parentNodeId?: number | null; branchLabel?: string | null }): void
  (e: 'stop-generation'): void
  (e: 'switch-sibling', nodeId: number): void
  (e: 'checkout-node', nodeId: number): void
  (e: 'jump-to-stream', nodeId: number): void
  (e: 'start-fork', node: ChatMessageNode): void
  (e: 'cancel-fork'): void
  (e: 'regenerate-node', node: ChatMessageNode): void
  (e: 'edit-fork-node', node: ChatMessageNode): void
  (e: 'label-node', node: ChatMessageNode): void
  (e: 'delete-node', node: ChatMessageNode): void
  (e: 'refresh-tree'): void
}>()

const router = useRouter()
const authStore = useAuthStore()

const draftInput = ref('')
const forkBranchLabel = ref('')
const personaPopoverOpen = ref(false)
const dismissedEndingNodeIds = ref<number[]>([])
const composerInputRef = ref<HTMLTextAreaElement | null>(null)
const scrollContainerRef = ref<HTMLElement | null>(null)
const userPinnedToBottom = ref(true)

const characterName = computed(
  () => props.detail?.character?.name || props.detail?.session.characterName || '角色'
)
const characterAvatar = computed(
  () =>
    resolveCharacterPortraitUrl(
      props.detail?.character,
      props.detail?.session.characterAvatarUrl
    )
)

const activePersonaId = computed(() => props.detail?.persona?.id ?? null)

const playerName = computed(
  () =>
    props.detail?.persona?.name ||
    authStore.user?.nickname ||
    authStore.user?.username ||
    '旅人'
)
const playerAvatar = computed(
  () => props.detail?.persona?.avatarUrl || authStore.user?.avatarUrl || null
)

const displayedMessages = computed<ChatMessageNode[]>(() => props.detail?.messages || [])

const activeEndingNode = computed<ChatMessageNode | null>(() => {
  if (props.streaming || displayedMessages.value.length === 0) return null
  const last = displayedMessages.value[displayedMessages.value.length - 1]
  if (!last || last.role !== 'ASSISTANT' || !last.endingReached) return null
  if (dismissedEndingNodeIds.value.includes(last.id)) return null
  return last
})

const showOptimisticUserBubble = computed(() => {
  if (!props.streaming || !props.pendingUserContent) return false
  const list = displayedMessages.value
  const last = list[list.length - 1]
  if (last && last.role === 'USER' && last.content === props.pendingUserContent) {
    return false
  }
  return true
})

function handleScroll() {
  const el = scrollContainerRef.value
  if (!el) return
  const distanceFromBottom = el.scrollHeight - el.scrollTop - el.clientHeight
  userPinnedToBottom.value = distanceFromBottom < 80
}

function scrollToBottom(force = false) {
  nextTick(() => {
    const el = scrollContainerRef.value
    if (!el) return
    if (force || userPinnedToBottom.value) {
      el.scrollTop = el.scrollHeight
    }
  })
}

watch(
  () => props.detail?.session.id,
  () => {
    userPinnedToBottom.value = true
    forkBranchLabel.value = ''
    dismissedEndingNodeIds.value = []
    scrollToBottom(true)
  }
)

watch(
  () => props.detail?.session.currentNodeId,
  () => {
    // Re-reveal ending card if user explicitly checks out an ending node again
    dismissedEndingNodeIds.value = []
  }
)

watch(
  () => props.forkTargetNode?.id,
  (id) => {
    if (id) {
      forkBranchLabel.value = ''
      nextTick(() => {
        composerInputRef.value?.focus()
      })
    }
  }
)

watch(
  () => [displayedMessages.value.length, props.streamingContent, props.streaming],
  () => {
    if (props.centerViewMode === 'stream') {
      scrollToBottom(false)
    }
  }
)

watch(
  () => props.centerViewMode,
  (mode) => {
    if (mode === 'stream') {
      scrollToBottom(true)
    }
  }
)

function handleSelectPersona(personaId: number | null) {
  personaPopoverOpen.value = false
  if (props.updatingSession || props.streaming) return
  if (activePersonaId.value === personaId) return
  emit('change-persona', personaId)
}

function goManagePersonas() {
  personaPopoverOpen.value = false
  router.push({ path: '/settings', query: { tab: 'personas' } })
}

function handleSend() {
  const trimmed = draftInput.value.trim()
  if (!trimmed || props.streaming || !props.detail) return
  const parentNodeId = props.forkTargetNode ? props.forkTargetNode.id : null
  const label =
    props.forkTargetNode && forkBranchLabel.value.trim() ? forkBranchLabel.value.trim() : null
  draftInput.value = ''
  forkBranchLabel.value = ''
  userPinnedToBottom.value = true
  emit('send-message', { content: trimmed, parentNodeId, branchLabel: label })
  scrollToBottom(true)
}

function handleKeydown(event: KeyboardEvent) {
  if (event.key === 'Enter' && !event.shiftKey && !event.isComposing) {
    event.preventDefault()
    handleSend()
  }
}

function handleSwitchSibling(msg: ChatMessageNode, direction: -1 | 1) {
  if (props.streaming || props.switchingBranch) return
  const ids = msg.siblingIds || []
  if (ids.length <= 1) return
  const currentIdx = ids.indexOf(msg.id)
  if (currentIdx < 0) return
  const nextIdx = currentIdx + direction
  if (nextIdx < 0 || nextIdx >= ids.length) return
  emit('switch-sibling', ids[nextIdx])
}

function handleTreeNodeAction(
  action: 'fork' | 'regen' | 'edit' | 'label' | 'delete',
  node: ChatTreeNode
) {
  if (action === 'fork') emit('start-fork', node)
  else if (action === 'regen') emit('regenerate-node', node)
  else if (action === 'edit') emit('edit-fork-node', node)
  else if (action === 'label') emit('label-node', node)
  else if (action === 'delete') emit('delete-node', node)
}

function formatMessageTime(raw: string | null | undefined): string {
  if (!raw) return ''
  const parts = raw.split(' ')
  return parts.length === 2 ? parts[1].slice(0, 5) : raw
}

function hasVisibleDeltaContent(delta: RpgStateDelta | null | undefined): boolean {
  if (!delta) return false
  if (delta.degraded) return true
  if (!delta.applied) return false
  return (
    (delta.statChanges && delta.statChanges.length > 0) ||
    (delta.newlyUnlockedMilestones && delta.newlyUnlockedMilestones.length > 0) ||
    Boolean(delta.emotion && delta.previousEmotion && delta.emotion !== delta.previousEmotion) ||
    delta.source === 'MANUAL'
  )
}

function handleContinueAfterEnding(nodeId: number) {
  if (!dismissedEndingNodeIds.value.includes(nodeId)) {
    dismissedEndingNodeIds.value = [...dismissedEndingNodeIds.value, nodeId]
  }
  nextTick(() => {
    composerInputRef.value?.focus()
  })
}

function handleFillSuggestion(item: ChatSuggestionItem) {
  draftInput.value = item.text
  emit('clear-suggestions')
  nextTick(() => {
    composerInputRef.value?.focus()
  })
}

function handleSendSuggestion(item: ChatSuggestionItem) {
  if (props.streaming || !props.detail) return
  draftInput.value = item.text
  emit('clear-suggestions')
  handleSend()
}

function suggestionToneColor(tone: string): string {
  if (tone === 'advance') return 'var(--tavern-accent)'
  if (tone === 'gentle') return 'var(--tavern-positive)'
  if (tone === 'twist') return 'var(--tavern-ember)'
  return 'var(--tavern-accent)'
}

function formatStatDeltaValue(val: number): string {
  return val > 0 ? `+${val}` : `${val}`
}
</script>

<template>
  <section
    class="relative flex flex-col h-full min-h-0 overflow-hidden atlas-canvas"
    style="background-color: var(--tavern-bg-base)"
    data-testid="chat-message-stream"
  >
    <!-- Empty State When No Session Selected -->
    <div
      v-if="!detail && !loadingDetail"
      class="flex-1 flex flex-col items-center justify-center px-6 text-center space-y-5"
    >
      <div
        class="w-12 h-12 rounded-full border flex items-center justify-center"
        style="
          background: var(--tavern-accent-soft);
          border-color: var(--tavern-accent-border);
          color: var(--tavern-accent);
        "
      >
        <el-icon :size="22"><ChatDotRound /></el-icon>
      </div>
      <div class="space-y-2 max-w-md">
        <h2
          class="atlas-display text-[24px] font-bold tracking-[0.01em] m-0"
          style="color: var(--tavern-accent)"
        >
          欢迎步入星图剧场
        </h2>
        <p class="text-[14px] leading-relaxed m-0" style="color: var(--tavern-text-secondary)">
          挑选一段短剧本开始沉浸互动，随时切换玩家人设，或在平行宇宙星图中探索不同结局线。
        </p>
      </div>
      <el-button type="primary" :icon="Plus" @click="emit('create-new')">
        开启新对话
      </el-button>
    </div>

    <div
      v-else-if="loadingDetail && !detail"
      class="flex-1 flex items-center justify-center text-sm"
      style="color: var(--tavern-text-muted)"
    >
      正在展开剧情幕布...
    </div>

    <template v-else-if="detail">
      <!-- 48px Ultra-Thin Floating Frosted-Glass Top Bar -->
      <header
        class="absolute top-0 inset-x-0 z-20 h-12 px-4 grid grid-cols-[minmax(0,1fr)_auto_minmax(0,1fr)] items-center gap-3 tavern-floating-glass !border-x-0 !border-t-0"
        data-testid="chat-top-bar"
      >
        <!-- Left: Session Title with Lightweight Rename -->
        <div class="group/title flex items-center gap-1.5 min-w-0">
          <h2
            class="atlas-display text-[14.5px] font-bold tracking-[0.01em] m-0 truncate"
            style="color: var(--tavern-text-primary)"
            data-testid="active-session-title"
          >
            {{ detail.session.title }}
          </h2>
          <button
            type="button"
            class="w-6 h-6 rounded-[4px] bg-transparent border-0 flex items-center justify-center cursor-pointer opacity-0 group-hover/title:opacity-100 focus:opacity-100 transition-opacity hover:bg-[var(--tavern-bg-hover)] shrink-0"
            style="color: var(--tavern-text-muted)"
            title="重命名会话"
            @click="emit('rename-current')"
          >
            <el-icon :size="12"><Edit /></el-icon>
          </button>
        </div>

        <!-- Center: Star Atlas Segmented Switch (对话流 | 剧情宇宙) -->
        <div class="apple-segmented !p-[2px] !rounded-[6px]">
          <button
            type="button"
            class="apple-segmented-btn !px-3.5 !py-[4px] !text-[12.5px] !rounded-[4px]"
            :class="{ 'is-active': centerViewMode === 'stream' }"
            data-testid="toggle-view-stream"
            @click="emit('update:centerViewMode', 'stream')"
          >
            对话流
          </button>
          <button
            type="button"
            class="apple-segmented-btn !px-3.5 !py-[4px] !text-[12.5px] !rounded-[4px] inline-flex items-center gap-1.5"
            :class="{ 'is-active': centerViewMode === 'graph' }"
            data-testid="toggle-view-graph"
            @click="emit('update:centerViewMode', 'graph')"
          >
            <span>剧情宇宙</span>
            <span
              v-if="treeData && treeData.branchCount > 1"
              class="atlas-mono text-[10.5px] font-semibold"
              style="color: var(--tavern-ember)"
            >
              {{ treeData.branchCount }}
            </span>
          </button>
        </div>

        <!-- Right: Permanent Lightweight Story Recap + Switch Player Persona -->
        <div class="flex items-center justify-end gap-2 min-w-0">
          <button
            type="button"
            class="h-7.5 px-2.5 rounded-[6px] border inline-flex items-center gap-1.5 cursor-pointer transition-colors hover:bg-[var(--tavern-bg-hover)] disabled:opacity-45 shrink-0"
            style="
              background: var(--tavern-bg-elevated);
              border-color: var(--tavern-border-subtle);
              color: var(--tavern-text-primary);
            "
            :disabled="streaming"
            title="生成或查看本局剧情小结"
            data-testid="open-recap-btn"
            @click="emit('open-recap', detail.session.currentNodeId)"
          >
            <el-icon :size="12" style="color: var(--tavern-accent)"><Document /></el-icon>
            <span class="text-[12px] font-medium hidden sm:inline">本局小结</span>
          </button>

          <el-popover
            v-model:visible="personaPopoverOpen"
            placement="bottom-end"
            :width="236"
            trigger="click"
            :offset="8"
          >
            <template #reference>
              <button
                type="button"
                class="h-7.5 max-w-[180px] pl-1.5 pr-2.5 rounded-full border inline-flex items-center gap-1.5 cursor-pointer transition-colors hover:bg-[var(--tavern-bg-hover)] disabled:opacity-45"
                style="
                  background: var(--tavern-bg-pill);
                  border-color: var(--tavern-border-subtle);
                  color: var(--tavern-text-primary);
                "
                :disabled="updatingSession || streaming"
                title="切换当前玩家人设"
                data-testid="persona-switcher-pill"
              >
                <span
                  class="w-5 h-5 rounded-full overflow-hidden shrink-0 flex items-center justify-center text-[10px] font-semibold"
                  style="background: var(--tavern-accent-soft); color: var(--tavern-accent)"
                >
                  <img
                    v-if="playerAvatar"
                    :src="resolveMediaUrl(playerAvatar)"
                    :alt="playerName"
                    class="w-full h-full object-cover"
                  />
                  <el-icon v-else :size="11"><User /></el-icon>
                </span>
                <span class="text-[12px] font-medium truncate">{{ playerName }}</span>
                <el-icon :size="10" class="shrink-0" style="color: var(--tavern-text-muted)">
                  <ArrowDown />
                </el-icon>
              </button>
            </template>

            <div class="py-1 space-y-1">
              <div
                class="px-2.5 py-1.5 text-[11px] font-semibold border-b"
                style="border-color: var(--tavern-border-subtle); color: var(--tavern-text-muted)"
              >
                切换玩家人设
              </div>

              <div class="max-h-56 overflow-y-auto space-y-0.5 py-0.5">
                <button
                  type="button"
                  class="w-full px-2.5 py-1.5 rounded-lg border-0 bg-transparent flex items-center justify-between gap-2 text-left cursor-pointer transition-colors hover:bg-[var(--tavern-bg-hover)]"
                  data-testid="persona-option-none"
                  @click="handleSelectPersona(null)"
                >
                  <div class="min-w-0">
                    <div
                      class="text-[12.5px] font-medium truncate"
                      style="color: var(--tavern-text-primary)"
                    >
                      {{ authStore.user?.nickname || authStore.user?.username || '默认旅人' }}
                    </div>
                    <div class="text-[11px]" style="color: var(--tavern-text-muted)">
                      使用账号昵称
                    </div>
                  </div>
                  <el-icon
                    v-if="activePersonaId === null"
                    :size="13"
                    style="color: var(--tavern-accent)"
                  >
                    <Check />
                  </el-icon>
                </button>

                <button
                  v-for="persona in personas"
                  :key="persona.id"
                  type="button"
                  class="w-full px-2.5 py-1.5 rounded-lg border-0 bg-transparent flex items-center justify-between gap-2 text-left cursor-pointer transition-colors hover:bg-[var(--tavern-bg-hover)]"
                  :data-testid="`persona-option-${persona.id}`"
                  @click="handleSelectPersona(persona.id)"
                >
                  <div class="min-w-0">
                    <div
                      class="text-[12.5px] font-medium truncate"
                      style="color: var(--tavern-text-primary)"
                    >
                      {{ persona.name }}
                      <span
                        v-if="persona.isDefault"
                        class="text-[10.5px] ml-1"
                        style="color: var(--tavern-accent)"
                      >
                        默认
                      </span>
                    </div>
                    <div
                      v-if="persona.description"
                      class="text-[11px] truncate"
                      style="color: var(--tavern-text-muted)"
                    >
                      {{ persona.description }}
                    </div>
                  </div>
                  <el-icon
                    v-if="activePersonaId === persona.id"
                    :size="13"
                    class="shrink-0"
                    style="color: var(--tavern-accent)"
                  >
                    <Check />
                  </el-icon>
                </button>
              </div>

              <div class="pt-1 border-t" style="border-color: var(--tavern-border-subtle)">
                <button
                  type="button"
                  class="w-full px-2.5 py-1.5 rounded-[6px] border-0 bg-transparent flex items-center justify-between text-left text-[12px] font-medium cursor-pointer transition-colors hover:bg-[var(--tavern-bg-hover)]"
                  style="color: var(--tavern-accent)"
                  @click="goManagePersonas"
                >
                  <span>前往设置管理人设</span>
                  <el-icon :size="12"><ArrowRight /></el-icon>
                </button>
              </div>
            </div>
          </el-popover>
        </div>
      </header>

      <!-- Vue Flow Midnight Star-Map Parallel Universe View -->
      <StoryUniverseGraph
        v-if="centerViewMode === 'graph'"
        :tree="treeData"
        :loading="loadingTree"
        :character-name="characterName"
        :player-name="playerName"
        :rpg-schema="detail.character?.rpgSchema ?? null"
        :streaming="streaming"
        :switching="switchingBranch"
        @checkout-node="emit('checkout-node', $event)"
        @jump-to-stream="emit('jump-to-stream', $event)"
        @fork-node="handleTreeNodeAction('fork', $event)"
        @regenerate-node="handleTreeNodeAction('regen', $event)"
        @edit-fork-node="handleTreeNodeAction('edit', $event)"
        @label-node="handleTreeNodeAction('label', $event)"
        @delete-node="handleTreeNodeAction('delete', $event)"
        @open-recap="emit('open-recap', $event)"
        @refresh="emit('refresh-tree')"
      />

      <!-- Immersive 65ch Frameless Theater Reading Stream -->
      <template v-else>
        <div
          ref="scrollContainerRef"
          class="flex-1 overflow-y-auto overscroll-contain pt-17 pb-6 px-5 sm:px-8 min-h-0"
          @scroll="handleScroll"
        >
          <div class="max-w-[65ch] mx-auto w-full space-y-7">
            <article
              v-for="(msg, index) in displayedMessages"
              :key="msg.id"
              class="group"
              :data-testid="`chat-message-${msg.role.toLowerCase()}-${index}`"
              :data-node-id="msg.id"
            >
              <!-- PLAYER MESSAGE: Right-aligned composed solid rounded bubble -->
              <div v-if="msg.role === 'USER'" class="flex flex-col items-end">
                <div
                  class="flex items-center gap-2 mb-1.5 px-1 text-[11.5px]"
                  style="color: var(--tavern-text-muted)"
                >
                  <span
                    v-if="msg.branchLabel"
                    class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[10.5px] font-medium"
                    style="background: var(--tavern-accent-soft); color: var(--tavern-accent)"
                    data-testid="message-branch-label"
                  >
                    <el-icon :size="10"><PriceTag /></el-icon>
                    {{ msg.branchLabel }}
                  </span>
                  <span class="tabular-nums">{{ formatMessageTime(msg.createdAt) }}</span>
                </div>

                <div
                  class="max-w-[84%] rounded-[8px] rounded-tr-[2px] px-4 py-2.5 border transition-colors"
                  :style="{
                    background: 'var(--tavern-bg-elevated)',
                    borderColor:
                      forkTargetNode?.id === msg.id
                        ? 'var(--tavern-accent)'
                        : 'var(--tavern-border)'
                  }"
                >
                  <MarkdownContent :content="msg.content" />
                </div>

                <!-- Sibling Switcher + Hover Frosted Action Micro-Capsule -->
                <div class="mt-1.5 flex items-center justify-end gap-2 min-h-[26px]">
                  <div
                    class="tavern-floating-glass rounded-full px-1 py-0.5 flex items-center gap-0.5 opacity-0 pointer-events-none group-hover:opacity-100 group-hover:pointer-events-auto group-focus-within:opacity-100 group-focus-within:pointer-events-auto transition-opacity duration-180"
                  >
                    <button
                      type="button"
                      class="theater-action-btn"
                      :disabled="streaming || switchingBranch"
                      title="从此节点分叉"
                      data-testid="node-fork-btn"
                      @click="emit('start-fork', msg)"
                    >
                      <el-icon :size="11"><Share /></el-icon>
                      <span>分叉</span>
                    </button>
                    <button
                      v-if="msg.parentId !== null"
                      type="button"
                      class="theater-action-btn"
                      :disabled="streaming || switchingBranch"
                      title="编辑并创建平行分支"
                      data-testid="node-edit-fork-btn"
                      @click="emit('edit-fork-node', msg)"
                    >
                      <el-icon :size="11"><EditPen /></el-icon>
                      <span>编辑分叉</span>
                    </button>
                    <button
                      type="button"
                      class="theater-action-btn"
                      :disabled="streaming || switchingBranch"
                      title="命名分支"
                      data-testid="node-label-btn"
                      @click="emit('label-node', msg)"
                    >
                      <el-icon :size="11"><PriceTag /></el-icon>
                      <span>命名</span>
                    </button>
                    <button
                      v-if="msg.parentId !== null"
                      type="button"
                      class="theater-action-btn theater-action-btn--danger"
                      :disabled="streaming || switchingBranch"
                      title="删除此分支子树"
                      data-testid="node-delete-btn"
                      @click="emit('delete-node', msg)"
                    >
                      <el-icon :size="11"><Delete /></el-icon>
                    </button>
                  </div>

                  <div
                    v-if="msg.siblingCount > 1"
                    class="inline-flex items-center gap-0.5 px-1 py-0.5 rounded-full border text-[11px] font-medium tabular-nums"
                    style="
                      background: var(--tavern-bg-elevated);
                      border-color: var(--tavern-border-subtle);
                      color: var(--tavern-text-secondary);
                    "
                    data-testid="sibling-switcher"
                  >
                    <button
                      type="button"
                      class="w-4.5 h-4.5 rounded-full flex items-center justify-center bg-transparent border-0 cursor-pointer disabled:opacity-30 disabled:cursor-not-allowed hover:bg-[var(--tavern-bg-hover)]"
                      style="color: inherit"
                      :disabled="streaming || switchingBranch || msg.siblingIndex <= 1"
                      title="上一平行分支"
                      data-testid="sibling-prev-btn"
                      @click="handleSwitchSibling(msg, -1)"
                    >
                      <el-icon :size="10"><ArrowLeft /></el-icon>
                    </button>
                    <span class="px-1" data-testid="sibling-counter">
                      {{ msg.siblingIndex }}/{{ msg.siblingCount }}
                    </span>
                    <button
                      type="button"
                      class="w-4.5 h-4.5 rounded-full flex items-center justify-center bg-transparent border-0 cursor-pointer disabled:opacity-30 disabled:cursor-not-allowed hover:bg-[var(--tavern-bg-hover)]"
                      style="color: inherit"
                      :disabled="streaming || switchingBranch || msg.siblingIndex >= msg.siblingCount"
                      title="下一平行分支"
                      data-testid="sibling-next-btn"
                      @click="handleSwitchSibling(msg, 1)"
                    >
                      <el-icon :size="10"><ArrowRight /></el-icon>
                    </button>
                  </div>
                </div>
              </div>

              <!-- AI CHARACTER MESSAGE: Frameless Theater Script Flow -->
              <div
                v-else
                class="space-y-2 transition-colors rounded-xl"
                :style="
                  forkTargetNode?.id === msg.id
                    ? {
                        padding: '10px 14px',
                        background: 'var(--tavern-accent-soft)'
                      }
                    : undefined
                "
              >
                <!-- Speaker Micro-Header -->
                <div class="flex items-center gap-2 flex-wrap">
                  <div
                    class="w-6 h-6 rounded-full overflow-hidden shrink-0 flex items-center justify-center border"
                    style="
                      border-color: var(--tavern-border-subtle);
                      background: var(--tavern-bg-elevated);
                    "
                  >
                    <img
                      v-if="characterAvatar"
                      :src="resolveMediaUrl(characterAvatar)"
                      :alt="characterName"
                      class="w-full h-full object-cover"
                    />
                    <span v-else class="text-[11px] font-semibold" style="color: var(--tavern-accent)">
                      {{ characterName.slice(0, 1) }}
                    </span>
                  </div>

                  <span
                    class="atlas-display text-[14px] font-bold tracking-[0.01em]"
                    style="color: var(--tavern-accent)"
                  >
                    {{ characterName }}
                  </span>

                  <span
                    v-if="msg.parentId === null"
                    class="atlas-mono text-[10.5px] px-1.5 py-0.5 rounded-[4px] border"
                    style="
                      background: var(--tavern-accent-soft);
                      border-color: var(--tavern-accent-border);
                      color: var(--tavern-accent);
                    "
                  >
                    开场白
                  </span>

                  <span
                    v-if="msg.branchLabel"
                    class="inline-flex items-center gap-1 px-2 py-0.5 rounded-[4px] text-[10.5px] font-medium"
                    style="background: var(--tavern-accent-soft); color: var(--tavern-accent)"
                    data-testid="message-branch-label"
                  >
                    <el-icon :size="10"><PriceTag /></el-icon>
                    {{ msg.branchLabel }}
                  </span>

                  <span
                    v-if="msg.endingReached"
                    class="inline-flex items-center gap-1 px-2 py-0.5 rounded-[4px] text-[10.5px] font-semibold border"
                    style="
                      background: var(--tavern-accent-soft);
                      color: var(--tavern-accent);
                      border-color: var(--tavern-accent-border);
                    "
                    data-testid="message-ending-badge"
                  >
                    <svg viewBox="0 0 16 16" class="w-3 h-3 shrink-0" fill="currentColor" aria-hidden="true">
                      <path d="M8 1l1.7 4.7L14.5 7.5 9.7 9.3 8 14l-1.7-4.7-4.8-1.8 4.8-1.8L8 1z" />
                    </svg>
                    <span>结局</span>
                    <span v-if="msg.endingTitle">· {{ msg.endingTitle }}</span>
                  </span>

                  <span
                    v-if="msg.status === 'INTERRUPTED'"
                    class="text-[11px]"
                    style="color: var(--tavern-text-muted)"
                    data-testid="message-interrupted-badge"
                  >
                    · 已中断
                  </span>

                  <span
                    class="atlas-mono text-[11px] ml-auto"
                    style="color: var(--tavern-text-muted)"
                  >
                    T{{ String(index + 1).padStart(2, '0') }} · {{ formatMessageTime(msg.createdAt) }}
                  </span>
                </div>

                <!-- Frameless Script Body -->
                <div class="pl-0">
                  <MarkdownContent :content="msg.content" />
                </div>

                <!-- Single-Line Subtle Inline RPG Delta Micro-Text -->
                <div
                  v-if="hasVisibleDeltaContent(msg.rpgStateDelta)"
                  class="flex flex-wrap items-center gap-x-3 gap-y-1 text-[12px] tabular-nums pt-0.5"
                  style="color: var(--tavern-text-muted)"
                  data-testid="message-rpg-delta-badges"
                >
                  <span v-if="msg.rpgStateDelta?.degraded">
                    状态沿用上回合
                  </span>

                  <template v-else-if="msg.rpgStateDelta?.applied">
                    <span v-if="msg.rpgStateDelta.source === 'MANUAL'">
                      手动微调
                    </span>

                    <span
                      v-for="sc in msg.rpgStateDelta.statChanges || []"
                      :key="sc.key"
                      class="font-medium"
                      :style="{
                        color:
                          sc.actualDelta >= 0
                            ? 'var(--tavern-positive)'
                            : 'var(--tavern-negative)'
                      }"
                      :title="`${sc.label}: ${sc.before} → ${sc.after}`"
                    >
                      {{ sc.label }} {{ formatStatDeltaValue(sc.actualDelta) }}
                      <span class="font-normal opacity-75">({{ sc.after }})</span>
                    </span>

                    <span
                      v-if="
                        msg.rpgStateDelta.emotion &&
                        msg.rpgStateDelta.emotion !== msg.rpgStateDelta.previousEmotion
                      "
                      class="inline-flex items-center gap-1.5"
                      style="color: var(--tavern-text-secondary)"
                    >
                      <span
                        class="w-1.5 h-1.5 rounded-full"
                        :style="{ background: getEmotionMeta(msg.rpgStateDelta.emotion).color }"
                      />
                      <span>{{ getEmotionMeta(msg.rpgStateDelta.emotion).label }}</span>
                    </span>

                    <span
                      v-for="ms in msg.rpgStateDelta.newlyUnlockedMilestones || []"
                      :key="`ms-${ms.ruleId}`"
                      class="inline-flex items-center gap-1 font-semibold"
                      style="color: var(--tavern-accent)"
                      data-testid="inline-milestone-badge"
                    >
                      <svg viewBox="0 0 16 16" class="w-3 h-3 shrink-0" fill="currentColor" aria-hidden="true">
                        <path d="M8 1l1.7 4.7L14.5 7.5 9.7 9.3 8 14l-1.7-4.7-4.8-1.8 4.8-1.8L8 1z" />
                      </svg>
                      <span>解锁里程碑「{{ ms.milestoneTitle }}」</span>
                    </span>
                  </template>
                </div>

                <!-- Sibling Switcher + Hover Frosted Action Micro-Capsule -->
                <div class="flex items-center gap-2 min-h-[26px] pt-0.5">
                  <div
                    v-if="msg.siblingCount > 1"
                    class="inline-flex items-center gap-0.5 px-1 py-0.5 rounded-full border text-[11px] font-medium tabular-nums"
                    style="
                      background: var(--tavern-bg-elevated);
                      border-color: var(--tavern-border-subtle);
                      color: var(--tavern-text-secondary);
                    "
                    data-testid="sibling-switcher"
                  >
                    <button
                      type="button"
                      class="w-4.5 h-4.5 rounded-full flex items-center justify-center bg-transparent border-0 cursor-pointer disabled:opacity-30 disabled:cursor-not-allowed hover:bg-[var(--tavern-bg-hover)]"
                      style="color: inherit"
                      :disabled="streaming || switchingBranch || msg.siblingIndex <= 1"
                      title="上一平行分支"
                      data-testid="sibling-prev-btn"
                      @click="handleSwitchSibling(msg, -1)"
                    >
                      <el-icon :size="10"><ArrowLeft /></el-icon>
                    </button>
                    <span class="px-1" data-testid="sibling-counter">
                      {{ msg.siblingIndex }}/{{ msg.siblingCount }}
                    </span>
                    <button
                      type="button"
                      class="w-4.5 h-4.5 rounded-full flex items-center justify-center bg-transparent border-0 cursor-pointer disabled:opacity-30 disabled:cursor-not-allowed hover:bg-[var(--tavern-bg-hover)]"
                      style="color: inherit"
                      :disabled="streaming || switchingBranch || msg.siblingIndex >= msg.siblingCount"
                      title="下一平行分支"
                      data-testid="sibling-next-btn"
                      @click="handleSwitchSibling(msg, 1)"
                    >
                      <el-icon :size="10"><ArrowRight /></el-icon>
                    </button>
                  </div>

                  <div
                    class="tavern-floating-glass rounded-full px-1 py-0.5 flex items-center gap-0.5 opacity-0 pointer-events-none group-hover:opacity-100 group-hover:pointer-events-auto group-focus-within:opacity-100 group-focus-within:pointer-events-auto transition-opacity duration-180"
                  >
                    <button
                      type="button"
                      class="theater-action-btn"
                      :disabled="streaming || switchingBranch"
                      title="从此节点分叉"
                      data-testid="node-fork-btn"
                      @click="emit('start-fork', msg)"
                    >
                      <el-icon :size="11"><Share /></el-icon>
                      <span>分叉</span>
                    </button>
                    <button
                      v-if="msg.parentId !== null"
                      type="button"
                      class="theater-action-btn"
                      :disabled="streaming || switchingBranch"
                      title="非破坏性重新生成"
                      data-testid="node-regenerate-btn"
                      @click="emit('regenerate-node', msg)"
                    >
                      <el-icon :size="11"><RefreshRight /></el-icon>
                      <span>重生成</span>
                    </button>
                    <button
                      v-if="msg.parentId !== null"
                      type="button"
                      class="theater-action-btn"
                      :disabled="streaming || switchingBranch"
                      title="编辑并创建平行分支"
                      data-testid="node-edit-fork-btn"
                      @click="emit('edit-fork-node', msg)"
                    >
                      <el-icon :size="11"><EditPen /></el-icon>
                      <span>编辑分叉</span>
                    </button>
                    <button
                      type="button"
                      class="theater-action-btn"
                      :disabled="streaming || switchingBranch"
                      title="命名分支"
                      data-testid="node-label-btn"
                      @click="emit('label-node', msg)"
                    >
                      <el-icon :size="11"><PriceTag /></el-icon>
                      <span>命名</span>
                    </button>
                    <button
                      v-if="msg.parentId !== null"
                      type="button"
                      class="theater-action-btn theater-action-btn--danger"
                      :disabled="streaming || switchingBranch"
                      title="删除此分支子树"
                      data-testid="node-delete-btn"
                      @click="emit('delete-node', msg)"
                    >
                      <el-icon :size="11"><Delete /></el-icon>
                    </button>
                  </div>
                </div>
              </div>
            </article>

            <!-- Optimistic User Bubble before `start` arrives -->
            <div v-if="showOptimisticUserBubble" class="flex flex-col items-end">
              <div class="text-[11px] mb-1.5 px-1" style="color: var(--tavern-text-muted)">
                发送中
              </div>
              <div
                class="max-w-[84%] rounded-[8px] rounded-tr-[2px] px-4 py-2.5 border"
                style="
                  background: var(--tavern-bg-elevated);
                  border-color: var(--tavern-border);
                "
              >
                <MarkdownContent :content="pendingUserContent" />
              </div>
            </div>

            <!-- Live Streaming Frameless Assistant Output -->
            <div
              v-if="streaming"
              class="space-y-2"
              data-testid="streaming-assistant-bubble"
            >
              <div class="flex items-center gap-2">
                <div
                  class="w-6 h-6 rounded-full overflow-hidden shrink-0 flex items-center justify-center border"
                  style="
                    border-color: var(--tavern-accent-border);
                    background: var(--tavern-bg-elevated);
                  "
                >
                  <img
                    v-if="characterAvatar"
                    :src="resolveMediaUrl(characterAvatar)"
                    :alt="characterName"
                    class="w-full h-full object-cover"
                  />
                  <span v-else class="text-[11px] font-semibold" style="color: var(--tavern-accent)">
                    {{ characterName.slice(0, 1) }}
                  </span>
                </div>
                <span class="text-[13px] font-semibold" style="color: var(--tavern-text-primary)">
                  {{ characterName }}
                </span>
                <span class="text-[11.5px]" style="color: var(--tavern-accent)">
                  {{ stopping ? '正在中断...' : '演绎中' }}
                </span>
              </div>

              <MarkdownContent
                v-if="streamingContent"
                :content="streamingContent"
                :streaming="true"
              />
              <div
                v-else
                class="flex items-center gap-1.5 py-2 text-[13px]"
                style="color: var(--tavern-text-muted)"
              >
                <span class="tavern-dot" />
                <span class="tavern-dot" style="animation-delay: 0.18s" />
                <span class="tavern-dot" style="animation-delay: 0.36s" />
              </div>
            </div>

            <!-- Ending Ritual Plate ("本分支已达成结局") -->
            <div
              v-if="activeEndingNode"
              class="ending-ritual-card relative rounded-[8px] px-6 py-6 border overflow-hidden text-center space-y-4"
              style="
                background: var(--tavern-bg-elevated);
                border-color: var(--tavern-accent-border);
                box-shadow: var(--tavern-shadow-sm);
              "
              data-testid="ending-ritual-card"
            >
              <div class="space-y-2.5">
                <h3
                  class="atlas-display text-[22px] font-bold tracking-[0.01em] m-0 leading-tight"
                  style="color: var(--tavern-accent)"
                  data-testid="ending-ritual-title"
                >
                  《{{ activeEndingNode.endingTitle || '本线结局达成' }}》
                </h3>

                <div
                  class="inline-flex items-center gap-1.5 px-2.5 py-0.5 rounded-[4px] border text-[11px] font-semibold"
                  style="
                    background: var(--tavern-accent-soft);
                    border-color: var(--tavern-accent-border);
                    color: var(--tavern-accent);
                  "
                >
                  <svg viewBox="0 0 16 16" class="w-3 h-3 shrink-0" fill="currentColor" aria-hidden="true">
                    <path d="M8 1l1.7 4.7L14.5 7.5 9.7 9.3 8 14l-1.7-4.7-4.8-1.8 4.8-1.8L8 1z" />
                  </svg>
                  <span>本分支已达成结局</span>
                </div>

                <p
                  class="text-[13px] leading-relaxed m-0 max-w-md mx-auto"
                  style="color: var(--tavern-text-secondary)"
                >
                  {{
                    detail.character?.storyGoal
                      ? `围绕「${detail.character.storyGoal}」的这一幕已自然收束。`
                      : '这一段短剧本已迎来收束，你可以收存本局小结，或回到星图开启其他结局线。'
                  }}
                </p>
              </div>

              <!-- 3-Tier Clear Action Hierarchy -->
              <div class="flex flex-col items-center gap-3 pt-1">
                <div class="flex items-center justify-center gap-2.5 flex-wrap">
                  <el-button
                    type="primary"
                    round
                    size="default"
                    :icon="Document"
                    data-testid="ending-card-recap-btn"
                    @click="emit('open-recap', activeEndingNode.id)"
                  >
                    查看本局剧情小结
                  </el-button>
                  <el-button
                    round
                    size="default"
                    :icon="Share"
                    data-testid="ending-card-graph-btn"
                    @click="emit('update:centerViewMode', 'graph')"
                  >
                    去剧情宇宙刷其他结局
                  </el-button>
                </div>

                <button
                  type="button"
                  class="bg-transparent border-0 text-[12.5px] cursor-pointer px-2 py-0.5 rounded-md transition-colors hover:text-[var(--tavern-text-primary)]"
                  style="color: var(--tavern-text-muted)"
                  data-testid="ending-card-continue-btn"
                  @click="handleContinueAfterEnding(activeEndingNode.id)"
                >
                  继续自由续聊
                </button>
              </div>
            </div>
          </div>
        </div>

        <!-- Apple Spotlight / iMessage Centered Floating Capsule Composer + On-Demand Suggestions -->
        <footer class="shrink-0 px-5 sm:px-8 pb-5 pt-2">
          <div class="max-w-[65ch] mx-auto w-full space-y-2.5">
            <!-- On-Demand 3 Frosted-Glass Suggestion Capsules (Only shown after clicking 「帮我想一句」) -->
            <div
              v-if="loadingSuggestions || suggestions.length > 0"
              class="space-y-1.5"
              data-testid="suggestion-pills"
            >
              <div class="flex items-center justify-between px-1 text-[11px]">
                <span
                  class="inline-flex items-center gap-1.5 font-medium"
                  style="color: var(--tavern-text-muted)"
                >
                  <el-icon :size="11" style="color: var(--tavern-accent)"><MagicStick /></el-icon>
                  <span>
                    {{
                      loadingSuggestions
                        ? '正在结合剧情与小目标构思灵感...'
                        : '点击建议填入输入框，或点右侧箭头直接发送'
                    }}
                  </span>
                </span>
                <div v-if="!loadingSuggestions" class="flex items-center gap-1">
                  <button
                    type="button"
                    class="w-5 h-5 rounded-full bg-transparent border-0 flex items-center justify-center cursor-pointer transition-colors hover:bg-[var(--tavern-bg-hover)]"
                    style="color: var(--tavern-text-muted)"
                    title="换一批建议"
                    @click="emit('request-suggestions')"
                  >
                    <el-icon :size="11"><RefreshRight /></el-icon>
                  </button>
                  <button
                    type="button"
                    class="w-5 h-5 rounded-full bg-transparent border-0 flex items-center justify-center cursor-pointer transition-colors hover:bg-[var(--tavern-bg-hover)]"
                    style="color: var(--tavern-text-muted)"
                    title="收起建议"
                    @click="emit('clear-suggestions')"
                  >
                    <el-icon :size="11"><Close /></el-icon>
                  </button>
                </div>
              </div>

              <div v-if="loadingSuggestions" class="grid grid-cols-1 sm:grid-cols-3 gap-2">
                <div
                  v-for="idx in 3"
                  :key="idx"
                  class="tavern-floating-glass rounded-[6px] px-3.5 py-2.5 h-[56px] flex items-center gap-2"
                >
                  <span class="tavern-dot" :style="{ animationDelay: `${idx * 0.14}s` }" />
                  <span class="text-[12px]" style="color: var(--tavern-text-muted)">
                    生成中...
                  </span>
                </div>
              </div>

              <div v-else class="grid grid-cols-1 sm:grid-cols-3 gap-2">
                <div
                  v-for="(item, idx) in suggestions"
                  :key="`${item.tone}-${idx}`"
                  class="suggestion-pill group/pill tavern-floating-glass rounded-[6px] px-3 py-2 flex items-start justify-between gap-2 cursor-pointer transition-all duration-180"
                  :data-testid="`suggestion-pill-${idx}`"
                  @click="handleFillSuggestion(item)"
                >
                  <div class="min-w-0 space-y-0.5">
                    <div class="flex items-center gap-1.5 text-[10.5px] font-semibold">
                      <span
                        class="w-1.5 h-1.5 rounded-full shrink-0"
                        :style="{ background: suggestionToneColor(item.tone) }"
                      />
                      <span style="color: var(--tavern-text-secondary)">
                        {{ item.label }}
                      </span>
                    </div>
                    <p
                      class="text-[12.5px] leading-[1.45] m-0 line-clamp-2"
                      style="color: var(--tavern-text-primary)"
                    >
                      {{ item.text }}
                    </p>
                  </div>

                  <button
                    type="button"
                    class="w-6 h-6 rounded-full border-0 flex items-center justify-center shrink-0 mt-0.5 cursor-pointer transition-colors hover:bg-[var(--tavern-accent)] hover:text-[var(--tavern-accent-ink)]"
                    style="background: var(--tavern-bg-pill); color: var(--tavern-text-secondary)"
                    title="直接发送这条建议"
                    :data-testid="`suggestion-send-btn-${idx}`"
                    @click.stop="handleSendSuggestion(item)"
                  >
                    <el-icon :size="11"><Promotion /></el-icon>
                  </button>
                </div>
              </div>
            </div>

            <!-- Active Fork Banner -->
            <div
              v-if="forkTargetNode"
              class="rounded-[6px] px-3.5 py-2 border flex items-center justify-between gap-2 flex-wrap text-xs"
              style="
                background: var(--tavern-accent-soft);
                border-color: var(--tavern-accent-border);
              "
              data-testid="fork-mode-banner"
            >
              <div class="flex items-center gap-2 min-w-0">
                <el-icon :size="13" style="color: var(--tavern-accent)"><Share /></el-icon>
                <span class="font-medium shrink-0" style="color: var(--tavern-accent)">
                  从节点 #{{ forkTargetNode.id }} 开启新分支
                </span>
                <input
                  v-model="forkBranchLabel"
                  type="text"
                  maxlength="128"
                  placeholder="分支名（可选）"
                  class="px-2.5 py-0.5 rounded-lg border text-xs outline-none w-36"
                  style="
                    background: var(--tavern-bg-base);
                    border-color: var(--tavern-border);
                    color: var(--tavern-text-primary);
                  "
                  data-testid="fork-branch-label-input"
                />
              </div>
              <button
                type="button"
                class="inline-flex items-center gap-1 px-2 py-0.5 rounded-lg border-0 bg-transparent cursor-pointer text-xs hover:bg-[var(--tavern-bg-pill)]"
                style="color: var(--tavern-text-secondary)"
                @click="emit('cancel-fork')"
              >
                <el-icon :size="11"><Close /></el-icon>
                <span>取消</span>
              </button>
            </div>

            <!-- Centered Star Atlas Coordinate Composer Shell -->
            <div
              class="composer-capsule rounded-[8px] px-3.5 py-2.5 border flex items-end gap-2 transition-all duration-180"
              style="
                background: var(--tavern-bg-elevated);
                border-color: var(--tavern-border);
                box-shadow: var(--tavern-shadow-sm);
              "
            >
              <textarea
                ref="composerInputRef"
                v-model="draftInput"
                rows="2"
                :disabled="streaming"
                :placeholder="
                  forkTargetNode
                    ? `在节点 #${forkTargetNode.id} 处写下新的选择（Enter 发送）...`
                    : '输入你的台词或行动（Enter 发送，Shift + Enter 换行）...'
                "
                class="flex-1 resize-none bg-transparent border-0 outline-none text-[14.5px] leading-relaxed py-0.5 pl-1"
                style="color: var(--tavern-text-primary); font-family: inherit"
                data-testid="chat-composer-input"
                @keydown="handleKeydown"
              />

              <div class="flex items-center gap-1.5 shrink-0 pb-0.5">
                <!-- Restrained On-Demand 「帮我想一句」 Button -->
                <button
                  v-if="!streaming"
                  type="button"
                  class="suggest-trigger-btn h-8 px-3 rounded-[6px] border inline-flex items-center gap-1.5 text-[12px] font-medium cursor-pointer transition-all duration-180 disabled:opacity-45 disabled:cursor-not-allowed"
                  :disabled="loadingSuggestions"
                  title="结合当前剧情与本局小目标，按需生成 3 条不同倾向的短建议"
                  data-testid="suggest-reply-btn"
                  @click="emit('request-suggestions')"
                >
                  <el-icon :size="13"><MagicStick /></el-icon>
                  <span class="hidden sm:inline">
                    {{ loadingSuggestions ? '构思中...' : '帮我想一句' }}
                  </span>
                </button>

                <el-button
                  v-if="streaming"
                  type="danger"
                  round
                  size="default"
                  :loading="stopping"
                  :icon="VideoPause"
                  data-testid="stop-generation-btn"
                  @click="emit('stop-generation')"
                >
                  {{ stopping ? '停止中' : '停止' }}
                </el-button>
                <el-button
                  v-else
                  type="primary"
                  round
                  size="default"
                  :disabled="!draftInput.trim()"
                  :icon="Promotion"
                  data-testid="send-message-btn"
                  @click="handleSend"
                >
                  {{ forkTargetNode ? '分叉' : '发送' }}
                </el-button>
              </div>
            </div>
          </div>
        </footer>
      </template>
    </template>
  </section>
</template>

<style scoped>
.theater-action-btn {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  padding: 3px 8px;
  border-radius: 9999px;
  font-size: 11px;
  font-weight: 500;
  border: 0;
  background: transparent;
  color: var(--tavern-text-secondary);
  cursor: pointer;
  transition: background-color 160ms var(--tavern-ease), color 160ms var(--tavern-ease);
}

.theater-action-btn:hover:not(:disabled) {
  background: var(--tavern-bg-hover);
  color: var(--tavern-text-primary);
}

.theater-action-btn--danger:hover:not(:disabled) {
  background: var(--tavern-negative-soft);
  color: var(--tavern-negative);
}

.theater-action-btn:disabled {
  opacity: 0.35;
  cursor: not-allowed;
}

.composer-capsule:focus-within {
  border-color: var(--tavern-accent) !important;
}

.suggest-trigger-btn {
  background: var(--tavern-accent-soft);
  border-color: var(--tavern-accent-border);
  color: var(--tavern-accent);
}

.suggest-trigger-btn:hover:not(:disabled) {
  background: var(--tavern-bg-hover);
  border-color: var(--tavern-accent);
}

.suggestion-pill:hover {
  border-color: var(--tavern-accent-border);
  background: var(--tavern-bg-hover);
}

.ending-ritual-card {
  animation: ending-rise 220ms var(--tavern-ease);
}

@keyframes ending-rise {
  from {
    opacity: 0;
    transform: translateY(8px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

.tavern-dot {
  width: 5px;
  height: 5px;
  border-radius: 9999px;
  background: var(--tavern-accent);
  display: inline-block;
  animation: tavern-pulse 1.1s infinite ease-in-out;
}

@keyframes tavern-pulse {
  0%,
  80%,
  100% {
    opacity: 0.25;
    transform: scale(0.82);
  }
  40% {
    opacity: 1;
    transform: scale(1.08);
  }
}
</style>
