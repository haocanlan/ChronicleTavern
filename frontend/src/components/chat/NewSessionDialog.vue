<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ChatDotRound, Reading, UserFilled } from '@element-plus/icons-vue'
import { resolveMediaUrl } from '@/api/http'
import type { Persona } from '@/types/api'
import type { CharacterCardResponse } from '@/types/character'
import type { CreateChatSessionPayload } from '@/types/chat'
import type { ModelConfigResponse } from '@/types/model'

const props = defineProps<{
  visible: boolean
  characters: CharacterCardResponse[]
  personas: Persona[]
  models: ModelConfigResponse[]
  initialCharacterId?: number | null
  submitting?: boolean
}>()

const emit = defineEmits<{
  (e: 'update:visible', value: boolean): void
  (e: 'submit', payload: CreateChatSessionPayload): void
}>()

const router = useRouter()

const form = reactive<{
  characterCardId: number | null
  userPersonaId: number | null
  modelConfigId: number | null
  title: string
}>({
  characterCardId: null,
  userPersonaId: null,
  modelConfigId: null,
  title: ''
})

const selectedCharacter = computed(() =>
  props.characters.find((c) => c.id === form.characterCardId) ?? null
)

const dialogVisible = computed({
  get: () => props.visible,
  set: (val: boolean) => emit('update:visible', val)
})

const titleTouched = ref(false)

watch(
  () => props.visible,
  (open) => {
    if (!open) return
    titleTouched.value = false

    const matchedChar = props.initialCharacterId
      ? props.characters.find((c) => c.id === props.initialCharacterId)
      : null
    form.characterCardId = matchedChar?.id ?? props.characters[0]?.id ?? null

    const defaultPersona = props.personas.find((p) => p.isDefault) ?? null
    form.userPersonaId = defaultPersona?.id ?? null

    const defaultModel = props.models.find((m) => m.isDefault) ?? props.models[0] ?? null
    form.modelConfigId = defaultModel?.id ?? null

    form.title = ''
  },
  { immediate: true }
)

function handleSubmit() {
  if (!form.characterCardId) {
    ElMessage.warning('请先选择一位角色卡')
    return
  }
  const payload: CreateChatSessionPayload = {
    characterCardId: form.characterCardId,
    userPersonaId: form.userPersonaId,
    useDefaultPersona: form.userPersonaId !== null,
    modelConfigId: form.modelConfigId,
    title: form.title.trim() || undefined
  }
  emit('submit', payload)
}

function goCreateCharacter() {
  dialogVisible.value = false
  router.push('/characters')
}
</script>

<template>
  <el-dialog
    v-model="dialogVisible"
    title="开启新酒馆对话"
    width="560px"
    destroy-on-close
    append-to-body
  >
    <div v-if="characters.length === 0" class="py-8 text-center space-y-3">
      <div class="text-base font-semibold" style="color: var(--tavern-text-primary)">
        角色库暂无可用角色卡
      </div>
      <p class="text-sm m-0" style="color: var(--tavern-text-secondary)">
        请先前往「我的角色库」创建、导入角色卡，或在「灵感工坊」一键生成新角色。
      </p>
      <el-button type="primary" :icon="UserFilled" @click="goCreateCharacter">
        前往我的角色库
      </el-button>
    </div>

    <el-form v-else label-position="top" class="space-y-2">
      <el-form-item label="选择角色卡" required>
        <el-select
          v-model="form.characterCardId"
          placeholder="请选择要扮演对话的角色"
          filterable
          class="w-full"
          data-testid="new-session-character-select"
        >
          <el-option
            v-for="card in characters"
            :key="card.id"
            :label="card.name"
            :value="card.id"
          >
            <div class="flex items-center gap-2.5 h-full">
              <img
                v-if="card.avatarUrl"
                :src="resolveMediaUrl(card.avatarUrl)"
                :alt="card.name"
                class="w-6 h-6 rounded-full object-cover shrink-0"
              />
              <span
                v-else
                class="w-6 h-6 rounded-full flex items-center justify-center text-xs leading-none font-bold shrink-0"
                style="background: var(--tavern-accent-soft); color: var(--tavern-accent-bright)"
              >
                {{ card.name.slice(0, 1) }}
              </span>
              <span class="font-medium truncate">{{ card.name }}</span>
              <span
                v-if="card.defaultWorldbookTitle"
                class="ml-auto inline-flex items-center text-[11px] leading-none px-2 py-1 rounded tavern-badge-gold shrink-0"
              >
                绑定世界书
              </span>
            </div>
          </el-option>
        </el-select>
      </el-form-item>

      <!-- Character Preview Card -->
      <div
        v-if="selectedCharacter"
        class="rounded-xl p-3.5 mb-3 space-y-2"
        style="background: var(--tavern-surface); border: 1px solid var(--tavern-border-subtle)"
      >
        <div class="flex items-start gap-3">
          <div
            class="w-12 h-12 rounded-xl overflow-hidden shrink-0 flex items-center justify-center border"
            style="border-color: var(--tavern-border); background: var(--tavern-accent-soft)"
          >
            <img
              v-if="selectedCharacter.avatarUrl"
              :src="resolveMediaUrl(selectedCharacter.avatarUrl)"
              :alt="selectedCharacter.name"
              class="w-full h-full object-cover"
            />
            <span v-else class="text-base font-bold" style="color: var(--tavern-accent-bright)">
              {{ selectedCharacter.name.slice(0, 1) }}
            </span>
          </div>
          <div class="min-w-0 flex-1">
            <div class="flex items-center gap-2 flex-wrap">
              <span class="text-sm font-bold" style="color: var(--tavern-text-primary)">
                {{ selectedCharacter.name }}
              </span>
              <span
                v-if="selectedCharacter.defaultWorldbookTitle"
                class="inline-flex items-center gap-1 text-[11px] px-2 py-0.5 rounded-full tavern-badge-gold"
              >
                <el-icon :size="11"><Reading /></el-icon>
                自动挂载：{{ selectedCharacter.defaultWorldbookTitle }}
              </span>
            </div>
            <p
              v-if="selectedCharacter.description"
              class="text-xs m-0 mt-1 line-clamp-2"
              style="color: var(--tavern-text-secondary)"
            >
              {{ selectedCharacter.description }}
            </p>
          </div>
        </div>
        <div
          v-if="selectedCharacter.firstMessage"
          class="text-xs leading-relaxed rounded-lg p-2.5 max-h-28 overflow-y-auto whitespace-pre-wrap"
          style="background: rgba(0, 0, 0, 0.16); color: var(--tavern-text-secondary); border-left: 2px solid var(--tavern-accent)"
        >
          <span class="font-semibold" style="color: var(--tavern-accent-bright)">开场白预览：</span>
          {{ selectedCharacter.firstMessage }}
        </div>
      </div>

      <div class="grid grid-cols-1 sm:grid-cols-2 gap-3">
        <el-form-item label="玩家人设（可在会话中途热切换）">
          <el-select
            v-model="form.userPersonaId"
            clearable
            placeholder="默认使用账号昵称"
            class="w-full"
            data-testid="new-session-persona-select"
          >
            <el-option
              v-for="persona in personas"
              :key="persona.id"
              :label="persona.isDefault ? `${persona.name}（默认）` : persona.name"
              :value="persona.id"
            />
          </el-select>
        </el-form-item>

        <el-form-item label="对话模型（可在会话中途热切换）">
          <el-select
            v-model="form.modelConfigId"
            placeholder="默认模型"
            class="w-full"
            data-testid="new-session-model-select"
          >
            <el-option
              v-for="model in models"
              :key="model.id"
              :label="model.name"
              :value="model.id"
            >
              <div class="flex items-center justify-between gap-2 h-full">
                <span class="truncate">{{ model.name }}</span>
                <span
                  v-if="model.isBuiltinMock"
                  class="inline-flex items-center text-[10px] leading-none px-1.5 py-0.5 rounded tavern-badge-gold shrink-0"
                >
                  Mock
                </span>
              </div>
            </el-option>
          </el-select>
        </el-form-item>
      </div>

      <el-form-item label="会话标题（可选，留空自动生成）">
        <el-input
          v-model="form.title"
          maxlength="200"
          placeholder="例如：雨夜酒馆初遇篇"
          data-testid="new-session-title-input"
          @input="titleTouched = true"
        />
      </el-form-item>
    </el-form>

    <template #footer>
      <div class="flex items-center justify-end gap-2">
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button
          v-if="characters.length > 0"
          type="primary"
          :loading="submitting"
          :icon="ChatDotRound"
          data-testid="new-session-submit-btn"
          @click="handleSubmit"
        >
          进入酒馆对话
        </el-button>
      </div>
    </template>
  </el-dialog>
</template>
