<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import {
  ArrowLeft,
  ArrowRight,
  ChatDotRound,
  Close,
  Connection,
  Cpu,
  Delete,
  Document,
  Edit,
  EditPen,
  Plus,
  PriceTag,
  Promotion,
  Reading,
  RefreshRight,
  Share,
  Trophy,
  User,
  VideoPause,
  WarningFilled
} from '@element-plus/icons-vue'
import MarkdownContent from './MarkdownContent.vue'
import StoryUniverseGraph from './StoryUniverseGraph.vue'
import { resolveMediaUrl } from '@/api/http'
import { useAuthStore } from '@/stores/auth'
import { getEmotionMeta, resolveEmotionPortrait } from '@/utils/rpgEmotion'
import type {
  ChatMessageNode,
  ChatSessionDetail,
  ChatTreeNode,
  ChatTreeResponse,
  MatchedWorldbookEntryInfo,
  RpgStateDelta
} from '@/types/chat'

const props = defineProps<{
  detail: ChatSessionDetail | null
  treeData: ChatTreeResponse | null
  loadingTree?: boolean
  centerViewMode: 'stream' | 'graph'
  loadingDetail?: boolean
  streaming: boolean
  stopping: boolean
  switchingBranch?: boolean
  streamingContent: string
  pendingUserContent: string
  forkTargetNode: ChatMessageNode | null
  lastMatchedEntries: MatchedWorldbookEntryInfo[]
  lastTrimmedHistoryCount: number
  lastEstimatedTokens: number | null
  lastEffectiveBudget: number | null
}>()

const emit = defineEmits<{
  (e: 'update:centerViewMode', mode: 'stream' | 'graph'): void
  (e: 'create-new'): void
  (e: 'rename-current'): void
  (e: 'send-message', payload: { content: string; parentNodeId?: number | null; branchLabel?: string | null }): void
  (e: 'stop-generation'): void
  (e: 'open-export-markdown'): void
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

const authStore = useAuthStore()
const draftInput = ref('')
const forkBranchLabel = ref('')
const composerInputRef = ref<HTMLTextAreaElement | null>(null)
const scrollContainerRef = ref<HTMLElement | null>(null)
const userPinnedToBottom = ref(true)

const characterName = computed(
  () => props.detail?.character?.name || props.detail?.session.characterName || '酒馆角色'
)
const characterAvatar = computed(
  () => props.detail?.character?.avatarUrl || props.detail?.session.characterAvatarUrl || null
)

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

const showOptimisticUserBubble = computed(() => {
  if (!props.streaming || !props.pendingUserContent) return false
  const list = displayedMessages.value
  const last = list[list.length - 1]
  // Once `start` event inserts the persisted userNode, stop showing duplicate optimistic bubble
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
    scrollToBottom(true)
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

function handleSend() {
  const trimmed = draftInput.value.trim()
  if (!trimmed || props.streaming || !props.detail) return
  const parentNodeId = props.forkTargetNode ? props.forkTargetNode.id : null
  const label = props.forkTargetNode && forkBranchLabel.value.trim() ? forkBranchLabel.value.trim() : null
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

function handleTreeNodeAction(action: 'fork' | 'regen' | 'edit' | 'label' | 'delete', node: ChatTreeNode) {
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
    (delta.addedTags && delta.addedTags.length > 0) ||
    (delta.removedTags && delta.removedTags.length > 0) ||
    (delta.addedItems && delta.addedItems.length > 0) ||
    (delta.removedItems && delta.removedItems.length > 0) ||
    (delta.newlyUnlockedMilestones && delta.newlyUnlockedMilestones.length > 0) ||
    Boolean(delta.emotion && delta.previousEmotion && delta.emotion !== delta.previousEmotion) ||
    Boolean(delta.reason)
  )
}

function resolveMessageAvatar(msg: ChatMessageNode): string | null {
  if (msg.role === 'USER') return playerAvatar.value
  const emo = msg.rpgStateSnapshot?.emotion
  const portrait = resolveEmotionPortrait(props.detail?.character, characterAvatar.value, emo)
  return portrait.url
}

function formatStatDeltaValue(val: number): string {
  return val > 0 ? `+${val}` : `${val}`
}
</script>

<template>
  <section
    class="tavern-glass rounded-2xl flex flex-col h-full min-h-0 overflow-hidden"
    data-testid="chat-message-stream"
  >
    <!-- Empty State When No Session Selected -->
    <div
      v-if="!detail && !loadingDetail"
      class="flex-1 flex flex-col items-center justify-center p-8 text-center space-y-4"
    >
      <div
        class="w-16 h-16 rounded-2xl flex items-center justify-center tavern-amber-glow"
        style="background: var(--tavern-accent-soft); color: var(--tavern-accent-bright)"
      >
        <el-icon :size="30"><ChatDotRound /></el-icon>
      </div>
      <div class="space-y-1.5 max-w-md">
        <h2 class="text-lg font-bold m-0" style="color: var(--tavern-text-primary)">
          欢迎来到三栏沉浸式对话工作台
        </h2>
        <p class="text-sm m-0" style="color: var(--tavern-text-secondary)">
          选择一位角色卡、玩家人设与模型即可开启酒馆对话，支持动态世界书挂载、平行宇宙剧情树分叉回档、Vue Flow 剧情宇宙图与 Markdown 战报导出。
        </p>
      </div>
      <el-button type="primary" size="large" :icon="Plus" @click="emit('create-new')">
        开启第一段对话
      </el-button>
    </div>

    <div
      v-else-if="loadingDetail && !detail"
      class="flex-1 flex items-center justify-center text-sm"
      style="color: var(--tavern-text-secondary)"
    >
      正在加载会话与剧情记录...
    </div>

    <template v-else-if="detail">
      <!-- Top Session Info & Mode Switcher Bar -->
      <header
        class="px-4 py-2.5 border-b flex items-center justify-between gap-2.5 flex-wrap shrink-0"
        style="background: rgba(0, 0, 0, 0.16); border-color: var(--tavern-border-subtle)"
      >
        <div class="flex items-center gap-3 min-w-0">
          <div
            class="w-10 h-10 rounded-xl overflow-hidden shrink-0 flex items-center justify-center border"
            style="border-color: var(--tavern-border); background: var(--tavern-accent-soft)"
          >
            <img
              v-if="characterAvatar"
              :src="resolveMediaUrl(characterAvatar)"
              :alt="characterName"
              class="w-full h-full object-cover"
            />
            <span v-else class="text-sm font-bold" style="color: var(--tavern-accent-bright)">
              {{ characterName.slice(0, 1) }}
            </span>
          </div>

          <div class="min-w-0">
            <div class="flex items-center gap-1.5">
              <h2
                class="text-sm font-bold m-0 truncate"
                style="color: var(--tavern-text-primary)"
                data-testid="active-session-title"
              >
                {{ detail.session.title }}
              </h2>
              <button
                type="button"
                class="p-1 rounded bg-transparent border-0 cursor-pointer hover:bg-white/10 shrink-0"
                style="color: var(--tavern-text-muted)"
                title="重命名会话"
                @click="emit('rename-current')"
              >
                <el-icon :size="12"><Edit /></el-icon>
              </button>
            </div>
            <div class="flex items-center gap-2 flex-wrap mt-0.5 text-[11px]" style="color: var(--tavern-text-secondary)">
              <span class="inline-flex items-center gap-1">
                <el-icon :size="11" style="color: var(--tavern-accent-bright)"><Cpu /></el-icon>
                {{ detail.model?.name || detail.session.modelName || '默认模型' }}
              </span>
              <span>·</span>
              <span class="inline-flex items-center gap-1">
                <el-icon :size="11" style="color: var(--tavern-accent-bright)"><User /></el-icon>
                {{ playerName }}
              </span>
              <template v-if="detail.mountedWorldbooks.length > 0">
                <span>·</span>
                <span class="inline-flex items-center gap-1">
                  <el-icon :size="11" style="color: var(--tavern-accent-bright)"><Reading /></el-icon>
                  世界书 {{ detail.mountedWorldbooks.length }} 本
                </span>
              </template>
            </div>
          </div>
        </div>

        <!-- View Mode Switcher & Story Export -->
        <div class="flex items-center gap-2 shrink-0 flex-wrap">
          <div
            class="inline-flex items-center p-0.5 rounded-xl border"
            style="background: var(--tavern-surface); border-color: var(--tavern-border)"
          >
            <button
              type="button"
              class="px-2.5 py-1 rounded-lg text-xs font-semibold border-0 cursor-pointer inline-flex items-center gap-1 transition-all"
              :style="
                centerViewMode === 'stream'
                  ? { background: 'var(--tavern-accent)', color: '#16100a' }
                  : { background: 'transparent', color: 'var(--tavern-text-secondary)' }
              "
              data-testid="toggle-view-stream"
              @click="emit('update:centerViewMode', 'stream')"
            >
              <el-icon :size="13"><ChatDotRound /></el-icon>
              <span>对话流</span>
            </button>
            <button
              type="button"
              class="px-2.5 py-1 rounded-lg text-xs font-semibold border-0 cursor-pointer inline-flex items-center gap-1 transition-all"
              :style="
                centerViewMode === 'graph'
                  ? { background: 'var(--tavern-accent)', color: '#16100a' }
                  : { background: 'transparent', color: 'var(--tavern-text-secondary)' }
              "
              data-testid="toggle-view-graph"
              @click="emit('update:centerViewMode', 'graph')"
            >
              <el-icon :size="13"><Connection /></el-icon>
              <span>剧情宇宙图</span>
              <span
                v-if="treeData && treeData.branchCount > 1"
                class="text-[10px] px-1.5 rounded-full font-bold"
                :style="
                  centerViewMode === 'graph'
                    ? { background: 'rgba(22,16,10,0.2)', color: '#16100a' }
                    : { background: 'var(--tavern-accent-soft)', color: 'var(--tavern-accent-bright)' }
                "
              >
                {{ treeData.branchCount }}线
              </span>
            </button>
          </div>

          <el-button
            size="small"
            :icon="Document"
            :disabled="streaming"
            data-testid="open-export-markdown-btn"
            @click="emit('open-export-markdown')"
          >
            导出战报
          </el-button>
        </div>
      </header>

      <!-- Vue Flow Interactive Story Universe Graph View -->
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
        @refresh="emit('refresh-tree')"
      />

      <!-- Immersive Linear Dialogue Stream View -->
      <template v-else>
        <!-- Context Telemetry Strip (when active) -->
        <div
          v-if="lastMatchedEntries.length > 0 || lastTrimmedHistoryCount > 0 || (lastEstimatedTokens !== null && lastEffectiveBudget !== null)"
          class="px-4 py-1.5 border-b flex items-center gap-2 flex-wrap shrink-0"
          style="background: rgba(0, 0, 0, 0.1); border-color: var(--tavern-border-subtle)"
        >
          <span
            v-if="lastMatchedEntries.length > 0"
            class="text-[11px] px-2 py-0.5 rounded-full tavern-badge-gold"
            :title="lastMatchedEntries.map((e) => e.entryTitle).join('、')"
          >
            命中词条 {{ lastMatchedEntries.length }}
          </span>
          <span
            v-if="lastTrimmedHistoryCount > 0"
            class="text-[11px] px-2 py-0.5 rounded-full"
            style="background: rgba(96, 165, 250, 0.14); color: #93c5fd; border: 1px solid rgba(96, 165, 250, 0.28)"
          >
            窗口裁剪 {{ lastTrimmedHistoryCount }} 条
          </span>
          <span
            v-if="lastEstimatedTokens !== null && lastEffectiveBudget !== null"
            class="text-[11px] px-2 py-0.5 rounded-full"
            style="background: rgba(255, 255, 255, 0.05); color: var(--tavern-text-secondary); border: 1px solid var(--tavern-border-subtle)"
          >
            ~{{ lastEstimatedTokens }} / {{ lastEffectiveBudget }} tok
          </span>
        </div>

        <!-- Scrollable Message Flow -->
        <div
          ref="scrollContainerRef"
          class="flex-1 overflow-y-auto px-4 lg:px-6 py-5 space-y-5 min-h-0"
          @scroll="handleScroll"
        >
          <div
            v-for="(msg, index) in displayedMessages"
            :key="msg.id"
            class="flex gap-3 group"
            :class="msg.role === 'USER' ? 'flex-row-reverse' : 'flex-row'"
            :data-testid="`chat-message-${msg.role.toLowerCase()}-${index}`"
            :data-node-id="msg.id"
          >
            <!-- Avatar -->
            <div
              class="w-9 h-9 rounded-xl overflow-hidden shrink-0 flex items-center justify-center border mt-0.5"
              :style="
                msg.role === 'USER'
                  ? { borderColor: 'var(--tavern-accent)', background: 'var(--tavern-accent-soft)' }
                  : { borderColor: 'var(--tavern-border)', background: 'var(--tavern-surface-strong)' }
              "
            >
              <template v-if="msg.role === 'USER'">
                <img
                  v-if="playerAvatar"
                  :src="resolveMediaUrl(playerAvatar)"
                  :alt="playerName"
                  class="w-full h-full object-cover"
                />
                <span v-else class="text-xs font-bold" style="color: var(--tavern-accent-bright)">
                  {{ playerName.slice(0, 1).toUpperCase() }}
                </span>
              </template>
              <template v-else>
                <img
                  v-if="resolveMessageAvatar(msg)"
                  :src="resolveMediaUrl(resolveMessageAvatar(msg))"
                  :alt="characterName"
                  class="w-full h-full object-cover"
                />
                <span v-else class="text-xs font-bold" style="color: var(--tavern-accent-bright)">
                  {{ characterName.slice(0, 1) }}
                </span>
              </template>
            </div>

            <!-- Bubble & Branch Controls -->
            <div
              class="max-w-[84%] min-w-0 flex flex-col"
              :class="msg.role === 'USER' ? 'items-end' : 'items-start'"
            >
              <!-- Meta Header -->
              <div class="flex items-center gap-1.5 flex-wrap mb-1 px-1 text-[11px]" style="color: var(--tavern-text-muted)">
                <span class="font-semibold" style="color: var(--tavern-text-secondary)">
                  {{ msg.role === 'USER' ? playerName : characterName }}
                </span>
                <span v-if="msg.parentId === null" class="px-1.5 py-0.2 rounded tavern-badge-gold text-[10px]">
                  开场白
                </span>
                <span
                  v-if="msg.branchLabel"
                  class="inline-flex items-center gap-0.5 px-2 py-0.2 rounded-full tavern-badge-gold text-[10px] font-semibold"
                  data-testid="message-branch-label"
                >
                  <el-icon :size="10"><PriceTag /></el-icon>
                  {{ msg.branchLabel }}
                </span>
                <span v-if="msg.modelName" class="text-[10px] opacity-80">
                  {{ msg.modelName }}
                </span>
                <span
                  v-if="msg.status === 'INTERRUPTED'"
                  class="inline-flex items-center gap-1 px-1.5 py-0.2 rounded text-[10px] font-semibold"
                  style="background: rgba(245, 158, 11, 0.18); color: #fbbf24; border: 1px solid rgba(245, 158, 11, 0.35)"
                  data-testid="message-interrupted-badge"
                >
                  <el-icon :size="11"><WarningFilled /></el-icon>
                  已中断 · 已保留半段文本
                </span>
                <span>{{ formatMessageTime(msg.createdAt) }}</span>
              </div>

              <!-- Content Bubble -->
              <div
                class="rounded-2xl px-4 py-3 border transition-colors"
                :style="
                  msg.role === 'USER'
                    ? {
                        background: 'var(--tavern-accent-soft)',
                        borderColor:
                          forkTargetNode?.id === msg.id
                            ? 'var(--tavern-accent-bright)'
                            : 'var(--tavern-border)',
                        borderTopRightRadius: '6px'
                      }
                    : {
                        background: 'var(--tavern-surface-strong)',
                        borderColor:
                          forkTargetNode?.id === msg.id
                            ? 'var(--tavern-accent-bright)'
                            : msg.status === 'INTERRUPTED'
                              ? 'rgba(245, 158, 11, 0.45)'
                              : 'var(--tavern-border-subtle)',
                        borderTopLeftRadius: '6px'
                      }
                "
              >
                <MarkdownContent :content="msg.content" />
              </div>

              <!-- Inline RPG State Delta Badges -->
              <div
                v-if="msg.role === 'ASSISTANT' && hasVisibleDeltaContent(msg.rpgStateDelta)"
                class="mt-1.5 px-1 space-y-1 max-w-full"
                data-testid="message-rpg-delta-badges"
              >
                <div
                  v-if="msg.rpgStateDelta?.degraded"
                  class="inline-flex items-center gap-1.5 text-[11px] px-2.5 py-0.5 rounded-full"
                  style="background: rgba(148, 163, 184, 0.12); color: var(--tavern-text-muted); border: 1px solid var(--tavern-border-subtle)"
                  :title="msg.rpgStateDelta.reason || '本回合沿用上一节点 RPG 状态快照'"
                >
                  <span>状态沿用上回合</span>
                </div>

                <template v-else-if="msg.rpgStateDelta?.applied">
                  <div class="flex flex-wrap items-center gap-1.5">
                    <span
                      v-if="msg.rpgStateDelta.source === 'MANUAL'"
                      class="text-[10px] px-2 py-0.5 rounded-full font-semibold rpg-badge-manual"
                    >
                      手动纠偏
                    </span>

                    <span
                      v-for="sc in msg.rpgStateDelta.statChanges || []"
                      :key="sc.key"
                      class="text-[11px] px-2 py-0.5 rounded-full font-semibold inline-flex items-center gap-1"
                      :class="sc.actualDelta >= 0 ? 'rpg-badge-pos' : 'rpg-badge-neg'"
                      :title="
                        sc.clamped
                          ? `${sc.label}: ${sc.before} → ${sc.after}（请求 ${formatStatDeltaValue(sc.requestedDelta)}，已按 [${sc.minValue}, ${sc.maxValue}] 裁剪）`
                          : `${sc.label}: ${sc.before} → ${sc.after}`
                      "
                    >
                      <span>{{ sc.label }} {{ formatStatDeltaValue(sc.actualDelta) }}</span>
                      <span class="opacity-75 text-[10px]">({{ sc.after }})</span>
                    </span>

                    <span
                      v-if="msg.rpgStateDelta.emotion && msg.rpgStateDelta.emotion !== msg.rpgStateDelta.previousEmotion"
                      class="text-[11px] px-2 py-0.5 rounded-full inline-flex items-center gap-1"
                      :style="{
                        background: getEmotionMeta(msg.rpgStateDelta.emotion).bgSoft,
                        color: getEmotionMeta(msg.rpgStateDelta.emotion).color,
                        border: `1px solid ${getEmotionMeta(msg.rpgStateDelta.emotion).borderColor}`
                      }"
                    >
                      <span
                        class="w-1.5 h-1.5 rounded-full"
                        :style="{ background: getEmotionMeta(msg.rpgStateDelta.emotion).color }"
                      />
                      情绪 · {{ getEmotionMeta(msg.rpgStateDelta.emotion).label }}
                    </span>

                    <span
                      v-for="item in msg.rpgStateDelta.addedItems || []"
                      :key="`add-item-${item}`"
                      class="text-[11px] px-2 py-0.5 rounded-lg font-medium"
                      style="background: rgba(217, 155, 56, 0.18); color: var(--tavern-accent-bright); border: 1px solid rgba(217, 155, 56, 0.38)"
                    >
                      + 道具 {{ item }}
                    </span>

                    <span
                      v-for="item in msg.rpgStateDelta.removedItems || []"
                      :key="`rem-item-${item}`"
                      class="text-[11px] px-2 py-0.5 rounded-lg line-through opacity-85"
                      style="background: rgba(244, 63, 94, 0.12); color: #fda4af; border: 1px solid rgba(244, 63, 94, 0.25)"
                    >
                      - 道具 {{ item }}
                    </span>

                    <span
                      v-for="tag in msg.rpgStateDelta.addedTags || []"
                      :key="`add-tag-${tag}`"
                      class="text-[10px] px-2 py-0.5 rounded-full"
                      style="background: rgba(96, 165, 250, 0.14); color: #93c5fd; border: 1px solid rgba(96, 165, 250, 0.3)"
                    >
                      + #{{ tag }}
                    </span>

                    <span
                      v-for="tag in msg.rpgStateDelta.removedTags || []"
                      :key="`rem-tag-${tag}`"
                      class="text-[10px] px-2 py-0.5 rounded-full line-through opacity-80"
                      style="background: rgba(148, 163, 184, 0.12); color: var(--tavern-text-muted); border: 1px solid var(--tavern-border-subtle)"
                    >
                      - #{{ tag }}
                    </span>

                    <span
                      v-for="ms in msg.rpgStateDelta.newlyUnlockedMilestones || []"
                      :key="`ms-${ms.ruleId}`"
                      class="text-[11px] px-2.5 py-0.5 rounded-full font-bold inline-flex items-center gap-1 tavern-amber-glow rpg-badge-milestone"
                      data-testid="inline-milestone-badge"
                    >
                      <el-icon :size="11"><Trophy /></el-icon>
                      解锁里程碑：{{ ms.milestoneTitle }}
                    </span>
                  </div>

                  <div
                    v-if="msg.rpgStateDelta.reason"
                    class="text-[11px] italic leading-snug"
                    style="color: var(--tavern-text-muted)"
                  >
                    {{ msg.rpgStateDelta.reason }}
                  </div>
                </template>
              </div>

              <!-- Branch Switcher < current/total > & Non-Destructive Node Action Bar -->
              <div
                class="mt-1.5 px-1 flex items-center gap-1.5 flex-wrap"
                :class="msg.role === 'USER' ? 'justify-end' : 'justify-start'"
              >
                <!-- Sibling Switcher < 当前/总数 > -->
                <div
                  v-if="msg.siblingCount > 1"
                  class="inline-flex items-center gap-0.5 px-1 py-0.5 rounded-lg border text-[11px] font-semibold"
                  style="background: var(--tavern-surface); border-color: var(--tavern-border); color: var(--tavern-accent-bright)"
                  data-testid="sibling-switcher"
                >
                  <button
                    type="button"
                    class="w-5 h-5 rounded flex items-center justify-center bg-transparent border-0 cursor-pointer disabled:opacity-30 disabled:cursor-not-allowed hover:bg-white/10"
                    style="color: inherit"
                    :disabled="streaming || switchingBranch || msg.siblingIndex <= 1"
                    title="切换到上一平行分支"
                    data-testid="sibling-prev-btn"
                    @click="handleSwitchSibling(msg, -1)"
                  >
                    <el-icon :size="11"><ArrowLeft /></el-icon>
                  </button>
                  <span class="px-1 tabular-nums" data-testid="sibling-counter">
                    {{ msg.siblingIndex }}/{{ msg.siblingCount }}
                  </span>
                  <button
                    type="button"
                    class="w-5 h-5 rounded flex items-center justify-center bg-transparent border-0 cursor-pointer disabled:opacity-30 disabled:cursor-not-allowed hover:bg-white/10"
                    style="color: inherit"
                    :disabled="streaming || switchingBranch || msg.siblingIndex >= msg.siblingCount"
                    title="切换到下一平行分支"
                    data-testid="sibling-next-btn"
                    @click="handleSwitchSibling(msg, 1)"
                  >
                    <el-icon :size="11"><ArrowRight /></el-icon>
                  </button>
                </div>

                <!-- Action Buttons -->
                <div class="inline-flex items-center gap-1 opacity-75 group-hover:opacity-100 transition-opacity">
                  <button
                    type="button"
                    class="bubble-action-btn"
                    :disabled="streaming || switchingBranch"
                    title="从此历史节点创建平行分支（保留原时间线与独立 RPG 快照）"
                    data-testid="node-fork-btn"
                    @click="emit('start-fork', msg)"
                  >
                    <el-icon :size="11"><Share /></el-icon>
                    <span>分叉</span>
                  </button>

                  <button
                    v-if="msg.role === 'ASSISTANT' && msg.parentId !== null"
                    type="button"
                    class="bubble-action-btn"
                    :disabled="streaming || switchingBranch"
                    title="非破坏性重新生成（新增同级兄弟回复，不覆盖旧回复）"
                    data-testid="node-regenerate-btn"
                    @click="emit('regenerate-node', msg)"
                  >
                    <el-icon :size="11"><RefreshRight /></el-icon>
                    <span>重生成</span>
                  </button>

                  <button
                    v-if="msg.parentId !== null"
                    type="button"
                    class="bubble-action-btn"
                    :disabled="streaming || switchingBranch"
                    title="编辑此消息内容并在同级创建新平行分支"
                    data-testid="node-edit-fork-btn"
                    @click="emit('edit-fork-node', msg)"
                  >
                    <el-icon :size="11"><EditPen /></el-icon>
                    <span>编辑分叉</span>
                  </button>

                  <button
                    type="button"
                    class="bubble-action-btn"
                    :disabled="streaming || switchingBranch"
                    title="为该分支节点自定义名称或标签"
                    data-testid="node-label-btn"
                    @click="emit('label-node', msg)"
                  >
                    <el-icon :size="11"><PriceTag /></el-icon>
                    <span>标签</span>
                  </button>

                  <button
                    v-if="msg.parentId !== null"
                    type="button"
                    class="bubble-action-btn bubble-action-btn--danger"
                    :disabled="streaming || switchingBranch"
                    title="预览并级联删除此分支子树"
                    data-testid="node-delete-btn"
                    @click="emit('delete-node', msg)"
                  >
                    <el-icon :size="11"><Delete /></el-icon>
                  </button>
                </div>
              </div>
            </div>
          </div>

          <!-- Optimistic User Bubble before `start` arrives -->
          <div v-if="showOptimisticUserBubble" class="flex flex-row-reverse gap-3">
            <div
              class="w-9 h-9 rounded-xl overflow-hidden shrink-0 flex items-center justify-center border mt-0.5"
              style="border-color: var(--tavern-accent); background: var(--tavern-accent-soft)"
            >
              <img
                v-if="playerAvatar"
                :src="resolveMediaUrl(playerAvatar)"
                :alt="playerName"
                class="w-full h-full object-cover"
              />
              <span v-else class="text-xs font-bold" style="color: var(--tavern-accent-bright)">
                {{ playerName.slice(0, 1).toUpperCase() }}
              </span>
            </div>
            <div class="max-w-[84%] flex flex-col items-end">
              <div class="flex items-center gap-2 mb-1 px-1 text-[11px]" style="color: var(--tavern-text-muted)">
                <span class="font-semibold" style="color: var(--tavern-text-secondary)">{{ playerName }}</span>
                <span>发送中</span>
              </div>
              <div
                class="rounded-2xl px-4 py-3 border"
                style="background: var(--tavern-accent-soft); border-color: var(--tavern-border); border-top-right-radius: 6px"
              >
                <MarkdownContent :content="pendingUserContent" />
              </div>
            </div>
          </div>

          <!-- Live Streaming Assistant Typewriter Bubble -->
          <div
            v-if="streaming"
            class="flex flex-row gap-3"
            data-testid="streaming-assistant-bubble"
          >
            <div
              class="w-9 h-9 rounded-xl overflow-hidden shrink-0 flex items-center justify-center border mt-0.5 tavern-amber-glow"
              style="border-color: var(--tavern-accent); background: var(--tavern-surface-strong)"
            >
              <img
                v-if="characterAvatar"
                :src="resolveMediaUrl(characterAvatar)"
                :alt="characterName"
                class="w-full h-full object-cover"
              />
              <span v-else class="text-xs font-bold" style="color: var(--tavern-accent-bright)">
                {{ characterName.slice(0, 1) }}
              </span>
            </div>

            <div class="max-w-[84%] min-w-0 flex flex-col items-start">
              <div class="flex items-center gap-2 mb-1 px-1 text-[11px]" style="color: var(--tavern-text-muted)">
                <span class="font-semibold" style="color: var(--tavern-text-secondary)">{{ characterName }}</span>
                <span class="px-1.5 py-0.2 rounded tavern-badge-gold text-[10px]">
                  {{ stopping ? '正在中断并保留已生成文本...' : '正在流式演绎...' }}
                </span>
              </div>

              <div
                class="rounded-2xl px-4 py-3 border min-w-[140px]"
                style="background: var(--tavern-surface-strong); border-color: var(--tavern-border); border-top-left-radius: 6px"
              >
                <MarkdownContent
                  v-if="streamingContent"
                  :content="streamingContent"
                  :streaming="true"
                />
                <div
                  v-else
                  class="flex items-center gap-1.5 py-1 text-xs"
                  style="color: var(--tavern-text-secondary)"
                >
                  <span class="tavern-dot" />
                  <span class="tavern-dot" style="animation-delay: 0.18s" />
                  <span class="tavern-dot" style="animation-delay: 0.36s" />
                  <span class="ml-1">角色正在思索回应…</span>
                </div>
              </div>
            </div>
          </div>
        </div>

        <!-- Bottom Message Composer -->
        <footer
          class="p-3.5 border-t shrink-0 space-y-2"
          style="background: rgba(0, 0, 0, 0.18); border-color: var(--tavern-border-subtle)"
        >
          <!-- Active Fork Banner -->
          <div
            v-if="forkTargetNode"
            class="rounded-xl px-3 py-2 border flex items-center justify-between gap-2 flex-wrap text-xs"
            style="background: var(--tavern-accent-soft); border-color: var(--tavern-accent)"
            data-testid="fork-mode-banner"
          >
            <div class="flex items-center gap-2 min-w-0">
              <el-icon :size="14" style="color: var(--tavern-accent-bright)"><Share /></el-icon>
              <span class="font-semibold shrink-0" style="color: var(--tavern-accent-bright)">
                平行分支模式 · 从节点 #{{ forkTargetNode.id }} 分叉
              </span>
              <input
                v-model="forkBranchLabel"
                type="text"
                maxlength="128"
                placeholder="可选：分支标签（如 黑化线）"
                class="px-2 py-0.5 rounded-lg border text-xs outline-none w-44"
                style="background: var(--tavern-surface-strong); border-color: var(--tavern-border); color: var(--tavern-text-primary)"
                data-testid="fork-branch-label-input"
              />
            </div>
            <button
              type="button"
              class="inline-flex items-center gap-1 px-2 py-0.5 rounded-lg border-0 bg-transparent cursor-pointer hover:bg-white/10 text-xs"
              style="color: var(--tavern-text-secondary)"
              @click="emit('cancel-fork')"
            >
              <el-icon :size="12"><Close /></el-icon>
              <span>退出分叉</span>
            </button>
          </div>

          <div
            class="rounded-xl p-2 border flex flex-col gap-2 transition-colors"
            style="background: var(--tavern-surface); border-color: var(--tavern-border)"
          >
            <textarea
              ref="composerInputRef"
              v-model="draftInput"
              rows="2"
              :disabled="streaming"
              :placeholder="
                forkTargetNode
                  ? `在节点 #${forkTargetNode.id} 处输入你的新抉择，将开启独立平行时间线（Enter 发送）...`
                  : '输入你的台词或行动描写（Enter 发送，Shift + Enter 换行）...'
              "
              class="w-full resize-none bg-transparent border-0 outline-none text-sm leading-relaxed px-2 py-1"
              style="color: var(--tavern-text-primary); font-family: inherit"
              data-testid="chat-composer-input"
              @keydown="handleKeydown"
            />

            <div class="flex items-center justify-between gap-2 px-1">
              <div class="text-[11px] truncate" style="color: var(--tavern-text-muted)">
                <span v-if="streaming">
                  SSE 流式推送中 · 点击右侧「停止生成」可立即中断上游请求并保留已输出内容
                </span>
                <span v-else-if="forkTargetNode">
                  将继承节点 #{{ forkTargetNode.id }} 的 RPG 状态快照，原分支完整保留
                </span>
                <span v-else>
                  当前扮演：{{ playerName }} · 支持 Markdown 排版与随时回档分叉
                </span>
              </div>

              <div class="flex items-center gap-2 shrink-0">
                <el-button
                  v-if="streaming"
                  type="danger"
                  :loading="stopping"
                  :icon="VideoPause"
                  data-testid="stop-generation-btn"
                  @click="emit('stop-generation')"
                >
                  {{ stopping ? '停止中...' : '停止生成' }}
                </el-button>
                <el-button
                  v-else
                  type="primary"
                  :disabled="!draftInput.trim()"
                  :icon="Promotion"
                  data-testid="send-message-btn"
                  @click="handleSend"
                >
                  {{ forkTargetNode ? '分叉发送' : '发送' }}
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
.bubble-action-btn {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  padding: 2px 7px;
  border-radius: 7px;
  font-size: 11px;
  border: 1px solid var(--tavern-border-subtle);
  background: var(--tavern-surface);
  color: var(--tavern-text-secondary);
  cursor: pointer;
  transition: all 0.16s ease;
}

.bubble-action-btn:hover:not(:disabled) {
  border-color: var(--tavern-accent);
  color: var(--tavern-accent-bright);
  background: var(--tavern-accent-soft);
}

.bubble-action-btn--danger:hover:not(:disabled) {
  border-color: rgba(248, 113, 113, 0.55);
  color: #f87171;
  background: rgba(239, 68, 68, 0.14);
}

.bubble-action-btn:disabled {
  opacity: 0.35;
  cursor: not-allowed;
}

.tavern-dot {
  width: 6px;
  height: 6px;
  border-radius: 9999px;
  background: var(--tavern-accent-bright);
  display: inline-block;
  animation: tavern-pulse 1.1s infinite ease-in-out;
}

@keyframes tavern-pulse {
  0%,
  80%,
  100% {
    opacity: 0.25;
    transform: scale(0.8);
  }
  40% {
    opacity: 1;
    transform: scale(1.1);
  }
}
</style>
