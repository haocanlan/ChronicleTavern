<script setup lang="ts">
import { onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { Avatar, Delete, Edit, Plus, Star } from '@element-plus/icons-vue'
import AvatarUploader from '@/components/AvatarUploader.vue'
import ModelConfigPanel from '@/components/ModelConfigPanel.vue'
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

type SettingsTab = 'models' | 'personas' | 'profile'
const activeTab = ref<SettingsTab>('models')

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
  void fetchPersonas()
})
</script>

<template>
  <div class="max-w-[780px] mx-auto space-y-7 pb-10">
    <!-- Star Atlas Settings Header + Segmented Tabs -->
    <header
      class="pb-5 border-b flex flex-col sm:flex-row sm:items-end justify-between gap-4"
      style="border-color: var(--tavern-border)"
    >
      <h1
        class="atlas-display text-[30px] font-bold tracking-[0.01em] leading-none m-0"
        style="color: var(--tavern-accent)"
      >
        设置
      </h1>

      <div class="apple-segmented self-start" role="tablist">
        <button
          type="button"
          role="tab"
          :aria-selected="activeTab === 'models'"
          class="apple-segmented-btn"
          :class="{ 'is-active': activeTab === 'models' }"
          data-testid="settings-tab-models"
          @click="switchTab('models')"
        >
          模型配置
        </button>
        <button
          type="button"
          role="tab"
          :aria-selected="activeTab === 'personas'"
          class="apple-segmented-btn"
          :class="{ 'is-active': activeTab === 'personas' }"
          data-testid="settings-tab-personas"
          @click="switchTab('personas')"
        >
          玩家人设
        </button>
        <button
          type="button"
          role="tab"
          :aria-selected="activeTab === 'profile'"
          class="apple-segmented-btn"
          :class="{ 'is-active': activeTab === 'profile' }"
          data-testid="settings-tab-profile"
          @click="switchTab('profile')"
        >
          个人资料
        </button>
      </div>
    </header>

    <!-- TAB 1: Model Configurations -->
    <section v-if="activeTab === 'models'">
      <ModelConfigPanel />
    </section>

    <!-- TAB 2: Player Personas (macOS Grouped Inset List) -->
    <section v-else-if="activeTab === 'personas'" class="space-y-4">
      <div class="flex items-end justify-between gap-4 px-1">
        <div class="space-y-1">
          <h2 class="text-[15px] font-semibold m-0" style="color: var(--tavern-text-primary)">
            玩家人设
          </h2>
          <p class="text-xs m-0" style="color: var(--tavern-text-muted)">
            为不同剧本准备专属扮演身份，开启新对话时自动带入默认人设。
          </p>
        </div>
        <el-button type="primary" :icon="Plus" @click="openCreatePersona">
          新建人设
        </el-button>
      </div>

      <div
        v-if="personasLoading"
        class="apple-inset-group px-6 py-10 text-center text-sm"
        style="color: var(--tavern-text-secondary)"
      >
        正在读取玩家人设...
      </div>

      <div
        v-else-if="personas.length === 0"
        class="apple-inset-group px-6 py-12 text-center space-y-4"
      >
        <div
          class="w-12 h-12 mx-auto rounded-full border flex items-center justify-center"
          style="
            background: var(--tavern-accent-soft);
            border-color: var(--tavern-accent-border);
            color: var(--tavern-accent);
          "
        >
          <el-icon :size="22"><Avatar /></el-icon>
        </div>
        <div class="space-y-1">
          <h3 class="text-[15px] font-semibold m-0" style="color: var(--tavern-text-primary)">
            还没有玩家人设
          </h3>
          <p class="text-xs m-0 max-w-md mx-auto leading-relaxed" style="color: var(--tavern-text-secondary)">
            例如「流浪吟游诗人」「霓虹夜行侦探」，让 AI 角色始终基于你的身份背景与你互动。
          </p>
        </div>
        <el-button type="primary" :icon="Plus" @click="openCreatePersona">
          创建第一个人设
        </el-button>
      </div>

      <div v-else class="apple-inset-group">
        <div
          v-for="item in personas"
          :key="item.id"
          class="apple-inset-row px-5 py-4 flex flex-col sm:flex-row sm:items-center justify-between gap-3"
        >
          <div class="flex items-start gap-3.5 min-w-0 flex-1">
            <div
              class="w-10 h-10 rounded-full overflow-hidden shrink-0 flex items-center justify-center text-sm font-semibold border"
              style="
                border-color: var(--tavern-border);
                background: var(--tavern-bg-pill);
                color: var(--tavern-accent);
              "
            >
              <img
                v-if="item.avatarUrl"
                :src="resolveMediaUrl(item.avatarUrl)"
                :alt="item.name"
                class="w-full h-full object-cover"
              />
              <span v-else>{{ item.name.slice(0, 1).toUpperCase() }}</span>
            </div>

            <div class="min-w-0 flex-1 space-y-0.5">
              <div class="flex items-center gap-2 flex-wrap">
                <span
                  class="text-[14px] font-semibold truncate"
                  style="color: var(--tavern-text-primary)"
                >
                  {{ item.name }}
                </span>
                <span
                  v-if="item.isDefault"
                  class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-medium"
                  style="background: var(--tavern-accent-soft); color: var(--tavern-accent)"
                >
                  <span class="w-1.5 h-1.5 rounded-full" style="background: var(--tavern-accent)" />
                  默认人设
                </span>
              </div>
              <p
                class="text-xs m-0 line-clamp-2 leading-relaxed"
                style="color: var(--tavern-text-secondary)"
              >
                {{ item.description || '尚未填写身份简介' }}
              </p>
            </div>
          </div>

          <div class="flex items-center gap-1.5 shrink-0">
            <el-button
              v-if="!item.isDefault"
              size="small"
              :icon="Star"
              @click="handleSetDefault(item)"
            >
              设为默认
            </el-button>
            <el-button size="small" :icon="Edit" @click="openEditPersona(item)">
              编辑
            </el-button>
            <el-button
              size="small"
              plain
              type="danger"
              :icon="Delete"
              @click="handleDeletePersona(item)"
            />
          </div>
        </div>
      </div>
    </section>

    <!-- TAB 3: User Profile (macOS Grouped Inset List) -->
    <section v-else class="space-y-4">
      <div class="px-1 space-y-1">
        <h2 class="text-[15px] font-semibold m-0" style="color: var(--tavern-text-primary)">
          个人资料
        </h2>
        <p class="text-xs m-0" style="color: var(--tavern-text-muted)">
          管理你的酒馆展示头像与创作者昵称。
        </p>
      </div>

      <el-form
        ref="profileFormRef"
        :model="profileForm"
        :rules="profileRules"
        label-position="top"
        @submit.prevent="saveProfile"
      >
        <div class="apple-inset-group">
          <div class="apple-inset-row px-5 py-5">
            <div class="text-xs font-medium mb-3" style="color: var(--tavern-text-secondary)">
              个人头像
            </div>
            <AvatarUploader
              v-model="profileForm.avatarUrl"
              label="更换头像"
              :fallback-text="profileForm.nickname || authStore.user?.username || '旅'"
              :size="76"
            />
          </div>

          <div class="apple-inset-row px-5 py-4 flex items-center justify-between gap-4">
            <span class="text-xs font-medium" style="color: var(--tavern-text-secondary)">
              登录账号
            </span>
            <span class="text-sm font-medium" style="color: var(--tavern-text-primary)">
              @{{ authStore.user?.username || '' }}
            </span>
          </div>

          <div class="apple-inset-row px-5 py-4">
            <el-form-item label="展示昵称" prop="nickname" class="mb-0!">
              <el-input
                v-model="profileForm.nickname"
                maxlength="64"
                show-word-limit
                placeholder="请输入你的酒馆昵称"
              />
            </el-form-item>
          </div>

          <div class="apple-inset-row px-5 py-4 flex items-center justify-between gap-4">
            <span class="text-xs font-medium" style="color: var(--tavern-text-secondary)">
              加入日期
            </span>
            <span class="text-xs tabular-nums" style="color: var(--tavern-text-muted)">
              {{ formatDateOnly(authStore.user?.createdAt) }}
            </span>
          </div>
        </div>

        <div class="pt-4 flex justify-end">
          <el-button type="primary" :loading="profileSaving" native-type="submit">
            保存个人资料
          </el-button>
        </div>
      </el-form>
    </section>

    <!-- Create / Edit Persona Modal -->
    <el-dialog
      v-model="dialogVisible"
      :title="editingPersonaId === null ? '新建玩家人设' : '编辑玩家人设'"
      width="500px"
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
            :size="72"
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

        <el-form-item class="mb-0">
          <el-switch v-model="personaForm.isDefault" active-text="设为默认玩家人设" />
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
