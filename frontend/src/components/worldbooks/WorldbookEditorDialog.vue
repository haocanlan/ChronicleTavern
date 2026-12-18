<script setup lang="ts">
import { reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { Plus } from '@element-plus/icons-vue'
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
const newTagInput = ref('')

const form = reactive<{
  title: string
  description: string
  tags: string[]
}>({
  title: '',
  description: '',
  tags: []
})

function hydrateForm(wb: WorldbookResponse | null) {
  newTagInput.value = ''
  if (!wb) {
    form.title = ''
    form.description = ''
    form.tags = []
    return
  }
  form.title = wb.title || ''
  form.description = wb.description || ''
  form.tags = [...(wb.tags || [])]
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

function addTag() {
  const parts = newTagInput.value
    .split(/[,，\n]/)
    .map((s) => s.trim())
    .filter(Boolean)
  for (const part of parts) {
    if (!form.tags.includes(part)) {
      form.tags.push(part)
    }
  }
  newTagInput.value = ''
}

function removeTag(index: number) {
  form.tags.splice(index, 1)
}

async function handleSave() {
  if (!form.title.trim()) {
    ElMessage.warning('请输入世界书标题')
    return
  }

  if (newTagInput.value.trim()) {
    addTag()
  }

  saving.value = true
  try {
    const payload = {
      title: form.title.trim(),
      description: form.description.trim() || null,
      tags: Array.from(new Set(form.tags.map((t) => t.trim()).filter(Boolean)))
    }
    const saved = props.worldbook
      ? await updateWorldbookApi(props.worldbook.id, payload)
      : await createWorldbookApi(payload)

    ElMessage.success(props.worldbook ? '世界书已更新' : '世界书已创建')
    emit('saved', saved)
    emit('update:visible', false)
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '保存世界书失败')
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog
    :model-value="visible"
    :title="worldbook ? `编辑世界书 · ${worldbook.title}` : '新建世界书'"
    width="580px"
    style="max-width: 94vw"
    destroy-on-close
    @update:model-value="(val: boolean) => emit('update:visible', val)"
  >
    <div class="space-y-4 py-1">
      <div>
        <div class="text-xs font-semibold mb-1.5" style="color: var(--tavern-text-secondary)">
          世界书标题 <span class="text-amber-400">*</span>
        </div>
        <el-input
          v-model="form.title"
          maxlength="128"
          show-word-limit
          placeholder="例如：银月帝国编年史、霓虹雨城档案"
        />
      </div>

      <div>
        <div class="text-xs font-semibold mb-1.5" style="color: var(--tavern-text-secondary)">
          世界观简介
        </div>
        <el-input
          v-model="form.description"
          type="textarea"
          :rows="4"
          maxlength="2000"
          show-word-limit
          placeholder="简述这本世界书涵盖的时代背景、核心势力或使用场景..."
        />
      </div>

      <div>
        <div class="text-xs font-semibold mb-1.5" style="color: var(--tavern-text-secondary)">
          题材标签
        </div>
        <div class="flex items-center gap-2">
          <el-input
            v-model="newTagInput"
            placeholder="输入标签后回车添加（支持逗号分隔），如 奇幻, 魔法, 跑团"
            @keyup.enter="addTag"
          />
          <el-button :icon="Plus" plain @click="addTag">添加</el-button>
        </div>
        <div v-if="form.tags.length > 0" class="flex flex-wrap gap-1.5 mt-2.5">
          <el-tag
            v-for="(tag, idx) in form.tags"
            :key="`${tag}-${idx}`"
            closable
            effect="dark"
            @close="removeTag(idx)"
          >
            {{ tag }}
          </el-tag>
        </div>
      </div>
    </div>

    <template #footer>
      <div class="flex items-center justify-end gap-2">
        <el-button @click="emit('update:visible', false)">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">
          {{ worldbook ? '保存修改' : '创建世界书' }}
        </el-button>
      </div>
    </template>
  </el-dialog>
</template>
