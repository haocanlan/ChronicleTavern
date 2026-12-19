<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  Avatar,
  ChatDotRound,
  Cpu,
  Expand,
  Fold,
  MagicStick,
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
  { path: '/workshop', label: '灵感工坊', icon: MagicStick },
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
          : 'min-h-screen flex flex-col lg:flex-row'
    "
    style="background: var(--tavern-bg-base)"
  >
    <!-- Mobile Compact Bar (< lg only, hidden on desktop) -->
    <header
      v-if="!hideSidebar"
      class="lg:hidden sticky top-0 z-30 h-13 px-4 flex items-center justify-between border-b shrink-0 tavern-floating-glass"
      style="border-color: var(--tavern-border-subtle)"
    >
      <div class="flex items-center gap-2.5">
        <button
          type="button"
          class="w-8 h-8 rounded-lg border-0 flex items-center justify-center cursor-pointer transition-colors"
          style="background: var(--tavern-bg-pill); color: var(--tavern-text-primary)"
          aria-label="打开导航菜单"
          @click="mobileNavOpen = true"
        >
          <el-icon :size="16"><Menu /></el-icon>
        </button>
        <div class="flex items-center gap-2">
          <span
            class="w-6 h-6 rounded-md flex items-center justify-center shrink-0"
            style="background: var(--tavern-accent-soft); color: var(--tavern-accent)"
          >
            <svg viewBox="0 0 24 24" class="w-3.5 h-3.5" fill="currentColor" aria-hidden="true">
              <path
                d="M12 2L14.5 7H17a1 1 0 0 1 1 1v2h-1.2l-.6 8.2A2.8 2.8 0 0 1 13.4 21h-2.8a2.8 2.8 0 0 1-2.8-2.8L7.2 10H6V8a1 1 0 0 1 1-1h2.5L12 2zm0 7a2.5 2.5 0 1 0 0 5 2.5 2.5 0 0 0 0-5z"
              />
            </svg>
          </span>
          <span class="text-sm font-semibold tracking-tight" style="color: var(--tavern-text-primary)">
            编年史酒馆
          </span>
        </div>
      </div>

      <button
        type="button"
        class="w-8 h-8 rounded-lg border-0 flex items-center justify-center cursor-pointer transition-colors"
        style="background: var(--tavern-bg-pill); color: var(--tavern-text-secondary)"
        :title="themeStore.theme === 'dark' ? '切换日间纸韵' : '切换夜间剧场'"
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

    <!-- macOS-Style Minimal Collapsible Left Sidebar -->
    <aside
      v-if="!hideSidebar"
      class="fixed inset-y-0 left-0 z-50 flex flex-col border-r shrink-0 transition-[width,transform] duration-200 ease-out lg:sticky lg:top-0 lg:h-screen lg:translate-x-0"
      :class="[
        mobileNavOpen ? 'translate-x-0 w-[228px]' : '-translate-x-full w-[228px]',
        sidebarCollapsed ? 'lg:w-[68px]' : 'lg:w-[228px]'
      ]"
      style="background: var(--tavern-bg-sidebar); border-color: var(--tavern-border-subtle)"
      data-testid="global-nav-sidebar"
    >
      <!-- Sidebar Top: Brand Micro-mark + Collapse Toggle -->
      <div
        class="h-14 px-3.5 flex items-center shrink-0"
        :class="sidebarCollapsed ? 'lg:justify-center lg:px-2' : 'justify-between'"
      >
        <button
          type="button"
          class="flex items-center gap-2.5 bg-transparent border-0 p-1 rounded-lg cursor-pointer min-w-0"
          :title="sidebarCollapsed ? '展开侧边栏' : '返回我的剧本'"
          data-testid="sidebar-brand-btn"
          @click="sidebarCollapsed ? toggleSidebarCollapse() : navigateTo('/characters')"
        >
          <span
            class="w-7 h-7 rounded-lg flex items-center justify-center shrink-0"
            style="background: var(--tavern-accent-soft); color: var(--tavern-accent)"
          >
            <svg viewBox="0 0 24 24" class="w-4 h-4" fill="currentColor" aria-hidden="true">
              <path
                d="M12 2L14.5 7H17a1 1 0 0 1 1 1v2h-1.2l-.6 8.2A2.8 2.8 0 0 1 13.4 21h-2.8a2.8 2.8 0 0 1-2.8-2.8L7.2 10H6V8a1 1 0 0 1 1-1h2.5L12 2zm0 7a2.5 2.5 0 1 0 0 5 2.5 2.5 0 0 0 0-5z"
              />
            </svg>
          </span>
          <span
            v-show="!sidebarCollapsed"
            class="text-[14px] font-semibold tracking-[-0.015em] truncate"
            style="color: var(--tavern-text-primary)"
          >
            编年史酒馆
          </span>
        </button>

        <button
          v-show="!sidebarCollapsed"
          type="button"
          class="hidden lg:flex w-7 h-7 rounded-lg border-0 bg-transparent items-center justify-center cursor-pointer transition-colors hover:bg-[var(--tavern-bg-hover)]"
          style="color: var(--tavern-text-muted)"
          title="收起侧边栏"
          data-testid="sidebar-collapse-btn"
          @click="toggleSidebarCollapse"
        >
          <el-icon :size="15"><Fold /></el-icon>
        </button>
      </div>

      <!-- Sidebar Middle: Streamlined Single-Line Nav Items -->
      <nav
        class="flex-1 overflow-y-auto px-2.5 py-2 flex flex-col gap-1"
        aria-label="主导航"
      >
        <template v-for="item in navItems" :key="item.path">
          <a
            v-if="item.openInNewTab"
            :href="resolveNavHref(item.path)"
            target="_blank"
            rel="noopener noreferrer"
            class="group flex items-center gap-2.5 h-9 px-2.5 rounded-lg no-underline transition-colors hover:bg-[var(--tavern-bg-hover)]"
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
              class="shrink-0 opacity-0 group-hover:opacity-60 transition-opacity"
              title="在新标签页打开"
            >
              <TopRight />
            </el-icon>
          </a>

          <button
            v-else
            type="button"
            class="flex items-center gap-2.5 h-9 px-2.5 rounded-lg border-0 text-left cursor-pointer transition-colors"
            :class="[
              sidebarCollapsed ? 'lg:justify-center lg:px-0' : '',
              route.path === item.path ? '' : 'hover:bg-[var(--tavern-bg-hover)]'
            ]"
            :style="
              route.path === item.path
                ? {
                    background: 'var(--tavern-bg-hover)',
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
              class="text-[13.5px] truncate"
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
          </button>
        </template>
      </nav>

      <!-- Sidebar Bottom Silent Utility Zone: Expand + Theme Toggle + User Popover -->
      <div
        class="px-2.5 py-3 border-t flex flex-col gap-1 shrink-0"
        style="border-color: var(--tavern-border-subtle)"
      >
        <button
          v-if="sidebarCollapsed"
          type="button"
          class="hidden lg:flex items-center justify-center h-9 rounded-lg border-0 bg-transparent cursor-pointer transition-colors hover:bg-[var(--tavern-bg-hover)]"
          style="color: var(--tavern-text-muted)"
          title="展开侧边栏"
          data-testid="sidebar-expand-btn"
          @click="toggleSidebarCollapse"
        >
          <el-icon :size="15"><Expand /></el-icon>
        </button>

        <!-- Quiet Theme Switch -->
        <button
          type="button"
          class="flex items-center gap-2.5 h-9 px-2.5 rounded-lg border-0 bg-transparent cursor-pointer transition-colors hover:bg-[var(--tavern-bg-hover)]"
          :class="sidebarCollapsed ? 'lg:justify-center lg:px-0' : ''"
          style="color: var(--tavern-text-secondary)"
          :title="themeStore.theme === 'dark' ? '切换为日间纸韵' : '切换为夜间剧场'"
          data-testid="theme-toggle-btn"
          @click="themeStore.toggleTheme()"
        >
          <el-icon :size="15" class="shrink-0">
            <Sunny v-if="themeStore.theme === 'dark'" />
            <Moon v-else />
          </el-icon>
          <span v-show="!sidebarCollapsed" class="text-[13px] font-medium truncate">
            {{ themeStore.theme === 'dark' ? '日间纸韵' : '夜间剧场' }}
          </span>
        </button>

        <!-- User Avatar Popover Menu -->
        <el-popover
          v-model:visible="userPopoverOpen"
          placement="right-end"
          :width="220"
          trigger="click"
          :offset="10"
        >
          <template #reference>
            <button
              type="button"
              class="flex items-center gap-2.5 h-10 px-2 rounded-lg border-0 bg-transparent cursor-pointer transition-colors hover:bg-[var(--tavern-bg-hover)] text-left w-full"
              :class="sidebarCollapsed ? 'lg:justify-center lg:px-0' : ''"
              data-testid="sidebar-user-trigger"
            >
              <div
                class="w-7 h-7 rounded-full overflow-hidden shrink-0 flex items-center justify-center text-xs font-semibold border"
                style="
                  border-color: var(--tavern-border);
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
                  class="text-[11px] truncate leading-tight mt-0.5"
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
              <div class="text-[11px] truncate mt-0.5" style="color: var(--tavern-text-muted)">
                @{{ authStore.user?.username }}
              </div>
            </div>

            <button
              type="button"
              class="w-full flex items-center gap-2.5 px-2.5 py-2 rounded-lg border-0 bg-transparent text-xs font-medium cursor-pointer transition-colors hover:bg-[var(--tavern-bg-hover)] text-left"
              style="color: var(--tavern-text-primary)"
              @click="openSettingsTab('models')"
            >
              <el-icon :size="14" style="color: var(--tavern-text-secondary)"><Cpu /></el-icon>
              <span>模型配置</span>
            </button>

            <button
              type="button"
              class="w-full flex items-center gap-2.5 px-2.5 py-2 rounded-lg border-0 bg-transparent text-xs font-medium cursor-pointer transition-colors hover:bg-[var(--tavern-bg-hover)] text-left"
              style="color: var(--tavern-text-primary)"
              @click="openSettingsTab('personas')"
            >
              <el-icon :size="14" style="color: var(--tavern-text-secondary)"><Avatar /></el-icon>
              <span>玩家人设</span>
            </button>

            <button
              type="button"
              class="w-full flex items-center gap-2.5 px-2.5 py-2 rounded-lg border-0 bg-transparent text-xs font-medium cursor-pointer transition-colors hover:bg-[var(--tavern-bg-hover)] text-left"
              style="color: var(--tavern-text-primary)"
              @click="openSettingsTab('profile')"
            >
              <el-icon :size="14" style="color: var(--tavern-text-secondary)"><User /></el-icon>
              <span>个人资料</span>
            </button>

            <div class="pt-1 border-t" style="border-color: var(--tavern-border-subtle)">
              <button
                type="button"
                class="w-full flex items-center gap-2.5 px-2.5 py-2 rounded-lg border-0 bg-transparent text-xs font-medium cursor-pointer transition-colors hover:bg-[var(--tavern-negative-soft)] text-left"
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
          ? 'flex-1 min-w-0 min-h-0 p-3 lg:p-4 w-full overflow-hidden flex flex-col'
          : route.meta.fixedViewport
            ? 'flex-1 min-w-0 px-5 py-5 lg:px-8 lg:py-6 w-full flex flex-col lg:min-h-0 lg:overflow-hidden'
            : 'flex-1 min-w-0 px-5 py-6 lg:px-10 lg:py-8 w-full'
      "
    >
      <router-view />
    </main>

    <!-- Global In-Place Two-Step API Key Onboarding / Editor Modal -->
    <ModelSetupDialog />
  </div>
</template>
