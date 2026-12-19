<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { Handle, Position, VueFlow, useVueFlow, type Edge, type Node } from '@vue-flow/core'
import { Background } from '@vue-flow/background'
import { Controls } from '@vue-flow/controls'
import { MiniMap } from '@vue-flow/minimap'
import '@vue-flow/core/dist/style.css'
import '@vue-flow/core/dist/theme-default.css'
import '@vue-flow/controls/dist/style.css'
import '@vue-flow/minimap/dist/style.css'
import {
  ChatDotRound,
  Delete,
  EditPen,
  PriceTag,
  Refresh,
  RefreshRight,
  Share,
  Trophy
} from '@element-plus/icons-vue'
import { useThemeStore } from '@/stores/theme'
import { getEmotionMeta } from '@/utils/rpgEmotion'
import type { RpgSchemaConfig } from '@/types/character'
import type { ChatTreeNode, ChatTreeResponse } from '@/types/chat'

const props = defineProps<{
  tree: ChatTreeResponse | null
  loading?: boolean
  characterName: string
  playerName: string
  rpgSchema: RpgSchemaConfig | null
  streaming?: boolean
  switching?: boolean
}>()

const emit = defineEmits<{
  (e: 'checkout-node', nodeId: number): void
  (e: 'jump-to-stream', nodeId: number): void
  (e: 'fork-node', node: ChatTreeNode): void
  (e: 'regenerate-node', node: ChatTreeNode): void
  (e: 'edit-fork-node', node: ChatTreeNode): void
  (e: 'label-node', node: ChatTreeNode): void
  (e: 'delete-node', node: ChatTreeNode): void
  (e: 'refresh'): void
}>()

const themeStore = useThemeStore()
const layoutDirection = ref<'TB' | 'LR'>('TB')
const miniMapMaskColor = computed(() =>
  themeStore.theme === 'light' ? 'rgba(74, 52, 28, 0.14)' : 'rgba(13, 11, 16, 0.58)'
)
const miniMapMaskStrokeColor = computed(() =>
  themeStore.theme === 'light' ? 'rgba(184, 119, 24, 0.55)' : 'rgba(242, 190, 102, 0.45)'
)
const { fitView, onNodesInitialized, onPaneReady } = useVueFlow('story-universe-flow')

onPaneReady(() => {
  triggerFitView()
})

onNodesInitialized(() => {
  triggerFitView()
})

const nodeById = computed(() => {
  const map = new Map<number, ChatTreeNode>()
  for (const n of props.tree?.nodes || []) {
    map.set(n.id, n)
  }
  return map
})

const currentTreeNode = computed<ChatTreeNode | null>(() => {
  const currId = props.tree?.currentNodeId
  if (!currId) return null
  return nodeById.value.get(currId) ?? null
})

const statLabelMap = computed(() => {
  const map = new Map<string, string>()
  for (const def of props.rpgSchema?.stats || []) {
    map.set(def.key, def.label)
  }
  return map
})

interface FlowNodeData {
  node: ChatTreeNode
  isRoot: boolean
  compactStats: Array<{ key: string; label: string; value: number }>
}

function buildCompactStats(node: ChatTreeNode): Array<{ key: string; label: string; value: number }> {
  const stats = node.rpgStateSnapshot?.stats
  if (!stats) return []
  const defs = props.rpgSchema?.stats || []
  const result: Array<{ key: string; label: string; value: number }> = []
  if (defs.length > 0) {
    for (const def of defs.slice(0, 3)) {
      if (typeof stats[def.key] === 'number') {
        result.push({ key: def.key, label: def.label, value: stats[def.key] })
      }
    }
  } else {
    for (const [k, v] of Object.entries(stats).slice(0, 3)) {
      if (typeof v === 'number') {
        result.push({ key: k, label: statLabelMap.value.get(k) || k, value: v })
      }
    }
  }
  return result
}

const layoutGraph = computed<{ nodes: Node<FlowNodeData>[]; edges: Edge[] }>(() => {
  const tree = props.tree
  if (!tree || !tree.nodes || tree.nodes.length === 0) {
    return { nodes: [], edges: [] }
  }

  const childrenMap = new Map<number | null, ChatTreeNode[]>()
  for (const n of tree.nodes) {
    const key = n.parentId ?? null
    const list = childrenMap.get(key) || []
    list.push(n)
    childrenMap.set(key, list)
  }
  for (const list of childrenMap.values()) {
    list.sort((a, b) => a.siblingOrder - b.siblingOrder || a.id - b.id)
  }

  const isHorizontal = layoutDirection.value === 'LR'
  const colSpacing = isHorizontal ? 330 : 295
  const rowSpacing = isHorizontal ? 195 : 215

  const positions = new Map<number, { x: number; y: number }>()
  const visited = new Set<number>()
  let nextSlot = 0

  const placeSubtree = (node: ChatTreeNode, depth: number): number => {
    visited.add(node.id)
    const children = (childrenMap.get(node.id) || []).filter((c) => !visited.has(c.id))
    let slotCenter: number
    if (children.length === 0) {
      slotCenter = nextSlot
      nextSlot += 1
    } else {
      const childCenters = children.map((c) => placeSubtree(c, depth + 1))
      slotCenter = (childCenters[0] + childCenters[childCenters.length - 1]) / 2
    }

    if (isHorizontal) {
      positions.set(node.id, { x: depth * colSpacing, y: slotCenter * rowSpacing })
    } else {
      positions.set(node.id, { x: slotCenter * colSpacing, y: depth * rowSpacing })
    }
    return slotCenter
  }

  const roots = childrenMap.get(null) || []
  for (const root of roots) {
    if (!visited.has(root.id)) {
      placeSubtree(root, 0)
    }
  }
  // Safety net for any orphan nodes
  for (const n of tree.nodes) {
    if (!visited.has(n.id)) {
      placeSubtree(n, n.depth)
    }
  }

  const flowNodes: Node<FlowNodeData>[] = tree.nodes.map((n) => {
    const pos = positions.get(n.id) || { x: 0, y: 0 }
    return {
      id: String(n.id),
      type: 'storyNode',
      position: pos,
      sourcePosition: isHorizontal ? Position.Right : Position.Bottom,
      targetPosition: isHorizontal ? Position.Left : Position.Top,
      data: {
        node: n,
        isRoot: n.parentId === null,
        compactStats: buildCompactStats(n)
      }
    }
  })

  const flowEdges: Edge[] = tree.edges.map((e) => ({
    id: e.id,
    source: String(e.source),
    target: String(e.target),
    type: 'smoothstep',
    animated: e.onActivePath,
    style: e.onActivePath
      ? {
          stroke: '#f2be66',
          strokeWidth: 2.6
        }
      : {
          stroke: 'rgba(181, 169, 152, 0.35)',
          strokeWidth: 1.6
        }
  }))

  return { nodes: flowNodes, edges: flowEdges }
})

function triggerFitView() {
  nextTick(() => {
    setTimeout(() => {
      fitView({ padding: 0.28, duration: 280 })
    }, 60)
  })
}

watch(
  () => [props.tree?.sessionId, props.tree?.totalNodes, layoutDirection.value],
  () => {
    triggerFitView()
  },
  { immediate: true }
)

function handleCardClick(node: ChatTreeNode) {
  if (props.streaming || props.switching) return
  if (node.isCurrent) return
  emit('checkout-node', node.id)
}

function formatDeltaVal(v: number): string {
  return v > 0 ? `+${v}` : `${v}`
}

function roleDisplay(node: ChatTreeNode, isRoot: boolean): string {
  if (isRoot) return '开场白'
  return node.role === 'USER' ? props.playerName : props.characterName
}

function getMiniMapNodeColor(node: Node): string {
  const data = node.data as FlowNodeData | undefined
  if (data?.node?.isCurrent) return '#f2be66'
  if (data?.node?.onActivePath) return '#d99b38'
  return '#5c5368'
}
</script>

<template>
  <div
    class="flex-1 flex flex-col min-h-0 h-full overflow-hidden relative"
    data-testid="story-universe-graph"
  >
    <!-- Graph Sub-Toolbar -->
    <div
      class="px-4 py-2 border-b flex items-center justify-between gap-2 flex-wrap shrink-0 text-xs"
      style="background: rgba(0, 0, 0, 0.12); border-color: var(--tavern-border-subtle)"
    >
      <div class="flex items-center gap-2 flex-wrap">
        <span class="px-2.5 py-0.5 rounded-full tavern-badge-gold font-semibold">
          共 {{ tree?.totalNodes ?? 0 }} 个剧情节点
        </span>
        <span
          class="px-2.5 py-0.5 rounded-full"
          style="background: rgba(96, 165, 250, 0.14); color: #93c5fd; border: 1px solid rgba(96, 165, 250, 0.28)"
        >
          {{ tree?.branchCount ?? 0 }} 条平行时间线
        </span>
        <span class="hidden md:inline text-[11px]" style="color: var(--tavern-text-muted)">
          点击任意历史节点立即完成「时空跳转」，右侧 RPG 数值、背包与里程碑同步精确回滚
        </span>
      </div>

      <div class="flex items-center gap-1.5 shrink-0">
        <el-button-group size="small">
          <el-button
            :type="layoutDirection === 'TB' ? 'primary' : 'default'"
            @click="layoutDirection = 'TB'"
          >
            纵向树
          </el-button>
          <el-button
            :type="layoutDirection === 'LR' ? 'primary' : 'default'"
            @click="layoutDirection = 'LR'"
          >
            横向树
          </el-button>
        </el-button-group>
        <el-button size="small" :icon="Refresh" :loading="loading" @click="emit('refresh')" />
      </div>
    </div>

    <!-- Interactive Vue Flow Canvas -->
    <div class="flex-1 min-h-0 relative tavern-flow-wrapper">
      <div
        v-if="loading && !tree"
        class="absolute inset-0 flex items-center justify-center text-sm z-10"
        style="color: var(--tavern-text-secondary)"
      >
        正在构建平行宇宙剧情树...
      </div>

      <VueFlow
        v-else
        id="story-universe-flow"
        :nodes="layoutGraph.nodes"
        :edges="layoutGraph.edges"
        :min-zoom="0.22"
        :max-zoom="1.8"
        :nodes-draggable="true"
        :nodes-connectable="false"
        :elements-selectable="true"
        class="w-full h-full"
      >
        <Background :gap="22" :size="1.2" pattern-color="rgba(217, 155, 56, 0.18)" />
        <Controls position="top-right" :show-interactive="false" />
        <MiniMap
          position="bottom-right"
          :width="160"
          :height="104"
          :node-color="getMiniMapNodeColor"
          :mask-color="miniMapMaskColor"
          :mask-stroke-color="miniMapMaskStrokeColor"
          :mask-stroke-width="1"
          pannable
          zoomable
        />

        <template #node-storyNode="{ data, sourcePosition, targetPosition }">
          <Handle
            v-if="!data.isRoot"
            type="target"
            :position="targetPosition"
            class="!w-2.5 !h-2.5 !border-0"
            :style="{ background: data.node.onActivePath ? '#f2be66' : 'rgba(181,169,152,0.45)' }"
          />

          <div
            class="story-flow-node w-[252px] rounded-xl p-2.5 border transition-all duration-200 cursor-pointer select-none"
            :class="{
              'story-flow-node--current': data.node.isCurrent,
              'story-flow-node--active': data.node.onActivePath && !data.node.isCurrent,
              'story-flow-node--branch': !data.node.onActivePath
            }"
            :data-testid="`tree-node-${data.node.id}`"
            @click="handleCardClick(data.node)"
          >
            <!-- Top Row: Role & Current / Label Badges -->
            <div class="flex items-center justify-between gap-1.5 mb-1.5">
              <div class="flex items-center gap-1.5 min-w-0">
                <span
                  class="text-[10px] px-1.5 py-0.5 rounded font-bold shrink-0"
                  :style="
                    data.isRoot
                      ? { background: 'rgba(217,155,56,0.22)', color: '#f2be66' }
                      : data.node.role === 'USER'
                        ? { background: 'rgba(96,165,250,0.2)', color: '#93c5fd' }
                        : { background: 'rgba(192,132,252,0.2)', color: '#d8b4fe' }
                  "
                >
                  {{ roleDisplay(data.node, data.isRoot) }}
                </span>
                <span class="text-[10px] opacity-65 shrink-0" style="color: var(--tavern-text-muted)">
                  #{{ data.node.id }}
                </span>
                <span
                  v-if="data.node.siblingCount > 1"
                  class="text-[9px] px-1.5 py-0.2 rounded-full shrink-0"
                  style="background: rgba(255,255,255,0.08); color: var(--tavern-text-secondary)"
                >
                  {{ data.node.siblingIndex }}/{{ data.node.siblingCount }}
                </span>
              </div>

              <span
                v-if="data.node.isCurrent"
                class="text-[9px] px-1.5 py-0.5 rounded-full font-bold shrink-0 inline-flex items-center gap-1"
                style="background: var(--tavern-accent); color: #16100a"
              >
                <span class="w-1.5 h-1.5 rounded-full bg-[#16100a] animate-pulse" />
                当前
              </span>
            </div>

            <!-- Custom Branch Label -->
            <div
              v-if="data.node.branchLabel"
              class="mb-1.5 inline-flex items-center gap-1 text-[10px] px-2 py-0.5 rounded-full font-semibold tavern-badge-gold max-w-full"
            >
              <el-icon :size="10"><PriceTag /></el-icon>
              <span class="truncate">{{ data.node.branchLabel }}</span>
            </div>

            <!-- Message Summary -->
            <p
              class="text-[11px] leading-snug m-0 line-clamp-2 min-h-[30px]"
              style="color: var(--tavern-text-primary)"
            >
              {{ data.node.summary || data.node.content }}
            </p>

            <!-- RPG Delta Chips or Snapshot Summary -->
            <div class="mt-2 pt-1.5 border-t flex flex-wrap items-center gap-1" style="border-color: var(--tavern-border-subtle)">
              <template v-if="data.node.rpgStateDelta?.applied">
                <span
                  v-for="sc in (data.node.rpgStateDelta.statChanges || []).slice(0, 3)"
                  :key="sc.key"
                  class="text-[10px] px-1.5 py-0.2 rounded-full font-semibold"
                  :class="sc.actualDelta >= 0 ? 'rpg-badge-pos' : 'rpg-badge-neg'"
                >
                  {{ sc.label }} {{ formatDeltaVal(sc.actualDelta) }}
                </span>
                <span
                  v-for="item in (data.node.rpgStateDelta.addedItems || []).slice(0, 2)"
                  :key="item"
                  class="text-[10px] px-1.5 py-0.2 rounded font-medium"
                  style="background: rgba(217, 155, 56, 0.2); color: var(--tavern-accent-bright)"
                >
                  +{{ item }}
                </span>
                <span
                  v-for="ms in (data.node.rpgStateDelta.newlyUnlockedMilestones || []).slice(0, 1)"
                  :key="ms.ruleId"
                  class="text-[10px] px-1.5 py-0.2 rounded-full font-bold inline-flex items-center gap-0.5 rpg-badge-milestone"
                >
                  <el-icon :size="9"><Trophy /></el-icon>
                  {{ ms.milestoneTitle }}
                </span>
              </template>

              <template v-else-if="data.compactStats.length > 0">
                <span
                  v-if="data.node.rpgStateSnapshot?.emotion"
                  class="w-2 h-2 rounded-full shrink-0"
                  :style="{ background: getEmotionMeta(data.node.rpgStateSnapshot.emotion).color }"
                  :title="`情绪：${getEmotionMeta(data.node.rpgStateSnapshot.emotion).label}`"
                />
                <span
                  v-for="st in data.compactStats"
                  :key="st.key"
                  class="text-[10px] px-1.5 py-0.2 rounded"
                  style="background: rgba(255,255,255,0.06); color: var(--tavern-text-secondary)"
                >
                  {{ st.label }} {{ st.value }}
                </span>
              </template>

              <span
                v-else
                class="text-[10px]"
                style="color: var(--tavern-text-muted)"
              >
                {{ data.node.status === 'INTERRUPTED' ? '已中断' : '剧情节点' }}
              </span>
            </div>
          </div>

          <Handle
            type="source"
            :position="sourcePosition"
            class="!w-2.5 !h-2.5 !border-0"
            :style="{ background: data.node.onActivePath ? '#f2be66' : 'rgba(181,169,152,0.45)' }"
          />
        </template>
      </VueFlow>
    </div>

    <!-- Bottom Selected/Active Node Action Dock -->
    <div
      v-if="currentTreeNode"
      class="px-4 py-2.5 border-t flex flex-col gap-2 shrink-0"
      style="background: rgba(14, 11, 18, 0.72); border-color: var(--tavern-border-subtle)"
      data-testid="tree-active-node-dock"
    >
      <div class="flex items-center gap-2 text-xs min-w-0">
        <span class="font-bold shrink-0" style="color: var(--tavern-accent-bright)">
          当前时空指针：#{{ currentTreeNode.id }}
        </span>
        <span
          v-if="currentTreeNode.branchLabel"
          class="px-2 py-0.5 rounded-full tavern-badge-gold text-[10px] font-semibold shrink-0"
        >
          {{ currentTreeNode.branchLabel }}
        </span>
        <span class="text-[11px] truncate" style="color: var(--tavern-text-secondary)">
          {{ currentTreeNode.summary || currentTreeNode.content }}
        </span>
      </div>

      <div class="flex items-center gap-1.5 flex-wrap">
        <el-button
          size="small"
          type="primary"
          :icon="ChatDotRound"
          data-testid="tree-dock-view-stream-btn"
          @click="emit('jump-to-stream', currentTreeNode.id)"
        >
          回到对话流
        </el-button>
        <el-button
          size="small"
          :icon="Share"
          :disabled="streaming"
          data-testid="tree-dock-fork-btn"
          @click="emit('fork-node', currentTreeNode)"
        >
          从此处分叉
        </el-button>
        <el-button
          v-if="currentTreeNode.role === 'ASSISTANT' && currentTreeNode.parentId !== null"
          size="small"
          :icon="RefreshRight"
          :disabled="streaming"
          data-testid="tree-dock-regen-btn"
          @click="emit('regenerate-node', currentTreeNode)"
        >
          重新生成
        </el-button>
        <el-button
          v-if="currentTreeNode.parentId !== null"
          size="small"
          :icon="EditPen"
          :disabled="streaming"
          data-testid="tree-dock-edit-fork-btn"
          @click="emit('edit-fork-node', currentTreeNode)"
        >
          编辑分叉
        </el-button>
        <el-button
          size="small"
          :icon="PriceTag"
          :disabled="streaming"
          data-testid="tree-dock-label-btn"
          @click="emit('label-node', currentTreeNode)"
        >
          命名标签
        </el-button>
        <el-button
          v-if="currentTreeNode.parentId !== null"
          size="small"
          type="danger"
          plain
          :icon="Delete"
          :disabled="streaming"
          data-testid="tree-dock-delete-btn"
          @click="emit('delete-node', currentTreeNode)"
        >
          删除分支
        </el-button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.tavern-flow-wrapper :deep(.vue-flow__controls) {
  background: var(--tavern-surface-strong);
  border: 1px solid var(--tavern-border);
  border-radius: 10px;
  overflow: hidden;
  box-shadow: var(--tavern-shadow);
}

.tavern-flow-wrapper :deep(.vue-flow__controls-button) {
  background: transparent;
  color: var(--tavern-text-primary);
  border-bottom: 1px solid var(--tavern-border-subtle);
  fill: var(--tavern-text-primary);
}

.tavern-flow-wrapper :deep(.vue-flow__controls-button:hover) {
  background: var(--tavern-accent-soft);
}

.tavern-flow-wrapper :deep(.vue-flow__minimap) {
  background: var(--tavern-surface-strong);
  border: 1px solid var(--tavern-border);
  border-radius: 10px;
  overflow: hidden;
  box-shadow: var(--tavern-shadow);
}

.tavern-flow-wrapper :deep(.vue-flow__minimap svg) {
  display: block;
}

.tavern-flow-wrapper :deep(.vue-flow__minimap-mask) {
  vector-effect: non-scaling-stroke;
}

.story-flow-node {
  backdrop-filter: blur(14px);
  -webkit-backdrop-filter: blur(14px);
}

.story-flow-node--current {
  background: linear-gradient(155deg, rgba(217, 155, 56, 0.24), var(--tavern-surface-strong) 62%);
  border-color: var(--tavern-accent-bright);
  box-shadow: 0 0 0 2px rgba(242, 190, 102, 0.32), 0 12px 28px rgba(217, 155, 56, 0.26);
}

.story-flow-node--active {
  background: var(--tavern-surface-strong);
  border-color: rgba(217, 155, 56, 0.52);
  box-shadow: 0 8px 20px rgba(0, 0, 0, 0.28);
}

.story-flow-node--branch {
  background: var(--tavern-surface);
  border-color: var(--tavern-border-subtle);
  opacity: 0.84;
}

.story-flow-node--branch:hover,
.story-flow-node--active:hover {
  opacity: 1;
  border-color: var(--tavern-accent);
  transform: translateY(-1px);
}
</style>
