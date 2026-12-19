<script setup lang="ts">
import { computed, ref } from 'vue'
import {
  ChatLineSquare,
  Cpu,
  Delete,
  Edit,
  Plus,
  Reading,
  User
} from '@element-plus/icons-vue'
import { resolveMediaUrl } from '@/api/http'
import type { Persona } from '@/types/api'
import type {
  ChatSessionDetail,
  ChatSessionSummary,
  MatchedWorldbookEntryInfo
} from '@/types/chat'
import type { ModelConfigResponse } from '@/types/model'
import type { WorldbookResponse } from '@/types/worldbook'

const props = defineProps<{
  sessions: ChatSessionSummary[]
  activeDetail: ChatSessionDetail | null
  models: ModelConfigResponse[]
  personas: Persona[]
  allWorldbooks: WorldbookResponse[]
  lastMatchedEntries: MatchedWorldbookEntryInfo[]
  loadingSessions?: boolean
  updatingSession?: boolean
  streaming?: boolean
}>()

const emit = defineEmits<{
  (e: 'create-new'): void
  (e: 'select-session', sessionId: number): void
  (e: 'rename-session', session: ChatSessionSummary): void
  (e: 'delete-session', session: ChatSessionSummary): void
  (e: 'change-model', modelConfigId: number): void
  (e: 'change-persona', personaId: number | null): void
  (e: 'mount-worldbook', worldbookId: number): void
  (e: 'unmount-worldbook', worldbookId: number): void
  (e: 'toggle-entry', entryId: number, enabled: boolean): void
}>()

const activeTab = ref<'sessions' | 'context'>('sessions')
const expandedWorldbooks = ref<Record<number, boolean>>({})
const selectedMountWbId = ref<number | null>(null)

const mountedIds = computed(() =>
  new Set((props.activeDetail?.mountedWorldbooks || []).map((wb) => wb.id))
)

const unmountedWorldbooks = computed(() =>
  props.allWorldbooks.filter((wb) => !mountedIds.value.has(wb.id))
)

const matchedEntryIdSet = computed(
  () => new Set(props.lastMatchedEntries.map((m) => m.entryId))
)

const activeModelId = computed(() => props.activeDetail?.model?.id ?? null)
const activePersonaId = computed(() => props.activeDetail?.persona?.id ?? null)

function isWbExpanded(wbId: number): boolean {
  if (expandedWorldbooks.value[wbId] === undefined) {
    return true
  }
  return expandedWorldbooks.value[wbId]
}

function toggleWbExpand(wbId: number) {
  expandedWorldbooks.value[wbId] = !isWbExpanded(wbId)
}

function handleMountSelect(wbId: number | null) {
  if (!wbId) return
  emit('mount-worldbook', wbId)
  selectedMountWbId.value = null
}

function handlePersonaChange(val: number | string | null | undefined) {
  if (val === '' || val === null || val === undefined) {
    emit('change-persona', null)
  } else {
    emit('change-persona', Number(val))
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
    class="tavern-glass rounded-2xl flex flex-col h-full min-h-0 overflow-hidden"
    data-testid="chat-left-sidebar"
  >
    <!-- Top New Session CTA + Mode Tabs -->
    <div class="p-3.5 border-b space-y-3 shrink-0" style="border-color: var(--tavern-border-subtle)">
      <el-button
        type="primary"
        class="w-full"
        :icon="Plus"
        data-testid="open-new-session-btn"
        @click="emit('create-new')"
      >
        开启新对话
      </el-button>

      <div
        class="grid grid-cols-2 p-1 rounded-xl gap-1"
        style="background: rgba(0, 0, 0, 0.22); border: 1px solid var(--tavern-border-subtle)"
      >
        <button
          type="button"
          class="py-1.5 px-2 rounded-lg text-xs font-semibold border-0 cursor-pointer transition-all flex items-center justify-center gap-1.5"
          :style="
            activeTab === 'sessions'
              ? { background: 'var(--tavern-accent-soft)', color: 'var(--tavern-accent-bright)' }
              : { background: 'transparent', color: 'var(--tavern-text-secondary)' }
          "
          data-testid="left-tab-sessions"
          @click="activeTab = 'sessions'"
        >
          <el-icon :size="13"><ChatLineSquare /></el-icon>
          <span>会话 ({{ sessions.length }})</span>
        </button>
        <button
          type="button"
          class="py-1.5 px-2 rounded-lg text-xs font-semibold border-0 cursor-pointer transition-all flex items-center justify-center gap-1.5"
          :style="
            activeTab === 'context'
              ? { background: 'var(--tavern-accent-soft)', color: 'var(--tavern-accent-bright)' }
              : { background: 'transparent', color: 'var(--tavern-text-secondary)' }
          "
          data-testid="left-tab-context"
          @click="activeTab = 'context'"
        >
          <el-icon :size="13"><Reading /></el-icon>
          <span>模型与世界书</span>
        </button>
      </div>
    </div>

    <!-- Tab 1: Sessions List -->
    <div
      v-if="activeTab === 'sessions'"
      class="flex-1 overflow-y-auto p-2.5 space-y-2 min-h-0"
    >
      <div v-if="loadingSessions" class="py-8 text-center text-xs" style="color: var(--tavern-text-muted)">
        正在加载酒馆会话...
      </div>

      <div
        v-else-if="sessions.length === 0"
        class="py-10 px-4 text-center space-y-2"
      >
        <div class="text-sm font-medium" style="color: var(--tavern-text-secondary)">
          还没有正在进行的对话
        </div>
        <p class="text-xs m-0" style="color: var(--tavern-text-muted)">
          点击上方「开启新对话」，挑选角色卡、玩家人设与模型开启冒险。
        </p>
      </div>

      <div
        v-for="item in sessions"
        :key="item.id"
        class="group rounded-xl p-2.5 border cursor-pointer transition-all"
        :style="
          activeDetail?.session.id === item.id
            ? {
                background: 'var(--tavern-accent-soft)',
                borderColor: 'var(--tavern-accent)'
              }
            : {
                background: 'var(--tavern-surface)',
                borderColor: 'var(--tavern-border-subtle)'
              }
        "
        :data-testid="`session-item-${item.id}`"
        @click="emit('select-session', item.id)"
      >
        <div class="flex items-start gap-2.5">
          <div
            class="w-9 h-9 rounded-lg overflow-hidden shrink-0 flex items-center justify-center border"
            style="border-color: var(--tavern-border); background: var(--tavern-accent-soft)"
          >
            <img
              v-if="item.characterAvatarUrl"
              :src="resolveMediaUrl(item.characterAvatarUrl)"
              :alt="item.characterName"
              class="w-full h-full object-cover"
            />
            <span v-else class="text-xs font-bold" style="color: var(--tavern-accent-bright)">
              {{ item.characterName.slice(0, 1) }}
            </span>
          </div>

          <div class="min-w-0 flex-1">
            <div class="flex items-center justify-between gap-1">
              <div
                class="text-xs font-bold truncate"
                style="color: var(--tavern-text-primary)"
              >
                {{ item.title }}
              </div>
              <div class="flex items-center gap-0.5 opacity-80 group-hover:opacity-100 shrink-0">
                <button
                  type="button"
                  class="p-1 rounded bg-transparent border-0 cursor-pointer hover:bg-white/10"
                  style="color: var(--tavern-text-secondary)"
                  title="重命名会话"
                  @click.stop="emit('rename-session', item)"
                >
                  <el-icon :size="12"><Edit /></el-icon>
                </button>
                <button
                  type="button"
                  class="p-1 rounded bg-transparent border-0 cursor-pointer hover:bg-red-500/20"
                  style="color: var(--tavern-text-secondary)"
                  title="删除会话"
                  @click.stop="emit('delete-session', item)"
                >
                  <el-icon :size="12"><Delete /></el-icon>
                </button>
              </div>
            </div>

            <div class="flex items-center gap-1.5 mt-0.5 text-[11px]" style="color: var(--tavern-text-muted)">
              <span class="truncate">{{ item.characterName }}</span>
              <span>·</span>
              <span>{{ item.messageCount }} 条</span>
              <span
                v-if="item.lastMessageStatus === 'INTERRUPTED'"
                class="px-1 rounded text-[10px]"
                style="background: rgba(245, 158, 11, 0.18); color: #fbbf24"
              >
                已中断
              </span>
            </div>

            <p
              v-if="item.lastMessagePreview"
              class="text-[11px] m-0 mt-1 line-clamp-1"
              style="color: var(--tavern-text-secondary)"
            >
              {{ item.lastMessagePreview }}
            </p>

            <div class="flex items-center justify-between mt-1 text-[10px]" style="color: var(--tavern-text-muted)">
              <span class="truncate">{{ item.modelConfigName || item.modelName || '默认模型' }}</span>
              <span class="shrink-0">{{ formatShortTime(item.updatedAt) }}</span>
            </div>
          </div>
        </div>
      </div>
    </div>

    <!-- Tab 2: Live Model, Persona & Worldbook Controls -->
    <div
      v-else
      class="flex-1 overflow-y-auto p-3.5 space-y-4 min-h-0"
    >
      <div
        v-if="!activeDetail"
        class="py-10 text-center text-xs"
        style="color: var(--tavern-text-muted)"
      >
        请先选择或创建一个对话会话，即可在此热切换模型、玩家人设与世界书词条。
      </div>

      <template v-else>
        <!-- Hot-swap Model -->
        <div class="space-y-1.5">
          <div class="flex items-center gap-1.5 text-xs font-bold" style="color: var(--tavern-text-primary)">
            <el-icon :size="14" style="color: var(--tavern-accent-bright)"><Cpu /></el-icon>
            <span>模型热切换</span>
          </div>
          <el-select
            :model-value="activeModelId"
            :disabled="updatingSession || streaming"
            size="small"
            class="w-full"
            placeholder="选择模型方案"
            data-testid="hotswap-model-select"
            @change="(val: number) => emit('change-model', val)"
          >
            <el-option
              v-for="model in models"
              :key="model.id"
              :label="model.name"
              :value="model.id"
            >
              <div class="flex items-center justify-between gap-2 h-full">
                <span class="truncate text-xs">{{ model.name }}</span>
                <span
                  v-if="model.isBuiltinMock"
                  class="inline-flex items-center text-[10px] leading-none px-1.5 py-0.5 rounded tavern-badge-gold shrink-0"
                >
                  Mock
                </span>
              </div>
            </el-option>
          </el-select>
          <p class="text-[11px] m-0" style="color: var(--tavern-text-muted)">
            当前标识：{{ activeDetail.model?.modelName || '未配置' }}（下轮回复立即生效）
          </p>
        </div>

        <!-- Hot-swap Persona -->
        <div class="space-y-1.5 pt-3 border-t" style="border-color: var(--tavern-border-subtle)">
          <div class="flex items-center gap-1.5 text-xs font-bold" style="color: var(--tavern-text-primary)">
            <el-icon :size="14" style="color: var(--tavern-accent-bright)"><User /></el-icon>
            <span>玩家人设热切换</span>
          </div>
          <el-select
            :model-value="activePersonaId"
            :disabled="updatingSession || streaming"
            size="small"
            clearable
            class="w-full"
            placeholder="未绑定（使用账号昵称）"
            data-testid="hotswap-persona-select"
            @change="handlePersonaChange"
          >
            <el-option
              v-for="persona in personas"
              :key="persona.id"
              :label="persona.isDefault ? `${persona.name}（默认）` : persona.name"
              :value="persona.id"
            />
          </el-select>
          <p
            v-if="activeDetail.persona?.description"
            class="text-[11px] m-0 line-clamp-2"
            style="color: var(--tavern-text-secondary)"
          >
            {{ activeDetail.persona.description }}
          </p>
        </div>

        <!-- Worldbooks Dynamic Mount & Entry Switches -->
        <div class="space-y-2.5 pt-3 border-t" style="border-color: var(--tavern-border-subtle)">
          <div class="flex items-center justify-between">
            <div class="flex items-center gap-1.5 text-xs font-bold" style="color: var(--tavern-text-primary)">
              <el-icon :size="14" style="color: var(--tavern-accent-bright)"><Reading /></el-icon>
              <span>已挂载世界书 ({{ activeDetail.mountedWorldbooks.length }})</span>
            </div>
          </div>

          <!-- Mount Extra Worldbook -->
          <el-select
            v-model="selectedMountWbId"
            size="small"
            class="w-full"
            :disabled="updatingSession || streaming || unmountedWorldbooks.length === 0"
            :placeholder="
              unmountedWorldbooks.length > 0 ? '+ 临时挂载其他世界书...' : '已挂载全部可用世界书'
            "
            data-testid="mount-worldbook-select"
            @change="handleMountSelect"
          >
            <el-option
              v-for="wb in unmountedWorldbooks"
              :key="wb.id"
              :label="`${wb.title}（${wb.entryCount} 条）`"
              :value="wb.id"
            />
          </el-select>

          <div
            v-if="activeDetail.mountedWorldbooks.length === 0"
            class="rounded-xl p-3 text-center text-[11px]"
            style="background: rgba(0, 0, 0, 0.16); color: var(--tavern-text-muted)"
          >
            当前会话未挂载世界书。可从上方下拉框随时挂载，或前往「世界书管理」创建设定集。
          </div>

          <div
            v-for="wb in activeDetail.mountedWorldbooks"
            :key="wb.id"
            class="rounded-xl border overflow-hidden"
            style="background: var(--tavern-surface); border-color: var(--tavern-border-subtle)"
            :data-testid="`mounted-worldbook-${wb.id}`"
          >
            <div
              class="px-2.5 py-2 flex items-center justify-between gap-2 cursor-pointer"
              style="background: rgba(0, 0, 0, 0.14)"
              @click="toggleWbExpand(wb.id)"
            >
              <div class="min-w-0 flex-1">
                <div class="flex items-center gap-1.5">
                  <span class="text-xs font-semibold truncate" style="color: var(--tavern-text-primary)">
                    {{ wb.title }}
                  </span>
                  <span
                    v-if="wb.isCharacterDefault"
                    class="text-[10px] px-1.5 py-0.2 rounded tavern-badge-gold shrink-0"
                  >
                    默认
                  </span>
                </div>
                <div class="text-[10px] mt-0.5" style="color: var(--tavern-text-muted)">
                  启用 {{ wb.enabledEntryCount }} / {{ wb.entryCount }} 条词条
                </div>
              </div>

              <el-button
                size="small"
                text
                type="danger"
                :disabled="updatingSession || streaming"
                @click.stop="emit('unmount-worldbook', wb.id)"
              >
                卸载
              </el-button>
            </div>

            <div
              v-if="isWbExpanded(wb.id)"
              class="p-2 space-y-1.5 border-t"
              style="border-color: var(--tavern-border-subtle)"
            >
              <div
                v-if="wb.entries.length === 0"
                class="text-[11px] py-1.5 text-center"
                style="color: var(--tavern-text-muted)"
              >
                该世界书暂无词条
              </div>

              <div
                v-for="entry in wb.entries"
                :key="entry.id"
                class="rounded-lg px-2 py-1.5 flex items-start justify-between gap-2 transition-colors"
                :style="
                  matchedEntryIdSet.has(entry.id)
                    ? {
                        background: 'var(--tavern-accent-soft)',
                        border: '1px solid var(--tavern-border)'
                      }
                    : {
                        background: 'rgba(0, 0, 0, 0.12)',
                        border: '1px solid transparent'
                      }
                "
                :data-testid="`session-wb-entry-${entry.id}`"
              >
                <div class="min-w-0 flex-1">
                  <div class="flex items-center gap-1 flex-wrap">
                    <span
                      class="text-[11px] font-medium truncate"
                      :style="{
                        color: entry.effectiveEnabled
                          ? 'var(--tavern-text-primary)'
                          : 'var(--tavern-text-muted)'
                      }"
                    >
                      {{ entry.title }}
                    </span>
                    <span
                      class="text-[9px] px-1 rounded"
                      :class="
                        entry.triggerMode === 'CONSTANT'
                          ? 'tavern-badge-gold'
                          : 'tavern-badge-keyword'
                      "
                    >
                      {{ entry.triggerMode === 'CONSTANT' ? '常驻' : '关键词' }}
                    </span>
                    <span
                      v-if="matchedEntryIdSet.has(entry.id)"
                      class="text-[9px] px-1 rounded font-semibold"
                      style="background: rgba(16, 185, 129, 0.18); color: #34d399"
                    >
                      命中
                    </span>
                  </div>
                  <div
                    v-if="entry.triggerMode === 'KEYWORD' && entry.keywords.length > 0"
                    class="text-[10px] truncate mt-0.5"
                    style="color: var(--tavern-text-muted)"
                    :title="entry.keywords.join(' / ')"
                  >
                    词：{{ entry.keywords.join(' · ') }}
                  </div>
                </div>

                <el-switch
                  :model-value="entry.effectiveEnabled"
                  size="small"
                  :disabled="updatingSession || streaming"
                  @change="(val: string | number | boolean) => emit('toggle-entry', entry.id, Boolean(val))"
                />
              </div>
            </div>
          </div>
        </div>
      </template>
    </div>
  </aside>
</template>
