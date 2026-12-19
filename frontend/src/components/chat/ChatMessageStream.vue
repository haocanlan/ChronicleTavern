<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import {
  ChatDotRound,
  Cpu,
  Edit,
  Plus,
  Promotion,
  Reading,
  User,
  VideoPause,
  WarningFilled
} from '@element-plus/icons-vue'
import MarkdownContent from './MarkdownContent.vue'
import { resolveMediaUrl } from '@/api/http'
import { useAuthStore } from '@/stores/auth'
import type {
  ChatMessageNode,
  ChatSessionDetail,
  MatchedWorldbookEntryInfo
} from '@/types/chat'

const props = defineProps<{
  detail: ChatSessionDetail | null
  loadingDetail?: boolean
  streaming: boolean
  stopping: boolean
  streamingContent: string
  pendingUserContent: string
  lastMatchedEntries: MatchedWorldbookEntryInfo[]
  lastTrimmedHistoryCount: number
  lastEstimatedTokens: number | null
  lastEffectiveBudget: number | null
}>()

const emit = defineEmits<{
  (e: 'create-new'): void
  (e: 'rename-current'): void
  (e: 'send-message', content: string): void
  (e: 'stop-generation'): void
}>()

const authStore = useAuthStore()
const draftInput = ref('')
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
    scrollToBottom(true)
  }
)

watch(
  () => [displayedMessages.value.length, props.streamingContent, props.streaming],
  () => {
    scrollToBottom(false)
  }
)

function handleSend() {
  const trimmed = draftInput.value.trim()
  if (!trimmed || props.streaming || !props.detail) return
  draftInput.value = ''
  userPinnedToBottom.value = true
  emit('send-message', trimmed)
  scrollToBottom(true)
}

function handleKeydown(event: KeyboardEvent) {
  if (event.key === 'Enter' && !event.shiftKey && !event.isComposing) {
    event.preventDefault()
    handleSend()
  }
}

function formatMessageTime(raw: string | null | undefined): string {
  if (!raw) return ''
  const parts = raw.split(' ')
  return parts.length === 2 ? parts[1].slice(0, 5) : raw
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
          选择一位角色卡、玩家人设与模型即可开启酒馆对话，支持动态世界书挂载、Token 预算滑动窗口编排、实时 Markdown 流式打字机与随时停止生成。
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
      <!-- Top Session Info Bar -->
      <header
        class="px-4 py-3 border-b flex items-center justify-between gap-3 shrink-0"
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

        <!-- Live Context Orchestration Pills -->
        <div class="hidden sm:flex items-center gap-1.5 shrink-0">
          <span
            v-if="lastMatchedEntries.length > 0"
            class="text-[11px] px-2.5 py-1 rounded-full tavern-badge-gold"
            :title="lastMatchedEntries.map((e) => e.entryTitle).join('、')"
          >
            命中词条 {{ lastMatchedEntries.length }}
          </span>
          <span
            v-if="lastTrimmedHistoryCount > 0"
            class="text-[11px] px-2.5 py-1 rounded-full"
            style="background: rgba(96, 165, 250, 0.14); color: #93c5fd; border: 1px solid rgba(96, 165, 250, 0.28)"
            title="已按 Token 预算保留核心人设与命中世界书并滑动裁剪早期对话"
          >
            窗口裁剪 {{ lastTrimmedHistoryCount }} 条
          </span>
          <span
            v-if="lastEstimatedTokens !== null && lastEffectiveBudget !== null"
            class="text-[11px] px-2.5 py-1 rounded-full"
            style="background: rgba(255, 255, 255, 0.05); color: var(--tavern-text-secondary); border: 1px solid var(--tavern-border-subtle)"
          >
            ~{{ lastEstimatedTokens }} / {{ lastEffectiveBudget }} tok
          </span>
        </div>
      </header>

      <!-- Scrollable Message Flow -->
      <div
        ref="scrollContainerRef"
        class="flex-1 overflow-y-auto px-4 lg:px-6 py-5 space-y-5 min-h-0"
        @scroll="handleScroll"
      >
        <div
          v-for="(msg, index) in displayedMessages"
          :key="msg.id"
          class="flex gap-3"
          :class="msg.role === 'USER' ? 'flex-row-reverse' : 'flex-row'"
          :data-testid="`chat-message-${msg.role.toLowerCase()}-${index}`"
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
                v-if="characterAvatar"
                :src="resolveMediaUrl(characterAvatar)"
                :alt="characterName"
                class="w-full h-full object-cover"
              />
              <span v-else class="text-xs font-bold" style="color: var(--tavern-accent-bright)">
                {{ characterName.slice(0, 1) }}
              </span>
            </template>
          </div>

          <!-- Bubble -->
          <div
            class="max-w-[84%] min-w-0 flex flex-col"
            :class="msg.role === 'USER' ? 'items-end' : 'items-start'"
          >
            <div class="flex items-center gap-2 mb-1 px-1 text-[11px]" style="color: var(--tavern-text-muted)">
              <span class="font-semibold" style="color: var(--tavern-text-secondary)">
                {{ msg.role === 'USER' ? playerName : characterName }}
              </span>
              <span v-if="index === 0 && msg.role === 'ASSISTANT'" class="px-1.5 py-0.2 rounded tavern-badge-gold text-[10px]">
                开场白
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

            <div
              class="rounded-2xl px-4 py-3 border"
              :style="
                msg.role === 'USER'
                  ? {
                      background: 'var(--tavern-accent-soft)',
                      borderColor: 'var(--tavern-border)',
                      borderTopRightRadius: '6px'
                    }
                  : {
                      background: 'var(--tavern-surface-strong)',
                      borderColor:
                        msg.status === 'INTERRUPTED'
                          ? 'rgba(245, 158, 11, 0.45)'
                          : 'var(--tavern-border-subtle)',
                      borderTopLeftRadius: '6px'
                    }
              "
            >
              <MarkdownContent :content="msg.content" />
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
        class="p-3.5 border-t shrink-0"
        style="background: rgba(0, 0, 0, 0.18); border-color: var(--tavern-border-subtle)"
      >
        <div
          class="rounded-xl p-2 border flex flex-col gap-2 transition-colors"
          style="background: var(--tavern-surface); border-color: var(--tavern-border)"
        >
          <textarea
            v-model="draftInput"
            rows="2"
            :disabled="streaming"
            placeholder="输入你的台词或行动描写（Enter 发送，Shift + Enter 换行）..."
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
              <span v-else>
                当前扮演：{{ playerName }} · 支持 Markdown 排版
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
                发送
              </el-button>
            </div>
          </div>
        </div>
      </footer>
    </template>
  </section>
</template>

<style scoped>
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
