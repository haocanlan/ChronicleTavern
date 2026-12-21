<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  ArrowDown,
  ArrowLeft,
  ArrowRight,
  Check,
  Delete,
  Edit,
  Plus,
  Reading
} from '@element-plus/icons-vue'
import { resolveMediaUrl } from '@/api/http'
import type { ChatSessionDetail, ChatSessionSummary } from '@/types/chat'
import type { WorldbookResponse } from '@/types/worldbook'

const props = defineProps<{
  sessions: ChatSessionSummary[]
  activeDetail: ChatSessionDetail | null
  allWorldbooks: WorldbookResponse[]
  loadingSessions?: boolean
  updatingSession?: boolean
  streaming?: boolean
}>()

const emit = defineEmits<{
  (e: 'create-new'): void
  (e: 'select-session', sessionId: number): void
  (e: 'rename-session', session: ChatSessionSummary): void
  (e: 'delete-session', session: ChatSessionSummary): void
  (e: 'mount-worldbook', worldbookId: number): void
  (e: 'unmount-worldbook', worldbookId: number): void
}>()

const router = useRouter()
const worldbooksExpanded = ref(true)

const mountedIds = computed(
  () => new Set((props.activeDetail?.mountedWorldbooks || []).map((wb) => wb.id))
)

const characterDefaultWorldbookId = computed(
  () => props.activeDetail?.character?.defaultWorldbookId ?? null
)

function handleToggleWorldbook(wbId: number) {
  if (!props.activeDetail || props.updatingSession || props.streaming) return
  if (mountedIds.value.has(wbId)) {
    emit('unmount-worldbook', wbId)
  } else {
    emit('mount-worldbook', wbId)
  }
}

function formatShortTime(raw: string | null | undefined): string {
  if (!raw) return ''
  const parts = raw.split(' ')
  if (parts.length === 2) {
    return `${parts[0].slice(5)} ${parts[1].slice(0, 5)}`
  }
  return raw
}
</script>

<template>
  <aside
    class="flex flex-col h-full min-h-0 overflow-hidden"
    style="background: var(--tavern-bg-sidebar)"
    data-testid="chat-left-sidebar"
  >
    <!-- Minimal 48px Top Header: Back to Scripts + New Chat Icon -->
    <div
      class="h-12 px-3 flex items-center justify-between gap-2 border-b shrink-0"
      style="border-color: var(--tavern-border)"
    >
      <button
        type="button"
        class="h-8 px-2.5 rounded-[6px] border border-transparent bg-transparent inline-flex items-center gap-1.5 text-[13px] font-medium cursor-pointer transition-colors hover:bg-[var(--tavern-bg-hover)] hover:border-[var(--tavern-border-subtle)]"
        style="color: var(--tavern-text-secondary)"
        data-testid="back-to-characters-btn"
        @click="router.push('/characters')"
      >
        <el-icon :size="14"><ArrowLeft /></el-icon>
        <span>剧本库</span>
      </button>

      <button
        type="button"
        class="w-8 h-8 rounded-[6px] border flex items-center justify-center cursor-pointer transition-colors hover:bg-[var(--tavern-bg-hover)]"
        style="
          background: var(--tavern-bg-elevated);
          border-color: var(--tavern-border-subtle);
          color: var(--tavern-accent);
        "
        title="开启新对话"
        data-testid="open-new-session-btn"
        @click="emit('create-new')"
      >
        <el-icon :size="15"><Plus /></el-icon>
      </button>
    </div>

    <!-- Upper Area: Compact Historical Sessions List -->
    <div class="flex-1 overflow-y-auto overscroll-contain px-2 py-2.5 space-y-0.5 min-h-0">
      <div
        v-if="loadingSessions"
        class="py-8 text-center text-xs"
        style="color: var(--tavern-text-muted)"
      >
        正在加载对话记录...
      </div>

      <div
        v-else-if="sessions.length === 0"
        class="py-10 px-4 text-center space-y-1.5"
      >
        <div class="text-[13px] font-medium" style="color: var(--tavern-text-secondary)">
          暂无历史对话
        </div>
        <p class="text-[11.5px] m-0 leading-relaxed" style="color: var(--tavern-text-muted)">
          点击右上角 + 挑选剧本开始新故事
        </p>
      </div>

      <div
        v-for="item in sessions"
        :key="item.id"
        class="group rounded-[6px] px-2.5 py-2 cursor-pointer border transition-colors"
        :style="
          activeDetail?.session.id === item.id
            ? {
                background: 'var(--tavern-accent-soft)',
                borderColor: 'var(--tavern-accent-border)'
              }
            : {
                background: 'transparent',
                borderColor: 'transparent'
              }
        "
        :class="activeDetail?.session.id === item.id ? '' : 'hover:bg-[var(--tavern-bg-elevated)] hover:border-[var(--tavern-border-subtle)]'"
        :data-testid="`session-item-${item.id}`"
        @click="emit('select-session', item.id)"
      >
        <div class="flex items-center gap-2.5">
          <div
            class="w-8 h-8 rounded-[6px] overflow-hidden shrink-0 flex items-center justify-center border"
            :style="{
              borderColor:
                activeDetail?.session.id === item.id
                  ? 'var(--tavern-accent-border)'
                  : 'var(--tavern-border-subtle)',
              background: 'var(--tavern-bg-elevated)'
            }"
          >
            <img
              v-if="item.characterAvatarUrl"
              :src="resolveMediaUrl(item.characterAvatarUrl)"
              :alt="item.characterName"
              class="w-full h-full object-cover"
            />
            <span v-else class="atlas-display text-xs font-bold" style="color: var(--tavern-accent)">
              {{ item.characterName.slice(0, 1) }}
            </span>
          </div>

          <div class="min-w-0 flex-1">
            <div class="flex items-center justify-between gap-1">
              <div
                class="text-[13px] truncate leading-snug"
                :class="activeDetail?.session.id === item.id ? 'font-semibold' : 'font-medium'"
                style="color: var(--tavern-text-primary)"
              >
                {{ item.title }}
              </div>

              <div
                class="flex items-center gap-0.5 opacity-0 group-hover:opacity-100 focus-within:opacity-100 transition-opacity shrink-0"
                @click.stop
              >
                <button
                  type="button"
                  class="w-6 h-6 rounded-[4px] bg-transparent border-0 flex items-center justify-center cursor-pointer hover:bg-[var(--tavern-bg-pill)]"
                  style="color: var(--tavern-text-secondary)"
                  title="重命名会话"
                  @click="emit('rename-session', item)"
                >
                  <el-icon :size="11"><Edit /></el-icon>
                </button>
                <button
                  type="button"
                  class="w-6 h-6 rounded-[4px] bg-transparent border-0 flex items-center justify-center cursor-pointer hover:bg-[var(--tavern-negative-soft)]"
                  style="color: var(--tavern-text-muted)"
                  title="删除会话"
                  @click="emit('delete-session', item)"
                >
                  <el-icon :size="11"><Delete /></el-icon>
                </button>
              </div>
            </div>

            <div
              class="flex items-center justify-between gap-1.5 mt-0.5 text-[11px]"
              style="color: var(--tavern-text-muted)"
            >
              <span class="truncate">{{ item.characterName }}</span>
              <span class="shrink-0 atlas-mono text-[10.5px]">
                {{ formatShortTime(item.updatedAt) }}
              </span>
            </div>
          </div>
        </div>
      </div>
    </div>

    <!-- Lower Area: Collapsible Lightweight Mounted Worldbooks Checklist -->
    <div
      class="border-t shrink-0 flex flex-col"
      style="border-color: var(--tavern-border-subtle)"
      data-testid="left-worldbooks-section"
    >
      <button
        type="button"
        class="w-full px-3.5 py-2.5 border-0 bg-transparent flex items-center justify-between gap-2 cursor-pointer transition-colors hover:bg-[var(--tavern-bg-hover)] text-left"
        data-testid="toggle-worldbooks-drawer-btn"
        @click="worldbooksExpanded = !worldbooksExpanded"
      >
        <div class="flex items-center gap-2 min-w-0">
          <el-icon :size="13" style="color: var(--tavern-accent)">
            <Reading />
          </el-icon>
          <span
            class="text-[12px] font-semibold truncate"
            style="color: var(--tavern-text-secondary)"
          >
            挂载世界观
          </span>
          <span
            v-if="activeDetail && activeDetail.mountedWorldbooks.length > 0"
            class="text-[11px] font-semibold tabular-nums"
            style="color: var(--tavern-accent)"
          >
            {{ activeDetail.mountedWorldbooks.length }}
          </span>
        </div>

        <el-icon :size="12" style="color: var(--tavern-text-muted)">
          <ArrowDown v-if="worldbooksExpanded" />
          <ArrowRight v-else />
        </el-icon>
      </button>

      <div
        v-if="worldbooksExpanded"
        class="px-2 pb-2.5 max-h-52 overflow-y-auto overscroll-contain space-y-0.5"
      >
        <div
          v-if="!activeDetail"
          class="px-2 py-2.5 text-[11.5px]"
          style="color: var(--tavern-text-muted)"
        >
          选择会话后可在此勾选世界观
        </div>

        <div
          v-else-if="allWorldbooks.length === 0"
          class="px-2 py-2.5 flex items-center justify-between gap-2 text-[11.5px]"
          style="color: var(--tavern-text-muted)"
        >
          <span>暂无世界观</span>
          <button
            type="button"
            class="bg-transparent border-0 p-0 text-[11.5px] font-medium cursor-pointer"
            style="color: var(--tavern-accent)"
            @click="router.push('/worldbooks')"
          >
            去创建
          </button>
        </div>

        <button
          v-for="wb in allWorldbooks"
          v-else
          :key="wb.id"
          type="button"
          class="w-full px-2.5 py-2 rounded-lg border-0 bg-transparent flex items-center gap-2.5 text-left cursor-pointer transition-colors hover:bg-[var(--tavern-bg-hover)] disabled:opacity-45 disabled:cursor-not-allowed"
          :disabled="updatingSession || streaming"
          :data-testid="`worldbook-mount-toggle-${wb.id}`"
          @click="handleToggleWorldbook(wb.id)"
        >
          <span
            class="w-4 h-4 rounded-[5px] flex items-center justify-center shrink-0 transition-colors"
            :style="
              mountedIds.has(wb.id)
                ? {
                    background: 'var(--tavern-accent)',
                    color: 'var(--tavern-accent-ink)'
                  }
                : {
                    background: 'transparent',
                    border: '1.5px solid var(--tavern-border-strong)'
                  }
            "
          >
            <el-icon v-if="mountedIds.has(wb.id)" :size="11"><Check /></el-icon>
          </span>

          <div class="min-w-0 flex-1">
            <div class="flex items-center gap-1.5">
              <span
                class="text-[12.5px] truncate"
                :class="mountedIds.has(wb.id) ? 'font-medium' : 'font-normal'"
                :style="{
                  color: mountedIds.has(wb.id)
                    ? 'var(--tavern-text-primary)'
                    : 'var(--tavern-text-secondary)'
                }"
              >
                {{ wb.title }}
              </span>
              <span
                v-if="characterDefaultWorldbookId === wb.id"
                class="text-[10px] shrink-0"
                style="color: var(--tavern-accent)"
              >
                默认
              </span>
            </div>
          </div>

          <span
            class="text-[11px] tabular-nums shrink-0"
            style="color: var(--tavern-text-muted)"
          >
            {{ wb.entryCount }}
          </span>
        </button>
      </div>
    </div>
  </aside>
</template>
