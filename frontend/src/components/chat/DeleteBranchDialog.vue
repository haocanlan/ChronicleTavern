<script setup lang="ts">
import { Delete, WarningFilled } from '@element-plus/icons-vue'
import type { ChatMessageNode, DeleteBranchPreview } from '@/types/chat'

defineProps<{
  visible: boolean
  node: ChatMessageNode | null
  preview: DeleteBranchPreview | null
  loadingPreview?: boolean
  deleting?: boolean
}>()

const emit = defineEmits<{
  (e: 'update:visible', val: boolean): void
  (e: 'confirm'): void
}>()

function handleClose() {
  emit('update:visible', false)
}
</script>

<template>
  <el-dialog
    :model-value="visible"
    width="500px"
    :close-on-click-modal="!deleting"
    :show-close="!deleting"
    destroy-on-close
    @close="handleClose"
  >
    <template #header>
      <div class="flex items-center gap-2">
        <el-icon :size="18" style="color: #f87171"><WarningFilled /></el-icon>
        <span class="font-bold text-base" style="color: var(--tavern-text-primary)">
          删除平行分支确认
        </span>
      </div>
    </template>

    <div v-if="loadingPreview" class="py-8 text-center text-sm" style="color: var(--tavern-text-secondary)">
      正在统计待级联删除的子树回合数...
    </div>

    <div v-else-if="preview" class="space-y-4">
      <div
        v-if="!preview.canDelete"
        class="rounded-xl p-3.5 text-sm border"
        style="background: rgba(245, 158, 11, 0.14); border-color: rgba(245, 158, 11, 0.36); color: #fbbf24"
      >
        {{ preview.reason || '该节点不可删除' }}
      </div>

      <template v-else>
        <!-- Node Summary Card -->
        <div
          v-if="node"
          class="rounded-xl p-3 border space-y-1"
          style="background: var(--tavern-surface); border-color: var(--tavern-border-subtle)"
        >
          <div class="flex items-center justify-between gap-2 text-xs">
            <span class="font-semibold" style="color: var(--tavern-text-primary)">
              目标节点 #{{ node.id }} · {{ node.role === 'USER' ? '玩家消息' : 'AI 回复' }}
            </span>
            <span v-if="node.branchLabel" class="px-2 py-0.5 rounded-full tavern-badge-gold text-[10px]">
              {{ node.branchLabel }}
            </span>
          </div>
          <p class="text-xs m-0 line-clamp-2" style="color: var(--tavern-text-secondary)">
            {{ node.summary || node.content }}
          </p>
        </div>

        <!-- Cascade Metrics -->
        <div
          class="rounded-xl p-4 border space-y-2.5"
          style="background: rgba(239, 68, 68, 0.1); border-color: rgba(239, 68, 68, 0.34)"
          data-testid="delete-branch-preview-stats"
        >
          <div class="text-xs font-bold" style="color: #fca5a5">
            ⚠️ 级联删除影响范围（操作不可撤销）
          </div>
          <div class="grid grid-cols-2 gap-2.5">
            <div
              class="rounded-lg p-2.5 border text-center"
              style="background: rgba(0, 0, 0, 0.2); border-color: rgba(239, 68, 68, 0.25)"
            >
              <div class="text-xl font-bold" style="color: #f87171" data-testid="delete-preview-turns">
                {{ preview.turnCountToDelete }}
              </div>
              <div class="text-[11px]" style="color: var(--tavern-text-secondary)">
                将被删除的子树回合数
              </div>
            </div>
            <div
              class="rounded-lg p-2.5 border text-center"
              style="background: rgba(0, 0, 0, 0.2); border-color: rgba(239, 68, 68, 0.25)"
            >
              <div class="text-xl font-bold" style="color: #f87171" data-testid="delete-preview-nodes">
                {{ preview.totalNodesToDelete }}
              </div>
              <div class="text-[11px]" style="color: var(--tavern-text-secondary)">
                将被清理的消息节点总数
              </div>
            </div>
          </div>

          <div
            v-if="preview.affectsCurrentNode"
            class="text-xs leading-relaxed pt-1"
            style="color: #fde68a"
            data-testid="delete-preview-rollback-notice"
          >
            当前激活主线指针位于该子树内。确认删除后，系统将在单事务内清理全部后代节点，并自动将当前指针回退至父节点
            <strong>#{{ preview.fallbackNodeId }}</strong>，精确恢复其当时的 RPG 状态快照。
          </div>
          <div v-else class="text-xs leading-relaxed pt-1" style="color: var(--tavern-text-secondary)">
            该分支不在当前激活主线上，删除后不会影响你正在浏览的主线剧情与 RPG 状态。
          </div>
        </div>
      </template>
    </div>

    <template #footer>
      <div class="flex items-center justify-end gap-2">
        <el-button :disabled="deleting" @click="handleClose">取消</el-button>
        <el-button
          v-if="preview?.canDelete"
          type="danger"
          :icon="Delete"
          :loading="deleting"
          data-testid="confirm-delete-branch-btn"
          @click="emit('confirm')"
        >
          确认级联删除（{{ preview.turnCountToDelete }} 回合）
        </el-button>
      </div>
    </template>
  </el-dialog>
</template>
