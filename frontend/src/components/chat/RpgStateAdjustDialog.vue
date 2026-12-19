<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { CollectionTag, Goods, MagicStick, Plus, Setting } from '@element-plus/icons-vue'
import type { CharacterCardResponse, RpgSchemaConfig } from '@/types/character'
import type { RpgStateSnapshot, UpdateRpgStatePayload } from '@/types/chat'
import { getEmotionMeta, STANDARD_EMOTION_LIST } from '@/utils/rpgEmotion'

const props = defineProps<{
  visible: boolean
  character: CharacterCardResponse | null
  rpgSchema: RpgSchemaConfig | null
  snapshot: RpgStateSnapshot | null
  submitting?: boolean
}>()

const emit = defineEmits<{
  (e: 'update:visible', value: boolean): void
  (e: 'submit', payload: UpdateRpgStatePayload): void
}>()

const dialogVisible = computed({
  get: () => props.visible,
  set: (val: boolean) => emit('update:visible', val)
})

const form = reactive<{
  stats: Record<string, number>
  emotion: string
  statusTags: string[]
  items: string[]
  reason: string
}>({
  stats: {},
  emotion: 'neutral',
  statusTags: [],
  items: [],
  reason: ''
})

const newTagInput = ref('')
const newItemInput = ref('')

const statDefinitions = computed(() => props.rpgSchema?.stats || [])

const emotionOptions = computed(() => {
  const knownKeys = new Set(STANDARD_EMOTION_LIST.map((e) => e.key))
  const customKeys = Object.keys(props.character?.emotionSprites || {})
    .map((k) => k.trim().toLowerCase())
    .filter((k) => k && !knownKeys.has(k))
  if (form.emotion && !knownKeys.has(form.emotion) && !customKeys.includes(form.emotion)) {
    customKeys.push(form.emotion)
  }
  return [
    ...STANDARD_EMOTION_LIST,
    ...Array.from(new Set(customKeys)).map((k) => getEmotionMeta(k))
  ]
})

const suggestedTags = computed(() => {
  const pool = new Set<string>(props.rpgSchema?.statusTags || [])
  for (const rule of props.rpgSchema?.triggerRules || []) {
    if (rule.enabled && rule.condition?.type === 'STATUS_HAS' && rule.condition.tagOrItem) {
      pool.add(rule.condition.tagOrItem.trim())
    }
  }
  return Array.from(pool).filter((tag) => !form.statusTags.includes(tag))
})

const suggestedItems = computed(() => {
  const pool = new Set<string>(props.rpgSchema?.initialItems || [])
  for (const rule of props.rpgSchema?.triggerRules || []) {
    if (rule.enabled && rule.condition?.type === 'ITEM_HAS' && rule.condition.tagOrItem) {
      pool.add(rule.condition.tagOrItem.trim())
    }
  }
  return Array.from(pool).filter((item) => !form.items.includes(item))
})

function hydrateForm() {
  const nextStats: Record<string, number> = {}
  for (const def of statDefinitions.value) {
    const current = props.snapshot?.stats?.[def.key]
    nextStats[def.key] = typeof current === 'number' ? current : def.initialValue
  }
  form.stats = nextStats
  form.emotion = (props.snapshot?.emotion || 'neutral').trim().toLowerCase()
  form.statusTags = [...(props.snapshot?.statusTags || props.rpgSchema?.statusTags || [])]
  form.items = [...(props.snapshot?.items || props.rpgSchema?.initialItems || [])]
  form.reason = ''
  newTagInput.value = ''
  newItemInput.value = ''
}

watch(
  () => props.visible,
  (open) => {
    if (open) {
      hydrateForm()
    }
  }
)

function addTag(raw?: string) {
  const val = (raw ?? newTagInput.value).trim()
  if (!val) return
  if (!form.statusTags.includes(val)) {
    form.statusTags.push(val)
  }
  if (!raw) {
    newTagInput.value = ''
  }
}

function removeTag(tag: string) {
  form.statusTags = form.statusTags.filter((t) => t !== tag)
}

function addItem(raw?: string) {
  const val = (raw ?? newItemInput.value).trim()
  if (!val) return
  if (!form.items.includes(val)) {
    form.items.push(val)
  }
  if (!raw) {
    newItemInput.value = ''
  }
}

function removeItem(item: string) {
  form.items = form.items.filter((i) => i !== item)
}

function handleSubmit() {
  emit('submit', {
    stats: { ...form.stats },
    emotion: form.emotion,
    statusTags: [...form.statusTags],
    items: [...form.items],
    reason: form.reason.trim() || undefined
  })
}
</script>

<template>
  <el-dialog
    v-model="dialogVisible"
    title="手动微调当前节点 RPG 状态"
    width="560px"
    destroy-on-close
    align-center
    data-testid="rpg-state-adjust-dialog"
  >
    <div class="space-y-5 max-h-[68vh] overflow-y-auto pr-1">
      <div
        class="rounded-xl px-3.5 py-2.5 text-xs border leading-relaxed"
        style="background: var(--tavern-accent-soft); border-color: var(--tavern-border); color: var(--tavern-text-secondary)"
      >
        修改将直接持久化至当前消息节点的状态快照，并立即重新评估全部触发规则与隐藏人设注入（数值会自动裁剪到设定上下限内）。
      </div>

      <!-- Numeric Stats -->
      <div v-if="statDefinitions.length > 0" class="space-y-3">
        <div class="text-xs font-bold flex items-center gap-1.5" style="color: var(--tavern-text-primary)">
          <el-icon :size="14" style="color: var(--tavern-accent-bright)"><Setting /></el-icon>
          <span>数值属性</span>
        </div>

        <div class="space-y-3">
          <div
            v-for="def in statDefinitions"
            :key="def.key"
            class="rounded-xl p-3 border space-y-2"
            style="background: var(--tavern-surface); border-color: var(--tavern-border-subtle)"
          >
            <div class="flex items-center justify-between gap-2">
              <div class="text-xs font-semibold" style="color: var(--tavern-text-primary)">
                {{ def.label }}
                <span class="text-[11px] font-mono ml-1" style="color: var(--tavern-text-muted)">
                  ({{ def.key }})
                </span>
              </div>
              <div class="flex items-center gap-2">
                <span class="text-[11px]" style="color: var(--tavern-text-muted)">
                  范围 {{ def.minValue }} ~ {{ def.maxValue }}
                </span>
                <el-input-number
                  v-model="form.stats[def.key]"
                  :min="def.minValue"
                  :max="def.maxValue"
                  size="small"
                  controls-position="right"
                  style="width: 100px"
                  :data-testid="`adjust-stat-input-${def.key}`"
                />
              </div>
            </div>
            <el-slider
              v-model="form.stats[def.key]"
              :min="def.minValue"
              :max="def.maxValue"
              :show-tooltip="false"
            />
          </div>
        </div>
      </div>

      <!-- Emotion Selector -->
      <div class="space-y-2">
        <div class="text-xs font-bold flex items-center gap-1.5" style="color: var(--tavern-text-primary)">
          <el-icon :size="14" style="color: var(--tavern-accent-bright)"><MagicStick /></el-icon>
          <span>当前情绪（联动差分立绘与微光）</span>
        </div>
        <div class="flex flex-wrap gap-2">
          <button
            v-for="emo in emotionOptions"
            :key="emo.key"
            type="button"
            class="px-3 py-1.5 rounded-full text-xs font-medium cursor-pointer transition-all flex items-center gap-1.5"
            :style="
              form.emotion === emo.key
                ? {
                    background: emo.bgSoft,
                    color: emo.color,
                    border: `1px solid ${emo.borderColor}`,
                    boxShadow: emo.auraShadow
                  }
                : {
                    background: 'var(--tavern-surface)',
                    color: 'var(--tavern-text-secondary)',
                    border: '1px solid var(--tavern-border-subtle)'
                  }
            "
            :data-testid="`adjust-emotion-${emo.key}`"
            @click="form.emotion = emo.key"
          >
            <span
              class="w-2 h-2 rounded-full inline-block"
              :style="{ background: emo.color }"
            />
            <span>{{ emo.label }}</span>
            <span class="text-[10px] opacity-75 font-mono">{{ emo.key }}</span>
          </button>
        </div>
      </div>

      <!-- Status Tags -->
      <div class="space-y-2">
        <div class="text-xs font-bold flex items-center gap-1.5" style="color: var(--tavern-text-primary)">
          <el-icon :size="14" style="color: var(--tavern-accent-bright)"><CollectionTag /></el-icon>
          <span>状态标签</span>
        </div>

        <div class="flex flex-wrap gap-1.5 min-h-[28px]">
          <el-tag
            v-for="tag in form.statusTags"
            :key="tag"
            closable
            effect="dark"
            round
            @close="removeTag(tag)"
          >
            {{ tag }}
          </el-tag>
          <span v-if="form.statusTags.length === 0" class="text-xs" style="color: var(--tavern-text-muted)">
            暂无状态标签
          </span>
        </div>

        <div class="flex items-center gap-2">
          <el-input
            v-model="newTagInput"
            size="small"
            placeholder="输入新状态标签，回车添加（如：信赖、戒备）"
            data-testid="adjust-tag-input"
            @keyup.enter="addTag()"
          />
          <el-button size="small" :icon="Plus" @click="addTag()">添加</el-button>
        </div>

        <div v-if="suggestedTags.length > 0" class="flex items-center flex-wrap gap-1.5 pt-0.5">
          <span class="text-[11px]" style="color: var(--tavern-text-muted)">快捷添加：</span>
          <button
            v-for="sug in suggestedTags"
            :key="sug"
            type="button"
            class="text-[11px] px-2 py-0.5 rounded-full cursor-pointer border bg-transparent"
            style="border-color: var(--tavern-border); color: var(--tavern-accent-bright)"
            @click="addTag(sug)"
          >
            + {{ sug }}
          </button>
        </div>
      </div>

      <!-- Inventory Items -->
      <div class="space-y-2">
        <div class="text-xs font-bold flex items-center gap-1.5" style="color: var(--tavern-text-primary)">
          <el-icon :size="14" style="color: var(--tavern-accent-bright)"><Goods /></el-icon>
          <span>物品栏</span>
        </div>

        <div class="flex flex-wrap gap-1.5 min-h-[28px]">
          <el-tag
            v-for="item in form.items"
            :key="item"
            closable
            type="warning"
            effect="dark"
            @close="removeItem(item)"
          >
            {{ item }}
          </el-tag>
          <span v-if="form.items.length === 0" class="text-xs" style="color: var(--tavern-text-muted)">
            物品栏为空
          </span>
        </div>

        <div class="flex items-center gap-2">
          <el-input
            v-model="newItemInput"
            size="small"
            placeholder="输入道具名称，回车添加（如：古老钥匙、定情信物）"
            data-testid="adjust-item-input"
            @keyup.enter="addItem()"
          />
          <el-button size="small" :icon="Plus" @click="addItem()">添加</el-button>
        </div>

        <div v-if="suggestedItems.length > 0" class="flex items-center flex-wrap gap-1.5 pt-0.5">
          <span class="text-[11px]" style="color: var(--tavern-text-muted)">快捷添加：</span>
          <button
            v-for="sug in suggestedItems"
            :key="sug"
            type="button"
            class="text-[11px] px-2 py-0.5 rounded-lg cursor-pointer border bg-transparent"
            style="border-color: var(--tavern-border); color: var(--tavern-accent-bright)"
            @click="addItem(sug)"
          >
            + {{ sug }}
          </button>
        </div>
      </div>

      <!-- Optional Reason -->
      <div class="space-y-1.5">
        <div class="text-xs font-bold" style="color: var(--tavern-text-primary)">纠偏备注（可选）</div>
        <el-input
          v-model="form.reason"
          size="small"
          maxlength="200"
          placeholder="如：AI 漏记了刚刚交付的信物，手动补录"
          data-testid="adjust-reason-input"
        />
      </div>
    </div>

    <template #footer>
      <div class="flex items-center justify-end gap-2">
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button
          type="primary"
          :loading="submitting"
          data-testid="submit-rpg-adjust-btn"
          @click="handleSubmit"
        >
          保存并重算触发规则
        </el-button>
      </div>
    </template>
  </el-dialog>
</template>
