<script setup lang="ts">
import { ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { Check, MagicStick, RefreshRight } from '@element-plus/icons-vue'
import { polishWorkshopFieldApi } from '@/api/workshop'
import type { ModelConfigResponse } from '@/types/model'
import type { WorkshopPolishContext } from '@/types/workshop'

const props = defineProps<{
  visible: boolean
  fieldPath: string
  fieldLabel: string
  currentValue: string
  modelConfigId: number | null
  models: ModelConfigResponse[]
  context: WorkshopPolishContext
}>()

const emit = defineEmits<{
  (e: 'update:visible', value: boolean): void
  (e: 'applied', value: string): void
}>()

const instruction = ref('')
const selectedModelId = ref<number | null>(null)
const loading = ref(false)
const polishedText = ref('')
const usedModelLabel = ref('')

const QUICK_INSTRUCTIONS = [
  '增强画面感与酒馆氛围描写',
  '强化人物性格反差与口吻特色',
  '精简凝练，突出核心钩子',
  '增加悬疑伏笔与互动引导',
  '语气温柔细腻，更具情感张力'
]

watch(
  () => props.visible,
  (isOpen) => {
    if (isOpen) {
      instruction.value = ''
      polishedText.value = ''
      usedModelLabel.value = ''
      selectedModelId.value = props.modelConfigId ?? props.models[0]?.id ?? null
    }
  },
  { immediate: true }
)

function applyQuickInstruction(text: string) {
  instruction.value = text
}

async function runPolish() {
  loading.value = true
  try {
    const res = await polishWorkshopFieldApi({
      modelConfigId: selectedModelId.value,
      fieldPath: props.fieldPath,
      fieldLabel: props.fieldLabel,
      currentValue: props.currentValue || '',
      instruction: instruction.value.trim() || null,
      context: props.context
    })
    polishedText.value = res.polishedValue
    usedModelLabel.value = `${res.usedModelName}${res.isBuiltinMock ? '（内置 Demo Mock）' : ''}`
    ElMessage.success(`已完成「${props.fieldLabel}」的 AI 润色`)
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : 'AI 润色失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

function handleApply() {
  if (!polishedText.value.trim()) {
    ElMessage.warning('请先点击「开始 AI 润色」生成优化结果')
    return
  }
  emit('applied', polishedText.value.trim())
  emit('update:visible', false)
  ElMessage.success(`已将润色结果替换至「${props.fieldLabel}」`)
}
</script>

<template>
  <el-dialog
    :model-value="visible"
    :title="`AI 单字段润色 / 重写 · ${fieldLabel}`"
    width="760px"
    style="max-width: 95vw"
    top="6vh"
    destroy-on-close
    @update:model-value="(val: boolean) => emit('update:visible', val)"
  >
    <div class="space-y-4 py-1">
      <!-- Model & Instruction Controls -->
      <div class="grid grid-cols-1 md:grid-cols-12 gap-3 items-end">
        <div class="md:col-span-5">
          <div class="text-xs font-semibold mb-1.5" style="color: var(--tavern-text-secondary)">
            润色模型
          </div>
          <el-select v-model="selectedModelId" class="w-full!" placeholder="选择模型">
            <el-option
              v-for="m in models"
              :key="m.id"
              :label="m.isBuiltinMock ? `${m.name}（内置免 Key）` : `${m.name} (${m.modelName})`"
              :value="m.id"
            />
          </el-select>
        </div>

        <div class="md:col-span-7">
          <div class="text-xs font-semibold mb-1.5" style="color: var(--tavern-text-secondary)">
            定向优化要求（可选）
          </div>
          <div class="flex items-center gap-2">
            <el-input
              v-model="instruction"
              placeholder="例如：语气更傲娇毒舌、增加雨夜环境描写..."
              clearable
              @keyup.enter="runPolish"
            />
            <el-button
              type="primary"
              :icon="MagicStick"
              :loading="loading"
              data-testid="polish-run-btn"
              @click="runPolish"
            >
              {{ polishedText ? '重新润色' : '开始润色' }}
            </el-button>
          </div>
        </div>
      </div>

      <!-- Quick Instruction Chips -->
      <div class="flex flex-wrap items-center gap-1.5">
        <span class="text-[11px] mr-1" style="color: var(--tavern-text-muted)">快捷方向：</span>
        <button
          v-for="preset in QUICK_INSTRUCTIONS"
          :key="preset"
          type="button"
          class="px-2.5 py-1 rounded-full text-[11px] border cursor-pointer transition-all"
          :style="
            instruction === preset
              ? {
                  background: 'var(--tavern-accent-soft)',
                  borderColor: 'var(--tavern-accent)',
                  color: 'var(--tavern-accent-bright)'
                }
              : {
                  background: 'transparent',
                  borderColor: 'var(--tavern-border-subtle)',
                  color: 'var(--tavern-text-secondary)'
                }
          "
          @click="applyQuickInstruction(preset)"
        >
          {{ preset }}
        </button>
      </div>

      <!-- Before / After Comparison -->
      <div class="grid grid-cols-1 md:grid-cols-2 gap-4">
        <div
          class="rounded-xl p-3.5 border space-y-2"
          style="background: var(--tavern-surface); border-color: var(--tavern-border-subtle)"
        >
          <div class="flex items-center justify-between">
            <span class="text-xs font-semibold" style="color: var(--tavern-text-secondary)">
              当前草稿原文
            </span>
            <span class="text-[11px]" style="color: var(--tavern-text-muted)">
              {{ (currentValue || '').length }} 字
            </span>
          </div>
          <div
            class="text-sm leading-relaxed whitespace-pre-wrap max-h-60 overflow-y-auto pr-1"
            style="color: var(--tavern-text-secondary)"
          >
            {{ currentValue || '（当前为空，将结合角色与世界观上下文直接创作）' }}
          </div>
        </div>

        <div
          class="rounded-xl p-3.5 border space-y-2"
          style="
            background: var(--tavern-surface);
            border-color: var(--tavern-border);
          "
        >
          <div class="flex items-center justify-between gap-2">
            <span class="text-xs font-semibold" style="color: var(--tavern-accent-bright)">
              AI 润色结果（可二次微调）
            </span>
            <span v-if="usedModelLabel" class="text-[11px] truncate" style="color: var(--tavern-text-muted)">
              {{ usedModelLabel }}
            </span>
          </div>

          <el-input
            v-if="polishedText || loading"
            v-model="polishedText"
            type="textarea"
            :rows="8"
            :disabled="loading"
            placeholder="正在调用模型打磨文本..."
            data-testid="polish-result-textarea"
          />
          <div
            v-else
            class="h-44 flex flex-col items-center justify-center text-center gap-2 px-4"
            style="color: var(--tavern-text-muted)"
          >
            <el-icon :size="24" style="color: var(--tavern-accent-bright)"><MagicStick /></el-icon>
            <span class="text-xs">
              输入优化方向或直接点击「开始润色」，AI 将保留上下文一致性并重写此字段。
            </span>
          </div>
        </div>
      </div>
    </div>

    <template #footer>
      <div class="flex items-center justify-between gap-2">
        <el-button
          v-if="polishedText"
          plain
          :icon="RefreshRight"
          :loading="loading"
          @click="runPolish"
        >
          换一版
        </el-button>
        <div class="flex items-center gap-2 ml-auto">
          <el-button @click="emit('update:visible', false)">取消</el-button>
          <el-button
            type="primary"
            :icon="Check"
            :disabled="!polishedText.trim() || loading"
            data-testid="polish-apply-btn"
            @click="handleApply"
          >
            采纳并替换
          </el-button>
        </div>
      </div>
    </template>
  </el-dialog>
</template>
