<script setup lang="ts">
import { onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import {
  Plus,
  Edit,
  Delete,
  Star,
  StarFilled,
  User,
  Cpu,
  Avatar
} from '@element-plus/icons-vue'
import AvatarUploader from '@/components/AvatarUploader.vue'
import { useAuthStore } from '@/stores/auth'
import {
  createPersonaApi,
  deletePersonaApi,
  listPersonasApi,
  setDefaultPersonaApi,
  updatePersonaApi
} from '@/api/persona'
import { resolveMediaUrl } from '@/api/http'
import type { Persona } from '@/types/api'

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()

type SettingsTab = 'personas' | 'profile' | 'models'
const activeTab = ref<SettingsTab>('personas')

function syncTabFromQuery() {
  const q = route.query.tab
  if (q === 'profile' || q === 'models' || q === 'personas') {
    activeTab.value = q
  }
}

watch(() => route.query.tab, syncTabFromQuery, { immediate: true })

function switchTab(tab: SettingsTab) {
  activeTab.value = tab
  router.replace({ path: '/settings', query: { tab } })
}

// ---------------- Profile State ----------------
const profileFormRef = ref<FormInstance>()
const profileSaving = ref(false)
const profileForm = reactive({
  nickname: '',
  avatarUrl: null as string | null
})

const profileRules: FormRules = {
  nickname: [
    { required: true, message: '昵称不能为空', trigger: 'blur' },
    { min: 1, max: 64, message: '昵称长度需在 1 到 64 个字符之间', trigger: 'blur' }
  ]
}

function formatDateOnly(value: string | null | undefined): string {
  if (!value) return '-'
  return value.slice(0, 10)
}

function hydrateProfileForm() {
  profileForm.nickname = authStore.user?.nickname || ''
  profileForm.avatarUrl = authStore.user?.avatarUrl || null
}

watch(() => authStore.user, hydrateProfileForm, { immediate: true })

async function saveProfile() {
  if (!profileFormRef.value) return
  const valid = await profileFormRef.value.validate().catch(() => false)
  if (!valid) return

  profileSaving.value = true
  try {
    await authStore.updateProfile({
      nickname: profileForm.nickname.trim(),
      avatarUrl: profileForm.avatarUrl
    })
    ElMessage.success('个人资料已保存')
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '保存个人资料失败')
  } finally {
    profileSaving.value = false
  }
}

// ---------------- Persona State ----------------
const personas = ref<Persona[]>([])
const personasLoading = ref(false)
const dialogVisible = ref(false)
const dialogSaving = ref(false)
const editingPersonaId = ref<number | null>(null)
const personaFormRef = ref<FormInstance>()

const personaForm = reactive({
  name: '',
  description: '',
  avatarUrl: null as string | null,
  isDefault: false
})

const personaRules: FormRules = {
  name: [
    { required: true, message: '请输入玩家人设名称', trigger: 'blur' },
    { max: 64, message: '人设名称最长 64 个字符', trigger: 'blur' }
  ],
  description: [{ max: 2000, message: '身份简介最长 2000 个字符', trigger: 'blur' }]
}

async function fetchPersonas() {
  personasLoading.value = true
  try {
    personas.value = await listPersonasApi()
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '加载玩家人设失败')
  } finally {
    personasLoading.value = false
  }
}

function openCreatePersona() {
  editingPersonaId.value = null
  personaForm.name = ''
  personaForm.description = ''
  personaForm.avatarUrl = null
  personaForm.isDefault = personas.value.length === 0
  dialogVisible.value = true
}

function openEditPersona(item: Persona) {
  editingPersonaId.value = item.id
  personaForm.name = item.name
  personaForm.description = item.description || ''
  personaForm.avatarUrl = item.avatarUrl
  personaForm.isDefault = item.isDefault
  dialogVisible.value = true
}

async function submitPersona() {
  if (!personaFormRef.value) return
  const valid = await personaFormRef.value.validate().catch(() => false)
  if (!valid) return

  dialogSaving.value = true
  try {
    const payload = {
      name: personaForm.name.trim(),
      description: personaForm.description.trim() || null,
      avatarUrl: personaForm.avatarUrl,
      isDefault: personaForm.isDefault
    }
    if (editingPersonaId.value === null) {
      await createPersonaApi(payload)
      ElMessage.success('玩家人设已创建')
    } else {
      await updatePersonaApi(editingPersonaId.value, payload)
      ElMessage.success('玩家人设已更新')
    }
    dialogVisible.value = false
    await fetchPersonas()
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '保存人设失败')
  } finally {
    dialogSaving.value = false
  }
}

async function handleSetDefault(item: Persona) {
  if (item.isDefault) return
  try {
    await setDefaultPersonaApi(item.id)
    ElMessage.success(`已将「${item.name}」设为默认玩家人设`)
    await fetchPersonas()
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '设置默认人设失败')
  }
}

async function handleDeletePersona(item: Persona) {
  try {
    await ElMessageBox.confirm(
      `确定删除玩家人设「${item.name}」吗？删除后无法恢复。`,
      '删除确认',
      {
        confirmButtonText: '确认删除',
        cancelButtonText: '取消',
        type: 'warning'
      }
    )
    await deletePersonaApi(item.id)
    ElMessage.success('玩家人设已删除')
    await fetchPersonas()
  } catch (err) {
    if (err !== 'cancel' && err !== 'close') {
      ElMessage.error(err instanceof Error ? err.message : '删除人设失败')
    }
  }
}

onMounted(() => {
  fetchPersonas()
})
</script>

<template>
  <div class="space-y-6">
    <!-- Segmented Tab Header -->
    <div class="tavern-glass rounded-2xl p-2 inline-flex flex-wrap gap-1.5">
      <button
        type="button"
        class="px-4 py-2.5 rounded-xl text-sm font-semibold border-0 cursor-pointer flex items-center gap-2 transition-all"
        :style="
          activeTab === 'personas'
            ? { background: 'var(--tavern-accent)', color: '#16100a' }
            : { background: 'transparent', color: 'var(--tavern-text-secondary)' }
        "
        @click="switchTab('personas')"
      >
        <el-icon><Avatar /></el-icon>
        玩家人设 ({{ personas.length }})
      </button>

      <button
        type="button"
        class="px-4 py-2.5 rounded-xl text-sm font-semibold border-0 cursor-pointer flex items-center gap-2 transition-all"
        :style="
          activeTab === 'profile'
            ? { background: 'var(--tavern-accent)', color: '#16100a' }
            : { background: 'transparent', color: 'var(--tavern-text-secondary)' }
        "
        @click="switchTab('profile')"
      >
        <el-icon><User /></el-icon>
        个人资料
      </button>

      <button
        type="button"
        class="px-4 py-2.5 rounded-xl text-sm font-semibold border-0 cursor-pointer flex items-center gap-2 transition-all"
        :style="
          activeTab === 'models'
            ? { background: 'var(--tavern-accent)', color: '#16100a' }
            : { background: 'transparent', color: 'var(--tavern-text-secondary)' }
        "
        @click="switchTab('models')"
      >
        <el-icon><Cpu /></el-icon>
        模型配置
      </button>
    </div>

    <!-- TAB 1: Player Personas CRUD -->
    <section v-if="activeTab === 'personas'" class="space-y-5">
      <div class="tavern-glass rounded-2xl p-5 flex flex-col sm:flex-row sm:items-center justify-between gap-4">
        <div>
          <h2 class="text-lg font-bold m-0" style="color: var(--tavern-text-primary)">
            我的玩家人设库
          </h2>
          <p class="text-sm m-0 mt-1" style="color: var(--tavern-text-secondary)">
            为不同题材的世界准备专属扮演身份。开启新对话时将自动带入你指定的「默认人设」。
          </p>
        </div>
        <el-button type="primary" :icon="Plus" @click="openCreatePersona">
          新建玩家人设
        </el-button>
      </div>

      <!-- Loading -->
      <div v-if="personasLoading" class="tavern-glass rounded-2xl p-10 text-center" style="color: var(--tavern-text-secondary)">
        正在读取旅人档案...
      </div>

      <!-- Empty State -->
      <div
        v-else-if="personas.length === 0"
        class="tavern-glass rounded-2xl p-12 text-center space-y-4"
      >
        <div
          class="w-16 h-16 mx-auto rounded-2xl flex items-center justify-center tavern-badge-gold"
        >
          <el-icon :size="30"><Avatar /></el-icon>
        </div>
        <div>
          <h3 class="text-base font-semibold m-0" style="color: var(--tavern-text-primary)">
            还没有创建任何玩家人设
          </h3>
          <p class="text-sm m-0 mt-1.5" style="color: var(--tavern-text-secondary)">
            例如「流浪吟游诗人」「赛博夜行侦探」或「星际考古学者」，让 AI 角色始终基于你的扮演身份互动。
          </p>
        </div>
        <el-button type="primary" :icon="Plus" @click="openCreatePersona">
          创建第一个玩家人设
        </el-button>
      </div>

      <!-- Persona Card Grid -->
      <div v-else class="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-5">
        <article
          v-for="item in personas"
          :key="item.id"
          class="tavern-glass rounded-2xl p-5 flex flex-col justify-between gap-4 tavern-card-hover"
          :class="item.isDefault ? 'tavern-amber-glow' : ''"
        >
          <div class="space-y-3">
            <div class="flex items-start gap-3.5">
              <div
                class="w-14 h-14 rounded-2xl overflow-hidden shrink-0 flex items-center justify-center border"
                style="border-color: var(--tavern-border); background: var(--tavern-accent-soft)"
              >
                <img
                  v-if="item.avatarUrl"
                  :src="resolveMediaUrl(item.avatarUrl)"
                  :alt="item.name"
                  class="w-full h-full object-cover"
                />
                <span v-else class="text-xl font-bold" style="color: var(--tavern-accent-bright)">
                  {{ item.name.slice(0, 1).toUpperCase() }}
                </span>
              </div>

              <div class="min-w-0 flex-1">
                <div class="flex items-center gap-2 flex-wrap">
                  <h3 class="text-base font-bold m-0 truncate" style="color: var(--tavern-text-primary)">
                    {{ item.name }}
                  </h3>
                  <span
                    v-if="item.isDefault"
                    class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-semibold tavern-badge-gold"
                  >
                    <el-icon :size="12"><StarFilled /></el-icon>
                    默认人设
                  </span>
                </div>
                <p class="text-xs m-0 mt-1" style="color: var(--tavern-text-muted)">
                  创建于 {{ item.createdAt }}
                </p>
              </div>
            </div>

            <p
              class="text-sm leading-relaxed m-0 whitespace-pre-wrap line-clamp-4 min-h-14"
              style="color: var(--tavern-text-secondary)"
            >
              {{ item.description || '尚未填写身份简介，点击编辑补充你的背景故事与性格特征。' }}
            </p>
          </div>

          <div
            class="pt-3.5 border-t flex items-center justify-between gap-2"
            style="border-color: var(--tavern-border-subtle)"
          >
            <el-button
              v-if="!item.isDefault"
              size="small"
              plain
              :icon="Star"
              @click="handleSetDefault(item)"
            >
              设为默认
            </el-button>
            <span v-else class="text-xs font-medium" style="color: var(--tavern-accent-bright)">
              当前默认扮演身份
            </span>

            <div class="flex items-center gap-1.5">
              <el-button size="small" plain :icon="Edit" @click="openEditPersona(item)">
                编辑
              </el-button>
              <el-button size="small" plain type="danger" :icon="Delete" @click="handleDeletePersona(item)">
                删除
              </el-button>
            </div>
          </div>
        </article>
      </div>
    </section>

    <!-- TAB 2: User Profile -->
    <section v-else-if="activeTab === 'profile'" class="max-w-2xl">
      <div class="tavern-glass rounded-2xl p-6 sm:p-8 space-y-6">
        <div>
          <h2 class="text-lg font-bold m-0" style="color: var(--tavern-text-primary)">
            个人创作者资料
          </h2>
          <p class="text-sm m-0 mt-1" style="color: var(--tavern-text-secondary)">
            你的昵称与头像将显示在酒馆主栏以及未来公开广场发布的角色卡与世界书署名中。
          </p>
        </div>

        <el-form
          ref="profileFormRef"
          :model="profileForm"
          :rules="profileRules"
          label-position="top"
          @submit.prevent="saveProfile"
        >
          <el-form-item label="个人头像">
            <AvatarUploader
              v-model="profileForm.avatarUrl"
              label="上传新头像"
              :fallback-text="profileForm.nickname || authStore.user?.username || '旅'"
              :size="96"
            />
          </el-form-item>

          <el-form-item label="登录账号">
            <el-input :model-value="authStore.user?.username || ''" disabled />
          </el-form-item>

          <el-form-item label="展示昵称" prop="nickname">
            <el-input
              v-model="profileForm.nickname"
              maxlength="64"
              show-word-limit
              placeholder="请输入你的酒馆昵称"
            />
          </el-form-item>

          <div class="pt-2 flex items-center justify-between gap-4">
            <span class="text-xs" style="color: var(--tavern-text-muted)">
              注册时间：{{ formatDateOnly(authStore.user?.createdAt) }}
            </span>
            <el-button type="primary" :loading="profileSaving" native-type="submit">
              保存个人资料
            </el-button>
          </div>
        </el-form>
      </div>
    </section>

    <!-- TAB 3: Model Config Placeholder (Issue #3) -->
    <section v-else class="max-w-3xl">
      <div class="tavern-glass rounded-2xl p-6 sm:p-8 space-y-4">
        <div class="flex items-center justify-between flex-wrap gap-2">
          <h2 class="text-lg font-bold m-0" style="color: var(--tavern-text-primary)">
            OpenAI 兼容模型与 Demo Mock 网关
          </h2>
          <span class="px-3 py-1 rounded-full text-xs font-semibold tavern-badge-gold">
            即将于 Issue #3 交付
          </span>
        </div>
        <p class="text-sm leading-relaxed m-0" style="color: var(--tavern-text-secondary)">
          下一里程碑将在此接入自定义 OpenAI 兼容接口（DeepSeek、OpenAI、硅基流动、本地 Ollama 等）配置、AES-GCM 密钥加密保管、脱敏展示、一键连通性探活，以及免 Key 可直接体验的内置 Demo Mock 演示模型。
        </p>
      </div>
    </section>

    <!-- Create / Edit Persona Modal -->
    <el-dialog
      v-model="dialogVisible"
      :title="editingPersonaId === null ? '新建玩家人设' : '编辑玩家人设'"
      width="540px"
      destroy-on-close
    >
      <el-form
        ref="personaFormRef"
        :model="personaForm"
        :rules="personaRules"
        label-position="top"
      >
        <el-form-item label="人设头像">
          <AvatarUploader
            v-model="personaForm.avatarUrl"
            label="上传人设头像"
            :fallback-text="personaForm.name || '人'"
            :size="80"
          />
        </el-form-item>

        <el-form-item label="人设名称" prop="name">
          <el-input
            v-model="personaForm.name"
            maxlength="64"
            show-word-limit
            placeholder="例如：流浪吟游诗人、霓虹夜行侦探"
          />
        </el-form-item>

        <el-form-item label="身份简介" prop="description">
          <el-input
            v-model="personaForm.description"
            type="textarea"
            :rows="4"
            maxlength="2000"
            show-word-limit
            placeholder="描述你的外貌、身份背景、性格与随身特征，AI 角色将在对话中参考此设定。"
          />
        </el-form-item>

        <el-form-item>
          <el-switch
            v-model="personaForm.isDefault"
            active-text="设为默认玩家人设"
          />
        </el-form-item>
      </el-form>

      <template #footer>
        <div class="flex justify-end gap-2">
          <el-button @click="dialogVisible = false">取消</el-button>
          <el-button type="primary" :loading="dialogSaving" @click="submitPersona">
            {{ editingPersonaId === null ? '创建人设' : '保存修改' }}
          </el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>
