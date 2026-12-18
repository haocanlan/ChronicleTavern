import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import TavernShell from '@/components/TavernShell.vue'
import AuthView from '@/views/AuthView.vue'
import SettingsView from '@/views/SettingsView.vue'
import SectionPlaceholderView from '@/views/SectionPlaceholderView.vue'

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
    redirect: '/plaza',
    children: [
      {
        path: 'plaza',
        name: 'plaza',
        component: SectionPlaceholderView,
        meta: {
          title: '公开广场',
          subtitle: '发现社区共享的精品角色卡与世界书，一键安全深拷贝克隆开玩',
          badge: '即将于后续里程碑开放完整检索与克隆',
          icon: 'Compass',
          highlights: [
            '按题材标签、关键词与克隆热度浏览公开角色卡与世界书',
            '克隆前完整预览角色简介、开场白与 RPG 数值规则概览',
            '事务级深拷贝克隆至个人库，彻底隔离原作者数据与 API Key'
          ]
        }
      },
      {
        path: 'characters',
        name: 'characters',
        component: SectionPlaceholderView,
        meta: {
          title: '我的角色库',
          subtitle: '管理原创与克隆的角色卡、情绪差分立绘、RPG 属性规则与 V2 PNG 隐写导入导出',
          badge: '即将于角色卡里程碑开放',
          icon: 'UserFilled',
          highlights: [
            '兼容 SillyTavern V2 PNG 隐写图片与 JSON 角色卡双向导入导出',
            '内置「恋爱养成」「跑团冒险」等 RPG 属性与触发规则模板',
            '支持为角色配置情绪差分立绘与默认绑定世界书'
          ]
        }
      },
      {
        path: 'worldbooks',
        name: 'worldbooks',
        component: SectionPlaceholderView,
        meta: {
          title: '世界书管理',
          subtitle: '模块化维护常驻世界总纲与关键词动态触发词条，按优先级注入剧情上下文',
          badge: '即将于世界书里程碑开放',
          icon: 'Reading',
          highlights: [
            '支持 CONSTANT 常驻生效与 KEYWORD 关键词动态触发词条',
            '按优先级排序与独立启用开关，精细控制上下文 Token 预算',
            '支持绑定为角色默认世界书或上架公开广场共享'
          ]
        }
      },
      {
        path: 'workshop',
        name: 'workshop',
        component: SectionPlaceholderView,
        meta: {
          title: '灵感工坊',
          subtitle: '输入题材标签与一句脑洞，一键联合生成角色卡、RPG 规则与世界书草稿',
          badge: '即将于 AI 灵感工坊里程碑开放',
          icon: 'MagicStick',
          highlights: [
            '一句话脑洞联合生成完整角色卡 + RPG 初始属性与触发规则 + 世界书词条',
            '支持在草稿表单中对单个字段发起局部 AI 润色或重写',
            '确认无误后一键入库为正式角色卡与关联世界书'
          ]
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
        component: SectionPlaceholderView,
        meta: {
          title: '对话工作台',
          subtitle: '三栏沉浸式流式对话工作台、RPG 实时数值面板与 Vue Flow 平行宇宙剧情树',
          badge: '即将于对话与剧情树里程碑开放',
          icon: 'ChatDotRound',
          highlights: [
            '单次 SSE 流式输出实时驱动 RPG 数值、状态标签与物品栏变动',
            '满足条件自动解锁里程碑并向后续剧情动态注入隐藏人设',
            '可视化平行宇宙剧情图支持点击任意历史节点时空跳转与分叉'
          ]
        }
      }
    ]
  },
  {
    path: '/:pathMatch(.*)*',
    redirect: '/plaza'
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
      return { path: '/plaza' }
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

export default router
