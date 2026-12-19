<script setup lang="ts">
import { computed, ref } from 'vue'
import {
  CollectionTag,
  Cpu,
  Goods,
  Reading,
  StarFilled,
  User
} from '@element-plus/icons-vue'
import { resolveMediaUrl } from '@/api/http'
import { useAuthStore } from '@/stores/auth'
import type {
  ChatSessionDetail,
  MatchedWorldbookEntryInfo
} from '@/types/chat'

const props = defineProps<{
  detail: ChatSessionDetail | null
  lastMatchedEntries: MatchedWorldbookEntryInfo[]
  lastTrimmedHistoryCount: number
  lastEstimatedTokens: number | null
  lastEffectiveBudget: number | null
}>()

const authStore = useAuthStore()
const showFullBio = ref(false)

const character = computed(() => props.detail?.character ?? null)
const rpgSchema = computed(() => character.value?.rpgSchema ?? null)
const rpgEnabled = computed(() => Boolean(rpgSchema.value?.enabled))
const rpgState = computed(() => props.detail?.activeRpgState ?? null)

const rpgModeLabel = computed(() => {
  if (!rpgEnabled.value) return '纯剧情扮演'
  switch (rpgSchema.value?.mode) {
    case 'ROMANCE':
      return '恋爱养成'
    case 'TRPG':
      return '跑团冒险'
    default:
      return '自定义 RPG'
  }
})

const statItems = computed(() => {
  const defs = rpgSchema.value?.stats || []
  const currentStats = rpgState.value?.stats || {}
  return defs.map((def) => {
    const val =
      typeof currentStats[def.key] === 'number'
        ? currentStats[def.key]
        : def.initialValue
    const span = Math.max(1, def.maxValue - def.minValue)
    const pct = Math.max(0, Math.min(100, Math.round(((val - def.minValue) / span) * 100)))
    return {
      key: def.key,
      label: def.label,
      value: val,
      minValue: def.minValue,
      maxValue: def.maxValue,
      percent: pct
    }
  })
})

const statusTags = computed(() => {
  if (rpgState.value?.statusTags && rpgState.value.statusTags.length > 0) {
    return rpgState.value.statusTags
  }
  return rpgSchema.value?.statusTags || []
})

const inventoryItems = computed(() => {
  if (rpgState.value?.items && rpgState.value.items.length > 0) {
    return rpgState.value.items
  }
  return rpgSchema.value?.initialItems || []
})

const budgetPercent = computed(() => {
  if (props.lastEstimatedTokens === null || !props.lastEffectiveBudget) return 0
  return Math.min(100, Math.round((props.lastEstimatedTokens / props.lastEffectiveBudget) * 100))
})

const playerDisplayName = computed(
  () =>
    props.detail?.persona?.name ||
    authStore.user?.nickname ||
    authStore.user?.username ||
    '旅人'
)
</script>

<template>
  <aside
    class="tavern-glass rounded-2xl flex flex-col h-full min-h-0 overflow-hidden"
    data-testid="chat-right-sidebar"
  >
    <div
      v-if="!detail"
      class="flex-1 flex flex-col items-center justify-center p-6 text-center space-y-2"
    >
      <div class="text-sm font-semibold" style="color: var(--tavern-text-secondary)">
        角色档案与状态区
      </div>
      <p class="text-xs m-0" style="color: var(--tavern-text-muted)">
        选择或开启对话后，这里将展示角色主头像、当前人设、世界书命中上下文以及 RPG 基础状态。
      </p>
    </div>

    <div v-else class="flex-1 overflow-y-auto p-3.5 space-y-4 min-h-0">
      <!-- Character Main Portrait Card -->
      <div
        class="rounded-2xl overflow-hidden border"
        style="background: var(--tavern-surface); border-color: var(--tavern-border)"
      >
        <div
          class="relative h-48 w-full flex items-center justify-center overflow-hidden"
          style="background: radial-gradient(circle at 50% 35%, rgba(217, 155, 56, 0.24), rgba(16, 13, 20, 0.92))"
        >
          <img
            v-if="character?.avatarUrl || detail.session.characterAvatarUrl"
            :src="resolveMediaUrl(character?.avatarUrl || detail.session.characterAvatarUrl)"
            :alt="character?.name || detail.session.characterName"
            class="w-full h-full object-cover"
            data-testid="right-panel-character-avatar"
          />
          <div
            v-else
            class="w-20 h-20 rounded-2xl flex items-center justify-center text-3xl font-bold tavern-amber-glow"
            style="background: var(--tavern-accent-soft); color: var(--tavern-accent-bright)"
          >
            {{ (character?.name || detail.session.characterName).slice(0, 1) }}
          </div>

          <div
            class="absolute inset-x-0 bottom-0 px-3.5 py-2.5"
            style="background: linear-gradient(to top, rgba(13, 11, 16, 0.92), transparent)"
          >
            <div class="flex items-center justify-between gap-2">
              <div class="text-base font-bold truncate" style="color: #f4ede2">
                {{ character?.name || detail.session.characterName }}
              </div>
              <span class="text-[10px] px-2 py-0.5 rounded-full tavern-badge-gold shrink-0">
                {{ rpgModeLabel }}
              </span>
            </div>
          </div>
        </div>

        <div class="p-3 space-y-2">
          <div v-if="character?.tags && character.tags.length > 0" class="flex flex-wrap gap-1">
            <span
              v-for="tag in character.tags"
              :key="tag"
              class="text-[10px] px-2 py-0.5 rounded-full"
              style="background: rgba(255, 255, 255, 0.06); color: var(--tavern-text-secondary); border: 1px solid var(--tavern-border-subtle)"
            >
              #{{ tag }}
            </span>
          </div>

          <p
            v-if="character?.description"
            class="text-xs m-0 leading-relaxed"
            :class="showFullBio ? '' : 'line-clamp-3'"
            style="color: var(--tavern-text-secondary)"
          >
            {{ character.description }}
          </p>

          <p
            v-if="showFullBio && character?.scenario"
            class="text-xs m-0 pt-1.5 border-t leading-relaxed"
            style="border-color: var(--tavern-border-subtle); color: var(--tavern-text-muted)"
          >
            <strong style="color: var(--tavern-accent-bright)">场景：</strong>{{ character.scenario }}
          </p>

          <button
            v-if="character?.description || character?.scenario"
            type="button"
            class="text-[11px] bg-transparent border-0 p-0 cursor-pointer"
            style="color: var(--tavern-accent-bright)"
            @click="showFullBio = !showFullBio"
          >
            {{ showFullBio ? '收起角色简介' : '展开场景与简介' }}
          </button>
        </div>
      </div>

      <!-- Basic Session & Context Status Section -->
      <div
        class="rounded-xl p-3 space-y-2.5 border"
        style="background: var(--tavern-surface); border-color: var(--tavern-border-subtle)"
      >
        <div class="text-xs font-bold flex items-center gap-1.5" style="color: var(--tavern-text-primary)">
          <el-icon :size="14" style="color: var(--tavern-accent-bright)"><Cpu /></el-icon>
          <span>基础会话状态</span>
        </div>

        <div class="space-y-1.5 text-xs">
          <div class="flex items-center justify-between gap-2">
            <span style="color: var(--tavern-text-muted)">当前模型</span>
            <span class="font-medium truncate max-w-[165px]" style="color: var(--tavern-text-primary)">
              {{ detail.model?.name || '默认模型' }}
            </span>
          </div>
          <div class="flex items-center justify-between gap-2">
            <span class="inline-flex items-center gap-1" style="color: var(--tavern-text-muted)">
              <el-icon :size="12"><User /></el-icon>
              玩家身份
            </span>
            <span class="font-medium truncate max-w-[165px]" style="color: var(--tavern-text-primary)">
              {{ playerDisplayName }}
            </span>
          </div>
          <div class="flex items-center justify-between gap-2">
            <span style="color: var(--tavern-text-muted)">当前主线消息</span>
            <span class="font-medium" style="color: var(--tavern-text-primary)">
              {{ detail.messages.length }} 条
            </span>
          </div>
          <div class="flex items-center justify-between gap-2">
            <span style="color: var(--tavern-text-muted)">上下文预算</span>
            <span class="font-medium" style="color: var(--tavern-text-primary)">
              {{
                lastEstimatedTokens !== null && lastEffectiveBudget !== null
                  ? `${lastEstimatedTokens} / ${lastEffectiveBudget} tok`
                  : `${detail.contextBudget.maxContextTokens} tok`
              }}
            </span>
          </div>
        </div>

        <!-- Token Budget Usage Bar -->
        <div v-if="lastEstimatedTokens !== null && lastEffectiveBudget !== null" class="space-y-1">
          <div class="h-1.5 rounded-full overflow-hidden" style="background: rgba(255, 255, 255, 0.08)">
            <div
              class="h-full rounded-full transition-all duration-300"
              :style="{
                width: `${budgetPercent}%`,
                background:
                  budgetPercent > 85
                    ? '#f59e0b'
                    : 'linear-gradient(90deg, #d99b38 0%, #f2be66 100%)'
              }"
            />
          </div>
          <div
            v-if="lastTrimmedHistoryCount > 0"
            class="text-[11px]"
            style="color: #93c5fd"
          >
            已按滑动窗口自动裁剪 {{ lastTrimmedHistoryCount }} 条早期历史，核心人设与世界书已完整保留。
          </div>
        </div>

        <!-- Last Turn Matched Worldbook Entries -->
        <div
          v-if="lastMatchedEntries.length > 0"
          class="pt-2 border-t space-y-1.5"
          style="border-color: var(--tavern-border-subtle)"
        >
          <div class="text-[11px] font-semibold flex items-center gap-1" style="color: var(--tavern-text-secondary)">
            <el-icon :size="12" style="color: var(--tavern-accent-bright)"><Reading /></el-icon>
            <span>本轮注入世界书 ({{ lastMatchedEntries.length }})</span>
          </div>
          <div class="flex flex-wrap gap-1">
            <span
              v-for="item in lastMatchedEntries"
              :key="item.entryId"
              class="text-[10px] px-2 py-0.5 rounded-full"
              :class="item.triggerMode === 'CONSTANT' ? 'tavern-badge-gold' : 'tavern-badge-keyword'"
              :title="
                item.matchedKeyword
                  ? `${item.worldbookTitle} · 命中关键词「${item.matchedKeyword}」`
                  : `${item.worldbookTitle} · 常驻词条`
              "
            >
              {{ item.entryTitle }}
              <template v-if="item.matchedKeyword">({{ item.matchedKeyword }})</template>
            </span>
          </div>
        </div>
      </div>

      <!-- RPG Baseline Status Preview -->
      <div
        class="rounded-xl p-3 space-y-3 border"
        style="background: var(--tavern-surface); border-color: var(--tavern-border-subtle)"
      >
        <div class="flex items-center justify-between">
          <div class="text-xs font-bold flex items-center gap-1.5" style="color: var(--tavern-text-primary)">
            <el-icon :size="14" style="color: var(--tavern-accent-bright)"><StarFilled /></el-icon>
            <span>角色基础 RPG 状态</span>
          </div>
          <span class="text-[10px] px-1.5 py-0.5 rounded tavern-badge-gold">
            {{ rpgModeLabel }}
          </span>
        </div>

        <div
          v-if="!rpgEnabled"
          class="text-xs py-2"
          style="color: var(--tavern-text-muted)"
        >
          该角色卡当前为纯剧情扮演模式，未启用 RPG 数值与物品栏体系。
        </div>

        <template v-else>
          <!-- Numeric Stats -->
          <div v-if="statItems.length > 0" class="space-y-2">
            <div v-for="stat in statItems" :key="stat.key" class="space-y-1">
              <div class="flex items-center justify-between text-xs">
                <span style="color: var(--tavern-text-secondary)">{{ stat.label }}</span>
                <span class="font-bold" style="color: var(--tavern-accent-bright)">
                  {{ stat.value }}
                  <span class="text-[10px] font-normal" style="color: var(--tavern-text-muted)">
                    / {{ stat.maxValue }}
                  </span>
                </span>
              </div>
              <div class="h-1.5 rounded-full overflow-hidden" style="background: rgba(255, 255, 255, 0.08)">
                <div
                  class="h-full rounded-full transition-all duration-300"
                  :style="{
                    width: `${stat.percent}%`,
                    background: 'linear-gradient(90deg, #b97d22 0%, #f2be66 100%)'
                  }"
                />
              </div>
            </div>
          </div>

          <!-- Status Tags -->
          <div v-if="statusTags.length > 0" class="space-y-1.5 pt-2 border-t" style="border-color: var(--tavern-border-subtle)">
            <div class="text-[11px] flex items-center gap-1" style="color: var(--tavern-text-muted)">
              <el-icon :size="12"><CollectionTag /></el-icon>
              <span>状态标签</span>
            </div>
            <div class="flex flex-wrap gap-1">
              <span
                v-for="tag in statusTags"
                :key="tag"
                class="text-[11px] px-2 py-0.5 rounded-full tavern-badge-gold"
              >
                {{ tag }}
              </span>
            </div>
          </div>

          <!-- Inventory Items -->
          <div v-if="inventoryItems.length > 0" class="space-y-1.5 pt-2 border-t" style="border-color: var(--tavern-border-subtle)">
            <div class="text-[11px] flex items-center gap-1" style="color: var(--tavern-text-muted)">
              <el-icon :size="12"><Goods /></el-icon>
              <span>初始物品栏</span>
            </div>
            <div class="flex flex-wrap gap-1.5">
              <span
                v-for="item in inventoryItems"
                :key="item"
                class="text-[11px] px-2 py-0.5 rounded-lg"
                style="background: rgba(255, 255, 255, 0.05); color: var(--tavern-text-primary); border: 1px solid var(--tavern-border-subtle)"
              >
                {{ item }}
              </span>
            </div>
          </div>
        </template>
      </div>
    </div>
  </aside>
</template>
