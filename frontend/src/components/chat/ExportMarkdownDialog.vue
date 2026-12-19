<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { CopyDocument, Document, Download, MagicStick, View } from '@element-plus/icons-vue'
import MarkdownContent from './MarkdownContent.vue'
import { downloadExportMarkdownApi, previewExportMarkdownApi } from '@/api/chat'
import type { ChatSessionDetail, ExportMarkdownResponse } from '@/types/chat'
import type { ModelConfigResponse } from '@/types/model'

const props = defineProps<{
  visible: boolean
  detail: ChatSessionDetail | null
  models: ModelConfigResponse[]
}>()

const emit = defineEmits<{
  (e: 'update:visible', val: boolean): void
}>()

const polishWithAi = ref(false)
const includeRpgSummary = ref(true)
const selectedModelId = ref<number | null>(null)
const previewMode = ref<'rendered' | 'raw'>('rendered')
const previewLoading = ref(false)
const downloading = ref(false)
const previewResult = ref<ExportMarkdownResponse | null>(null)

watch(
  () => props.visible,
  (vis) => {
    if (vis) {
      previewResult.value = null
      selectedModelId.value =
        props.detail?.model?.id ??
        props.detail?.session.modelConfigId ??
        props.models.find((m) => m.isDefault)?.id ??
        props.models[0]?.id ??
        null
    }
  }
)

const activeNodeId = computed(() => props.detail?.session.currentNodeId ?? null)
const activeMessageCount = computed(() => props.detail?.messages.length ?? 0)

function handleClose() {
  if (downloading.value || previewLoading.value) return
  emit('update:visible', false)
}

async function handleGeneratePreview() {
  if (!props.detail) return
  previewLoading.value = true
  try {
    previewResult.value = await previewExportMarkdownApi(props.detail.session.id, {
      polishWithAi: polishWithAi.value,
      modelConfigId: polishWithAi.value ? selectedModelId.value : null,
      targetNodeId: activeNodeId.value,
      includeRpgSummary: includeRpgSummary.value
    })
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '生成战报预览失败')
  } finally {
    previewLoading.value = false
  }
}

async function handleDownload() {
  if (!props.detail) return
  downloading.value = true
  try {
    const filename = await downloadExportMarkdownApi(
      props.detail.session.id,
      {
        polishWithAi: polishWithAi.value,
        modelConfigId: polishWithAi.value ? selectedModelId.value : null,
        targetNodeId: activeNodeId.value,
        includeRpgSummary: includeRpgSummary.value
      },
      `${props.detail.session.title || 'chronicle-story'}.md`
    )
    ElMessage.success(`已导出 Markdown 战报：${filename}`)
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '导出 Markdown 战报失败')
  } finally {
    downloading.value = false
  }
}

async function handleCopyMarkdown() {
  if (!previewResult.value?.markdown) return
  try {
    await navigator.clipboard.writeText(previewResult.value.markdown)
    ElMessage.success('Markdown 正文已复制到剪贴板')
  } catch {
    ElMessage.warning('浏览器限制剪贴板访问，请直接下载 .md 文件')
  }
}
</script>

<template>
  <el-dialog
    :model-value="visible"
    width="760px"
    :close-on-click-modal="!downloading && !previewLoading"
    :show-close="!downloading && !previewLoading"
    destroy-on-close
    @close="handleClose"
  >
    <template #header>
      <div class="flex items-center gap-2">
        <el-icon :size="18" style="color: var(--tavern-accent-bright)"><Document /></el-icon>
        <span class="font-bold text-base" style="color: var(--tavern-text-primary)">
          导出当前主线 Markdown 剧情战报 / 轻小说
        </span>
      </div>
    </template>

    <div v-if="detail" class="space-y-4">
      <!-- Scope Summary -->
      <div
        class="rounded-xl p-3.5 border flex flex-wrap items-center justify-between gap-2 text-xs"
        style="background: var(--tavern-surface); border-color: var(--tavern-border-subtle)"
      >
        <div class="space-y-0.5">
          <div class="font-semibold" style="color: var(--tavern-text-primary)">
            {{ detail.session.title }}
          </div>
          <div style="color: var(--tavern-text-secondary)">
            将按当前激活主线从开场白根节点导出至节点 #{{ activeNodeId }}（共 {{ activeMessageCount }} 条消息）
          </div>
        </div>
        <span class="px-2.5 py-1 rounded-full tavern-badge-gold text-[11px]">
          Markdown (.md)
        </span>
      </div>

      <!-- Export Options -->
      <div
        class="rounded-xl p-4 border space-y-3"
        style="background: var(--tavern-surface); border-color: var(--tavern-border)"
      >
        <div class="flex items-center justify-between gap-3">
          <div>
            <div class="text-sm font-semibold flex items-center gap-1.5" style="color: var(--tavern-text-primary)">
              <el-icon :size="15" style="color: var(--tavern-accent-bright)"><MagicStick /></el-icon>
              <span>启用 AI 轻小说润色</span>
            </div>
            <div class="text-xs mt-0.5" style="color: var(--tavern-text-muted)">
              调用选定模型自动为当前主线补全章节标题与场景过渡旁白，同时完整保留核心对话与已解锁里程碑。
            </div>
          </div>
          <el-switch v-model="polishWithAi" data-testid="export-polish-switch" />
        </div>

        <div v-if="polishWithAi" class="pt-2 border-t space-y-1.5" style="border-color: var(--tavern-border-subtle)">
          <label class="text-xs font-semibold block" style="color: var(--tavern-text-secondary)">
            润色所用模型
          </label>
          <el-select
            v-model="selectedModelId"
            placeholder="选择用于战报润色的模型"
            class="w-full"
            data-testid="export-model-select"
          >
            <el-option
              v-for="m in models"
              :key="m.id"
              :label="m.isBuiltinMock ? `${m.name}（内置免 Key 演示）` : `${m.name} (${m.modelName})`"
              :value="m.id"
            />
          </el-select>
        </div>

        <div
          class="flex items-center justify-between gap-3 pt-2 border-t"
          style="border-color: var(--tavern-border-subtle)"
        >
          <div>
            <div class="text-xs font-semibold" style="color: var(--tavern-text-primary)">
              附带 RPG 命运档案与每回合数值变动注释
            </div>
            <div class="text-[11px]" style="color: var(--tavern-text-muted)">
              在战报开头汇总最终属性、随身物品与已解锁里程碑，并在每幕下附注关键状态变化。
            </div>
          </div>
          <el-switch v-model="includeRpgSummary" data-testid="export-rpg-summary-switch" />
        </div>
      </div>

      <!-- Optional Preview Area -->
      <div
        v-if="previewResult"
        class="rounded-xl border overflow-hidden"
        style="background: var(--tavern-surface); border-color: var(--tavern-border)"
        data-testid="export-markdown-preview"
      >
        <div
          class="px-3.5 py-2 border-b flex items-center justify-between gap-2 text-xs"
          style="background: rgba(0, 0, 0, 0.18); border-color: var(--tavern-border-subtle)"
        >
          <div class="flex items-center gap-2 min-w-0">
            <span class="font-semibold truncate" style="color: var(--tavern-text-primary)">
              {{ previewResult.filename }}
            </span>
            <span v-if="previewResult.polished" class="px-2 py-0.5 rounded-full tavern-badge-gold text-[10px]">
              AI 润色完成
            </span>
            <span class="text-[11px]" style="color: var(--tavern-text-muted)">
              {{ previewResult.turnCount }} 轮 · {{ previewResult.milestoneCount }} 个里程碑
            </span>
          </div>
          <div class="flex items-center gap-1.5 shrink-0">
            <el-button-group size="small">
              <el-button
                :type="previewMode === 'rendered' ? 'primary' : 'default'"
                @click="previewMode = 'rendered'"
              >
                排版预览
              </el-button>
              <el-button
                :type="previewMode === 'raw' ? 'primary' : 'default'"
                @click="previewMode = 'raw'"
              >
                源码
              </el-button>
            </el-button-group>
            <el-button size="small" :icon="CopyDocument" @click="handleCopyMarkdown">
              复制
            </el-button>
          </div>
        </div>

        <div class="max-h-[300px] overflow-y-auto p-4">
          <MarkdownContent v-if="previewMode === 'rendered'" :content="previewResult.markdown" />
          <pre
            v-else
            class="text-xs m-0 whitespace-pre-wrap break-words leading-relaxed"
            style="color: var(--tavern-text-secondary); font-family: ui-monospace, SFMono-Regular, Menlo, monospace"
          >{{ previewResult.markdown }}</pre>
        </div>
      </div>
    </div>

    <template #footer>
      <div class="flex items-center justify-between gap-2 w-full">
        <el-button
          :icon="View"
          :loading="previewLoading"
          :disabled="downloading"
          data-testid="export-preview-btn"
          @click="handleGeneratePreview"
        >
          {{ previewLoading ? '正在生成预览...' : '预览战报' }}
        </el-button>

        <div class="flex items-center gap-2">
          <el-button :disabled="downloading || previewLoading" @click="handleClose">关闭</el-button>
          <el-button
            type="primary"
            :icon="Download"
            :loading="downloading"
            :disabled="previewLoading"
            data-testid="export-download-btn"
            @click="handleDownload"
          >
            {{ downloading ? (polishWithAi ? 'AI 润色并导出中...' : '导出中...') : '下载 .md 战报' }}
          </el-button>
        </div>
      </div>
    </template>
  </el-dialog>
</template>
