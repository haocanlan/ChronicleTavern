<script setup lang="ts">
import { reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { Key, Plus, Star } from '@element-plus/icons-vue'
import { createWorldbookEntryApi, updateWorldbookEntryApi } from '@/api/worldbook'
import type { WorldbookEntryResponse, WorldbookTriggerMode } from '@/types/worldbook'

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
const newKeywordInput = ref('')

const form = reactive<{
  title: string
  triggerMode: WorldbookTriggerMode
  keywords: string[]
  content: string
  priority: number
  enabled: boolean
}>({
  title: '',
  triggerMode: 'KEYWORD',
  keywords: [],
  content: '',
  priority: 100,
  enabled: true
})

function hydrateForm(entry: WorldbookEntryResponse | null) {
  newKeywordInput.value = ''
  if (!entry) {
    form.title = ''
    form.triggerMode = 'KEYWORD'
    form.keywords = []
    form.content = ''
    form.priority = 100
    form.enabled = true
    return
  }
  form.title = entry.title || ''
  form.triggerMode = entry.triggerMode || 'KEYWORD'
  form.keywords = [...(entry.keywords || [])]
  form.content = entry.content || ''
  form.priority = Number(entry.priority ?? 100)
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

function addKeywords() {
  const parts = newKeywordInput.value
    .split(/[,，、;\n]/)
    .map((s) => s.trim())
    .filter(Boolean)
  for (const part of parts) {
    if (!form.keywords.includes(part)) {
      form.keywords.push(part)
    }
  }
  newKeywordInput.value = ''
}

function removeKeyword(index: number) {
  form.keywords.splice(index, 1)
}

async function handleSave() {
  if (!props.worldbookId) {
    ElMessage.warning('请先选择所属世界书')
    return
  }
  if (!form.title.trim()) {
    ElMessage.warning('请输入词条标题')
    return
  }
  if (newKeywordInput.value.trim()) {
    addKeywords()
  }
  const cleanedKeywords = Array.from(new Set(form.keywords.map((k) => k.trim()).filter(Boolean)))
  if (form.triggerMode === 'KEYWORD' && cleanedKeywords.length === 0) {
    ElMessage.warning('关键词动态触发模式至少需要配置一个触发关键词')
    return
  }
  if (!form.content.trim()) {
    ElMessage.warning('请输入词条正文内容')
    return
  }

  saving.value = true
  try {
    const payload = {
      title: form.title.trim(),
      triggerMode: form.triggerMode,
      keywords: form.triggerMode === 'CONSTANT' ? [] : cleanedKeywords,
      content: form.content.trim(),
      priority: Number.isFinite(form.priority) ? Math.min(9999, Math.max(0, Math.round(form.priority))) : 100,
      enabled: form.enabled
    }

    const saved = props.entry
      ? await updateWorldbookEntryApi(props.worldbookId, props.entry.id, payload)
      : await createWorldbookEntryApi(props.worldbookId, payload)

    ElMessage.success(props.entry ? '词条已更新' : '词条已添加')
    emit('saved', saved)
    emit('update:visible', false)
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '保存词条失败')
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog
    :model-value="visible"
    :title="entry ? `编辑词条 · ${entry.title}` : '新增世界书词条'"
    width="680px"
    style="max-width: 95vw"
    top="6vh"
    destroy-on-close
    @update:model-value="(val: boolean) => emit('update:visible', val)"
  >
    <div class="space-y-5 py-1">
      <!-- Title & Enabled -->
      <div class="grid grid-cols-1 md:grid-cols-12 gap-4 items-end">
        <div class="md:col-span-9">
          <div class="text-xs font-semibold mb-1.5" style="color: var(--tavern-text-secondary)">
            词条标题 <span class="text-amber-400">*</span>
          </div>
          <el-input
            v-model="form.title"
            maxlength="128"
            show-word-limit
            placeholder="例如：世界总纲、圣骑士团禁令、失落遗迹传说"
          />
        </div>

        <div class="md:col-span-3 flex items-center justify-between md:justify-end gap-2.5 pb-1">
          <span class="text-xs font-semibold" style="color: var(--tavern-text-secondary)">启用词条</span>
          <el-switch v-model="form.enabled" />
        </div>
      </div>

      <!-- Trigger Mode Selector -->
      <div>
        <div class="text-xs font-semibold mb-2" style="color: var(--tavern-text-secondary)">
          生效模式 <span class="text-amber-400">*</span>
        </div>
        <div class="grid grid-cols-1 sm:grid-cols-2 gap-3">
          <button
            type="button"
            class="rounded-xl p-3.5 border text-left cursor-pointer transition-all bg-transparent"
            :style="
              form.triggerMode === 'CONSTANT'
                ? {
                    borderColor: 'var(--tavern-accent)',
                    background: 'var(--tavern-accent-soft)',
                    boxShadow: '0 0 0 1px var(--tavern-accent)'
                  }
                : {
                    borderColor: 'var(--tavern-border-subtle)',
                    background: 'var(--tavern-surface)'
                  }
            "
            @click="form.triggerMode = 'CONSTANT'"
          >
            <div class="flex items-center gap-2 font-semibold text-sm" style="color: var(--tavern-text-primary)">
              <el-icon style="color: var(--tavern-accent-bright)"><Star /></el-icon>
              <span>常驻生效 (CONSTANT)</span>
            </div>
            <p class="text-xs m-0 mt-1.5 leading-relaxed" style="color: var(--tavern-text-secondary)">
              每轮对话始终注入系统上下文，适合世界观总纲、基础规则与核心设定。
            </p>
          </button>

          <button
            type="button"
            class="rounded-xl p-3.5 border text-left cursor-pointer transition-all bg-transparent"
            :style="
              form.triggerMode === 'KEYWORD'
                ? {
                    borderColor: 'var(--tavern-accent)',
                    background: 'var(--tavern-accent-soft)',
                    boxShadow: '0 0 0 1px var(--tavern-accent)'
                  }
                : {
                    borderColor: 'var(--tavern-border-subtle)',
                    background: 'var(--tavern-surface)'
                  }
            "
            @click="form.triggerMode = 'KEYWORD'"
          >
            <div class="flex items-center gap-2 font-semibold text-sm" style="color: var(--tavern-text-primary)">
              <el-icon style="color: var(--tavern-accent-bright)"><Key /></el-icon>
              <span>关键词动态触发 (KEYWORD)</span>
            </div>
            <p class="text-xs m-0 mt-1.5 leading-relaxed" style="color: var(--tavern-text-secondary)">
              仅在近期对话命中任一触发关键词时动态注入，有效节省 Token 预算。
            </p>
          </button>
        </div>
      </div>

      <!-- Keywords (shown when KEYWORD mode) & Priority -->
      <div class="grid grid-cols-1 md:grid-cols-12 gap-4 items-start">
        <div class="md:col-span-8">
          <div class="text-xs font-semibold mb-1.5" style="color: var(--tavern-text-secondary)">
            触发关键词列表
            <span v-if="form.triggerMode === 'KEYWORD'" class="text-amber-400">*</span>
          </div>

          <template v-if="form.triggerMode === 'KEYWORD'">
            <div class="flex items-center gap-2">
              <el-input
                v-model="newKeywordInput"
                placeholder="输入关键词后回车添加（支持逗号分隔多个）"
                @keyup.enter="addKeywords"
              />
              <el-button :icon="Plus" plain @click="addKeywords">添加</el-button>
            </div>
            <div v-if="form.keywords.length > 0" class="flex flex-wrap gap-1.5 mt-2.5">
              <el-tag
                v-for="(kw, idx) in form.keywords"
                :key="`${kw}-${idx}`"
                closable
                effect="dark"
                @close="removeKeyword(idx)"
              >
                {{ kw }}
              </el-tag>
            </div>
            <div v-else class="text-xs mt-1.5" style="color: var(--tavern-text-muted)">
              暂未配置关键词；当对话中出现任意关键词时将自动唤醒本词条。
            </div>
          </template>

          <div
            v-else
            class="rounded-xl px-3.5 py-2.5 text-xs border"
            style="
              background: var(--tavern-surface);
              border-color: var(--tavern-border-subtle);
              color: var(--tavern-text-secondary);
            "
          >
            当前为「常驻生效」模式，无需配置触发关键词，启用状态下每次生成都会自动注入。
          </div>
        </div>

        <div class="md:col-span-4">
          <div class="text-xs font-semibold mb-1.5" style="color: var(--tavern-text-secondary)">
            注入优先级 (0 ~ 9999)
          </div>
          <el-input-number
            v-model="form.priority"
            :min="0"
            :max="9999"
            :step="10"
            class="w-full!"
          />
          <div class="text-[11px] mt-1" style="color: var(--tavern-text-muted)">
            数值越大越优先注入上下文
          </div>
        </div>
      </div>

      <!-- Content -->
      <div>
        <div class="text-xs font-semibold mb-1.5" style="color: var(--tavern-text-secondary)">
          设定正文内容 <span class="text-amber-400">*</span>
        </div>
        <el-input
          v-model="form.content"
          type="textarea"
          :rows="6"
          maxlength="50000"
          show-word-limit
          placeholder="填写要注入给模型的世界观设定、人物关系、地理规则或隐藏情报..."
        />
      </div>
    </div>

    <template #footer>
      <div class="flex items-center justify-end gap-2">
        <el-button @click="emit('update:visible', false)">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">
          {{ entry ? '保存词条' : '添加词条' }}
        </el-button>
      </div>
    </template>
  </el-dialog>
</template>
