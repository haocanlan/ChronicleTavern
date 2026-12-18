<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Delete, Plus } from '@element-plus/icons-vue'
import {
  cloneRpgSchema,
  type RpgComparisonOperator,
  type RpgConditionType,
  type RpgMode,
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

const newStatusTag = ref('')
const newInitialItem = ref('')

const OPERATOR_OPTIONS: { label: string; value: RpgComparisonOperator }[] = [
  { label: '>= (大于等于)', value: '>=' },
  { label: '> (大于)', value: '>' },
  { label: '<= (小于等于)', value: '<=' },
  { label: '< (小于)', value: '<' },
  { label: '== (等于)', value: '==' },
  { label: '!= (不等于)', value: '!=' }
]

const MODE_OPTIONS: { label: string; value: RpgMode }[] = [
  { label: '恋爱养成 (ROMANCE)', value: 'ROMANCE' },
  { label: '跑团冒险 (TRPG)', value: 'TRPG' },
  { label: '自定义规则 (CUSTOM)', value: 'CUSTOM' }
]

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

function emitUpdated(mutator: (draft: RpgSchemaConfig) => void) {
  const draft = cloneRpgSchema(props.modelValue)
  mutator(draft)
  emit('update:modelValue', draft)
}

function toggleEnabled(enabled: string | number | boolean) {
  const boolVal = Boolean(enabled)
  emitUpdated((draft) => {
    draft.enabled = boolVal
    if (boolVal && (!draft.mode || draft.mode === 'NONE')) {
      draft.mode = 'CUSTOM'
    }
    if (!boolVal) {
      draft.mode = 'NONE'
    }
  })
}

async function updateMode(mode: RpgMode) {
  if (mode === 'ROMANCE' && romanceTemplate.value) {
    await applyTemplate(romanceTemplate.value, '恋爱养成')
    return
  }
  if (mode === 'TRPG' && trpgTemplate.value) {
    await applyTemplate(trpgTemplate.value, '跑团冒险')
    return
  }
  if (mode === 'CUSTOM') {
    newStatusTag.value = ''
    newInitialItem.value = ''
    emitUpdated((draft) => {
      draft.mode = 'CUSTOM'
      draft.enabled = true
      draft.templateKey = null
      draft.stats = []
      draft.statusTags = []
      draft.initialItems = []
      draft.triggerRules = []
    })
    return
  }
  emitUpdated((draft) => {
    draft.mode = mode
    draft.enabled = mode !== 'NONE'
  })
}

async function applyTemplate(preset: RpgTemplatePreset | undefined, fallbackLabel: string) {
  if (!preset) {
    ElMessage.warning(`尚未加载到「${fallbackLabel}」模板，请稍后重试`)
    return
  }

  const hasExisting =
    props.modelValue.stats.length > 0 ||
    props.modelValue.statusTags.length > 0 ||
    props.modelValue.initialItems.length > 0 ||
    props.modelValue.triggerRules.length > 0

  if (hasExisting) {
    try {
      await ElMessageBox.confirm(
        `套用「${preset.name || fallbackLabel}」模板将覆盖当前的数值属性、状态标签、初始物品与触发规则，是否继续？`,
        '套用 RPG 模板',
        {
          confirmButtonText: '确认套用',
          cancelButtonText: '取消',
          type: 'warning'
        }
      )
    } catch {
      return
    }
  }

  const cloned = cloneRpgSchema(preset.schema)
  cloned.enabled = true
  cloned.templateKey = preset.templateKey
  if (!cloned.mode || cloned.mode === 'NONE') {
    cloned.mode = preset.mode || (preset.templateKey === 'romance_sim' ? 'ROMANCE' : 'TRPG')
  }
  emit('update:modelValue', cloned)
  ElMessage.success(`已套用「${preset.name || fallbackLabel}」模板`)
}

function addStat() {
  emitUpdated((draft) => {
    const idx = draft.stats.length + 1
    draft.stats.push({
      key: `stat_${idx}`,
      label: `新属性 ${idx}`,
      initialValue: 50,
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
  return stat.minValue > stat.maxValue || stat.initialValue < stat.minValue || stat.initialValue > stat.maxValue
}

function addStatusTag() {
  const val = newStatusTag.value.trim()
  if (!val) return
  if (props.modelValue.statusTags.includes(val)) {
    newStatusTag.value = ''
    return
  }
  emitUpdated((draft) => {
    draft.statusTags.push(val)
  })
  newStatusTag.value = ''
}

function removeStatusTag(index: number) {
  emitUpdated((draft) => {
    draft.statusTags.splice(index, 1)
  })
}

function addInitialItem() {
  const val = newInitialItem.value.trim()
  if (!val) return
  if (props.modelValue.initialItems.includes(val)) {
    newInitialItem.value = ''
    return
  }
  emitUpdated((draft) => {
    draft.initialItems.push(val)
  })
  newInitialItem.value = ''
}

function removeInitialItem(index: number) {
  emitUpdated((draft) => {
    draft.initialItems.splice(index, 1)
  })
}

function addTriggerRule() {
  emitUpdated((draft) => {
    const defaultStatKey = draft.stats[0]?.key || 'affection'
    draft.triggerRules.push({
      id: `rule-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 6)}`,
      name: `触发规则 ${draft.triggerRules.length + 1}`,
      enabled: true,
      triggerMode: 'ONCE',
      condition: {
        type: 'STAT_COMPARE',
        statKey: defaultStatKey,
        operator: '>=',
        targetValue: 60,
        tagOrItem: null
      },
      milestoneTitle: '',
      hiddenPersonaInjection: ''
    })
  })
}

function updateTriggerRule(index: number, patch: Partial<RpgTriggerRule>) {
  emitUpdated((draft) => {
    const existing = draft.triggerRules[index]
    if (!existing) return
    draft.triggerRules[index] = { ...existing, ...patch }
  })
}

function updateTriggerConditionType(index: number, type: RpgConditionType) {
  emitUpdated((draft) => {
    const existing = draft.triggerRules[index]
    if (!existing) return
    const fallbackStat = draft.stats[0]?.key || 'affection'
    if (type === 'STAT_COMPARE') {
      existing.condition = {
        type,
        statKey: existing.condition?.statKey || fallbackStat,
        operator: existing.condition?.operator || '>=',
        targetValue: existing.condition?.targetValue ?? 60,
        tagOrItem: null
      }
    } else {
      existing.condition = {
        type,
        statKey: null,
        operator: null,
        targetValue: null,
        tagOrItem: existing.condition?.tagOrItem || ''
      }
    }
  })
}

function updateTriggerConditionField(
  index: number,
  patch: Partial<RpgTriggerRule['condition']>
) {
  emitUpdated((draft) => {
    const existing = draft.triggerRules[index]
    if (!existing) return
    existing.condition = { ...existing.condition, ...patch }
  })
}

function removeTriggerRule(index: number) {
  emitUpdated((draft) => {
    draft.triggerRules.splice(index, 1)
  })
}
</script>

<template>
  <div class="space-y-5">
    <!-- Enable Toggle -->
    <div
      class="rounded-xl p-4 border"
      style="background: var(--tavern-surface); border-color: var(--tavern-border-subtle)"
    >
      <div class="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
        <div>
          <div class="flex items-center gap-3">
            <span class="text-sm font-semibold" style="color: var(--tavern-text-primary)">
              启用 RPG 数值与规则引擎
            </span>
            <el-switch
              :model-value="modelValue.enabled"
              @change="toggleEnabled"
            />
          </div>
          <p class="text-xs m-0 mt-1" style="color: var(--tavern-text-secondary)">
            开启后，对话工作台将跟踪数值属性、状态标签与物品栏，并在满足条件时解锁里程碑与隐藏人设注入。
          </p>
        </div>

        <div v-if="modelValue.enabled" class="shrink-0">
          <el-select
            :model-value="modelValue.mode === 'NONE' ? 'CUSTOM' : modelValue.mode"
            size="small"
            style="width: 190px"
            :loading="templatesLoading"
            @change="updateMode"
          >
            <el-option
              v-for="opt in MODE_OPTIONS"
              :key="opt.value"
              :label="opt.label"
              :value="opt.value"
            />
          </el-select>
        </div>
      </div>
    </div>

    <div
      v-if="!modelValue.enabled"
      class="rounded-xl p-8 border text-center space-y-2"
      style="background: var(--tavern-surface); border-color: var(--tavern-border-subtle)"
    >
      <p class="text-sm font-medium m-0" style="color: var(--tavern-text-primary)">
        当前为纯角色扮演模式（未启用 RPG 规则）
      </p>
      <p class="text-xs m-0" style="color: var(--tavern-text-muted)">
        打开上方开关即可配置数值面板与剧情触发器。
      </p>
    </div>

    <template v-else>
      <!-- 1. Stats Definition List -->
      <section
        class="rounded-xl p-4 border space-y-3"
        style="background: var(--tavern-surface); border-color: var(--tavern-border-subtle)"
      >
        <div class="flex items-center justify-between gap-2">
          <div>
            <h4 class="text-sm font-bold m-0" style="color: var(--tavern-text-primary)">
              数值属性定义 ({{ modelValue.stats.length }})
            </h4>
            <p class="text-xs m-0 mt-0.5" style="color: var(--tavern-text-muted)">
              每个属性需保证 key 唯一，且 最小值 ≤ 初始值 ≤ 最大值。
            </p>
          </div>
          <el-button size="small" type="primary" plain :icon="Plus" @click="addStat">
            新增数值属性
          </el-button>
        </div>

        <div v-if="modelValue.stats.length === 0" class="text-xs py-3 text-center" style="color: var(--tavern-text-muted)">
          暂无数值属性，点击「新增数值属性」或套用模板快速生成。
        </div>

        <div v-else class="space-y-2.5">
          <div
            v-for="(stat, index) in modelValue.stats"
            :key="index"
            class="rounded-lg p-3 border grid grid-cols-1 md:grid-cols-12 gap-2.5 items-end"
            style="border-color: var(--tavern-border-subtle); background: rgba(255, 255, 255, 0.02)"
          >
            <div class="md:col-span-3">
              <div class="text-[11px] mb-1" style="color: var(--tavern-text-muted)">属性 Key (英文标识)</div>
              <el-input
                :model-value="stat.key"
                size="small"
                placeholder="如 affection / hp"
                @update:model-value="(val: string) => updateStat(index, { key: val })"
              />
            </div>

            <div class="md:col-span-3">
              <div class="text-[11px] mb-1" style="color: var(--tavern-text-muted)">显示名称</div>
              <el-input
                :model-value="stat.label"
                size="small"
                placeholder="如 好感度 / 生命值"
                @update:model-value="(val: string) => updateStat(index, { label: val })"
              />
            </div>

            <div class="md:col-span-2">
              <div class="text-[11px] mb-1" style="color: var(--tavern-text-muted)">初始值</div>
              <el-input-number
                :model-value="stat.initialValue"
                size="small"
                controls-position="right"
                class="w-full!"
                @update:model-value="(val: number | undefined) => updateStat(index, { initialValue: val ?? 0 })"
              />
            </div>

            <div class="md:col-span-1">
              <div class="text-[11px] mb-1" style="color: var(--tavern-text-muted)">下限</div>
              <el-input-number
                :model-value="stat.minValue"
                size="small"
                controls-position="right"
                class="w-full!"
                @update:model-value="(val: number | undefined) => updateStat(index, { minValue: val ?? 0 })"
              />
            </div>

            <div class="md:col-span-2">
              <div class="text-[11px] mb-1" style="color: var(--tavern-text-muted)">上限</div>
              <el-input-number
                :model-value="stat.maxValue"
                size="small"
                controls-position="right"
                class="w-full!"
                @update:model-value="(val: number | undefined) => updateStat(index, { maxValue: val ?? 100 })"
              />
            </div>

            <div class="md:col-span-1 flex justify-end">
              <el-button
                size="small"
                type="danger"
                plain
                :icon="Delete"
                aria-label="删除数值属性"
                @click="removeStat(index)"
              />
            </div>

            <div
              v-if="hasStatRangeError(stat)"
              class="md:col-span-12 text-xs text-red-400"
            >
              数值范围无效：请确保 下限 ({{ stat.minValue }}) ≤ 初始值 ({{ stat.initialValue }}) ≤ 上限 ({{ stat.maxValue }})
            </div>
          </div>
        </div>
      </section>

      <!-- 2. Initial Status Tags & Initial Items -->
      <div class="grid grid-cols-1 md:grid-cols-2 gap-4">
        <section
          class="rounded-xl p-4 border space-y-3"
          style="background: var(--tavern-surface); border-color: var(--tavern-border-subtle)"
        >
          <h4 class="text-sm font-bold m-0" style="color: var(--tavern-text-primary)">
            初始状态标签 ({{ modelValue.statusTags.length }})
          </h4>
          <div class="flex items-center gap-2">
            <el-input
              v-model="newStatusTag"
              size="small"
              placeholder="输入状态标签，如 微醺、清醒"
              @keyup.enter="addStatusTag"
            />
            <el-button size="small" type="primary" plain :icon="Plus" @click="addStatusTag">
              添加
            </el-button>
          </div>
          <div class="flex flex-wrap gap-1.5 min-h-8">
            <el-tag
              v-for="(tag, idx) in modelValue.statusTags"
              :key="`${tag}-${idx}`"
              closable
              effect="dark"
              @close="removeStatusTag(idx)"
            >
              {{ tag }}
            </el-tag>
            <span
              v-if="modelValue.statusTags.length === 0"
              class="text-xs"
              style="color: var(--tavern-text-muted)"
            >
              暂无初始状态标签
            </span>
          </div>
        </section>

        <section
          class="rounded-xl p-4 border space-y-3"
          style="background: var(--tavern-surface); border-color: var(--tavern-border-subtle)"
        >
          <h4 class="text-sm font-bold m-0" style="color: var(--tavern-text-primary)">
            初始物品栏 ({{ modelValue.initialItems.length }})
          </h4>
          <div class="flex items-center gap-2">
            <el-input
              v-model="newInitialItem"
              size="small"
              placeholder="输入初始道具，如 火把、贵宾券"
              @keyup.enter="addInitialItem"
            />
            <el-button size="small" type="primary" plain :icon="Plus" @click="addInitialItem">
              添加
            </el-button>
          </div>
          <div class="flex flex-wrap gap-1.5 min-h-8">
            <el-tag
              v-for="(item, idx) in modelValue.initialItems"
              :key="`${item}-${idx}`"
              closable
              type="warning"
              effect="dark"
              @close="removeInitialItem(idx)"
            >
              {{ item }}
            </el-tag>
            <span
              v-if="modelValue.initialItems.length === 0"
              class="text-xs"
              style="color: var(--tavern-text-muted)"
            >
              暂无初始物品
            </span>
          </div>
        </section>
      </div>

      <!-- 3. Trigger Rules -->
      <section
        class="rounded-xl p-4 border space-y-3"
        style="background: var(--tavern-surface); border-color: var(--tavern-border-subtle)"
      >
        <div class="flex items-center justify-between gap-2">
          <div>
            <h4 class="text-sm font-bold m-0" style="color: var(--tavern-text-primary)">
              条件触发规则与里程碑 ({{ modelValue.triggerRules.length }})
            </h4>
            <p class="text-xs m-0 mt-0.5" style="color: var(--tavern-text-muted)">
              当对话满足数值条件、状态标签或拥有特定道具时，解锁里程碑并向后续上下文注入隐藏人设指令。
            </p>
          </div>
          <el-button size="small" type="primary" plain :icon="Plus" @click="addTriggerRule">
            新增触发规则
          </el-button>
        </div>

        <div
          v-if="modelValue.triggerRules.length === 0"
          class="text-xs py-3 text-center"
          style="color: var(--tavern-text-muted)"
        >
          暂无条件触发规则，点击「新增触发规则」添加剧情分支节点。
        </div>

        <div v-else class="space-y-3">
          <div
            v-for="(rule, rIdx) in modelValue.triggerRules"
            :key="rule.id || rIdx"
            class="rounded-xl p-3.5 border space-y-3"
            style="border-color: var(--tavern-border); background: rgba(255, 255, 255, 0.02)"
          >
            <div class="flex flex-wrap items-center justify-between gap-2">
              <div class="flex items-center gap-2.5 flex-1 min-w-[220px]">
                <el-switch
                  :model-value="rule.enabled"
                  size="small"
                  @change="(val: string | number | boolean) => updateTriggerRule(rIdx, { enabled: Boolean(val) })"
                />
                <el-input
                  :model-value="rule.name"
                  size="small"
                  placeholder="规则名称，如：好感度突破阶段"
                  @update:model-value="(val: string) => updateTriggerRule(rIdx, { name: val })"
                />
              </div>

              <div class="flex items-center gap-2">
                <el-select
                  :model-value="rule.triggerMode"
                  size="small"
                  style="width: 145px"
                  @change="(val: 'ONCE' | 'DYNAMIC') => updateTriggerRule(rIdx, { triggerMode: val })"
                >
                  <el-option label="ONCE (仅触发一次)" value="ONCE" />
                  <el-option label="DYNAMIC (持续生效)" value="DYNAMIC" />
                </el-select>

                <el-button
                  size="small"
                  type="danger"
                  plain
                  :icon="Delete"
                  @click="removeTriggerRule(rIdx)"
                >
                  删除
                </el-button>
              </div>
            </div>

            <!-- Condition Row -->
            <div class="grid grid-cols-1 sm:grid-cols-12 gap-2.5 items-center">
              <div class="sm:col-span-4">
                <div class="text-[11px] mb-1" style="color: var(--tavern-text-muted)">触发条件类型</div>
                <el-select
                  :model-value="rule.condition.type"
                  size="small"
                  class="w-full!"
                  @change="(val: RpgConditionType) => updateTriggerConditionType(rIdx, val)"
                >
                  <el-option label="数值比较 (STAT_COMPARE)" value="STAT_COMPARE" />
                  <el-option label="拥有状态 (STATUS_HAS)" value="STATUS_HAS" />
                  <el-option label="拥有道具 (ITEM_HAS)" value="ITEM_HAS" />
                </el-select>
              </div>

              <template v-if="rule.condition.type === 'STAT_COMPARE'">
                <div class="sm:col-span-3">
                  <div class="text-[11px] mb-1" style="color: var(--tavern-text-muted)">目标属性 Key</div>
                  <el-select
                    :model-value="rule.condition.statKey || ''"
                    size="small"
                    filterable
                    allow-create
                    default-first-option
                    placeholder="选择或输入 key"
                    class="w-full!"
                    @change="(val: string) => updateTriggerConditionField(rIdx, { statKey: val })"
                  >
                    <el-option
                      v-for="s in modelValue.stats"
                      :key="s.key"
                      :label="`${s.label || s.key} (${s.key})`"
                      :value="s.key"
                    />
                  </el-select>
                </div>

                <div class="sm:col-span-3">
                  <div class="text-[11px] mb-1" style="color: var(--tavern-text-muted)">比较运算符</div>
                  <el-select
                    :model-value="rule.condition.operator || '>='"
                    size="small"
                    class="w-full!"
                    @change="(val: RpgComparisonOperator) => updateTriggerConditionField(rIdx, { operator: val })"
                  >
                    <el-option
                      v-for="op in OPERATOR_OPTIONS"
                      :key="op.value"
                      :label="op.label"
                      :value="op.value"
                    />
                  </el-select>
                </div>

                <div class="sm:col-span-2">
                  <div class="text-[11px] mb-1" style="color: var(--tavern-text-muted)">目标阈值</div>
                  <el-input-number
                    :model-value="rule.condition.targetValue ?? 0"
                    size="small"
                    controls-position="right"
                    class="w-full!"
                    @update:model-value="(val: number | undefined) => updateTriggerConditionField(rIdx, { targetValue: val ?? 0 })"
                  />
                </div>
              </template>

              <template v-else>
                <div class="sm:col-span-8">
                  <div class="text-[11px] mb-1" style="color: var(--tavern-text-muted)">
                    {{ rule.condition.type === 'STATUS_HAS' ? '匹配状态标签名称' : '匹配物品栏道具名称' }}
                  </div>
                  <el-input
                    :model-value="rule.condition.tagOrItem || ''"
                    size="small"
                    :placeholder="rule.condition.type === 'STATUS_HAS' ? '例如：信赖、微醺' : '例如：定情信物、古老钥匙'"
                    @update:model-value="(val: string) => updateTriggerConditionField(rIdx, { tagOrItem: val })"
                  />
                </div>
              </template>
            </div>

            <!-- Milestone & Hidden Persona Injection -->
            <div class="grid grid-cols-1 gap-2.5">
              <div>
                <div class="text-[11px] mb-1" style="color: var(--tavern-text-muted)">
                  里程碑标题 (milestoneTitle) <span class="text-amber-400">*</span>
                </div>
                <el-input
                  :model-value="rule.milestoneTitle"
                  size="small"
                  placeholder="触发时向玩家展示的里程碑横幅标题，例如：心防松动：微光下的坦白"
                  @update:model-value="(val: string) => updateTriggerRule(rIdx, { milestoneTitle: val })"
                />
              </div>

              <div>
                <div class="text-[11px] mb-1" style="color: var(--tavern-text-muted)">
                  隐藏人设注入指令 (hiddenPersonaInjection) <span class="text-amber-400">*</span>
                </div>
                <el-input
                  :model-value="rule.hiddenPersonaInjection"
                  type="textarea"
                  :rows="2"
                  size="small"
                  placeholder="满足条件后自动注入给 AI 的隐藏叙事/性格转变指令..."
                  @update:model-value="(val: string) => updateTriggerRule(rIdx, { hiddenPersonaInjection: val })"
                />
              </div>
            </div>
          </div>
        </div>
      </section>
    </template>
  </div>
</template>
