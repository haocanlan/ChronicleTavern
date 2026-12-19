<script setup lang="ts">
import { computed, reactive, watch } from 'vue'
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
  reason: string
}>({
  stats: {},
  emotion: 'neutral',
  reason: ''
})

const statDefinitions = computed(() => props.rpgSchema?.stats || [])

const emotionOptions = computed(() => {
  const knownKeys = new Set(STANDARD_EMOTION_LIST.map((e) => e.key))
  if (form.emotion && !knownKeys.has(form.emotion)) {
    return [...STANDARD_EMOTION_LIST, getEmotionMeta(form.emotion)]
  }
  return STANDARD_EMOTION_LIST
})

function hydrateForm() {
  const nextStats: Record<string, number> = {}
  for (const def of statDefinitions.value) {
    const current = props.snapshot?.stats?.[def.key]
    nextStats[def.key] = typeof current === 'number' ? current : def.initialValue
  }
  form.stats = nextStats
  form.emotion = (props.snapshot?.emotion || 'neutral').trim().toLowerCase()
  form.reason = ''
}

watch(
  () => props.visible,
  (open) => {
    if (open) {
      hydrateForm()
    }
  }
)

function handleSubmit() {
  emit('submit', {
    stats: { ...form.stats },
    emotion: form.emotion,
    reason: form.reason.trim() || undefined
  })
}
</script>

<template>
  <el-dialog
    v-model="dialogVisible"
    title="微调当前状态"
    width="500px"
    style="max-width: 94vw"
    destroy-on-close
    align-center
    data-testid="rpg-state-adjust-dialog"
  >
    <div class="space-y-5 max-h-[68vh] overflow-y-auto pr-1">
      <p class="text-xs leading-relaxed m-0" style="color: var(--tavern-text-secondary)">
        仅调整当前节点的核心数值与角色情绪，保存后会立即重算剧情里程碑。
      </p>

      <!-- Core Numeric Stats -->
      <div v-if="statDefinitions.length > 0" class="apple-inset-group">
        <div
          v-for="def in statDefinitions"
          :key="def.key"
          class="apple-inset-row px-4 py-3.5 space-y-2"
        >
          <div class="flex items-center justify-between gap-2">
            <span class="text-[13px] font-semibold" style="color: var(--tavern-text-primary)">
              {{ def.label }}
            </span>
            <div class="flex items-center gap-2 tabular-nums">
              <span class="text-[11px]" style="color: var(--tavern-text-muted)">
                {{ def.minValue }} – {{ def.maxValue }}
              </span>
              <el-input-number
                v-model="form.stats[def.key]"
                :min="def.minValue"
                :max="def.maxValue"
                size="small"
                controls-position="right"
                style="width: 92px"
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

      <!-- Emotion Selector -->
      <div class="space-y-2.5">
        <div class="text-xs font-semibold" style="color: var(--tavern-text-secondary)">
          当前情绪
        </div>
        <div class="flex flex-wrap gap-2">
          <button
            v-for="emo in emotionOptions"
            :key="emo.key"
            type="button"
            class="px-3.5 py-1.5 rounded-full text-xs font-medium cursor-pointer transition-all flex items-center gap-1.5"
            :style="
              form.emotion === emo.key
                ? {
                    background: emo.bgSoft,
                    color: emo.color,
                    border: `1px solid ${emo.borderColor}`
                  }
                : {
                    background: 'var(--tavern-bg-elevated)',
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
          </button>
        </div>
      </div>

      <!-- Optional Reason -->
      <div class="space-y-1.5">
        <div class="text-xs font-semibold" style="color: var(--tavern-text-secondary)">
          调整备注（可选）
        </div>
        <el-input
          v-model="form.reason"
          maxlength="200"
          placeholder="例如：修正本轮好感度计算偏差"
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
          保存并重算里程碑
        </el-button>
      </div>
    </template>
  </el-dialog>
</template>
