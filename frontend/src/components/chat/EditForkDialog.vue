<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { Share } from '@element-plus/icons-vue'
import type { ChatMessageNode } from '@/types/chat'

const props = defineProps<{
  visible: boolean
  node: ChatMessageNode | null
  submitting?: boolean
}>()

const emit = defineEmits<{
  (e: 'update:visible', val: boolean): void
  (e: 'submit', payload: { node: ChatMessageNode; content: string; branchLabel: string }): void
}>()

const editedContent = ref('')
const branchLabel = ref('')

watch(
  () => [props.visible, props.node] as const,
  ([vis, node]) => {
    if (vis && node) {
      editedContent.value = node.content || ''
      branchLabel.value = node.branchLabel || ''
    }
  },
  { immediate: true }
)

const isUserNode = computed(() => props.node?.role === 'USER')

function handleClose() {
  if (props.submitting) return
  emit('update:visible', false)
}

function handleSubmit() {
  if (!props.node) return
  const trimmed = editedContent.value.trim()
  if (!trimmed) return
  emit('submit', {
    node: props.node,
    content: trimmed,
    branchLabel: branchLabel.value.trim()
  })
}
</script>

<template>
  <el-dialog
    :model-value="visible"
    width="600px"
    :close-on-click-modal="!submitting"
    :show-close="!submitting"
    destroy-on-close
    @close="handleClose"
  >
    <template #header>
      <div class="flex items-center gap-2">
        <el-icon :size="18" style="color: var(--tavern-accent-bright)"><Share /></el-icon>
        <span class="font-bold text-base" style="color: var(--tavern-text-primary)">
          编辑并分叉（创建平行时间线）
        </span>
      </div>
    </template>

    <div v-if="node" class="space-y-4">
      <div
        class="rounded-xl p-3 text-xs leading-relaxed border"
        style="background: var(--tavern-accent-soft); border-color: var(--tavern-border); color: var(--tavern-text-secondary)"
      >
        <template v-if="isUserNode">
          将在该玩家消息的同级创建一个全新平行分支节点，并立即继承父节点当时的 RPG 状态快照重新生成 AI 回复；<strong>原消息及原有后续剧情将被完整保留，随时可切换回来。</strong>
        </template>
        <template v-else>
          将在该 AI 回复的同级创建一个改写后的新分支节点并切换过去；<strong>原 AI 回复与原有分支将被完整保留。</strong>
        </template>
      </div>

      <div class="space-y-1.5">
        <label class="text-xs font-semibold block" style="color: var(--tavern-text-secondary)">
          分支名称 / 标签（可选，例如：温柔路线、黑化线、反转结局）
        </label>
        <el-input
          v-model="branchLabel"
          maxlength="128"
          show-word-limit
          clearable
          placeholder="为这条新平行分支起个名字（可留空）"
          data-testid="edit-fork-label-input"
        />
      </div>

      <div class="space-y-1.5">
        <label class="text-xs font-semibold block" style="color: var(--tavern-text-secondary)">
          编辑后的消息内容
        </label>
        <el-input
          v-model="editedContent"
          type="textarea"
          :rows="6"
          maxlength="20000"
          show-word-limit
          placeholder="输入你想改写的台词或行动..."
          data-testid="edit-fork-content-input"
        />
      </div>
    </div>

    <template #footer>
      <div class="flex items-center justify-end gap-2">
        <el-button :disabled="submitting" @click="handleClose">取消</el-button>
        <el-button
          type="primary"
          :loading="submitting"
          :disabled="!editedContent.trim()"
          data-testid="confirm-edit-fork-btn"
          @click="handleSubmit"
        >
          {{ isUserNode ? '分叉并重新生成回复' : '创建改写分支' }}
        </el-button>
      </div>
    </template>
  </el-dialog>
</template>
