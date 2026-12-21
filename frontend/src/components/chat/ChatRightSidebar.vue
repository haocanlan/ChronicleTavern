<script setup lang="ts">
import { computed } from 'vue'
import { EditPen } from '@element-plus/icons-vue'
import { resolveMediaUrl } from '@/api/http'
import { getEmotionMeta, resolveCharacterPortraitUrl } from '@/utils/rpgEmotion'
import type { RpgTriggerRule } from '@/types/character'
import type { ChatSessionDetail, RpgStatChange, RpgStateDelta } from '@/types/chat'

const props = defineProps<{
  detail: ChatSessionDetail | null
  lastRpgDelta: RpgStateDelta | null
  streaming?: boolean
}>()

const emit = defineEmits<{
  (e: 'open-rpg-adjust'): void
}>()

const character = computed(() => props.detail?.character ?? null)
const rpgSchema = computed(() => character.value?.rpgSchema ?? null)
const rpgEnabled = computed(() => Boolean(rpgSchema.value?.enabled))
const rpgState = computed(() => props.detail?.activeRpgState ?? null)

const currentEmotion = computed(() => (rpgState.value?.emotion || 'neutral').trim().toLowerCase())
const emotionMeta = computed(() => getEmotionMeta(currentEmotion.value))

const portraitUrl = computed(() =>
  resolveCharacterPortraitUrl(character.value, props.detail?.session.characterAvatarUrl)
)

const characterDisplayName = computed(
  () => character.value?.name || props.detail?.session.characterName || '角色'
)

const rpgModeLabel = computed(() => {
  if (!rpgEnabled.value) return '纯剧情'
  switch (rpgSchema.value?.mode) {
    case 'ROMANCE':
      return '恋爱'
    case 'TRPG':
      return '冒险'
    default:
      return '互动 RPG'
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
      typeof currentStats[def.key] === 'number' ? currentStats[def.key] : def.initialValue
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

const milestoneItems = computed(() => {
  const rules = (rpgSchema.value?.triggerRules || []).filter((r) => r.enabled !== false)
  const unlockedSet = new Set(rpgState.value?.unlockedRuleIds || [])
  const activeSet = new Set(rpgState.value?.activeRuleIds || rpgState.value?.unlockedRuleIds || [])
  return rules.map((rule) => {
    const isActive =
      activeSet.has(rule.id) || (rule.triggerMode === 'ONCE' && unlockedSet.has(rule.id))
    return {
      rule,
      isActive,
      conditionText: formatRuleCondition(rule)
    }
  })
})

const activeMilestoneCount = computed(() => milestoneItems.value.filter((m) => m.isActive).length)

function formatRuleCondition(rule: RpgTriggerRule): string {
  const c = rule.condition
  if (!c || c.type !== 'STAT_COMPARE') return ''
  const statDef = rpgSchema.value?.stats?.find((s) => s.key === c.statKey)
  const label = statDef?.label || c.statKey || '数值'
  const opMap: Record<string, string> = {
    '>=': '≥',
    '<=': '≤',
    '>': '>',
    '<': '<',
    '==': '=',
    '!=': '≠'
  }
  const op = opMap[c.operator || '>='] || c.operator || '≥'
  return `${label} ${op} ${c.targetValue ?? 0}`
}

function formatDelta(val: number): string {
  return val > 0 ? `+${val}` : `${val}`
}
</script>

<template>
  <aside
    class="flex flex-col h-full min-h-0 overflow-hidden"
    style="background: var(--tavern-bg-inspector)"
    data-testid="chat-right-sidebar"
  >
    <!-- Empty Inspector Placeholder -->
    <div
      v-if="!detail"
      class="flex-1 flex flex-col items-center justify-center p-6 text-center space-y-2"
    >
      <div class="text-sm font-semibold" style="color: var(--tavern-text-secondary)">
        角色状态检查器
      </div>
      <p class="text-xs m-0 leading-relaxed" style="color: var(--tavern-text-muted)">
        开启短剧本后，这里将实时呈现情绪氛围、本局小目标、核心数值与剧情里程碑。
      </p>
    </div>

    <!-- 4-Layer Pro App Inspector -->
    <div v-else class="flex-1 overflow-y-auto min-h-0 flex flex-col">
      <!-- LAYER 1: Wide Single Portrait + Ambient Mood Glow + Frosted Mood Pill -->
      <section
        class="relative shrink-0 overflow-hidden"
        data-testid="right-panel-portrait-card"
      >
        <!-- Subtle Ambient Mood Glow behind portrait -->
        <div
          class="relative h-52 w-full overflow-hidden transition-all duration-500"
          :style="{
            background: rpgEnabled
              ? emotionMeta.backdropGradient
              : 'radial-gradient(circle at 50% 25%, var(--tavern-accent-soft), var(--tavern-bg-inspector))'
          }"
        >
          <img
            v-if="portraitUrl"
            :src="resolveMediaUrl(portraitUrl)"
            :alt="characterDisplayName"
            class="w-full h-full object-cover"
            data-testid="right-panel-character-avatar"
          />
          <div
            v-else
            class="w-full h-full flex items-center justify-center"
          >
            <span
              class="text-5xl font-bold select-none opacity-85"
              style="color: var(--tavern-accent)"
            >
              {{ characterDisplayName.slice(0, 1).toUpperCase() }}
            </span>
          </div>

          <!-- Ambient Mood Top-Edge Glow Wash -->
          <div
            v-if="rpgEnabled"
            class="absolute inset-0 pointer-events-none transition-all duration-500"
            :style="{ background: emotionMeta.ambientGlow }"
          />

          <!-- Bottom Readability Scrim -->
          <div
            class="absolute inset-x-0 bottom-0 h-24 pointer-events-none"
            style="background: linear-gradient(to top, rgba(9, 16, 30, 0.94) 0%, rgba(9, 16, 30, 0.42) 56%, transparent 100%)"
          />

          <!-- Bottom Overlay Row: Display Serif Name + Celestial Mood Tag -->
          <div class="absolute inset-x-0 bottom-0 px-4 pb-3.5 pt-2 flex items-end justify-between gap-2">
            <div class="min-w-0">
              <div class="atlas-display text-[17px] font-bold tracking-[0.02em] truncate text-[#f2f0e6]">
                {{ characterDisplayName }}
              </div>
              <div class="atlas-mono text-[11px] text-[#a6b5ce] mt-0.5">
                {{ rpgModeLabel }}
              </div>
            </div>

            <div
              v-if="rpgEnabled"
              class="px-2.5 py-1 rounded-[4px] text-[11px] font-medium flex items-center gap-1.5 shrink-0 transition-colors duration-300"
              :style="{
                background: 'rgba(9, 16, 30, 0.78)',
                backdropFilter: 'blur(12px)',
                WebkitBackdropFilter: 'blur(12px)',
                color: '#f2f0e6',
                border: `1px solid ${emotionMeta.borderColor}`
              }"
              data-testid="right-panel-emotion-badge"
            >
              <span
                class="w-1.5 h-1.5 rounded-full shrink-0"
                :style="{ background: emotionMeta.color }"
              />
              <span>{{ emotionMeta.label }}</span>
            </div>
          </div>
        </div>
      </section>

      <!-- LAYER 2: Pinned 「本局小目标」 Coordinate Plate Block -->
      <section
        class="px-4 py-4 border-t"
        style="border-color: var(--tavern-border-subtle)"
        data-testid="right-panel-story-goal"
      >
        <div
          class="rounded-[6px] p-3.5 border space-y-1.5"
          style="
            background: var(--tavern-bg-input);
            border-color: var(--tavern-border-subtle);
          "
        >
          <div
            class="flex items-center gap-1.5 text-[11px] font-semibold tracking-[0.06em]"
            style="color: var(--tavern-accent)"
          >
            <svg viewBox="0 0 16 16" class="w-3.5 h-3.5 shrink-0" fill="currentColor" aria-hidden="true">
              <path d="M8 1l1.7 4.7L14.5 7.5 9.7 9.3 8 14l-1.7-4.7-4.8-1.8 4.8-1.8L8 1z" />
            </svg>
            <span>本局小目标</span>
          </div>
          <p
            class="text-[13px] leading-[1.58] m-0 font-medium"
            style="color: var(--tavern-text-primary)"
          >
            {{ character?.storyGoal || '在 8–15 轮互动中自由探索并推进本局短剧情。' }}
          </p>
        </div>
      </section>

      <!-- LAYER 3: Apple Health-Style 6px Core Stats + Lightweight Top-Right Edit Icon -->
      <section
        class="px-4 py-4 border-t space-y-3.5"
        style="border-color: var(--tavern-border-subtle)"
        data-testid="right-panel-rpg-card"
      >
        <div class="flex items-center justify-between gap-2">
          <span
            class="text-[12px] font-semibold tracking-wide"
            style="color: var(--tavern-text-secondary)"
          >
            核心数值
          </span>

          <button
            v-if="rpgEnabled"
            type="button"
            class="w-7 h-7 rounded-lg border-0 bg-transparent flex items-center justify-center cursor-pointer transition-colors hover:bg-[var(--tavern-bg-hover)] disabled:opacity-40 disabled:cursor-not-allowed"
            style="color: var(--tavern-text-secondary)"
            title="手动微调核心数值与情绪"
            :disabled="streaming"
            data-testid="open-rpg-adjust-btn"
            @click="emit('open-rpg-adjust')"
          >
            <el-icon :size="14"><EditPen /></el-icon>
          </button>
        </div>

        <div
          v-if="!rpgEnabled"
          class="text-xs leading-relaxed"
          style="color: var(--tavern-text-muted)"
        >
          纯剧情模式 · 无数值追踪
        </div>

        <template v-else>
          <div v-if="statItems.length > 0" class="space-y-3.5">
            <div
              v-for="stat in statItems"
              :key="stat.key"
              class="space-y-1.5"
              :data-testid="`rpg-stat-row-${stat.key}`"
            >
              <div class="flex items-baseline justify-between gap-2 text-[12.5px]">
                <span class="truncate font-medium" style="color: var(--tavern-text-primary)">
                  {{ stat.label }}
                </span>
                <div class="flex items-center gap-1.5 shrink-0 tabular-nums">
                  <span
                    v-if="stat.change && stat.change.actualDelta !== 0"
                    class="text-[11px] font-semibold"
                    :style="{
                      color:
                        stat.change.actualDelta > 0
                          ? 'var(--tavern-positive)'
                          : 'var(--tavern-negative)'
                    }"
                    :title="stat.change.clamped ? '已按属性上下限自动裁剪' : undefined"
                  >
                    {{ formatDelta(stat.change.actualDelta) }}
                  </span>
                  <span class="text-[13px] font-semibold" style="color: var(--tavern-text-primary)">
                    {{ stat.value }}
                  </span>
                  <span class="text-[11px]" style="color: var(--tavern-text-muted)">
                    / {{ stat.maxValue }}
                  </span>
                </div>
              </div>

              <!-- Precision Star Atlas Coordinate Track -->
              <div
                class="h-[5px] w-full rounded-[2px] overflow-hidden"
                style="background: var(--tavern-bg-pill)"
              >
                <div
                  class="h-full rounded-[2px] transition-[width] duration-500 ease-out"
                  :style="{
                    width: `${stat.percent}%`,
                    background: stat.isDangerStat
                      ? 'var(--tavern-negative)'
                      : 'var(--tavern-accent)'
                  }"
                />
              </div>
            </div>
          </div>

          <p
            v-if="lastRpgDelta && lastRpgDelta.reason && !lastRpgDelta.degraded"
            class="text-[11.5px] leading-relaxed m-0 pt-1"
            style="color: var(--tavern-text-muted)"
            data-testid="rpg-last-reason"
          >
            {{ lastRpgDelta.reason }}
          </p>
        </template>
      </section>

      <!-- LAYER 4: Minimal Vertical-Dot Read-Only Milestones List -->
      <section
        v-if="rpgEnabled && milestoneItems.length > 0"
        class="px-4 py-4 border-t space-y-3"
        style="border-color: var(--tavern-border-subtle)"
        data-testid="rpg-milestones-section"
      >
        <div class="flex items-center justify-between gap-2">
          <span
            class="text-[12px] font-semibold tracking-wide"
            style="color: var(--tavern-text-secondary)"
          >
            剧情里程碑
          </span>
          <span
            class="text-[11.5px] font-medium tabular-nums"
            style="color: var(--tavern-accent)"
          >
            {{ activeMilestoneCount }} / {{ milestoneItems.length }}
          </span>
        </div>

        <ul class="m-0 p-0 list-none space-y-3">
          <li
            v-for="item in milestoneItems"
            :key="item.rule.id"
            class="flex items-start gap-2.5"
            :data-testid="`milestone-card-${item.rule.id}`"
          >
            <span
              class="w-2.5 h-2.5 rounded-full mt-[4px] shrink-0 transition-all duration-300"
              :style="
                item.isActive
                  ? {
                      background: 'var(--tavern-ember)',
                      border: '1.5px solid var(--tavern-accent)'
                    }
                  : {
                      background: 'transparent',
                      border: '1.5px solid var(--tavern-border-strong)'
                    }
              "
            />
            <div class="min-w-0 flex-1">
              <div
                class="text-[13px] leading-snug font-medium"
                :style="{
                  color: item.isActive
                    ? 'var(--tavern-text-primary)'
                    : 'var(--tavern-text-muted)'
                }"
              >
                {{ item.rule.milestoneTitle }}
              </div>
              <div
                v-if="item.conditionText"
                class="text-[11px] mt-0.5 tabular-nums"
                :style="{
                  color: item.isActive
                    ? 'var(--tavern-accent)'
                    : 'var(--tavern-text-muted)'
                }"
              >
                {{ item.conditionText }}
              </div>
            </div>
          </li>
        </ul>
      </section>
    </div>
  </aside>
</template>
