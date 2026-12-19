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
          title: '我的角色库',
          subtitle: '管理原创角色卡、情绪差分立绘、RPG 属性规则与 SillyTavern V2 双向导入导出'
        }
      },
      {
        path: 'worldbooks',
        name: 'worldbooks',
        component: WorldbooksView,
        meta: {
          title: '世界书管理',
          subtitle: '模块化维护常驻世界总纲与关键词动态触发词条，按优先级注入剧情上下文',
          fixedViewport: true
        }
      },
      {
        path: 'workshop',
        name: 'workshop',
        component: WorkshopView,
        meta: {
          title: '灵感工坊',
          subtitle: '输入题材标签与一句脑洞，一键联合生成角色卡、RPG 规则与世界书草稿并支持单字段 AI 润色'
        }
      },
      {
        path: 'settings',
        name: 'settings',
        component: SettingsView,
        meta: {
          title: '模型与人设设置',
          subtitle: '管理玩家人设身份、个人创作者资料以及 OpenAI 兼容模型方案'
        }
      },
      {
        path: 'chat',
        name: 'chat',
        component: ChatWorkbenchView,
        meta: {
          title: '对话工作台',
          subtitle: '三栏沉浸式流式对话、模型/人设热切换、动态世界书词条与上下文滑动窗口编排',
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
