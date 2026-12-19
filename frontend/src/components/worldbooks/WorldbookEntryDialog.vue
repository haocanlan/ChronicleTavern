<script setup lang="ts">
import { reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { createWorldbookEntryApi, updateWorldbookEntryApi } from '@/api/worldbook'
import type { WorldbookEntryResponse } from '@/types/worldbook'

const props = defineProps<{
  visible: boolean
  worldbookId: number | null
  entry: WorldbookEntryResponse | null
}>()

const emit = defineEmits<{
  (e: 'update:visible', value: boolean): void
  (e: 'saved', entry: WorldbookEntryResponse): void
}>()

const saving = ref(false)

const form = reactive<{
  title: string
  content: string
  enabled: boolean
}>({
  title: '',
  content: '',
  enabled: true
})

function hydrateForm(entry: WorldbookEntryResponse | null) {
  if (!entry) {
    form.title = ''
    form.content = ''
    form.enabled = true
    return
  }
  form.title = entry.title || ''
  form.content = entry.content || ''
  form.enabled = entry.enabled !== false
}

watch(
  () => props.visible,
  (isOpen) => {
    if (isOpen) {
      hydrateForm(props.entry)
    }
  },
  { immediate: true }
)

async function handleSave() {
  if (!props.worldbookId) {
    ElMessage.warning('请先选择所属世界观')
    return
  }
  if (!form.title.trim()) {
    ElMessage.warning('请输入设定标题')
    return
  }
  if (!form.content.trim()) {
    ElMessage.warning('请输入设定正文')
    return
  }

  saving.value = true
  try {
    const payload = {
      title: form.title.trim(),
      content: form.content.trim(),
      enabled: form.enabled
    }

    const saved = props.entry
      ? await updateWorldbookEntryApi(props.worldbookId, props.entry.id, payload)
      : await createWorldbookEntryApi(props.worldbookId, payload)

    ElMessage.success(props.entry ? '设定已更新' : '设定已添加')
    emit('saved', saved)
    emit('update:visible', false)
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '保存设定失败')
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog
    :model-value="visible"
    :title="entry ? '编辑设定' : '手动添加设定'"
    width="580px"
    style="max-width: 94vw"
    destroy-on-close
    @update:model-value="(val: boolean) => emit('update:visible', val)"
  >
    <div class="space-y-4 py-1">
      <div class="flex items-end gap-4">
        <div class="flex-1 min-w-0">
          <div class="text-xs font-medium mb-1.5" style="color: var(--tavern-text-secondary)">
            设定标题 <span style="color: var(--tavern-accent)">*</span>
          </div>
          <el-input
            v-model="form.title"
            maxlength="128"
            placeholder="例如：琥珀酒馆的深夜规矩、黑市义体诊所"
            data-testid="entry-title-input"
          />
        </div>

        <div class="flex items-center gap-2 pb-1 shrink-0">
          <span class="text-xs font-medium" style="color: var(--tavern-text-secondary)">启用</span>
          <el-switch v-model="form.enabled" size="small" />
        </div>
      </div>

      <div>
        <div class="text-xs font-medium mb-1.5" style="color: var(--tavern-text-secondary)">
          设定正文 <span style="color: var(--tavern-accent)">*</span>
        </div>
        <el-input
          v-model="form.content"
          type="textarea"
          :rows="7"
          maxlength="50000"
          placeholder="写下这段背景规则、势力关系、地点风貌或隐秘传闻，对话时将自动按需生效..."
          data-testid="entry-content-input"
        />
      </div>
    </div>

    <template #footer>
      <div class="flex items-center justify-end gap-2">
        <el-button @click="emit('update:visible', false)">取消</el-button>
        <el-button
          type="primary"
          :loading="saving"
          data-testid="entry-save-btn"
          @click="handleSave"
        >
          {{ entry ? '保存修改' : '添加设定' }}
        </el-button>
      </div>
    </template>
  </el-dialog>
</template>
