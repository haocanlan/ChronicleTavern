<script setup lang="ts">
import { reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { createWorldbookApi, updateWorldbookApi } from '@/api/worldbook'
import type { WorldbookDetailResponse, WorldbookResponse } from '@/types/worldbook'

const props = defineProps<{
  visible: boolean
  worldbook: WorldbookResponse | null
}>()

const emit = defineEmits<{
  (e: 'update:visible', value: boolean): void
  (e: 'saved', worldbook: WorldbookDetailResponse): void
}>()

const saving = ref(false)

const form = reactive<{
  title: string
  description: string
}>({
  title: '',
  description: ''
})

function hydrateForm(wb: WorldbookResponse | null) {
  if (!wb) {
    form.title = ''
    form.description = ''
    return
  }
  form.title = wb.title || ''
  form.description = wb.description || ''
}

watch(
  () => props.visible,
  (isOpen) => {
    if (isOpen) {
      hydrateForm(props.worldbook)
    }
  },
  { immediate: true }
)

async function handleSave() {
  if (!form.title.trim()) {
    ElMessage.warning('请输入世界观名称')
    return
  }

  saving.value = true
  try {
    const payload = {
      title: form.title.trim(),
      description: form.description.trim() || null,
      tags: props.worldbook?.tags ?? []
    }
    const saved = props.worldbook
      ? await updateWorldbookApi(props.worldbook.id, payload)
      : await createWorldbookApi(payload)

    ElMessage.success(props.worldbook ? '世界观已更新' : '世界观已创建')
    emit('saved', saved)
    emit('update:visible', false)
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '保存世界观失败')
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog
    :model-value="visible"
    :title="worldbook ? '编辑世界观' : '新建世界观'"
    width="520px"
    style="max-width: 94vw"
    destroy-on-close
    @update:model-value="(val: boolean) => emit('update:visible', val)"
  >
    <div class="space-y-4 py-1">
      <div>
        <div class="text-xs font-medium mb-1.5" style="color: var(--tavern-text-secondary)">
          世界观标题 <span style="color: var(--tavern-accent)">*</span>
        </div>
        <el-input
          v-model="form.title"
          maxlength="128"
          placeholder="例如：银月帝国编年史、霓虹雨城档案"
          data-testid="worldbook-title-input"
          @keyup.enter="handleSave"
        />
      </div>

      <div>
        <div class="text-xs font-medium mb-1.5" style="color: var(--tavern-text-secondary)">
          一句话简介
        </div>
        <el-input
          v-model="form.description"
          type="textarea"
          :rows="3"
          maxlength="2000"
          placeholder="简要概括这本世界观的时代背景、核心基调或适用故事..."
          data-testid="worldbook-desc-input"
        />
      </div>
    </div>

    <template #footer>
      <div class="flex items-center justify-end gap-2">
        <el-button @click="emit('update:visible', false)">取消</el-button>
        <el-button
          type="primary"
          :loading="saving"
          data-testid="worldbook-save-btn"
          @click="handleSave"
        >
          {{ worldbook ? '保存' : '创建世界观' }}
        </el-button>
      </div>
    </template>
  </el-dialog>
</template>
