<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { EditPen, Lock, Moon, Sunny, User } from '@element-plus/icons-vue'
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
  <div
    class="min-h-screen flex flex-col justify-between px-6 py-6 sm:px-10"
    style="background: var(--tavern-bg-base)"
  >
    <!-- Minimal Theater Top Bar -->
    <header class="max-w-[1040px] w-full mx-auto flex items-center justify-between">
      <div class="flex items-center gap-2.5">
        <span
          class="w-8 h-8 rounded-lg flex items-center justify-center shrink-0"
          style="background: var(--tavern-accent-soft); color: var(--tavern-accent)"
        >
          <svg viewBox="0 0 24 24" class="w-4 h-4" fill="currentColor" aria-hidden="true">
            <path
              d="M12 2L14.5 7H17a1 1 0 0 1 1 1v2h-1.2l-.6 8.2A2.8 2.8 0 0 1 13.4 21h-2.8a2.8 2.8 0 0 1-2.8-2.8L7.2 10H6V8a1 1 0 0 1 1-1h2.5L12 2zm0 7a2.5 2.5 0 1 0 0 5 2.5 2.5 0 0 0 0-5z"
            />
          </svg>
        </span>
        <span
          class="text-[15px] font-semibold tracking-[-0.015em]"
          style="color: var(--tavern-text-primary)"
        >
          编年史酒馆
        </span>
      </div>

      <button
        type="button"
        class="inline-flex items-center gap-1.5 h-8 px-3 rounded-full border text-xs font-medium cursor-pointer transition-colors hover:bg-[var(--tavern-bg-hover)]"
        style="
          background: var(--tavern-bg-elevated);
          border-color: var(--tavern-border-subtle);
          color: var(--tavern-text-secondary);
        "
        data-testid="auth-theme-toggle"
        @click="themeStore.toggleTheme()"
      >
        <el-icon :size="13">
          <Sunny v-if="themeStore.theme === 'dark'" />
          <Moon v-else />
        </el-icon>
        <span>{{ themeStore.theme === 'dark' ? '日间纸韵' : '夜间剧场' }}</span>
      </button>
    </header>

    <!-- Symmetric Two-Zone Theater Stage -->
    <main class="max-w-[1040px] w-full mx-auto my-10 grid grid-cols-1 lg:grid-cols-12 gap-12 lg:gap-14 items-center">
      <!-- Left Zone: Brand Manifesto + Authentic Short-Script Goal & Branch Slice Preview -->
      <section class="lg:col-span-6 space-y-8">
        <div class="space-y-4">
          <h1
            class="text-[34px] sm:text-[42px] font-semibold leading-[1.12] tracking-[-0.03em] m-0"
            style="color: var(--tavern-text-primary)"
          >
            一句话，<br />
            开启今夜的短剧本。
          </h1>
          <p
            class="text-[15px] leading-[1.68] m-0 max-w-[44ch]"
            style="color: var(--tavern-text-secondary)"
          >
            从单句脑洞生成可玩角色与世界观，在 8–15 轮小目标推进中体验轻量 RPG 成长，随时分叉重演平行结局。
          </p>
        </div>

        <!-- Authentic Short-Script & Branch Slice Proof Card -->
        <div
          class="rounded-2xl p-5 border space-y-4"
          style="background: var(--tavern-bg-elevated); border-color: var(--tavern-border-subtle)"
          aria-label="短剧本切片预览"
        >
          <div class="flex items-center justify-between gap-3">
            <div class="flex items-center gap-2 min-w-0">
              <span
                class="w-2 h-2 rounded-full shrink-0"
                style="background: var(--tavern-accent)"
              />
              <span
                class="text-xs font-semibold truncate"
                style="color: var(--tavern-text-primary)"
              >
                雾港钟楼 · 午夜证词
              </span>
            </div>
            <span
              class="text-[11px] tabular-nums shrink-0"
              style="color: var(--tavern-text-muted)"
            >
              第 6 / 12 轮
            </span>
          </div>

          <div
            class="rounded-xl px-3.5 py-2.5 text-xs leading-relaxed"
            style="background: var(--tavern-bg-pill); color: var(--tavern-text-secondary)"
          >
            <span class="font-medium" style="color: var(--tavern-accent)">本局小目标：</span>
            在午夜钟声敲响前，从沉默的守塔人手中拿到真实航海日志。
          </div>

          <div class="space-y-2.5 text-[13px] leading-[1.68]">
            <p class="m-0" style="color: var(--tavern-text-primary)">
              「雨水顺着青铜摆锤滴落，守塔人停下擦拭动作，将一枚发黑的黄铜钥匙推到灯影边缘。」
            </p>
            <div class="flex items-center gap-3 text-[11px] tabular-nums">
              <span class="font-medium" style="color: var(--tavern-positive)">信赖 +12</span>
              <span style="color: var(--tavern-border-strong)">·</span>
              <span style="color: var(--tavern-accent)">里程碑解锁：心防松动</span>
            </div>
          </div>

          <!-- Parallel Branch Slice Footer -->
          <div
            class="pt-3 border-t flex items-center justify-between gap-2 flex-wrap"
            style="border-color: var(--tavern-border-subtle)"
          >
            <div class="flex items-center gap-1.5 flex-wrap">
              <span
                class="px-2.5 py-1 rounded-full text-[11px] font-medium"
                style="
                  background: var(--tavern-accent-soft);
                  color: var(--tavern-accent);
                  border: 1px solid var(--tavern-accent-border);
                "
              >
                主线 · 温和试探
              </span>
              <span
                class="px-2.5 py-1 rounded-full text-[11px]"
                style="
                  background: var(--tavern-bg-pill);
                  color: var(--tavern-text-muted);
                "
              >
                分支 · 直接拆穿谎言
              </span>
            </div>
            <span class="text-[11px] tabular-nums" style="color: var(--tavern-text-muted)">
              2 条平行时间线
            </span>
          </div>
        </div>
      </section>

      <!-- Right Zone: Borderless Solid Card + Apple Segmented Slider + Filled Inputs -->
      <section class="lg:col-span-6 lg:pl-4">
        <div
          class="rounded-[20px] p-7 sm:p-8 border max-w-[440px] mx-auto lg:ml-auto lg:mr-0"
          style="background: var(--tavern-bg-elevated); border-color: var(--tavern-border-subtle)"
        >
          <!-- Apple Segmented Slider -->
          <div
            class="relative grid grid-cols-2 p-1 rounded-xl mb-7"
            style="background: var(--tavern-bg-input); border: 1px solid var(--tavern-border-subtle)"
            role="tablist"
          >
            <div
              class="absolute top-1 bottom-1 w-[calc(50%-4px)] rounded-lg transition-transform duration-200"
              :style="{
                transform: activeMode === 'login' ? 'translateX(0)' : 'translateX(100%)',
                background: 'var(--tavern-bg-hover)',
                boxShadow: '0 1px 3px rgba(0, 0, 0, 0.2)',
                transitionTimingFunction: 'var(--tavern-ease)'
              }"
              aria-hidden="true"
            />
            <button
              type="button"
              role="tab"
              :aria-selected="activeMode === 'login'"
              class="relative z-10 py-2 text-[13.5px] font-semibold border-0 bg-transparent cursor-pointer transition-colors"
              :style="{
                color:
                  activeMode === 'login'
                    ? 'var(--tavern-text-primary)'
                    : 'var(--tavern-text-muted)'
              }"
              data-testid="auth-tab-login"
              @click="activeMode = 'login'"
            >
              登录
            </button>
            <button
              type="button"
              role="tab"
              :aria-selected="activeMode === 'register'"
              class="relative z-10 py-2 text-[13.5px] font-semibold border-0 bg-transparent cursor-pointer transition-colors"
              :style="{
                color:
                  activeMode === 'register'
                    ? 'var(--tavern-text-primary)'
                    : 'var(--tavern-text-muted)'
              }"
              data-testid="auth-tab-register"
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
                placeholder="输入你的用户名"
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
                placeholder="输入登录密码"
                :prefix-icon="Lock"
                autocomplete="current-password"
                @keyup.enter="handleLogin"
              />
            </el-form-item>
            <el-button
              type="primary"
              size="large"
              class="w-full mt-3"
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
                placeholder="3–32 位字母、数字、下划线或连字符"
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
              class="w-full mt-3"
              :loading="submitting"
              native-type="submit"
            >
              创建账号并入座
            </el-button>
          </el-form>
        </div>
      </section>
    </main>

    <footer class="max-w-[1040px] w-full mx-auto text-center text-xs" style="color: var(--tavern-text-muted)">
      ChronicleTavern · 编年史酒馆
    </footer>
  </div>
</template>
