<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  Compass,
  UserFilled,
  Reading,
  MagicStick,
  ChatDotRound,
  Setting,
  ArrowRight
} from '@element-plus/icons-vue'

const route = useRoute()
const router = useRouter()

const iconMap: Record<string, unknown> = {
  Compass,
  UserFilled,
  Reading,
  MagicStick,
  ChatDotRound
}

const activeIcon = computed(() => iconMap[(route.meta.icon as string) || 'Compass'] || Compass)
const title = computed(() => (route.meta.title as string) || '编年史酒馆')
const subtitle = computed(() => (route.meta.subtitle as string) || '')
const badge = computed(() => (route.meta.badge as string) || '模块建设中')
const highlights = computed(() => (route.meta.highlights as string[]) || [])
</script>

<template>
  <div class="space-y-6">
    <section class="tavern-glass rounded-2xl p-6 sm:p-8 space-y-5">
      <div class="flex items-start justify-between flex-wrap gap-4">
        <div class="flex items-center gap-4">
          <div
            class="w-14 h-14 rounded-2xl flex items-center justify-center tavern-badge-gold shrink-0"
          >
            <el-icon :size="28">
              <component :is="activeIcon" />
            </el-icon>
          </div>
          <div>
            <span class="inline-block px-2.5 py-0.5 rounded-full text-xs font-semibold tavern-badge-gold mb-2">
              {{ badge }}
            </span>
            <h2 class="text-2xl font-bold m-0" style="color: var(--tavern-text-primary)">
              {{ title }}
            </h2>
          </div>
        </div>

        <el-button type="primary" :icon="Setting" @click="router.push('/settings')">
          前往模型与人设设置
          <el-icon class="ml-1"><ArrowRight /></el-icon>
        </el-button>
      </div>

      <p class="text-sm sm:text-base leading-relaxed m-0 max-w-3xl" style="color: var(--tavern-text-secondary)">
        {{ subtitle }}
      </p>

      <div v-if="highlights.length" class="grid grid-cols-1 md:grid-cols-3 gap-4 pt-2">
        <div
          v-for="(item, idx) in highlights"
          :key="idx"
          class="tavern-glass-soft rounded-xl p-4 space-y-2"
        >
          <div class="text-xs font-bold tracking-wider uppercase" style="color: var(--tavern-accent-bright)">
            Feature 0{{ idx + 1 }}
          </div>
          <p class="text-sm leading-relaxed m-0" style="color: var(--tavern-text-primary)">
            {{ item }}
          </p>
        </div>
      </div>
    </section>
  </div>
</template>
