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
  Document,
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
  (e: 'open-recap', nodeId: number): void
  (e: 'refresh'): void
}>()

const themeStore = useThemeStore()
const layoutDirection = ref<'TB' | 'LR'>('TB')

const isLight = computed(() => themeStore.theme === 'light')

const dotPatternColor = computed(() =>
  isLight.value ? 'rgba(20, 30, 51, 0.14)' : 'rgba(228, 190, 116, 0.16)'
)

const activeEdgeColor = computed(() => (isLight.value ? '#9a6816' : '#e4be74'))
const branchEdgeColor = computed(() =>
  isLight.value ? 'rgba(65, 80, 107, 0.36)' : 'rgba(166, 181, 206, 0.34)'
)

const miniMapMaskColor = computed(() =>
  isLight.value ? 'rgba(236, 229, 213, 0.78)' : 'rgba(9, 16, 30, 0.76)'
)
const miniMapMaskStrokeColor = computed(() =>
  isLight.value ? 'rgba(154, 104, 22, 0.5)' : 'rgba(228, 190, 116, 0.5)'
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

interface CompactStatBar {
  key: string
  label: string
  value: number
  percent: number
}

interface FlowNodeData {
  node: ChatTreeNode
  isRoot: boolean
  compactStats: CompactStatBar[]
}

function buildCompactStats(node: ChatTreeNode): CompactStatBar[] {
  const stats = node.rpgStateSnapshot?.stats
  if (!stats) return []
  const defs = props.rpgSchema?.stats || []
  const result: CompactStatBar[] = []
  if (defs.length > 0) {
    for (const def of defs.slice(0, 3)) {
      if (typeof stats[def.key] === 'number') {
        const val = stats[def.key]
        const span = Math.max(1, def.maxValue - def.minValue)
        const pct = Math.max(0, Math.min(100, Math.round(((val - def.minValue) / span) * 100)))
        result.push({ key: def.key, label: def.label, value: val, percent: pct })
      }
    }
  } else {
    for (const [k, v] of Object.entries(stats).slice(0, 3)) {
      if (typeof v === 'number') {
        result.push({ key: k, label: k, value: v, percent: Math.max(0, Math.min(100, v)) })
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
  const colSpacing = isHorizontal ? 310 : 276
  const rowSpacing = isHorizontal ? 176 : 196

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
    type: 'default',
    class: e.onActivePath ? 'star-edge-active' : 'star-edge-branch',
    style: e.onActivePath
      ? {
          stroke: activeEdgeColor.value,
          strokeWidth: 2.2
        }
      : {
          stroke: branchEdgeColor.value,
          strokeWidth: 1.4,
          strokeDasharray: '5 4'
        }
  }))

  return { nodes: flowNodes, edges: flowEdges }
})

function triggerFitView() {
  nextTick(() => {
    setTimeout(() => {
      fitView({ padding: 0.3, duration: 280 })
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
  if (data?.node?.isCurrent) return isLight.value ? '#be4126' : '#d85538'
  if (data?.node?.onActivePath) return activeEdgeColor.value
  return isLight.value ? '#9aa6bc' : '#324260'
}
</script>

<template>
  <div
    class="flex-1 flex flex-col min-h-0 h-full overflow-hidden relative"
    style="background: var(--tavern-bg-base)"
    data-testid="story-universe-graph"
  >
    <!-- Floating Top-Left Star-Map Coordinate Telemetry -->
    <div
      class="absolute top-15 left-4 z-10 tavern-floating-glass rounded-[6px] px-3 py-1.5 flex items-center gap-2 text-[11.5px] atlas-mono pointer-events-auto"
    >
      <span class="atlas-mag-dot w-2 h-2 is-active shrink-0" aria-hidden="true" />
      <span class="font-medium" style="color: var(--tavern-text-primary)">
        {{ tree?.totalNodes ?? 0 }} 节点
      </span>
      <span style="color: var(--tavern-text-muted)">·</span>
      <span class="font-medium" style="color: var(--tavern-accent)">
        {{ tree?.branchCount ?? 0 }} 条星轨
      </span>
      <span
        class="hidden md:inline pl-2 border-l text-[11px]"
        style="border-color: var(--tavern-border-subtle); color: var(--tavern-text-muted); font-family: var(--tavern-font-sans)"
      >
        点击任意星点即时回溯
      </span>
    </div>

    <!-- Floating Top-Right Layout Switcher & Refresh -->
    <div class="absolute top-15 right-4 z-10 flex items-center gap-1.5">
      <div class="apple-segmented !p-0.5 !rounded-lg">
        <button
          type="button"
          class="apple-segmented-btn !px-2.5 !py-1 !text-[11.5px] !rounded-md"
          :class="{ 'is-active': layoutDirection === 'TB' }"
          @click="layoutDirection = 'TB'"
        >
          纵向
        </button>
        <button
          type="button"
          class="apple-segmented-btn !px-2.5 !py-1 !text-[11.5px] !rounded-md"
          :class="{ 'is-active': layoutDirection === 'LR' }"
          @click="layoutDirection = 'LR'"
        >
          横向
        </button>
      </div>

      <button
        type="button"
        class="w-7.5 h-7.5 rounded-lg tavern-floating-glass flex items-center justify-center cursor-pointer transition-colors hover:bg-[var(--tavern-bg-hover)] disabled:opacity-45"
        style="color: var(--tavern-text-secondary)"
        :disabled="loading"
        title="刷新星图"
        @click="emit('refresh')"
      >
        <el-icon :size="13"><Refresh /></el-icon>
      </button>
    </div>

    <!-- Interactive Midnight Star-Map Vue Flow Canvas -->
    <div class="flex-1 min-h-0 relative tavern-flow-wrapper">
      <div
        v-if="loading && !tree"
        class="absolute inset-0 flex items-center justify-center text-sm z-10"
        style="color: var(--tavern-text-muted)"
      >
        正在绘制编年史星图...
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
        <Background :gap="24" :size="1.15" :pattern-color="dotPatternColor" />
        <Controls position="bottom-left" :show-interactive="false" />
        <MiniMap
          position="bottom-right"
          :width="150"
          :height="96"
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
            class="!w-2 !h-2 !border-0"
            :style="{
              background: data.node.onActivePath ? activeEdgeColor : branchEdgeColor
            }"
          />

          <div
            class="star-node w-[238px] rounded-[6px] p-3 border transition-all duration-200 cursor-pointer select-none"
            :class="{
              'star-node--current': data.node.isCurrent,
              'star-node--active': data.node.onActivePath && !data.node.isCurrent,
              'star-node--branch': !data.node.onActivePath,
              'star-node--ending': data.node.endingReached && !data.node.isCurrent
            }"
            :data-testid="`tree-node-${data.node.id}`"
            @click="handleCardClick(data.node)"
          >
            <!-- Top Row: Coordinate Index + Reticle Status -->
            <div class="flex items-center justify-between gap-1.5 mb-1.5">
              <div class="flex items-center gap-1.5 min-w-0">
                <span
                  class="atlas-mag-dot shrink-0"
                  :class="data.node.isCurrent ? 'w-2 h-2 is-active' : data.node.onActivePath ? 'w-1.5 h-1.5 is-lit' : 'w-1.5 h-1.5'"
                />
                <span
                  class="text-[11px] font-semibold truncate"
                  style="color: var(--tavern-text-secondary)"
                >
                  {{ roleDisplay(data.node, data.isRoot) }}
                </span>
                <span
                  class="atlas-mono text-[10px] shrink-0"
                  style="color: var(--tavern-text-muted)"
                >
                  #{{ data.node.id }}
                </span>
                <span
                  v-if="data.node.siblingCount > 1"
                  class="atlas-mono text-[10px] px-1.5 rounded-[4px] shrink-0"
                  style="background: var(--tavern-bg-pill); color: var(--tavern-text-muted)"
                >
                  {{ data.node.siblingIndex }}/{{ data.node.siblingCount }}
                </span>
              </div>

              <span
                v-if="data.node.isCurrent"
                class="text-[10px] px-1.5 py-0.5 rounded-[4px] font-semibold shrink-0"
                style="background: var(--tavern-ember); color: var(--tavern-ember-ink)"
              >
                当前
              </span>
              <span
                v-else-if="data.node.status === 'INTERRUPTED'"
                class="text-[10px] px-1.5 py-0.5 rounded-[4px] shrink-0"
                style="background: var(--tavern-bg-pill); color: var(--tavern-text-muted)"
              >
                已中断
              </span>
            </div>

            <!-- Optional Ending Seal Badge (Warm Gold) -->
            <div
              v-if="data.node.endingReached"
              class="mb-1.5 inline-flex items-center gap-1 text-[10.5px] px-2 py-0.5 rounded-[4px] font-semibold max-w-full border"
              style="
                background: var(--tavern-accent-soft);
                color: var(--tavern-accent);
                border-color: var(--tavern-accent-border);
              "
              data-testid="tree-node-ending-badge"
            >
              <svg viewBox="0 0 16 16" class="w-3 h-3 shrink-0" fill="currentColor" aria-hidden="true">
                <path d="M8 1l1.7 4.7L14.5 7.5 9.7 9.3 8 14l-1.7-4.7-4.8-1.8 4.8-1.8L8 1z" />
              </svg>
              <span class="truncate">结局 · {{ data.node.endingTitle || '本线结局达成' }}</span>
            </div>

            <!-- Optional Branch Label -->
            <div
              v-if="data.node.branchLabel"
              class="mb-1.5 inline-flex items-center gap-1 text-[10.5px] px-2 py-0.5 rounded-full font-medium max-w-full"
              style="background: var(--tavern-accent-soft); color: var(--tavern-accent)"
            >
              <el-icon :size="10"><PriceTag /></el-icon>
              <span class="truncate">{{ data.node.branchLabel }}</span>
            </div>

            <!-- 2-Line Key Excerpt -->
            <p
              class="text-[12px] leading-[1.52] m-0 line-clamp-2 min-h-[36px]"
              style="color: var(--tavern-text-primary)"
            >
              {{ data.node.summary || data.node.content }}
            </p>

            <!-- Compact Mini Stat Micro-Bars / Turn Delta Footer -->
            <div
              v-if="
                (data.node.rpgStateDelta?.applied &&
                  ((data.node.rpgStateDelta.statChanges?.length ?? 0) > 0 ||
                    (data.node.rpgStateDelta.newlyUnlockedMilestones?.length ?? 0) > 0)) ||
                data.compactStats.length > 0
              "
              class="mt-2.5 pt-2 border-t space-y-1.5"
              style="border-color: var(--tavern-border-subtle)"
            >
              <div
                v-if="
                  data.node.rpgStateDelta?.applied &&
                  ((data.node.rpgStateDelta.statChanges?.length ?? 0) > 0 ||
                    (data.node.rpgStateDelta.newlyUnlockedMilestones?.length ?? 0) > 0)
                "
                class="flex flex-wrap items-center gap-x-2 gap-y-0.5 text-[10.5px] tabular-nums"
              >
                <span
                  v-for="sc in (data.node.rpgStateDelta.statChanges || []).slice(0, 3)"
                  :key="sc.key"
                  class="font-semibold"
                  :style="{
                    color: sc.actualDelta >= 0 ? 'var(--tavern-positive)' : 'var(--tavern-negative)'
                  }"
                >
                  {{ sc.label }} {{ formatDeltaVal(sc.actualDelta) }}
                </span>
                <span
                  v-for="ms in (data.node.rpgStateDelta.newlyUnlockedMilestones || []).slice(0, 1)"
                  :key="ms.ruleId"
                  class="inline-flex items-center gap-0.5 font-medium truncate max-w-full"
                  style="color: var(--tavern-accent)"
                >
                  <el-icon :size="9"><Trophy /></el-icon>
                  <span class="truncate">{{ ms.milestoneTitle }}</span>
                </span>
              </div>

              <div
                v-else-if="data.compactStats.length > 0"
                class="grid gap-1.5"
                :class="data.compactStats.length === 1 ? 'grid-cols-1' : 'grid-cols-2'"
              >
                <div
                  v-for="st in data.compactStats.slice(0, 2)"
                  :key="st.key"
                  class="space-y-1 min-w-0"
                >
                  <div class="flex items-center justify-between gap-1 text-[10px] tabular-nums">
                    <span class="truncate" style="color: var(--tavern-text-muted)">
                      {{ st.label }}
                    </span>
                    <span class="font-medium shrink-0" style="color: var(--tavern-text-secondary)">
                      {{ st.value }}
                    </span>
                  </div>
                  <div
                    class="h-[3px] w-full rounded-full overflow-hidden"
                    style="background: var(--tavern-bg-pill)"
                  >
                    <div
                      class="h-full rounded-full"
                      :style="{
                        width: `${st.percent}%`,
                        background: data.node.onActivePath
                          ? 'var(--tavern-accent)'
                          : 'var(--tavern-text-muted)'
                      }"
                    />
                  </div>
                </div>
              </div>

              <div
                v-if="data.node.rpgStateSnapshot?.emotion && data.compactStats.length === 0"
                class="flex items-center gap-1.5 text-[10px]"
                style="color: var(--tavern-text-muted)"
              >
                <span
                  class="w-1.5 h-1.5 rounded-full"
                  :style="{ background: getEmotionMeta(data.node.rpgStateSnapshot.emotion).color }"
                />
                <span>{{ getEmotionMeta(data.node.rpgStateSnapshot.emotion).label }}</span>
              </div>
            </div>
          </div>

          <Handle
            type="source"
            :position="sourcePosition"
            class="!w-2 !h-2 !border-0"
            :style="{
              background: data.node.onActivePath ? activeEdgeColor : branchEdgeColor
            }"
          />
        </template>
      </VueFlow>
    </div>

    <!-- Floating Star Atlas Bottom Node Action Bar -->
    <div
      v-if="currentTreeNode"
      class="absolute bottom-4 left-1/2 -translate-x-1/2 z-20 max-w-[calc(100%-32px)] tavern-floating-glass rounded-[8px] px-4 py-2.5 flex flex-col gap-2"
      style="box-shadow: var(--tavern-shadow)"
      data-testid="tree-active-node-dock"
    >
      <div class="flex items-center gap-2 text-[12px] min-w-0">
        <span class="atlas-mono font-semibold shrink-0" style="color: var(--tavern-accent)">
          #{{ currentTreeNode.id }}
        </span>
        <span
          v-if="currentTreeNode.endingReached"
          class="inline-flex items-center gap-1 px-2 py-0.5 rounded-[4px] text-[10.5px] font-semibold shrink-0 border"
          style="
            background: var(--tavern-accent-soft);
            color: var(--tavern-accent);
            border-color: var(--tavern-accent-border);
          "
        >
          <svg viewBox="0 0 16 16" class="w-3 h-3 shrink-0" fill="currentColor" aria-hidden="true">
            <path d="M8 1l1.7 4.7L14.5 7.5 9.7 9.3 8 14l-1.7-4.7-4.8-1.8 4.8-1.8L8 1z" />
          </svg>
          <span>{{ currentTreeNode.endingTitle || '结局达成' }}</span>
        </span>
        <span
          v-if="currentTreeNode.branchLabel"
          class="px-2 py-0.5 rounded-full text-[10.5px] font-medium shrink-0"
          style="background: var(--tavern-accent-soft); color: var(--tavern-accent)"
        >
          {{ currentTreeNode.branchLabel }}
        </span>
        <span class="text-[12px] truncate" style="color: var(--tavern-text-secondary)">
          {{ currentTreeNode.summary || currentTreeNode.content }}
        </span>
      </div>

      <div class="flex items-center gap-1.5 flex-wrap">
        <el-button
          size="small"
          type="primary"
          round
          :icon="ChatDotRound"
          data-testid="tree-dock-view-stream-btn"
          @click="emit('jump-to-stream', currentTreeNode.id)"
        >
          回溯续聊
        </el-button>
        <el-button
          size="small"
          round
          :icon="Share"
          :disabled="streaming"
          data-testid="tree-dock-fork-btn"
          @click="emit('fork-node', currentTreeNode)"
        >
          分叉
        </el-button>
        <el-button
          v-if="currentTreeNode.role === 'ASSISTANT' && currentTreeNode.parentId !== null"
          size="small"
          round
          :icon="RefreshRight"
          :disabled="streaming"
          data-testid="tree-dock-regen-btn"
          @click="emit('regenerate-node', currentTreeNode)"
        >
          重生成
        </el-button>
        <el-button
          v-if="currentTreeNode.parentId !== null"
          size="small"
          round
          :icon="EditPen"
          :disabled="streaming"
          data-testid="tree-dock-edit-fork-btn"
          @click="emit('edit-fork-node', currentTreeNode)"
        >
          编辑分叉
        </el-button>
        <el-button
          size="small"
          round
          :icon="PriceTag"
          :disabled="streaming"
          data-testid="tree-dock-label-btn"
          @click="emit('label-node', currentTreeNode)"
        >
          命名
        </el-button>
        <el-button
          size="small"
          round
          :icon="Document"
          :disabled="streaming"
          data-testid="tree-dock-recap-btn"
          @click="emit('open-recap', currentTreeNode.id)"
        >
          本局小结
        </el-button>
        <el-button
          v-if="currentTreeNode.parentId !== null"
          size="small"
          type="danger"
          plain
          round
          :icon="Delete"
          :disabled="streaming"
          data-testid="tree-dock-delete-btn"
          @click="emit('delete-node', currentTreeNode)"
        >
          删除
        </el-button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.tavern-flow-wrapper :deep(.vue-flow__controls) {
  background: var(--tavern-bg-overlay);
  backdrop-filter: blur(20px) saturate(140%);
  -webkit-backdrop-filter: blur(20px) saturate(140%);
  border: 1px solid var(--tavern-border-subtle);
  border-radius: 6px;
  overflow: hidden;
  box-shadow: var(--tavern-shadow-sm);
  margin-bottom: 16px;
  margin-left: 16px;
}

.tavern-flow-wrapper :deep(.vue-flow__controls-button) {
  background: transparent;
  color: var(--tavern-text-secondary);
  border-bottom: 1px solid var(--tavern-border-subtle);
  fill: var(--tavern-text-secondary);
}

.tavern-flow-wrapper :deep(.vue-flow__controls-button:hover) {
  background: var(--tavern-bg-hover);
  color: var(--tavern-text-primary);
  fill: var(--tavern-text-primary);
}

.tavern-flow-wrapper :deep(.vue-flow__minimap) {
  background: var(--tavern-bg-overlay);
  backdrop-filter: blur(20px) saturate(140%);
  -webkit-backdrop-filter: blur(20px) saturate(140%);
  border: 1px solid var(--tavern-border-subtle);
  border-radius: 6px;
  overflow: hidden;
  box-shadow: var(--tavern-shadow-sm);
  margin-bottom: 16px;
  margin-right: 16px;
}

.tavern-flow-wrapper :deep(.vue-flow__minimap svg) {
  display: block;
}

.tavern-flow-wrapper :deep(.vue-flow__minimap-mask) {
  vector-effect: non-scaling-stroke;
}

.tavern-flow-wrapper :deep(.star-edge-active .vue-flow__edge-path) {
  stroke-linecap: round;
}

.star-node {
  background: var(--tavern-bg-elevated);
}

.star-node--current {
  border-color: var(--tavern-ember);
  box-shadow: 0 10px 28px rgba(4, 9, 20, 0.45);
}

.star-node--active {
  border-color: var(--tavern-accent-border);
}

.star-node--branch {
  border-color: var(--tavern-border-subtle);
  opacity: 0.8;
}

.star-node--ending {
  border-color: var(--tavern-accent);
  opacity: 1;
}

.star-node--branch:hover,
.star-node--active:hover {
  opacity: 1;
  border-color: var(--tavern-border-strong);
  background: var(--tavern-bg-hover);
}
</style>
