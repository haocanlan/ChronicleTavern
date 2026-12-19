import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import TavernShell from '@/components/TavernShell.vue'
import AuthView from '@/views/AuthView.vue'
import SettingsView from '@/views/SettingsView.vue'
import CharactersView from '@/views/CharactersView.vue'
import WorldbooksView from '@/views/WorldbooksView.vue'
import WorkshopView from '@/views/WorkshopView.vue'
import ChatWorkbenchView from '@/views/ChatWorkbenchView.vue'

const routes: RouteRecordRaw[] = [
  {
    path: '/login',
    name: 'login',
    component: AuthView,
    meta: { public: true, title: '登录与注册' }
  },
  {
    path: '/',
    component: TavernShell,
    redirect: '/characters',
    children: [
      {
        path: 'characters',
        name: 'characters',
        component: CharactersView,
        meta: {
          title: '我的剧本'
        }
      },
      {
        path: 'worldbooks',
        name: 'worldbooks',
        component: WorldbooksView,
        meta: {
          title: '世界观',
          fixedViewport: true
        }
      },
      {
        path: 'workshop',
        name: 'workshop',
        component: WorkshopView,
        meta: {
          title: '灵感工坊'
        }
      },
      {
        path: 'settings',
        name: 'settings',
        component: SettingsView,
        meta: {
          title: '设置'
        }
      },
      {
        path: 'chat',
        name: 'chat',
        component: ChatWorkbenchView,
        meta: {
          title: '对话剧场',
          fullBleed: true,
          hideSidebar: true
        }
      }
    ]
  },
  {
    path: '/:pathMatch(.*)*',
    redirect: '/characters'
  }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

router.beforeEach(async (to) => {
  const authStore = useAuthStore()
  await authStore.hydrate()

  if (to.meta.public) {
    if (authStore.isAuthenticated) {
      return { path: '/characters' }
    }
    return true
  }

  if (!authStore.isAuthenticated) {
    return {
      path: '/login',
      query: { redirect: to.fullPath }
    }
  }

  return true
})

router.afterEach((to) => {
  const title = to.meta.title as string | undefined
  document.title = title ? `${title} · 编年史酒馆` : 'ChronicleTavern · 编年史酒馆'
})

export default router
