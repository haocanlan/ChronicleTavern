<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { Check, CopyDocument, RefreshRight, Share, Trophy } from '@element-plus/icons-vue'
import { getEmotionMeta } from '@/utils/rpgEmotion'
import type { StoryRecapResponse } from '@/types/chat'

const props = defineProps<{
  visible: boolean
  recap: StoryRecapResponse | null
  loading: boolean
  error: string | null
  characterName?: string
  sessionTitle?: string
}>()

const emit = defineEmits<{
  (e: 'update:visible', value: boolean): void
  (e: 'regenerate'): void
  (e: 'open-graph'): void
}>()

const copied = ref(false)
let copyTimer: ReturnType<typeof setTimeout> | null = null

const dialogVisible = computed({
  get: () => props.visible,
  set: (val: boolean) => emit('update:visible', val)
})

const emotionMeta = computed(() =>
  props.recap?.finalEmotion ? getEmotionMeta(props.recap.finalEmotion) : null
)

const statusBadgeStyle = computed(() => {
  const status = props.recap?.endingStatus
  if (status === 'ACHIEVED' || props.recap?.endingReached) {
    return {
      background: 'var(--tavern-accent-soft)',
      color: 'var(--tavern-accent)',
      borderColor: 'var(--tavern-accent-border)'
    }
  }
  if (status === 'FAILED') {
    return {
      background: 'var(--tavern-negative-soft)',
      color: 'var(--tavern-negative)',
      borderColor: 'var(--tavern-negative-border)'
    }
  }
  return {
    background: 'var(--tavern-bg-pill)',
    color: 'var(--tavern-text-secondary)',
    borderColor: 'var(--tavern-border-subtle)'
  }
})

watch(
  () => props.visible,
  (open) => {
    if (!open) {
      copied.value = false
      if (copyTimer) {
        clearTimeout(copyTimer)
        copyTimer = null
      }
    }
  }
)

function formatDelta(delta: number): string {
  if (delta > 0) return `+${delta}`
  return `${delta}`
}

async function handleCopy() {
  if (!props.recap?.copyText) return
  try {
    if (navigator.clipboard && typeof navigator.clipboard.writeText === 'function') {
      await navigator.clipboard.writeText(props.recap.copyText)
    } else {
      const textarea = document.createElement('textarea')
      textarea.value = props.recap.copyText
      textarea.style.position = 'fixed'
      textarea.style.opacity = '0'
      document.body.appendChild(textarea)
      textarea.select()
      document.execCommand('copy')
      textarea.remove()
    }
    copied.value = true
    ElMessage.success('已复制本局剧情小结')
    if (copyTimer) clearTimeout(copyTimer)
    copyTimer = setTimeout(() => {
      copied.value = false
    }, 2000)
  } catch {
    ElMessage.error('复制失败，请手动选中文本复制')
  }
}

function handleOpenGraph() {
  dialogVisible.value = false
  emit('open-graph')
}
</script>

<template>
  <el-dialog
    v-model="dialogVisible"
    width="560px"
    top="8vh"
    :close-on-click-modal="!loading"
    destroy-on-close
    class="story-recap-dialog"
    data-testid="story-recap-dialog"
  >
    <template #header>
      <div class="space-y-1 pr-6">
        <div
          class="text-[11px] font-semibold tracking-[0.06em] uppercase"
          style="color: var(--tavern-accent)"
        >
          本局剧情结局小结
        </div>
        <div
          class="text-[13px] truncate"
          style="color: var(--tavern-text-secondary)"
        >
          {{ sessionTitle || '当前分支' }}
          <span v-if="characterName" style="color: var(--tavern-text-muted)">
            · {{ characterName }}
          </span>
        </div>
      </div>
    </template>

    <!-- Loading State -->
    <div
      v-if="loading"
      class="py-12 flex flex-col items-center justify-center gap-3 text-center"
      data-testid="recap-loading"
    >
      <div class="flex items-center gap-1.5">
        <span class="recap-dot" />
        <span class="recap-dot" style="animation-delay: 0.16s" />
        <span class="recap-dot" style="animation-delay: 0.32s" />
      </div>
      <div class="text-[13.5px] font-medium" style="color: var(--tavern-text-primary)">
        正在梳理本局剧情历程与数值定格...
      </div>
      <div class="text-[12px]" style="color: var(--tavern-text-muted)">
        仅提炼当前分支的线性脉络与关键抉择
      </div>
    </div>

    <!-- Error State -->
    <div
      v-else-if="error"
      class="py-10 flex flex-col items-center justify-center gap-3 text-center"
      data-testid="recap-error"
    >
      <div class="text-[13.5px]" style="color: var(--tavern-negative)">
        {{ error }}
      </div>
      <el-button round size="small" :icon="RefreshRight" @click="emit('regenerate')">
        重新生成小结
      </el-button>
    </div>

    <!-- Structured Recap Sheet Content -->
    <div
      v-else-if="recap"
      class="space-y-5 max-h-[66vh] overflow-y-auto pr-1"
      data-testid="recap-content"
    >
      <!-- Top Editorial Header Block -->
      <div
        class="relative rounded-2xl p-4 border overflow-hidden"
        style="
          background: var(--tavern-bg-elevated);
          border-color: var(--tavern-border-subtle);
        "
      >
        <div
          class="absolute top-0 inset-x-0 h-[1.5px]"
          style="
            background: linear-gradient(
              90deg,
              transparent 0%,
              var(--tavern-accent) 22%,
              var(--tavern-accent) 78%,
              transparent 100%
            );
          "
        />

        <div class="flex items-center justify-between gap-2 flex-wrap mb-2">
          <div class="flex items-center gap-2 flex-wrap">
            <span
              class="inline-flex items-center px-2.5 py-0.5 rounded-full text-[11px] font-semibold border"
              :style="statusBadgeStyle"
              data-testid="recap-ending-label"
            >
              {{ recap.endingLabel }}
            </span>
            <span
              v-if="recap.endingReached && recap.endingTitle"
              class="text-[12px] font-medium"
              style="color: var(--tavern-accent)"
              data-testid="recap-ending-title"
            >
              ✦ 《{{ recap.endingTitle }}》
            </span>
          </div>
          <span
            class="text-[11.5px] tabular-nums"
            style="color: var(--tavern-text-muted)"
          >
            {{ recap.turnCount }} 回合
          </span>
        </div>

        <h3
          class="text-[19px] font-semibold tracking-[-0.02em] m-0 leading-snug"
          style="color: var(--tavern-text-primary)"
          data-testid="recap-title"
        >
          {{ recap.title }}
        </h3>
      </div>

      <!-- Core Story Summary -->
      <section class="space-y-2">
        <div
          class="text-[11px] font-semibold tracking-[0.04em] uppercase"
          style="color: var(--tavern-text-muted)"
        >
          核心历程
        </div>
        <p
          class="text-[14.5px] leading-[1.74] m-0"
          style="color: var(--tavern-text-primary)"
          data-testid="recap-summary"
        >
          {{ recap.summary }}
        </p>
      </section>

      <!-- Key Choices -->
      <section v-if="recap.keyChoices && recap.keyChoices.length > 0" class="space-y-2.5">
        <div
          class="text-[11px] font-semibold tracking-[0.04em] uppercase"
          style="color: var(--tavern-text-muted)"
        >
          关键抉择
        </div>
        <ul class="m-0 p-0 list-none space-y-2" data-testid="recap-key-choices">
          <li
            v-for="(choice, idx) in recap.keyChoices"
            :key="idx"
            class="flex items-start gap-2.5 text-[13.5px] leading-[1.6]"
            style="color: var(--tavern-text-primary)"
          >
            <span
              class="text-[11px] font-semibold tabular-nums mt-[3px] shrink-0"
              style="color: var(--tavern-accent)"
            >
              0{{ idx + 1 }}
            </span>
            <span>{{ choice }}</span>
          </li>
        </ul>
      </section>

      <!-- Final Stats & Milestones Snapshot -->
      <section
        v-if="
          (recap.statChanges && recap.statChanges.length > 0) ||
          emotionMeta ||
          (recap.unlockedMilestones && recap.unlockedMilestones.length > 0)
        "
        class="rounded-2xl p-4 border space-y-3"
        style="
          background: var(--tavern-bg-elevated);
          border-color: var(--tavern-border-subtle);
        "
        data-testid="recap-stats-section"
      >
        <div class="flex items-center justify-between gap-2">
          <span
            class="text-[11px] font-semibold tracking-[0.04em] uppercase"
            style="color: var(--tavern-text-muted)"
          >
            最终状态定格
          </span>
          <span
            v-if="emotionMeta"
            class="inline-flex items-center gap-1.5 text-[12px]"
            style="color: var(--tavern-text-secondary)"
          >
            <span
              class="w-2 h-2 rounded-full"
              :style="{ background: emotionMeta.color }"
            />
            <span>{{ emotionMeta.label }}</span>
          </span>
        </div>

        <div
          v-if="recap.statChanges && recap.statChanges.length > 0"
          class="grid gap-2.5"
          :class="
            recap.statChanges.length === 1
              ? 'grid-cols-1'
              : recap.statChanges.length === 2
                ? 'grid-cols-2'
                : 'grid-cols-3'
          "
        >
          <div
            v-for="sc in recap.statChanges"
            :key="sc.key"
            class="rounded-xl px-3 py-2.5 border space-y-1"
            style="
              background: var(--tavern-bg-base);
              border-color: var(--tavern-border-subtle);
            "
          >
            <div class="text-[11.5px] truncate" style="color: var(--tavern-text-muted)">
              {{ sc.label }}
            </div>
            <div class="flex items-baseline justify-between gap-1.5 tabular-nums">
              <span class="text-[15px] font-semibold" style="color: var(--tavern-text-primary)">
                {{ sc.finalValue }}
              </span>
              <span
                class="text-[11.5px] font-semibold"
                :style="{
                  color:
                    sc.delta > 0
                      ? 'var(--tavern-positive)'
                      : sc.delta < 0
                        ? 'var(--tavern-negative)'
                        : 'var(--tavern-text-muted)'
                }"
              >
                {{ formatDelta(sc.delta) }}
              </span>
            </div>
            <div class="text-[10.5px] tabular-nums" style="color: var(--tavern-text-muted)">
              初始 {{ sc.initialValue }} → {{ sc.finalValue }}/{{ sc.maxValue }}
            </div>
          </div>
        </div>

        <div
          v-if="recap.unlockedMilestones && recap.unlockedMilestones.length > 0"
          class="pt-2 border-t flex flex-wrap items-center gap-1.5"
          style="border-color: var(--tavern-border-subtle)"
        >
          <span
            v-for="(ms, idx) in recap.unlockedMilestones"
            :key="idx"
            class="inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full text-[11px] font-medium"
            style="background: var(--tavern-accent-soft); color: var(--tavern-accent)"
          >
            <el-icon :size="10"><Trophy /></el-icon>
            <span>{{ ms }}</span>
          </span>
        </div>
      </section>

      <!-- Quiet Theater Epilogue -->
      <blockquote
        v-if="recap.epilogue"
        class="m-0 pl-3.5 py-0.5 border-l-2 text-[13.5px] leading-relaxed italic"
        style="
          border-color: var(--tavern-accent-border);
          color: var(--tavern-text-secondary);
        "
        data-testid="recap-epilogue"
      >
        {{ recap.epilogue }}
      </blockquote>
    </div>

    <template #footer>
      <div class="flex items-center justify-between gap-2 flex-wrap">
        <div class="flex items-center gap-2">
          <el-button
            size="default"
            round
            :icon="RefreshRight"
            :disabled="loading"
            data-testid="recap-regenerate-btn"
            @click="emit('regenerate')"
          >
            重新生成
          </el-button>
          <el-button
            size="default"
            round
            :icon="Share"
            :disabled="loading"
            data-testid="recap-open-graph-btn"
            @click="handleOpenGraph"
          >
            剧情宇宙
          </el-button>
        </div>

        <el-button
          type="primary"
          size="default"
          round
          :icon="copied ? Check : CopyDocument"
          :disabled="loading || !recap"
          data-testid="recap-copy-btn"
          @click="handleCopy"
        >
          {{ copied ? '已复制' : '一键复制' }}
        </el-button>
      </div>
    </template>
  </el-dialog>
</template>

<style scoped>
.recap-dot {
  width: 6px;
  height: 6px;
  border-radius: 9999px;
  background: var(--tavern-accent);
  display: inline-block;
  animation: recap-pulse 1.1s infinite ease-in-out;
}

@keyframes recap-pulse {
  0%,
  80%,
  100% {
    opacity: 0.25;
    transform: scale(0.82);
  }
  40% {
    opacity: 1;
    transform: scale(1.08);
  }
}
</style>
