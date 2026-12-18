<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { Sunny, Moon, User, Lock, EditPen } from '@element-plus/icons-vue'
import { useAuthStore } from '@/stores/auth'
import { useThemeStore } from '@/stores/theme'

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()
const themeStore = useThemeStore()

const activeMode = ref<'login' | 'register'>('login')
const submitting = ref(false)
const loginFormRef = ref<FormInstance>()
const registerFormRef = ref<FormInstance>()

const loginForm = reactive({
  username: '',
  password: ''
})

const registerForm = reactive({
  username: '',
  nickname: '',
  password: '',
  confirmPassword: ''
})

const loginRules: FormRules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }]
}

const registerRules: FormRules = {
  username: [
    { required: true, message: '请输入用户名', trigger: 'blur' },
    { min: 3, max: 32, message: '用户名长度需在 3 到 32 个字符之间', trigger: 'blur' },
    { pattern: /^[a-zA-Z0-9_-]+$/, message: '仅支持字母、数字、下划线和连字符', trigger: 'blur' }
  ],
  nickname: [{ max: 64, message: '昵称最长 64 个字符', trigger: 'blur' }],
  password: [
    { required: true, message: '请输入密码', trigger: 'blur' },
    { min: 6, max: 64, message: '密码长度需在 6 到 64 个字符之间', trigger: 'blur' }
  ],
  confirmPassword: [
    { required: true, message: '请再次输入密码', trigger: 'blur' },
    {
      validator: (_rule, value, callback) => {
        if (value !== registerForm.password) {
          callback(new Error('两次输入的密码不一致'))
        } else {
          callback()
        }
      },
      trigger: 'blur'
    }
  ]
}

function redirectAfterAuth() {
  const redirect =
    typeof route.query.redirect === 'string' && route.query.redirect
      ? route.query.redirect
      : '/characters'
  router.replace(redirect)
}

async function handleLogin() {
  if (!loginFormRef.value) return
  const valid = await loginFormRef.value.validate().catch(() => false)
  if (!valid) return

  submitting.value = true
  try {
    await authStore.login({
      username: loginForm.username.trim(),
      password: loginForm.password
    })
    ElMessage.success('欢迎回到编年史酒馆')
    redirectAfterAuth()
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '登录失败')
  } finally {
    submitting.value = false
  }
}

async function handleRegister() {
  if (!registerFormRef.value) return
  const valid = await registerFormRef.value.validate().catch(() => false)
  if (!valid) return

  submitting.value = true
  try {
    await authStore.register({
      username: registerForm.username.trim(),
      password: registerForm.password,
      nickname: registerForm.nickname.trim() || undefined
    })
    ElMessage.success('旅人档案已建立，欢迎光临酒馆')
    redirectAfterAuth()
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '注册失败')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="min-h-screen flex flex-col justify-between px-4 py-6 sm:px-8">
    <!-- Top bar with theme switcher -->
    <div class="max-w-5xl w-full mx-auto flex items-center justify-between">
      <div class="flex items-center gap-3">
        <div
          class="w-10 h-10 rounded-xl flex items-center justify-center tavern-amber-glow"
          style="background: linear-gradient(135deg, #d99b38 0%, #8f4f1d 100%); color: #1a120a"
        >
          <svg viewBox="0 0 24 24" class="w-5 h-5" fill="currentColor" aria-hidden="true">
            <path
              d="M12 2L14.5 7H17a1 1 0 0 1 1 1v2h-1.2l-.6 8.2A2.8 2.8 0 0 1 13.4 21h-2.8a2.8 2.8 0 0 1-2.8-2.8L7.2 10H6V8a1 1 0 0 1 1-1h2.5L12 2zm0 7a2.5 2.5 0 1 0 0 5 2.5 2.5 0 0 0 0-5z"
            />
          </svg>
        </div>
        <div>
          <div class="text-base font-bold" style="color: var(--tavern-text-primary)">编年史酒馆</div>
          <div class="text-[11px] uppercase tracking-widest" style="color: var(--tavern-accent-bright)">
            ChronicleTavern
          </div>
        </div>
      </div>

      <el-button round @click="themeStore.toggleTheme()">
        <el-icon class="mr-1.5">
          <Sunny v-if="themeStore.theme === 'dark'" />
          <Moon v-else />
        </el-icon>
        {{ themeStore.theme === 'dark' ? '浅色羊皮纸' : '暗黑酒馆' }}
      </el-button>
    </div>

    <!-- Center Glass Card -->
    <div class="max-w-5xl w-full mx-auto my-8 grid grid-cols-1 lg:grid-cols-12 gap-8 items-center">
      <!-- Atmospheric Intro -->
      <div class="lg:col-span-6 space-y-5">
        <span class="inline-flex items-center px-3 py-1 rounded-full text-xs font-semibold tavern-badge-gold">
          沉浸式 AI 角色扮演 · RPG 平行宇宙
        </span>
        <h1 class="text-3xl sm:text-4xl font-bold leading-tight m-0" style="color: var(--tavern-text-primary)">
          推开酒馆木门，<br />
          开启属于你的多线编年史
        </h1>
        <p class="text-sm sm:text-base leading-relaxed m-0" style="color: var(--tavern-text-secondary)">
          在编年史酒馆中创建专属玩家人设、管理私人角色库与世界书、体验实时 RPG 数值驱动与平行宇宙剧情树回档。
        </p>
      </div>

      <!-- Auth Form Panel -->
      <div class="lg:col-span-6">
        <div class="tavern-glass rounded-2xl p-6 sm:p-8">
          <div class="flex rounded-xl p-1 mb-6" style="background: var(--tavern-accent-soft)">
            <button
              type="button"
              class="flex-1 py-2.5 text-sm font-semibold rounded-lg border-0 cursor-pointer transition-all"
              :style="
                activeMode === 'login'
                  ? { background: 'var(--tavern-accent)', color: '#16100a' }
                  : { background: 'transparent', color: 'var(--tavern-text-secondary)' }
              "
              @click="activeMode = 'login'"
            >
              登录酒馆
            </button>
            <button
              type="button"
              class="flex-1 py-2.5 text-sm font-semibold rounded-lg border-0 cursor-pointer transition-all"
              :style="
                activeMode === 'register'
                  ? { background: 'var(--tavern-accent)', color: '#16100a' }
                  : { background: 'transparent', color: 'var(--tavern-text-secondary)' }
              "
              @click="activeMode = 'register'"
            >
              注册新旅人
            </button>
          </div>

          <!-- Login Form -->
          <el-form
            v-if="activeMode === 'login'"
            ref="loginFormRef"
            :model="loginForm"
            :rules="loginRules"
            label-position="top"
            @submit.prevent="handleLogin"
          >
            <el-form-item label="用户名" prop="username">
              <el-input
                v-model="loginForm.username"
                size="large"
                placeholder="请输入用户名"
                :prefix-icon="User"
                autocomplete="username"
              />
            </el-form-item>
            <el-form-item label="密码" prop="password">
              <el-input
                v-model="loginForm.password"
                size="large"
                type="password"
                show-password
                placeholder="请输入密码"
                :prefix-icon="Lock"
                autocomplete="current-password"
                @keyup.enter="handleLogin"
              />
            </el-form-item>
            <el-button
              type="primary"
              size="large"
              class="w-full mt-2"
              :loading="submitting"
              native-type="submit"
            >
              进入编年史酒馆
            </el-button>
          </el-form>

          <!-- Register Form -->
          <el-form
            v-else
            ref="registerFormRef"
            :model="registerForm"
            :rules="registerRules"
            label-position="top"
            @submit.prevent="handleRegister"
          >
            <el-form-item label="用户名" prop="username">
              <el-input
                v-model="registerForm.username"
                size="large"
                placeholder="3~32 位字母、数字、下划线或连字符"
                :prefix-icon="User"
                autocomplete="username"
              />
            </el-form-item>
            <el-form-item label="昵称（可选）" prop="nickname">
              <el-input
                v-model="registerForm.nickname"
                size="large"
                placeholder="在酒馆展示的创作者昵称"
                :prefix-icon="EditPen"
              />
            </el-form-item>
            <el-form-item label="密码" prop="password">
              <el-input
                v-model="registerForm.password"
                size="large"
                type="password"
                show-password
                placeholder="至少 6 位密码"
                :prefix-icon="Lock"
                autocomplete="new-password"
              />
            </el-form-item>
            <el-form-item label="确认密码" prop="confirmPassword">
              <el-input
                v-model="registerForm.confirmPassword"
                size="large"
                type="password"
                show-password
                placeholder="再次输入密码"
                :prefix-icon="Lock"
                autocomplete="new-password"
                @keyup.enter="handleRegister"
              />
            </el-form-item>
            <el-button
              type="primary"
              size="large"
              class="w-full mt-2"
              :loading="submitting"
              native-type="submit"
            >
              创建账号并入座
            </el-button>
          </el-form>
        </div>
      </div>
    </div>

    <div class="text-center text-xs" style="color: var(--tavern-text-muted)">
      ChronicleTavern · 编年史酒馆 · 本地安全多用户 AI RPG 平台
    </div>
  </div>
</template>
