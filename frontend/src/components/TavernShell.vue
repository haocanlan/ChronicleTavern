<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  UserFilled,
  Reading,
  MagicStick,
  Setting,
  ChatDotRound,
  Sunny,
  Moon,
  SwitchButton,
  TopRight,
  User
} from '@element-plus/icons-vue'
import { useAuthStore } from '@/stores/auth'
import { useThemeStore } from '@/stores/theme'
import { resolveMediaUrl } from '@/api/http'

const SIDEBAR_HIDDEN_KEY = 'ct_sidebar_hidden'

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()
const themeStore = useThemeStore()

const mobileNavOpen = ref(false)
const sidebarHidden = ref(localStorage.getItem(SIDEBAR_HIDDEN_KEY) === 'true')

const navItems = [
  { path: '/characters', label: '我的角色库', desc: '角色卡与立绘', icon: UserFilled },
  { path: '/worldbooks', label: '世界书管理', desc: '常驻与动态词条', icon: Reading },
  { path: '/workshop', label: '灵感工坊', desc: 'AI 联合创作', icon: MagicStick },
  { path: '/settings', label: '模型与人设设置', desc: '人设、资料与模型', icon: Setting },
  { path: '/chat', label: '对话工作台', desc: 'RPG 流式剧情树', icon: ChatDotRound, openInNewTab: true }
]

const currentTitle = computed(() => (route.meta.title as string) || 'ChronicleTavern')
const currentSubtitle = computed(() => (route.meta.subtitle as string) || '')
const hideSidebar = computed(() => Boolean(route.meta.hideSidebar))

function handleBrandClick() {
  if (hideSidebar.value) {
    router.push('/characters')
    return
  }
  toggleSidebar()
}

function toggleSidebar() {
  if (typeof window !== 'undefined' && window.innerWidth < 1024) {
    mobileNavOpen.value = !mobileNavOpen.value
    return
  }
  sidebarHidden.value = !sidebarHidden.value
  localStorage.setItem(SIDEBAR_HIDDEN_KEY, String(sidebarHidden.value))
}

function resolveNavHref(path: string) {
  return router.resolve(path).href
}

function navigateTo(path: string) {
  mobileNavOpen.value = false
  router.push(path)
}

function openProfileSettings() {
  mobileNavOpen.value = false
  router.push({ path: '/settings', query: { tab: 'profile' } })
}

function handleLogout() {
  authStore.logout()
  router.replace('/login')
}
</script>

<template>
  <div
    :class="
      route.meta.fullBleed
        ? 'h-screen overflow-hidden flex flex-col'
        : route.meta.fixedViewport
          ? 'min-h-screen lg:h-screen lg:overflow-hidden flex flex-col'
          : 'min-h-screen flex flex-col'
    "
  >
    <!-- Full-Width Persistent Top Header Bar (Brand stays completely stationary) -->
    <header
      class="sticky top-0 z-40 h-18 w-full shrink-0 px-4 lg:pl-0 lg:pr-6 flex items-center justify-between gap-4 border-b"
      style="background: var(--tavern-sidebar); backdrop-filter: blur(22px); border-color: var(--tavern-border)"
      data-testid="global-top-header"
    >
      <div class="flex items-center min-w-0 flex-1">
        <!-- Brand slot matches expanded sidebar width (w-68) on lg+ when sidebar is enabled -->
        <div
          class="flex items-center justify-between shrink-0 gap-3.5 lg:pl-5"
          :class="hideSidebar ? 'lg:gap-4' : 'lg:gap-0 lg:w-68'"
        >
          <button
            type="button"
            class="flex items-center gap-3 text-left bg-transparent border-0 p-0 cursor-pointer shrink-0 group"
            :title="hideSidebar ? '返回编年史酒馆主页' : sidebarHidden ? '点击展开侧边栏' : '点击收起侧边栏'"
            data-testid="header-brand-toggle"
            @click="handleBrandClick"
          >
            <div
              class="w-10 h-10 rounded-xl flex items-center justify-center tavern-amber-glow shrink-0 transition-transform duration-150 group-hover:scale-105"
              style="background: linear-gradient(135deg, #d99b38 0%, #8f4f1d 100%); color: #1a120a"
            >
              <svg viewBox="0 0 24 24" class="w-5 h-5" fill="currentColor" aria-hidden="true">
                <path
                  d="M12 2L14.5 7H17a1 1 0 0 1 1 1v2h-1.2l-.6 8.2A2.8 2.8 0 0 1 13.4 21h-2.8a2.8 2.8 0 0 1-2.8-2.8L7.2 10H6V8a1 1 0 0 1 1-1h2.5L12 2zm0 7a2.5 2.5 0 1 0 0 5 2.5 2.5 0 0 0 0-5z"
                />
              </svg>
            </div>
            <div class="hidden sm:block">
              <div class="text-base font-bold tracking-wide leading-tight" style="color: var(--tavern-text-primary)">
                编年史酒馆
              </div>
              <div class="text-[11px] tracking-widest uppercase leading-tight mt-0.5" style="color: var(--tavern-accent-bright)">
                ChronicleTavern
              </div>
            </div>
          </button>

          <div
            class="h-7 w-px shrink-0"
            style="background: var(--tavern-border)"
            aria-hidden="true"
          />
        </div>

        <div class="min-w-0 pl-3.5 lg:pl-6">
          <h1 class="text-lg font-bold m-0 truncate" style="color: var(--tavern-text-primary)">
            {{ currentTitle }}
          </h1>
          <p v-if="currentSubtitle" class="text-xs m-0 mt-0.5 truncate hidden md:block" style="color: var(--tavern-text-secondary)">
            {{ currentSubtitle }}
          </p>
        </div>
      </div>

      <div class="flex items-center gap-2.5 shrink-0">
        <!-- One-click Light/Dark Theme Toggle -->
        <el-button
          round
          data-testid="theme-toggle-btn"
          @click="themeStore.toggleTheme()"
        >
          <el-icon class="mr-1.5">
            <Sunny v-if="themeStore.theme === 'dark'" />
            <Moon v-else />
          </el-icon>
          <span>{{ themeStore.theme === 'dark' ? '浅色羊皮纸' : '暗黑酒馆' }}</span>
        </el-button>

        <el-button round plain :icon="User" class="hidden sm:inline-flex" @click="openProfileSettings">
          个人资料
        </el-button>

        <el-button round plain type="danger" :icon="SwitchButton" @click="handleLogout">
          退出
        </el-button>
      </div>
    </header>

    <!-- Body Area Below Top Header -->
    <div
      :class="
        route.meta.fullBleed
          ? 'flex-1 min-h-0 flex relative overflow-hidden'
          : route.meta.fixedViewport
            ? 'flex-1 flex relative lg:min-h-0 lg:overflow-hidden'
            : 'flex-1 flex relative'
      "
    >
      <!-- Mobile backdrop (below top header) -->
      <div
        v-if="!hideSidebar && mobileNavOpen"
        class="fixed inset-x-0 bottom-0 top-18 z-20 bg-black/60 backdrop-blur-sm lg:hidden"
        @click="mobileNavOpen = false"
      />

      <!-- Collapsible Left Glassmorphic Navigation Rail (strictly below top header) -->
      <aside
        v-if="!hideSidebar"
        class="fixed top-18 left-0 z-30 h-[calc(100vh-4.5rem)] w-68 shrink-0 border-r overflow-hidden transition-[transform,width,opacity] duration-200 ease-out lg:sticky lg:top-18 lg:translate-x-0"
        :class="[
          mobileNavOpen ? 'translate-x-0' : '-translate-x-full',
          sidebarHidden
            ? 'lg:w-0 lg:border-r-0 lg:opacity-0 lg:pointer-events-none'
            : 'lg:w-68 lg:opacity-100'
        ]"
        style="background: var(--tavern-sidebar); backdrop-filter: blur(22px); border-color: var(--tavern-border)"
        data-testid="global-nav-sidebar"
      >
        <div class="w-68 h-full flex flex-col">
          <!-- 5 Core Nav Links -->
          <nav class="flex-1 overflow-y-auto px-3 py-4 flex flex-col gap-1.5" aria-label="主导航">
            <template v-for="item in navItems" :key="item.path">
              <a
                v-if="item.openInNewTab"
                :href="resolveNavHref(item.path)"
                target="_blank"
                rel="noopener noreferrer"
                class="w-full flex items-center gap-3 px-3.5 py-3 rounded-xl border text-left cursor-pointer transition-all no-underline"
                :style="{
                  background: 'transparent',
                  borderColor: 'transparent',
                  color: 'var(--tavern-text-secondary)'
                }"
                :data-testid="`nav-item-${item.path.slice(1)}`"
                @click="mobileNavOpen = false"
              >
                <el-icon :size="19" class="shrink-0">
                  <component :is="item.icon" />
                </el-icon>
                <div class="min-w-0 flex-1">
                  <div
                    class="text-sm font-semibold truncate"
                    style="color: var(--tavern-text-primary)"
                  >
                    {{ item.label }}
                  </div>
                  <div class="text-[11px] truncate" style="color: var(--tavern-text-muted)">
                    {{ item.desc }}
                  </div>
                </div>
                <el-icon :size="14" class="shrink-0 opacity-60" title="在新标签页打开">
                  <TopRight />
                </el-icon>
              </a>

              <button
                v-else
                type="button"
                class="w-full flex items-center gap-3 px-3.5 py-3 rounded-xl border text-left cursor-pointer transition-all"
                :style="
                  route.path === item.path
                    ? {
                        background: 'var(--tavern-accent-soft)',
                        borderColor: 'var(--tavern-border)',
                        color: 'var(--tavern-accent-bright)'
                      }
                    : {
                        background: 'transparent',
                        borderColor: 'transparent',
                        color: 'var(--tavern-text-secondary)'
                      }
                "
                :data-testid="`nav-item-${item.path.slice(1)}`"
                @click="navigateTo(item.path)"
              >
                <el-icon :size="19" class="shrink-0">
                  <component :is="item.icon" />
                </el-icon>
                <div class="min-w-0 flex-1">
                  <div
                    class="text-sm font-semibold truncate"
                    :style="{ color: route.path === item.path ? 'var(--tavern-accent-bright)' : 'var(--tavern-text-primary)' }"
                  >
                    {{ item.label }}
                  </div>
                  <div class="text-[11px] truncate" style="color: var(--tavern-text-muted)">
                    {{ item.desc }}
                  </div>
                </div>
              </button>
            </template>
          </nav>

          <!-- Bottom User Card -->
          <div class="p-3 border-t" style="border-color: var(--tavern-border-subtle)">
            <div
              class="rounded-xl p-3 flex items-center gap-3 cursor-pointer tavern-card-hover"
              style="background: var(--tavern-surface); border: 1px solid var(--tavern-border-subtle)"
              @click="openProfileSettings"
            >
              <div
                class="w-10 h-10 rounded-full overflow-hidden shrink-0 flex items-center justify-center border"
                style="border-color: var(--tavern-border); background: var(--tavern-accent-soft)"
              >
                <img
                  v-if="authStore.user?.avatarUrl"
                  :src="resolveMediaUrl(authStore.user.avatarUrl)"
                  alt="user avatar"
                  class="w-full h-full object-cover"
                />
                <span v-else class="text-sm font-bold" style="color: var(--tavern-accent-bright)">
                  {{ (authStore.user?.nickname || authStore.user?.username || '旅').slice(0, 1).toUpperCase() }}
                </span>
              </div>
              <div class="min-w-0 flex-1">
                <div class="text-sm font-semibold truncate" style="color: var(--tavern-text-primary)">
                  {{ authStore.user?.nickname || authStore.user?.username }}
                </div>
                <div class="text-xs truncate" style="color: var(--tavern-text-muted)">
                  @{{ authStore.user?.username }}
                </div>
              </div>
            </div>
          </div>
        </div>
      </aside>

      <!-- Main Workspace Content -->
      <main
        :class="
          route.meta.fullBleed
            ? [
                'flex-1 min-w-0 min-h-0 p-3 lg:p-4 w-full mx-auto overflow-hidden flex flex-col',
                hideSidebar ? 'max-w-none' : sidebarHidden ? 'max-w-[1920px]' : 'max-w-[1680px]'
              ]
            : route.meta.fixedViewport
              ? 'flex-1 min-w-0 p-4 lg:px-7 lg:py-5 max-w-7xl w-full mx-auto flex flex-col lg:min-h-0 lg:overflow-hidden'
              : 'flex-1 min-w-0 p-5 lg:p-8 max-w-7xl w-full mx-auto'
        "
      >
        <router-view />
      </main>
    </div>
  </div>
</template>
