<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  Avatar,
  ChatDotRound,
  Cpu,
  Expand,
  Fold,
  Menu,
  Moon,
  Reading,
  Setting,
  Sunny,
  SwitchButton,
  TopRight,
  User,
  UserFilled
} from '@element-plus/icons-vue'
import ModelSetupDialog from '@/components/ModelSetupDialog.vue'
import { useAuthStore } from '@/stores/auth'
import { useThemeStore } from '@/stores/theme'
import { resolveMediaUrl } from '@/api/http'

const SIDEBAR_COLLAPSED_KEY = 'ct_sidebar_collapsed'

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()
const themeStore = useThemeStore()

const mobileNavOpen = ref(false)
const sidebarCollapsed = ref(localStorage.getItem(SIDEBAR_COLLAPSED_KEY) === 'true')
const userPopoverOpen = ref(false)

const navItems = [
  { path: '/characters', label: '我的剧本', icon: UserFilled },
  { path: '/worldbooks', label: '世界观', icon: Reading },
  { path: '/chat', label: '对话剧场', icon: ChatDotRound, openInNewTab: true },
  { path: '/settings', label: '设置', icon: Setting }
]

const hideSidebar = computed(() => Boolean(route.meta.hideSidebar))
const userInitial = computed(() =>
  (authStore.user?.nickname || authStore.user?.username || '旅').slice(0, 1).toUpperCase()
)

function toggleSidebarCollapse() {
  sidebarCollapsed.value = !sidebarCollapsed.value
  localStorage.setItem(SIDEBAR_COLLAPSED_KEY, String(sidebarCollapsed.value))
}

function resolveNavHref(path: string) {
  return router.resolve(path).href
}

function navigateTo(path: string) {
  mobileNavOpen.value = false
  router.push(path)
}

function openSettingsTab(tab: 'models' | 'personas' | 'profile') {
  userPopoverOpen.value = false
  mobileNavOpen.value = false
  router.push({ path: '/settings', query: { tab } })
}

function handleLogout() {
  userPopoverOpen.value = false
  mobileNavOpen.value = false
  authStore.logout()
  router.replace('/login')
}
</script>

<template>
  <div
    :class="
      route.meta.fullBleed
        ? 'h-screen overflow-hidden flex flex-col lg:flex-row'
        : route.meta.fixedViewport
          ? 'min-h-screen lg:h-screen lg:overflow-hidden flex flex-col lg:flex-row'
          : 'min-h-screen flex flex-col lg:flex-row atlas-canvas'
    "
    style="background-color: var(--tavern-bg-base)"
  >
    <!-- Mobile Compact Bar (< lg only) -->
    <header
      v-if="!hideSidebar"
      class="lg:hidden sticky top-0 z-30 h-14 px-4 flex items-center justify-between border-b shrink-0 tavern-floating-glass"
      style="border-color: var(--tavern-border)"
    >
      <div class="flex items-center gap-3">
        <button
          type="button"
          class="w-8 h-8 rounded-[6px] border flex items-center justify-center cursor-pointer transition-colors"
          style="
            background: var(--tavern-bg-elevated);
            border-color: var(--tavern-border-subtle);
            color: var(--tavern-text-primary);
          "
          aria-label="打开导航菜单"
          @click="mobileNavOpen = true"
        >
          <el-icon :size="16"><Menu /></el-icon>
        </button>

        <div class="flex items-center gap-2.5">
          <span
            class="w-7 h-7 rounded-full flex items-center justify-center shrink-0 border"
            style="
              border-color: var(--tavern-ember-border);
              background: var(--tavern-ember-soft);
            "
          >
            <svg viewBox="0 0 24 24" class="w-4 h-4" fill="none" stroke="currentColor" stroke-width="1.5" aria-hidden="true" style="color: var(--tavern-accent)">
              <circle cx="12" cy="12" r="8.5" />
              <path d="M12 2.5v19M2.5 12h19" />
              <circle cx="12" cy="12" r="2.2" fill="var(--tavern-ember)" stroke="none" />
            </svg>
          </span>
          <span class="atlas-display text-[15px] font-bold tracking-[0.04em]" style="color: var(--tavern-accent)">
            编年史酒馆
          </span>
        </div>
      </div>

      <button
        type="button"
        class="w-8 h-8 rounded-[6px] border flex items-center justify-center cursor-pointer transition-colors"
        style="
          background: var(--tavern-bg-elevated);
          border-color: var(--tavern-border-subtle);
          color: var(--tavern-accent);
        "
        :title="themeStore.theme === 'dark' ? '切换古纸日间星图' : '切换深夜观测星图'"
        @click="themeStore.toggleTheme()"
      >
        <el-icon :size="15">
          <Sunny v-if="themeStore.theme === 'dark'" />
          <Moon v-else />
        </el-icon>
      </button>
    </header>

    <!-- Mobile Backdrop -->
    <div
      v-if="!hideSidebar && mobileNavOpen"
      class="fixed inset-0 z-40 bg-black/60 backdrop-blur-xs lg:hidden"
      @click="mobileNavOpen = false"
    />

    <!-- Celestial Observatory Collapsible Left Rail -->
    <aside
      v-if="!hideSidebar"
      class="fixed inset-y-0 left-0 z-50 flex flex-col border-r shrink-0 transition-[width,transform] duration-200 ease-out lg:sticky lg:top-0 lg:h-screen lg:translate-x-0"
      :class="[
        mobileNavOpen ? 'translate-x-0 w-[236px]' : '-translate-x-full w-[236px]',
        sidebarCollapsed ? 'lg:w-[68px]' : 'lg:w-[236px]'
      ]"
      style="background: var(--tavern-bg-sidebar); border-color: var(--tavern-border)"
      data-testid="global-nav-sidebar"
    >
      <!-- Sidebar Top: Astrolabe Compass Mark + Collapse Toggle -->
      <div
        class="h-16 px-4 flex items-center border-b shrink-0"
        :class="sidebarCollapsed ? 'lg:justify-center lg:px-2' : 'justify-between'"
        style="border-color: var(--tavern-border-subtle)"
      >
        <button
          type="button"
          class="flex items-center gap-3 bg-transparent border-0 p-1 rounded-[6px] cursor-pointer min-w-0 text-left"
          :title="sidebarCollapsed ? '展开侧边栏' : '返回我的剧本'"
          data-testid="sidebar-brand-btn"
          @click="sidebarCollapsed ? toggleSidebarCollapse() : navigateTo('/characters')"
        >
          <span
            class="w-8 h-8 rounded-full flex items-center justify-center shrink-0 border"
            style="
              border-color: var(--tavern-ember-border);
              background: var(--tavern-ember-soft);
            "
          >
            <svg viewBox="0 0 24 24" class="w-[18px] h-[18px]" fill="none" stroke="currentColor" stroke-width="1.4" aria-hidden="true" style="color: var(--tavern-accent)">
              <circle cx="12" cy="12" r="8.5" />
              <path d="M12 2v20M2 12h20" />
              <path d="M6.2 6.2l2.3 2.3M15.5 15.5l2.3 2.3M17.8 6.2l-2.3 2.3M8.5 15.5l-2.3 2.3" opacity="0.55" />
              <circle cx="12" cy="12" r="2.3" fill="var(--tavern-ember)" stroke="none" />
            </svg>
          </span>
          <div v-show="!sidebarCollapsed" class="min-w-0">
            <div
              class="atlas-display text-[15.5px] font-bold tracking-[0.05em] truncate leading-tight"
              style="color: var(--tavern-accent)"
            >
              编年史酒馆
            </div>
            <div
              class="atlas-serif-italic text-[11px] truncate leading-tight mt-0.5"
              style="color: var(--tavern-text-muted)"
            >
              ChronicleTavern
            </div>
          </div>
        </button>

        <button
          v-show="!sidebarCollapsed"
          type="button"
          class="hidden lg:flex w-7 h-7 rounded-[6px] border border-transparent bg-transparent items-center justify-center cursor-pointer transition-colors hover:bg-[var(--tavern-bg-hover)] hover:border-[var(--tavern-border-subtle)]"
          style="color: var(--tavern-text-muted)"
          title="收起侧边栏"
          data-testid="sidebar-collapse-btn"
          @click="toggleSidebarCollapse"
        >
          <el-icon :size="15"><Fold /></el-icon>
        </button>
      </div>

      <!-- Sidebar Middle: Constellation Index Navigation -->
      <nav
        class="flex-1 overflow-y-auto px-3 py-4 flex flex-col gap-1.5"
        aria-label="主导航"
      >
        <template v-for="item in navItems" :key="item.path">
          <a
            v-if="item.openInNewTab"
            :href="resolveNavHref(item.path)"
            target="_blank"
            rel="noopener noreferrer"
            class="group flex items-center gap-3 h-10 px-3 rounded-[6px] border border-transparent no-underline transition-colors hover:bg-[var(--tavern-bg-hover)] hover:border-[var(--tavern-border-subtle)]"
            :class="sidebarCollapsed ? 'lg:justify-center lg:px-0' : ''"
            :style="{ color: 'var(--tavern-text-secondary)' }"
            :title="sidebarCollapsed ? item.label : undefined"
            :data-testid="`nav-item-${item.path.slice(1)}`"
            @click="mobileNavOpen = false"
          >
            <el-icon :size="16" class="shrink-0">
              <component :is="item.icon" />
            </el-icon>
            <span
              v-show="!sidebarCollapsed"
              class="text-[13.5px] font-medium truncate flex-1"
              style="color: var(--tavern-text-secondary)"
            >
              {{ item.label }}
            </span>
            <el-icon
              v-show="!sidebarCollapsed"
              :size="12"
              class="shrink-0 opacity-50 group-hover:opacity-100 transition-opacity"
              style="color: var(--tavern-accent)"
              title="在新标签页打开"
            >
              <TopRight />
            </el-icon>
          </a>

          <button
            v-else
            type="button"
            class="group flex items-center gap-3 h-10 px-3 rounded-[6px] border text-left cursor-pointer transition-colors"
            :class="[
              sidebarCollapsed ? 'lg:justify-center lg:px-0' : '',
              route.path === item.path ? '' : 'border-transparent hover:bg-[var(--tavern-bg-hover)] hover:border-[var(--tavern-border-subtle)]'
            ]"
            :style="
              route.path === item.path
                ? {
                    background: 'var(--tavern-accent-soft)',
                    borderColor: 'var(--tavern-accent-border)',
                    color: 'var(--tavern-text-primary)'
                  }
                : {
                    background: 'transparent',
                    color: 'var(--tavern-text-secondary)'
                  }
            "
            :title="sidebarCollapsed ? item.label : undefined"
            :data-testid="`nav-item-${item.path.slice(1)}`"
            @click="navigateTo(item.path)"
          >
            <el-icon
              :size="16"
              class="shrink-0"
              :style="{
                color:
                  route.path === item.path
                    ? 'var(--tavern-accent)'
                    : 'var(--tavern-text-secondary)'
              }"
            >
              <component :is="item.icon" />
            </el-icon>
            <span
              v-show="!sidebarCollapsed"
              class="text-[13.5px] truncate flex-1"
              :class="route.path === item.path ? 'font-semibold' : 'font-medium'"
              :style="{
                color:
                  route.path === item.path
                    ? 'var(--tavern-text-primary)'
                    : 'var(--tavern-text-secondary)'
              }"
            >
              {{ item.label }}
            </span>
            <!-- Signature Magnitude Star-Dot indicator -->
            <span
              v-show="!sidebarCollapsed"
              class="atlas-mag-dot shrink-0"
              :class="route.path === item.path ? 'w-2 h-2 is-active' : 'w-1.5 h-1.5'"
              aria-hidden="true"
            />
          </button>
        </template>
      </nav>

      <!-- Sidebar Bottom Observatory Utility Zone -->
      <div
        class="px-3 py-3.5 border-t flex flex-col gap-1.5 shrink-0"
        style="border-color: var(--tavern-border-subtle)"
      >
        <button
          v-if="sidebarCollapsed"
          type="button"
          class="hidden lg:flex items-center justify-center h-9 rounded-[6px] border border-transparent bg-transparent cursor-pointer transition-colors hover:bg-[var(--tavern-bg-hover)] hover:border-[var(--tavern-border-subtle)]"
          style="color: var(--tavern-text-muted)"
          title="展开侧边栏"
          data-testid="sidebar-expand-btn"
          @click="toggleSidebarCollapse"
        >
          <el-icon :size="15"><Expand /></el-icon>
        </button>

        <!-- Theme Switch (Night Atlas / Antique Paper Atlas) -->
        <button
          type="button"
          class="flex items-center gap-2.5 h-9 px-3 rounded-[6px] border cursor-pointer transition-colors hover:bg-[var(--tavern-bg-hover)]"
          :class="sidebarCollapsed ? 'lg:justify-center lg:px-0' : 'justify-between'"
          style="
            background: var(--tavern-bg-elevated);
            border-color: var(--tavern-border-subtle);
            color: var(--tavern-text-secondary);
          "
          :title="themeStore.theme === 'dark' ? '切换为古纸星图' : '切换为深夜星图'"
          data-testid="theme-toggle-btn"
          @click="themeStore.toggleTheme()"
        >
          <span class="flex items-center gap-2 min-w-0">
            <el-icon :size="14" class="shrink-0" style="color: var(--tavern-accent)">
              <Sunny v-if="themeStore.theme === 'dark'" />
              <Moon v-else />
            </el-icon>
            <span v-show="!sidebarCollapsed" class="text-[12.5px] font-medium truncate">
              {{ themeStore.theme === 'dark' ? '古纸星图' : '深夜星图' }}
            </span>
          </span>
          <span
            v-show="!sidebarCollapsed"
            class="atlas-mono text-[10px] uppercase tracking-wider"
            style="color: var(--tavern-text-muted)"
          >
            {{ themeStore.theme === 'dark' ? 'DAY' : 'NIGHT' }}
          </span>
        </button>

        <!-- User Profile Popover Menu -->
        <el-popover
          v-model:visible="userPopoverOpen"
          placement="right-end"
          :width="224"
          trigger="click"
          :offset="10"
        >
          <template #reference>
            <button
              type="button"
              class="flex items-center gap-2.5 h-11 px-2.5 rounded-[6px] border border-transparent bg-transparent cursor-pointer transition-colors hover:bg-[var(--tavern-bg-hover)] hover:border-[var(--tavern-border-subtle)] text-left w-full"
              :class="sidebarCollapsed ? 'lg:justify-center lg:px-0' : ''"
              data-testid="sidebar-user-trigger"
            >
              <div
                class="w-7 h-7 rounded-full overflow-hidden shrink-0 flex items-center justify-center text-xs font-semibold border"
                style="
                  border-color: var(--tavern-accent-border);
                  background: var(--tavern-bg-elevated);
                  color: var(--tavern-accent);
                "
              >
                <img
                  v-if="authStore.user?.avatarUrl"
                  :src="resolveMediaUrl(authStore.user.avatarUrl)"
                  alt="user avatar"
                  class="w-full h-full object-cover"
                />
                <span v-else>{{ userInitial }}</span>
              </div>
              <div v-show="!sidebarCollapsed" class="min-w-0 flex-1">
                <div
                  class="text-[13px] font-medium truncate leading-tight"
                  style="color: var(--tavern-text-primary)"
                >
                  {{ authStore.user?.nickname || authStore.user?.username }}
                </div>
                <div
                  class="atlas-mono text-[11px] truncate leading-tight mt-0.5"
                  style="color: var(--tavern-text-muted)"
                >
                  @{{ authStore.user?.username }}
                </div>
              </div>
            </button>
          </template>

          <div class="py-1 space-y-1">
            <div class="px-2.5 py-2 border-b" style="border-color: var(--tavern-border-subtle)">
              <div class="text-xs font-semibold truncate" style="color: var(--tavern-text-primary)">
                {{ authStore.user?.nickname || authStore.user?.username }}
              </div>
              <div class="atlas-mono text-[11px] truncate mt-0.5" style="color: var(--tavern-text-muted)">
                @{{ authStore.user?.username }}
              </div>
            </div>

            <button
              type="button"
              class="w-full flex items-center gap-2.5 px-2.5 py-2 rounded-[6px] border-0 bg-transparent text-xs font-medium cursor-pointer transition-colors hover:bg-[var(--tavern-bg-hover)] text-left"
              style="color: var(--tavern-text-primary)"
              @click="openSettingsTab('models')"
            >
              <el-icon :size="14" style="color: var(--tavern-accent)"><Cpu /></el-icon>
              <span>模型配置</span>
            </button>

            <button
              type="button"
              class="w-full flex items-center gap-2.5 px-2.5 py-2 rounded-[6px] border-0 bg-transparent text-xs font-medium cursor-pointer transition-colors hover:bg-[var(--tavern-bg-hover)] text-left"
              style="color: var(--tavern-text-primary)"
              @click="openSettingsTab('personas')"
            >
              <el-icon :size="14" style="color: var(--tavern-accent)"><Avatar /></el-icon>
              <span>玩家人设</span>
            </button>

            <button
              type="button"
              class="w-full flex items-center gap-2.5 px-2.5 py-2 rounded-[6px] border-0 bg-transparent text-xs font-medium cursor-pointer transition-colors hover:bg-[var(--tavern-bg-hover)] text-left"
              style="color: var(--tavern-text-primary)"
              @click="openSettingsTab('profile')"
            >
              <el-icon :size="14" style="color: var(--tavern-accent)"><User /></el-icon>
              <span>个人资料</span>
            </button>

            <div class="pt-1 border-t" style="border-color: var(--tavern-border-subtle)">
              <button
                type="button"
                class="w-full flex items-center gap-2.5 px-2.5 py-2 rounded-[6px] border-0 bg-transparent text-xs font-medium cursor-pointer transition-colors hover:bg-[var(--tavern-negative-soft)] text-left"
                style="color: var(--tavern-negative)"
                data-testid="sidebar-logout-btn"
                @click="handleLogout"
              >
                <el-icon :size="14"><SwitchButton /></el-icon>
                <span>退出登录</span>
              </button>
            </div>
          </div>
        </el-popover>
      </div>
    </aside>

    <!-- Main Content Canvas -->
    <main
      :class="
        route.meta.fullBleed
          ? 'flex-1 min-w-0 min-h-0 p-0 w-full overflow-hidden flex flex-col'
          : route.meta.fixedViewport
            ? 'flex-1 min-w-0 p-0 w-full flex flex-col lg:min-h-0 lg:overflow-hidden'
            : 'flex-1 min-w-0 px-5 py-6 lg:px-10 lg:py-8 w-full'
      "
    >
      <router-view />
    </main>

    <!-- Global In-Place Two-Step API Key Onboarding / Editor Modal -->
    <ModelSetupDialog />
  </div>
</template>
