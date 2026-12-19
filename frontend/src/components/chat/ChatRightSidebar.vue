<script setup lang="ts">
import { computed, ref } from 'vue'
import {
  CollectionTag,
  Cpu,
  EditPen,
  Goods,
  Lock,
  Reading,
  StarFilled,
  Trophy,
  User
} from '@element-plus/icons-vue'
import { resolveMediaUrl } from '@/api/http'
import { useAuthStore } from '@/stores/auth'
import { getEmotionMeta, resolveEmotionPortrait } from '@/utils/rpgEmotion'
import type { RpgTriggerRule } from '@/types/character'
import type {
  ChatSessionDetail,
  MatchedWorldbookEntryInfo,
  RpgStatChange,
  RpgStateDelta
} from '@/types/chat'

const props = defineProps<{
  detail: ChatSessionDetail | null
  lastMatchedEntries: MatchedWorldbookEntryInfo[]
  lastTrimmedHistoryCount: number
  lastEstimatedTokens: number | null
  lastEffectiveBudget: number | null
  lastRpgDelta: RpgStateDelta | null
  highlightedItems?: string[]
  streaming?: boolean
}>()

const emit = defineEmits<{
  (e: 'open-rpg-adjust'): void
}>()

const authStore = useAuthStore()
const showFullBio = ref(false)

const character = computed(() => props.detail?.character ?? null)
const rpgSchema = computed(() => character.value?.rpgSchema ?? null)
const rpgEnabled = computed(() => Boolean(rpgSchema.value?.enabled))
const rpgState = computed(() => props.detail?.activeRpgState ?? null)

const currentEmotion = computed(() => (rpgState.value?.emotion || 'neutral').trim().toLowerCase())
const emotionMeta = computed(() => getEmotionMeta(currentEmotion.value))

const activePortrait = computed(() =>
  resolveEmotionPortrait(
    character.value,
    props.detail?.session.characterAvatarUrl,
    rpgEnabled.value ? currentEmotion.value : 'neutral'
  )
)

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

const deltaByStatKey = computed(() => {
  const map = new Map<string, RpgStatChange>()
  if (props.lastRpgDelta?.applied && props.lastRpgDelta.statChanges) {
    for (const sc of props.lastRpgDelta.statChanges) {
      map.set(sc.key, sc)
    }
  }
  return map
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
    const change = deltaByStatKey.value.get(def.key) || null
    const isDangerStat = (def.key === 'hp' || def.key === 'san') && pct <= 25
    return {
      key: def.key,
      label: def.label,
      value: val,
      minValue: def.minValue,
      maxValue: def.maxValue,
      percent: pct,
      change,
      isDangerStat
    }
  })
})

const statusTags = computed(() => {
  if (rpgState.value && Array.isArray(rpgState.value.statusTags)) {
    return rpgState.value.statusTags
  }
  return rpgSchema.value?.statusTags || []
})

const inventoryItems = computed(() => {
  if (rpgState.value && Array.isArray(rpgState.value.items)) {
    return rpgState.value.items
  }
  return rpgSchema.value?.initialItems || []
})

const highlightedItemSet = computed(() => new Set(props.highlightedItems || []))

const milestoneCards = computed(() => {
  const rules = (rpgSchema.value?.triggerRules || []).filter((r) => r.enabled !== false)
  const unlockedSet = new Set(rpgState.value?.unlockedRuleIds || [])
  const activeSet = new Set(rpgState.value?.activeRuleIds || rpgState.value?.unlockedRuleIds || [])
  return rules.map((rule) => {
    const isActive = activeSet.has(rule.id) || (rule.triggerMode === 'ONCE' && unlockedSet.has(rule.id))
    return {
      rule,
      isActive,
      conditionText: formatRuleCondition(rule)
    }
  })
})

const activeMilestoneCount = computed(() => milestoneCards.value.filter((m) => m.isActive).length)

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

function formatRuleCondition(rule: RpgTriggerRule): string {
  const c = rule.condition
  if (!c) return ''
  if (c.type === 'STAT_COMPARE') {
    const statDef = rpgSchema.value?.stats?.find((s) => s.key === c.statKey)
    const label = statDef?.label || c.statKey || '属性'
    return `${label} ${c.operator || '>='} ${c.targetValue ?? 0}`
  }
  if (c.type === 'STATUS_HAS') {
    return `状态包含「${c.tagOrItem || ''}」`
  }
  if (c.type === 'ITEM_HAS') {
    return `持有道具「${c.tagOrItem || ''}」`
  }
  return ''
}

function formatDelta(val: number): string {
  return val > 0 ? `+${val}` : `${val}`
}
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
        角色档案与 RPG 状态面板
      </div>
      <p class="text-xs m-0" style="color: var(--tavern-text-muted)">
        选择或开启对话后，这里将实时呈现情绪差分立绘、RPG 数值进度条、物品栏动画、已解锁里程碑与手动纠偏入口。
      </p>
    </div>

    <div v-else class="flex-1 overflow-y-auto p-3.5 space-y-4 min-h-0">
      <!-- Character Emotion-Reactive Portrait Card -->
      <div
        class="rounded-2xl overflow-hidden border transition-all duration-500"
        :style="{
          background: 'var(--tavern-surface)',
          borderColor: rpgEnabled ? emotionMeta.borderColor : 'var(--tavern-border)',
          boxShadow: rpgEnabled ? emotionMeta.auraShadow : 'none'
        }"
        data-testid="right-panel-portrait-card"
      >
        <div
          class="relative h-48 w-full flex items-center justify-center overflow-hidden transition-all duration-500"
          :style="{
            background: rpgEnabled
              ? emotionMeta.backdropGradient
              : 'radial-gradient(circle at 50% 35%, rgba(217, 155, 56, 0.24), rgba(16, 13, 20, 0.92))'
          }"
        >
          <Transition name="portrait-fade" mode="out-in">
            <img
              v-if="activePortrait.url"
              :key="activePortrait.url"
              :src="resolveMediaUrl(activePortrait.url)"
              :alt="character?.name || detail.session.characterName"
              class="w-full h-full object-cover"
              data-testid="right-panel-character-avatar"
            />
            <div
              v-else
              key="fallback-initial"
              class="w-20 h-20 rounded-2xl flex items-center justify-center text-3xl font-bold tavern-amber-glow"
              style="background: var(--tavern-accent-soft); color: var(--tavern-accent-bright)"
            >
              {{ (character?.name || detail.session.characterName).slice(0, 1) }}
            </div>
          </Transition>

          <!-- Live Emotion Badge -->
          <div
            v-if="rpgEnabled"
            class="absolute top-2.5 right-2.5 px-2.5 py-1 rounded-full text-[11px] font-semibold flex items-center gap-1.5 backdrop-blur-md transition-all duration-300"
            :style="{
              background: 'rgba(13, 11, 16, 0.72)',
              color: emotionMeta.color,
              border: `1px solid ${emotionMeta.borderColor}`
            }"
            data-testid="right-panel-emotion-badge"
          >
            <span
              class="w-2 h-2 rounded-full animate-pulse"
              :style="{ background: emotionMeta.color }"
            />
            <span>{{ emotionMeta.label }}</span>
            <span class="text-[9px] opacity-75">
              {{ activePortrait.isEmotionSprite ? '差分立绘' : '微光联动' }}
            </span>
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

      <!-- Dynamic RPG Status Engine Panel -->
      <div
        class="rounded-xl p-3 space-y-3 border"
        style="background: var(--tavern-surface); border-color: var(--tavern-border-subtle)"
        data-testid="right-panel-rpg-card"
      >
        <div class="flex items-center justify-between gap-2">
          <div class="text-xs font-bold flex items-center gap-1.5" style="color: var(--tavern-text-primary)">
            <el-icon :size="14" style="color: var(--tavern-accent-bright)"><StarFilled /></el-icon>
            <span>RPG 动态状态面板</span>
          </div>
          <el-button
            v-if="rpgEnabled"
            size="small"
            type="primary"
            plain
            :icon="EditPen"
            :disabled="streaming"
            data-testid="open-rpg-adjust-btn"
            @click="emit('open-rpg-adjust')"
          >
            手动微调
          </el-button>
          <span v-else class="text-[10px] px-1.5 py-0.5 rounded tavern-badge-gold">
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
          <!-- Latest Turn Change Reason Banner -->
          <div
            v-if="lastRpgDelta && lastRpgDelta.reason"
            class="rounded-lg px-2.5 py-2 text-[11px] leading-relaxed border"
            :style="
              lastRpgDelta.degraded
                ? {
                    background: 'rgba(148, 163, 184, 0.1)',
                    borderColor: 'var(--tavern-border-subtle)',
                    color: 'var(--tavern-text-muted)'
                  }
                : {
                    background: 'var(--tavern-accent-soft)',
                    borderColor: 'var(--tavern-border)',
                    color: 'var(--tavern-text-secondary)'
                  }
            "
            data-testid="rpg-last-reason"
          >
            <div class="flex items-center justify-between gap-1 mb-0.5">
              <span class="font-semibold" style="color: var(--tavern-accent-bright)">
                {{ lastRpgDelta.source === 'MANUAL' ? '最近手动纠偏' : '最近变动原因' }}
              </span>
              <span v-if="lastRpgDelta.degraded" class="text-[10px]">降级沿用</span>
            </div>
            <div>{{ lastRpgDelta.reason }}</div>
          </div>

          <!-- Numeric Stats with Animated Progress Bars & Delta Pills -->
          <div v-if="statItems.length > 0" class="space-y-2.5">
            <div
              v-for="stat in statItems"
              :key="stat.key"
              class="space-y-1"
              :data-testid="`rpg-stat-row-${stat.key}`"
            >
              <div class="flex items-center justify-between gap-1 text-xs">
                <span class="truncate" style="color: var(--tavern-text-secondary)">{{ stat.label }}</span>
                <div class="flex items-center gap-1.5 shrink-0">
                  <span
                    v-if="stat.change && stat.change.actualDelta !== 0"
                    class="text-[10px] px-1.5 py-0.2 rounded-full font-bold"
                    :class="stat.change.actualDelta > 0 ? 'rpg-badge-pos' : 'rpg-badge-neg'"
                    :title="stat.change.clamped ? '已按属性上下限自动裁剪' : undefined"
                  >
                    {{ formatDelta(stat.change.actualDelta) }}
                  </span>
                  <span class="font-bold" style="color: var(--tavern-accent-bright)">
                    {{ stat.value }}
                    <span class="text-[10px] font-normal" style="color: var(--tavern-text-muted)">
                      / {{ stat.maxValue }}
                    </span>
                  </span>
                </div>
              </div>
              <div class="h-2 rounded-full overflow-hidden" style="background: rgba(255, 255, 255, 0.08)">
                <div
                  class="h-full rounded-full transition-all duration-500 ease-out"
                  :style="{
                    width: `${stat.percent}%`,
                    background: stat.isDangerStat
                      ? 'linear-gradient(90deg, #dc2626 0%, #f87171 100%)'
                      : 'linear-gradient(90deg, #b97d22 0%, #f2be66 100%)'
                  }"
                />
              </div>
            </div>
          </div>

          <!-- Status Tags with Animated Transitions -->
          <div class="space-y-1.5 pt-2 border-t" style="border-color: var(--tavern-border-subtle)">
            <div class="text-[11px] flex items-center justify-between" style="color: var(--tavern-text-muted)">
              <span class="inline-flex items-center gap-1">
                <el-icon :size="12"><CollectionTag /></el-icon>
                <span>状态标签</span>
              </span>
              <span>{{ statusTags.length }}</span>
            </div>
            <TransitionGroup
              name="rpg-chip"
              tag="div"
              class="flex flex-wrap gap-1.5 min-h-[22px]"
            >
              <span
                v-for="tag in statusTags"
                :key="tag"
                class="text-[11px] px-2 py-0.5 rounded-full tavern-badge-gold"
              >
                {{ tag }}
              </span>
            </TransitionGroup>
            <div v-if="statusTags.length === 0" class="text-[11px]" style="color: var(--tavern-text-muted)">
              暂无状态标签
            </div>
          </div>

          <!-- Inventory Items with Add/Remove Animations -->
          <div class="space-y-1.5 pt-2 border-t" style="border-color: var(--tavern-border-subtle)">
            <div class="text-[11px] flex items-center justify-between" style="color: var(--tavern-text-muted)">
              <span class="inline-flex items-center gap-1">
                <el-icon :size="12"><Goods /></el-icon>
                <span>物品栏</span>
              </span>
              <span>{{ inventoryItems.length }} 件</span>
            </div>
            <TransitionGroup
              name="rpg-chip"
              tag="div"
              class="flex flex-wrap gap-1.5 min-h-[24px]"
              data-testid="rpg-inventory-list"
            >
              <span
                v-for="item in inventoryItems"
                :key="item"
                class="text-[11px] px-2 py-0.5 rounded-lg transition-all duration-300"
                :class="highlightedItemSet.has(item) ? 'rpg-item-highlight' : ''"
                style="background: rgba(255, 255, 255, 0.05); color: var(--tavern-text-primary); border: 1px solid var(--tavern-border-subtle)"
              >
                {{ item }}
              </span>
            </TransitionGroup>
            <div v-if="inventoryItems.length === 0" class="text-[11px]" style="color: var(--tavern-text-muted)">
              物品栏为空
            </div>
          </div>

          <!-- Trigger Rules & Milestones -->
          <div
            v-if="milestoneCards.length > 0"
            class="space-y-2 pt-2 border-t"
            style="border-color: var(--tavern-border-subtle)"
            data-testid="rpg-milestones-section"
          >
            <div class="text-[11px] flex items-center justify-between" style="color: var(--tavern-text-muted)">
              <span class="inline-flex items-center gap-1">
                <el-icon :size="12" style="color: var(--tavern-accent-bright)"><Trophy /></el-icon>
                <span>命运里程碑与隐藏人设</span>
              </span>
              <span style="color: var(--tavern-accent-bright)">
                {{ activeMilestoneCount }} / {{ milestoneCards.length }}
              </span>
            </div>

            <div class="space-y-1.5">
              <div
                v-for="mc in milestoneCards"
                :key="mc.rule.id"
                class="rounded-lg p-2 border transition-all duration-300"
                :style="
                  mc.isActive
                    ? {
                        background: 'linear-gradient(135deg, rgba(217, 155, 56, 0.16), rgba(245, 158, 11, 0.08))',
                        borderColor: 'rgba(242, 190, 102, 0.42)'
                      }
                    : {
                        background: 'rgba(255, 255, 255, 0.02)',
                        borderColor: 'var(--tavern-border-subtle)',
                        opacity: 0.72
                      }
                "
                :data-testid="`milestone-card-${mc.rule.id}`"
              >
                <div class="flex items-center justify-between gap-1.5">
                  <div class="flex items-center gap-1.5 min-w-0">
                    <el-icon
                      :size="12"
                      :style="{ color: mc.isActive ? '#fbbf24' : 'var(--tavern-text-muted)' }"
                    >
                      <Trophy v-if="mc.isActive" />
                      <Lock v-else />
                    </el-icon>
                    <span
                      class="text-[11px] font-semibold truncate"
                      :style="{ color: mc.isActive ? 'var(--tavern-accent-bright)' : 'var(--tavern-text-secondary)' }"
                    >
                      {{ mc.rule.milestoneTitle }}
                    </span>
                  </div>
                  <span
                    class="text-[9px] px-1.5 py-0.2 rounded-full shrink-0"
                    :class="mc.isActive ? 'rpg-badge-milestone' : ''"
                    :style="
                      mc.isActive
                        ? undefined
                        : { background: 'rgba(255, 255, 255, 0.06)', color: 'var(--tavern-text-muted)' }
                    "
                  >
                    {{
                      mc.isActive
                        ? mc.rule.triggerMode === 'ONCE'
                          ? '已永久解锁'
                          : '动态生效中'
                        : '未触发'
                    }}
                  </span>
                </div>
                <div class="text-[10px] mt-0.5 pl-4" style="color: var(--tavern-text-muted)">
                  条件：{{ mc.conditionText }}
                </div>
              </div>
            </div>
          </div>
        </template>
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
            已按滑动窗口自动裁剪 {{ lastTrimmedHistoryCount }} 条早期历史，核心人设、世界书与 RPG 状态已完整保留。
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
    </div>
  </aside>
</template>

<style scoped>
.portrait-fade-enter-active,
.portrait-fade-leave-active {
  transition: opacity 0.32s ease, transform 0.32s ease;
}
.portrait-fade-enter-from {
  opacity: 0;
  transform: scale(1.03);
}
.portrait-fade-leave-to {
  opacity: 0;
  transform: scale(0.98);
}

.rpg-chip-enter-active,
.rpg-chip-leave-active {
  transition: all 0.32s cubic-bezier(0.22, 1, 0.36, 1);
}
.rpg-chip-enter-from {
  opacity: 0;
  transform: translateY(-6px) scale(0.86);
}
.rpg-chip-leave-to {
  opacity: 0;
  transform: translateY(4px) scale(0.82);
}

.rpg-item-highlight {
  border-color: rgba(251, 191, 36, 0.78) !important;
  background: rgba(217, 155, 56, 0.28) !important;
  color: #fde68a !important;
  box-shadow: 0 0 14px rgba(251, 191, 36, 0.35);
  animation: rpg-item-pop 0.6s ease;
}

@keyframes rpg-item-pop {
  0% {
    transform: scale(0.85);
  }
  55% {
    transform: scale(1.08);
  }
  100% {
    transform: scale(1);
  }
}
</style>
