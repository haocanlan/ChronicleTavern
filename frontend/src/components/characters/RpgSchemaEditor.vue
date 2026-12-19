<script setup lang="ts">
import { computed } from 'vue'
import { Delete, Plus } from '@element-plus/icons-vue'
import {
  cloneRpgSchema,
  createEmptyRpgSchema,
  type RpgSchemaConfig,
  type RpgStatDefinition,
  type RpgTemplatePreset,
  type RpgTriggerRule
} from '@/types/character'

const props = defineProps<{
  modelValue: RpgSchemaConfig
  templates: RpgTemplatePreset[]
  templatesLoading?: boolean
}>()

const emit = defineEmits<{
  (e: 'update:modelValue', value: RpgSchemaConfig): void
}>()

type ModeKey = 'ROMANCE' | 'TRPG' | 'NONE'

const romanceTemplate = computed(() =>
  props.templates.find(
    (t) => t.templateKey === 'romance_sim' || t.mode === 'ROMANCE' || t.schema?.mode === 'ROMANCE'
  )
)

const trpgTemplate = computed(() =>
  props.templates.find(
    (t) => t.templateKey === 'trpg_adventure' || t.mode === 'TRPG' || t.schema?.mode === 'TRPG'
  )
)

const activeModeKey = computed<ModeKey>(() => {
  if (!props.modelValue?.enabled || props.modelValue.mode === 'NONE') {
    return 'NONE'
  }
  if (props.modelValue.mode === 'TRPG' || props.modelValue.templateKey === 'trpg_adventure') {
    return 'TRPG'
  }
  return 'ROMANCE'
})

const modeChoices: { key: ModeKey; label: string; desc: string }[] = [
  { key: 'ROMANCE', label: '恋爱', desc: '好感与羁绊推进' },
  { key: 'TRPG', label: '冒险', desc: '生存与线索检定' },
  { key: 'NONE', label: '纯剧情', desc: '无数值沉浸演绎' }
]

const readOnlyMilestones = computed(() =>
  (props.modelValue?.triggerRules || []).filter((r) => r.enabled !== false)
)

function emitUpdated(mutator: (draft: RpgSchemaConfig) => void) {
  const draft = cloneRpgSchema(props.modelValue)
  mutator(draft)
  emit('update:modelValue', draft)
}

function selectMode(modeKey: ModeKey) {
  if (modeKey === activeModeKey.value) return

  if (modeKey === 'NONE') {
    emit('update:modelValue', createEmptyRpgSchema())
    return
  }

  const preset = modeKey === 'ROMANCE' ? romanceTemplate.value : trpgTemplate.value
  if (preset?.schema) {
    const cloned = cloneRpgSchema(preset.schema)
    cloned.enabled = true
    cloned.mode = modeKey
    cloned.templateKey = preset.templateKey
    emit('update:modelValue', cloned)
    return
  }

  // Fallback if templates haven't loaded yet
  const fallback: RpgSchemaConfig = {
    enabled: true,
    mode: modeKey,
    templateKey: modeKey === 'ROMANCE' ? 'romance_sim' : 'trpg_adventure',
    stats:
      modeKey === 'ROMANCE'
        ? [
            { key: 'affection', label: '好感度', initialValue: 20, minValue: 0, maxValue: 100 },
            { key: 'trust', label: '信赖度', initialValue: 15, minValue: 0, maxValue: 100 },
            { key: 'mood', label: '心情值', initialValue: 60, minValue: 0, maxValue: 100 }
          ]
        : [
            { key: 'hp', label: '生命值', initialValue: 100, minValue: 0, maxValue: 100 },
            { key: 'san', label: '理智值', initialValue: 80, minValue: 0, maxValue: 100 },
            { key: 'reputation', label: '线索/声望', initialValue: 15, minValue: 0, maxValue: 100 }
          ],
    triggerRules: []
  }
  emit('update:modelValue', fallback)
}

function addStat() {
  if (props.modelValue.stats.length >= 3) return
  emitUpdated((draft) => {
    const existingKeys = new Set(draft.stats.map((s) => s.key))
    let idx = draft.stats.length + 1
    let key = `stat_${idx}`
    while (existingKeys.has(key)) {
      idx++
      key = `stat_${idx}`
    }
    draft.stats.push({
      key,
      label: `核心数值 ${draft.stats.length + 1}`,
      initialValue: 30,
      minValue: 0,
      maxValue: 100
    })
  })
}

function updateStat(index: number, patch: Partial<RpgStatDefinition>) {
  emitUpdated((draft) => {
    if (!draft.stats[index]) return
    draft.stats[index] = { ...draft.stats[index], ...patch }
  })
}

function removeStat(index: number) {
  emitUpdated((draft) => {
    draft.stats.splice(index, 1)
  })
}

function hasStatRangeError(stat: RpgStatDefinition): boolean {
  return (
    stat.minValue > stat.maxValue ||
    stat.initialValue < stat.minValue ||
    stat.initialValue > stat.maxValue
  )
}

function formatMilestoneCondition(rule: RpgTriggerRule): string {
  const c = rule.condition
  if (!c || c.type !== 'STAT_COMPARE') return '数值达成时触发'
  const statDef = props.modelValue.stats.find((s) => s.key === c.statKey)
  const label = statDef?.label || c.statKey || '核心数值'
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
</script>

<template>
  <div class="space-y-4">
    <!-- Mode Selector -->
    <div class="flex flex-col sm:flex-row sm:items-center justify-between gap-2.5">
      <div>
        <div class="text-[13px] font-semibold" style="color: var(--tavern-text-primary)">
          互动模式与核心数值
        </div>
        <div class="text-[11.5px] mt-0.5" style="color: var(--tavern-text-muted)">
          选择轻量 RPG 模板追踪 2–3 项核心数值，或切换为无数值纯剧情演绎。
        </div>
      </div>

      <div class="apple-segmented shrink-0" data-testid="rpg-mode-segmented">
        <button
          v-for="item in modeChoices"
          :key="item.key"
          type="button"
          class="apple-segmented-btn"
          :class="{ 'is-active': activeModeKey === item.key }"
          :data-testid="`rpg-mode-${item.key.toLowerCase()}`"
          @click="selectMode(item.key)"
        >
          {{ item.label }}
        </button>
      </div>
    </div>

    <!-- Pure Story Mode Note -->
    <div
      v-if="!modelValue.enabled"
      class="rounded-xl px-4 py-3 text-xs border"
      style="
        background: var(--tavern-bg-elevated);
        border-color: var(--tavern-border-subtle);
        color: var(--tavern-text-secondary);
      "
    >
      当前为「纯剧情」模式，对话中仅围绕本局小目标自然推进剧情，不追踪数值与里程碑。
    </div>

    <!-- Enabled RPG Section: 2-3 Core Stats + Read-Only AI Milestones -->
    <template v-else>
      <!-- Core Stats (2-3 items) -->
      <div class="apple-inset-group">
        <div
          class="px-4 py-2.5 flex items-center justify-between border-b"
          style="border-color: var(--tavern-border-subtle)"
        >
          <span class="text-xs font-semibold" style="color: var(--tavern-text-secondary)">
            核心数值 ({{ modelValue.stats.length }} / 3)
          </span>
          <button
            v-if="modelValue.stats.length < 3"
            type="button"
            class="inline-flex items-center gap-1 text-xs font-medium bg-transparent border-0 cursor-pointer transition-opacity hover:opacity-80"
            style="color: var(--tavern-accent)"
            data-testid="add-rpg-stat-btn"
            @click="addStat"
          >
            <el-icon :size="12"><Plus /></el-icon>
            <span>添加数值</span>
          </button>
        </div>

        <div
          v-if="modelValue.stats.length === 0"
          class="px-4 py-4 text-xs text-center"
          style="color: var(--tavern-text-muted)"
        >
          暂无核心数值，点击右上角「添加数值」配置 2–3 项追踪属性。
        </div>

        <div v-else>
          <div
            v-for="(stat, index) in modelValue.stats"
            :key="stat.key || index"
            class="apple-inset-row px-4 py-3"
          >
            <div class="grid grid-cols-12 gap-2.5 items-end">
              <div class="col-span-12 sm:col-span-4">
                <div class="text-[11px] mb-1" style="color: var(--tavern-text-muted)">数值名称</div>
                <el-input
                  :model-value="stat.label"
                  size="small"
                  placeholder="如 好感度 / 生命值"
                  @update:model-value="(val: string) => updateStat(index, { label: val })"
                />
              </div>

              <div class="col-span-4 sm:col-span-2">
                <div class="text-[11px] mb-1" style="color: var(--tavern-text-muted)">初始值</div>
                <el-input-number
                  :model-value="stat.initialValue"
                  size="small"
                  controls-position="right"
                  class="w-full! tabular-nums"
                  @update:model-value="(val: number | undefined) => updateStat(index, { initialValue: val ?? 0 })"
                />
              </div>

              <div class="col-span-4 sm:col-span-2">
                <div class="text-[11px] mb-1" style="color: var(--tavern-text-muted)">下限</div>
                <el-input-number
                  :model-value="stat.minValue"
                  size="small"
                  controls-position="right"
                  class="w-full! tabular-nums"
                  @update:model-value="(val: number | undefined) => updateStat(index, { minValue: val ?? 0 })"
                />
              </div>

              <div class="col-span-4 sm:col-span-3">
                <div class="text-[11px] mb-1" style="color: var(--tavern-text-muted)">上限</div>
                <el-input-number
                  :model-value="stat.maxValue"
                  size="small"
                  controls-position="right"
                  class="w-full! tabular-nums"
                  @update:model-value="(val: number | undefined) => updateStat(index, { maxValue: val ?? 100 })"
                />
              </div>

              <div class="col-span-12 sm:col-span-1 flex justify-end">
                <el-button
                  size="small"
                  text
                  type="danger"
                  :icon="Delete"
                  aria-label="删除数值"
                  @click="removeStat(index)"
                />
              </div>
            </div>

            <div
              v-if="hasStatRangeError(stat)"
              class="text-[11px] mt-1.5"
              style="color: var(--tavern-negative)"
            >
              请确保 下限 ({{ stat.minValue }}) ≤ 初始值 ({{ stat.initialValue }}) ≤ 上限 ({{ stat.maxValue }})
            </div>
          </div>
        </div>
      </div>

      <!-- Read-Only AI Milestones Preview -->
      <div
        v-if="readOnlyMilestones.length > 0"
        class="apple-inset-group"
        data-testid="readonly-milestones-list"
      >
        <div
          class="px-4 py-2.5 flex items-center justify-between border-b"
          style="border-color: var(--tavern-border-subtle)"
        >
          <span class="text-xs font-semibold" style="color: var(--tavern-text-secondary)">
            剧情里程碑（自动触发 · 只读）
          </span>
          <span class="text-[11px] tabular-nums" style="color: var(--tavern-text-muted)">
            共 {{ readOnlyMilestones.length }} 条
          </span>
        </div>

        <div
          v-for="rule in readOnlyMilestones"
          :key="rule.id"
          class="apple-inset-row px-4 py-2.5 flex items-start justify-between gap-3"
        >
          <div class="flex items-start gap-2.5 min-w-0">
            <span
              class="w-2 h-2 rounded-full mt-1.5 shrink-0"
              style="background: var(--tavern-accent)"
            />
            <div class="min-w-0">
              <div class="text-[13px] font-medium truncate" style="color: var(--tavern-text-primary)">
                {{ rule.milestoneTitle || rule.name }}
              </div>
              <div class="text-[11.5px] mt-0.5 tabular-nums" style="color: var(--tavern-text-muted)">
                触发条件：{{ formatMilestoneCondition(rule) }}
              </div>
            </div>
          </div>
          <span
            class="text-[10.5px] px-2 py-0.5 rounded-full shrink-0"
            style="
              background: var(--tavern-bg-pill);
              color: var(--tavern-text-secondary);
              border: 1px solid var(--tavern-border-subtle);
            "
          >
            {{ rule.triggerMode === 'ONCE' ? '一次解锁' : '动态生效' }}
          </span>
        </div>
      </div>
    </template>
  </div>
</template>
