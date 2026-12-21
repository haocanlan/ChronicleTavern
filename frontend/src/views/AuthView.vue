<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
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
const previewBranch = ref<'main' | 'alt'>('main')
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

const previewSlice = computed(() =>
  previewBranch.value === 'main'
    ? {
        turn: '第 6 / 12 轮',
        quote: '雨水顺着青铜摆锤滴落，守塔人停下擦拭动作，将一枚发黑的黄铜钥匙推到灯影边缘。',
        statText: '信赖 +12',
        statPositive: true,
        milestone: '里程碑解锁：心防松动'
      }
    : {
        turn: '第 6 / 12 轮 · 分支',
        quote: '“你在撒谎。”听见这话，守塔人熄灭了煤油灯，海雾瞬间吞没了旋梯上的最后一级台阶。',
        statText: '警戒 +18',
        statPositive: false,
        milestone: '新支线开启：暗梯对峙'
      }
)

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
  <div class="min-h-screen flex flex-col justify-between px-6 py-6 sm:px-10 atlas-canvas">
    <!-- Top Observatory Header -->
    <header
      class="max-w-[1120px] w-full mx-auto pb-4 border-b flex items-center justify-between"
      style="border-color: var(--tavern-border-subtle)"
    >
      <div class="flex items-center gap-3">
        <span
          class="w-9 h-9 rounded-full flex items-center justify-center shrink-0 border"
          style="
            border-color: var(--tavern-ember-border);
            background: var(--tavern-ember-soft);
          "
        >
          <svg
            viewBox="0 0 24 24"
            class="w-5 h-5"
            fill="none"
            stroke="currentColor"
            stroke-width="1.4"
            aria-hidden="true"
            style="color: var(--tavern-accent)"
          >
            <circle cx="12" cy="12" r="8.5" />
            <path d="M12 2v20M2 12h20" />
            <circle cx="12" cy="12" r="2.3" fill="var(--tavern-ember)" stroke="none" />
          </svg>
        </span>
        <div>
          <div
            class="atlas-display text-[17px] font-bold tracking-[0.04em] leading-tight"
            style="color: var(--tavern-accent)"
          >
            编年史酒馆
          </div>
          <div class="atlas-serif-italic text-[11px] leading-tight" style="color: var(--tavern-text-muted)">
            ChronicleTavern
          </div>
        </div>
      </div>

      <button
        type="button"
        class="inline-flex items-center gap-2 h-8 px-3.5 rounded-[6px] border text-xs font-medium cursor-pointer transition-colors hover:bg-[var(--tavern-bg-hover)]"
        style="
          background: var(--tavern-bg-elevated);
          border-color: var(--tavern-border);
          color: var(--tavern-text-secondary);
        "
        data-testid="auth-theme-toggle"
        @click="themeStore.toggleTheme()"
      >
        <el-icon :size="13" style="color: var(--tavern-accent)">
          <Sunny v-if="themeStore.theme === 'dark'" />
          <Moon v-else />
        </el-icon>
        <span>{{ themeStore.theme === 'dark' ? '古纸星图' : '深夜星图' }}</span>
      </button>
    </header>

    <!-- Main Observatory Split Stage -->
    <main class="max-w-[1120px] w-full mx-auto my-6 lg:my-10 grid grid-cols-1 lg:grid-cols-12 gap-8 lg:gap-14 items-center">
      <!-- Left Zone: Editorial Headline + Interactive Constellation Branch Slice -->
      <section class="lg:col-span-7 space-y-6 lg:space-y-7 flex flex-col">
        <div class="space-y-3">
          <h1
            class="atlas-display text-[28px] sm:text-[42px] lg:text-[44px] font-bold leading-[1.18] tracking-[-0.01em] m-0"
            style="color: var(--tavern-accent)"
          >
            一句话，<br />
            观测今夜的平行短剧。
          </h1>
          <p
            class="text-[14px] sm:text-[15px] leading-[1.68] m-0 max-w-[48ch]"
            style="color: var(--tavern-text-secondary)"
          >
            从单句脑洞生成可玩角色与世界观，在 8–15 轮小目标推进中体验轻量 RPG 数值与里程碑解锁，随时在星轨树上分叉重演平行结局。
          </p>
        </div>

        <!-- Interactive Celestial Story Plate Preview (Desktop sits here; Mobile renders below auth form so CTA stays above fold) -->
        <div
          class="hidden lg:block atlas-plate overflow-hidden"
          style="border-color: var(--tavern-border)"
          aria-label="短剧本星轨切片预览"
        >
          <!-- Coordinate Plate Top Bar -->
          <div
            class="px-5 py-3 border-b flex items-center justify-between gap-3"
            style="
              background: var(--tavern-bg-sidebar);
              border-color: var(--tavern-border-subtle);
            "
          >
            <div class="flex items-center gap-2.5 min-w-0">
              <span class="atlas-mag-dot w-2 h-2 is-active shrink-0" aria-hidden="true" />
              <span
                class="atlas-display text-[14px] font-bold truncate"
                style="color: var(--tavern-text-primary)"
              >
                雾港钟楼 · 午夜证词
              </span>
            </div>
            <span
              class="atlas-mono text-[11px] shrink-0"
              style="color: var(--tavern-accent)"
            >
              {{ previewSlice.turn }}
            </span>
          </div>

          <!-- Live Interactive Constellation Map Slice -->
          <div
            class="px-5 pt-4 pb-3 border-b"
            style="
              background: var(--tavern-bg-input);
              border-color: var(--tavern-border-subtle);
            "
          >
            <svg viewBox="0 0 520 96" class="w-full h-[84px] block" aria-hidden="true">
              <line x1="0" y1="48" x2="520" y2="48" stroke="var(--tavern-border-subtle)" stroke-dasharray="3 4" />
              <line x1="170" y1="0" x2="170" y2="96" stroke="var(--tavern-border-subtle)" stroke-dasharray="3 4" />
              <line x1="350" y1="0" x2="350" y2="96" stroke="var(--tavern-border-subtle)" stroke-dasharray="3 4" />

              <!-- Main timeline path -->
              <polyline
                points="48,54 142,42 248,32 356,38 470,24"
                fill="none"
                :stroke="previewBranch === 'main' ? 'var(--tavern-accent)' : 'var(--tavern-text-muted)'"
                :stroke-width="previewBranch === 'main' ? 1.8 : 1.1"
                :opacity="previewBranch === 'main' ? 1 : 0.45"
              />
              <!-- Alternate timeline path -->
              <polyline
                points="248,32 348,72 466,70"
                fill="none"
                :stroke="previewBranch === 'alt' ? 'var(--tavern-accent)' : 'var(--tavern-text-muted)'"
                :stroke-width="previewBranch === 'alt' ? 1.8 : 1.1"
                stroke-dasharray="4 3"
                :opacity="previewBranch === 'alt' ? 1 : 0.5"
              />

              <!-- Star Nodes -->
              <circle cx="48" cy="54" r="3.5" fill="var(--tavern-accent)" />
              <circle cx="142" cy="42" r="4.5" fill="var(--tavern-accent)" />
              <circle cx="248" cy="32" r="5.5" fill="var(--tavern-text-primary)" stroke="var(--tavern-accent)" stroke-width="1.5" />
              <circle cx="356" cy="38" r="4" :fill="previewBranch === 'main' ? 'var(--tavern-accent)' : 'var(--tavern-text-muted)'" />
              <circle cx="348" cy="72" r="4" :fill="previewBranch === 'alt' ? 'var(--tavern-accent)' : 'var(--tavern-text-muted)'" />

              <!-- Active Focus Reticle -->
              <g :transform="previewBranch === 'main' ? 'translate(470, 24)' : 'translate(466, 70)'">
                <circle cx="0" cy="0" r="12" fill="none" stroke="var(--tavern-ember)" stroke-width="1.2" opacity="0.8" />
                <line x1="-16" y1="0" x2="-8" y2="0" stroke="var(--tavern-ember)" stroke-width="1.2" />
                <line x1="8" y1="0" x2="16" y2="0" stroke="var(--tavern-ember)" stroke-width="1.2" />
                <line x1="0" y1="-16" x2="0" y2="-8" stroke="var(--tavern-ember)" stroke-width="1.2" />
                <line x1="0" y1="8" x2="0" y2="16" stroke="var(--tavern-ember)" stroke-width="1.2" />
                <circle cx="0" cy="0" r="4.5" fill="var(--tavern-ember)" />
              </g>

              <circle
                :cx="previewBranch === 'main' ? 466 : 470"
                :cy="previewBranch === 'main' ? 70 : 24"
                r="3.5"
                fill="var(--tavern-text-muted)"
              />
            </svg>
          </div>

          <!-- Session Goal + Story Line + Branch Switcher -->
          <div class="p-5 space-y-4">
            <div
              class="rounded-[6px] px-3.5 py-2.5 border text-xs leading-relaxed"
              style="
                background: var(--tavern-bg-input);
                border-color: var(--tavern-border-subtle);
                color: var(--tavern-text-secondary);
              "
            >
              <span class="font-semibold" style="color: var(--tavern-accent)">本局小目标：</span>
              在午夜钟声敲响前，从沉默的守塔人手中拿到真实航海日志。
            </div>

            <div class="space-y-2.5">
              <p class="text-[13.5px] leading-[1.72] m-0" style="color: var(--tavern-text-primary)">
                「{{ previewSlice.quote }}」
              </p>
              <div class="flex items-center gap-2.5 flex-wrap text-[11.5px] atlas-mono">
                <span
                  class="px-2 py-0.5 rounded-[4px] font-medium"
                  :class="previewSlice.statPositive ? 'rpg-badge-pos' : 'rpg-badge-neg'"
                >
                  {{ previewSlice.statText }}
                </span>
                <span class="px-2 py-0.5 rounded-[4px] rpg-badge-milestone">
                  {{ previewSlice.milestone }}
                </span>
              </div>
            </div>

            <!-- Interactive Branch Toggle -->
            <div
              class="pt-3 border-t flex items-center justify-between gap-2 flex-wrap"
              style="border-color: var(--tavern-border-subtle)"
            >
              <div class="flex items-center gap-2 flex-wrap">
                <button
                  type="button"
                  class="px-3 py-1 rounded-[4px] text-[11.5px] font-medium border cursor-pointer transition-colors"
                  :style="
                    previewBranch === 'main'
                      ? {
                          background: 'var(--tavern-accent-soft)',
                          color: 'var(--tavern-accent)',
                          borderColor: 'var(--tavern-accent-border)'
                        }
                      : {
                          background: 'transparent',
                          color: 'var(--tavern-text-muted)',
                          borderColor: 'var(--tavern-border-subtle)'
                        }
                  "
                  @click="previewBranch = 'main'"
                >
                  主线 · 温和试探
                </button>
                <button
                  type="button"
                  class="px-3 py-1 rounded-[4px] text-[11.5px] font-medium border cursor-pointer transition-colors"
                  :style="
                    previewBranch === 'alt'
                      ? {
                          background: 'var(--tavern-ember-soft)',
                          color: 'var(--tavern-accent)',
                          borderColor: 'var(--tavern-ember-border)'
                        }
                      : {
                          background: 'transparent',
                          color: 'var(--tavern-text-muted)',
                          borderColor: 'var(--tavern-border-subtle)'
                        }
                  "
                  @click="previewBranch = 'alt'"
                >
                  分支 · 直接拆穿谎言
                </button>
              </div>
              <span class="atlas-mono text-[11px]" style="color: var(--tavern-text-muted)">
                点击切换星轨预览
              </span>
            </div>
          </div>
        </div>
      </section>

      <!-- Right Zone: Star Atlas Auth Plate -->
      <section class="lg:col-span-5">
        <div
          class="atlas-plate p-6 sm:p-8 max-w-[440px] mx-auto lg:ml-auto lg:mr-0"
          style="border-color: var(--tavern-border); box-shadow: var(--tavern-shadow-sm)"
        >
          <!-- Segmented Auth Mode Switch -->
          <div
            class="grid grid-cols-2 p-1 rounded-[6px] mb-7 border"
            style="background: var(--tavern-bg-input); border-color: var(--tavern-border-subtle)"
            role="tablist"
          >
            <button
              type="button"
              role="tab"
              :aria-selected="activeMode === 'login'"
              class="py-2 rounded-[4px] text-[13.5px] font-semibold border cursor-pointer transition-colors"
              :style="
                activeMode === 'login'
                  ? {
                      background: 'var(--tavern-accent-soft)',
                      borderColor: 'var(--tavern-accent-border)',
                      color: 'var(--tavern-accent)'
                    }
                  : {
                      background: 'transparent',
                      borderColor: 'transparent',
                      color: 'var(--tavern-text-muted)'
                    }
              "
              data-testid="auth-tab-login"
              @click="activeMode = 'login'"
            >
              登录
            </button>
            <button
              type="button"
              role="tab"
              :aria-selected="activeMode === 'register'"
              class="py-2 rounded-[4px] text-[13.5px] font-semibold border cursor-pointer transition-colors"
              :style="
                activeMode === 'register'
                  ? {
                      background: 'var(--tavern-accent-soft)',
                      borderColor: 'var(--tavern-accent-border)',
                      color: 'var(--tavern-accent)'
                    }
                  : {
                      background: 'transparent',
                      borderColor: 'transparent',
                      color: 'var(--tavern-text-muted)'
                    }
              "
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

      <!-- Mobile Story Plate Preview (below auth form so primary action stays wholly above fold) -->
      <section class="lg:hidden">
        <div
          class="atlas-plate overflow-hidden"
          style="border-color: var(--tavern-border)"
          aria-label="短剧本星轨切片预览"
        >
          <div
            class="px-4 py-2.5 border-b flex items-center justify-between gap-2"
            style="
              background: var(--tavern-bg-sidebar);
              border-color: var(--tavern-border-subtle);
            "
          >
            <div class="flex items-center gap-2 min-w-0">
              <span class="atlas-mag-dot w-2 h-2 is-active shrink-0" aria-hidden="true" />
              <span class="atlas-display text-[13.5px] font-bold truncate" style="color: var(--tavern-text-primary)">
                雾港钟楼 · 午夜证词
              </span>
            </div>
            <span class="atlas-mono text-[11px] shrink-0" style="color: var(--tavern-accent)">
              {{ previewSlice.turn }}
            </span>
          </div>
          <div class="p-4 space-y-3">
            <p class="text-[13px] leading-[1.68] m-0" style="color: var(--tavern-text-primary)">
              「{{ previewSlice.quote }}」
            </p>
            <div class="flex items-center gap-2 flex-wrap text-[11px] atlas-mono">
              <span class="px-2 py-0.5 rounded-[4px] font-medium" :class="previewSlice.statPositive ? 'rpg-badge-pos' : 'rpg-badge-neg'">
                {{ previewSlice.statText }}
              </span>
              <span class="px-2 py-0.5 rounded-[4px] rpg-badge-milestone">
                {{ previewSlice.milestone }}
              </span>
            </div>
          </div>
        </div>
      </section>
    </main>

    <footer
      class="max-w-[1120px] w-full mx-auto pt-4 border-t flex flex-col sm:flex-row items-center justify-between gap-1.5 text-xs"
      style="border-color: var(--tavern-border-subtle); color: var(--tavern-text-muted)"
    >
      <span>ChronicleTavern · 编年史酒馆</span>
      <span class="atlas-mono text-[11px]">5–15 MIN INTERACTIVE SHORT SCRIPTS</span>
    </footer>
  </div>
</template>
