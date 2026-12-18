<script setup lang="ts">
import { reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Plus, Reading } from '@element-plus/icons-vue'
import AvatarUploader from '@/components/AvatarUploader.vue'
import EmotionSpritesEditor from './EmotionSpritesEditor.vue'
import RpgSchemaEditor from './RpgSchemaEditor.vue'
import {
  createCharacterApi,
  getAvatarPresetsApi,
  getRpgTemplatesApi,
  updateCharacterApi
} from '@/api/character'
import { listWorldbooksApi } from '@/api/worldbook'
import { resolveMediaUrl } from '@/api/http'
import {
  cloneRpgSchema,
  createEmptyRpgSchema,
  type CharacterAvatarPreset,
  type CharacterCardRequest,
  type CharacterCardResponse,
  type RpgSchemaConfig,
  type RpgTemplatePreset
} from '@/types/character'
import type { WorldbookResponse } from '@/types/worldbook'

const props = defineProps<{
  visible: boolean
  character: CharacterCardResponse | null
}>()

const emit = defineEmits<{
  (e: 'update:visible', value: boolean): void
  (e: 'saved', card: CharacterCardResponse): void
}>()

const router = useRouter()

type EditorTab = 'basic' | 'sprites' | 'rpg'
const activeTab = ref<EditorTab>('basic')
const saving = ref(false)
const newTagInput = ref('')

const avatarPresets = ref<CharacterAvatarPreset[]>([])
const presetsLoading = ref(false)
const rpgTemplates = ref<RpgTemplatePreset[]>([])
const templatesLoading = ref(false)
const metadataLoaded = ref(false)
const worldbooks = ref<WorldbookResponse[]>([])
const worldbooksLoading = ref(false)

const form = reactive<{
  name: string
  avatarUrl: string | null
  tags: string[]
  description: string
  personality: string
  scenario: string
  firstMessage: string
  exampleDialogue: string
  systemPrompt: string
  defaultWorldbookId: number | null
  emotionSprites: Record<string, string>
  rpgSchema: RpgSchemaConfig
}>({
  name: '',
  avatarUrl: null,
  tags: [],
  description: '',
  personality: '',
  scenario: '',
  firstMessage: '',
  exampleDialogue: '',
  systemPrompt: '',
  defaultWorldbookId: null,
  emotionSprites: {},
  rpgSchema: createEmptyRpgSchema()
})

async function ensureMetadataLoaded() {
  if (metadataLoaded.value) return
  presetsLoading.value = true
  templatesLoading.value = true
  try {
    const [presets, templates] = await Promise.all([
      getAvatarPresetsApi().catch(() => [] as CharacterAvatarPreset[]),
      getRpgTemplatesApi().catch(() => [] as RpgTemplatePreset[])
    ])
    avatarPresets.value = presets
    rpgTemplates.value = templates
    metadataLoaded.value = true
  } finally {
    presetsLoading.value = false
    templatesLoading.value = false
  }
}

function hydrateForm(card: CharacterCardResponse | null) {
  activeTab.value = 'basic'
  newTagInput.value = ''
  if (!card) {
    form.name = ''
    form.avatarUrl = null
    form.tags = []
    form.description = ''
    form.personality = ''
    form.scenario = ''
    form.firstMessage = ''
    form.exampleDialogue = ''
    form.systemPrompt = ''
    form.defaultWorldbookId = null
    form.emotionSprites = {}
    form.rpgSchema = createEmptyRpgSchema()
    return
  }

  form.name = card.name || ''
  form.avatarUrl = card.avatarUrl ?? null
  form.tags = [...(card.tags || [])]
  form.description = card.description || ''
  form.personality = card.personality || ''
  form.scenario = card.scenario || ''
  form.firstMessage = card.firstMessage || ''
  form.exampleDialogue = card.exampleDialogue || ''
  form.systemPrompt = card.systemPrompt || ''
  form.defaultWorldbookId = card.defaultWorldbookId ?? null
  form.emotionSprites = { ...(card.emotionSprites || {}) }
  form.rpgSchema = cloneRpgSchema(card.rpgSchema)
}

async function loadMyWorldbooks() {
  worldbooksLoading.value = true
  try {
    worldbooks.value = await listWorldbooksApi()
  } catch {
    worldbooks.value = []
  } finally {
    worldbooksLoading.value = false
  }
}

watch(
  () => props.visible,
  (isOpen) => {
    if (isOpen) {
      hydrateForm(props.character)
      ensureMetadataLoaded()
      loadMyWorldbooks()
    }
  },
  { immediate: true }
)

function goManageWorldbooks() {
  emit('update:visible', false)
  router.push('/worldbooks')
}

function addTag() {
  const cleaned = newTagInput.value.trim()
  if (!cleaned) return
  if (!form.tags.includes(cleaned)) {
    form.tags.push(cleaned)
  }
  newTagInput.value = ''
}

function removeTag(index: number) {
  form.tags.splice(index, 1)
}

function selectPresetAvatar(url: string) {
  form.avatarUrl = url
}

function validateRpgSchema(schema: RpgSchemaConfig): string | null {
  if (!schema.enabled) return null

  const seenKeys = new Set<string>()
  for (const stat of schema.stats) {
    const k = stat.key.trim()
    if (!k) {
      return 'RPG 数值属性存在空的 Key，请填写或删除无效行'
    }
    if (seenKeys.has(k)) {
      return `RPG 数值属性 Key「${k}」重复，请保证每个属性 Key 唯一`
    }
    seenKeys.add(k)
    if (stat.minValue > stat.maxValue) {
      return `数值属性「${stat.label || k}」下限不能大于上限`
    }
    if (stat.initialValue < stat.minValue || stat.initialValue > stat.maxValue) {
      return `数值属性「${stat.label || k}」初始值必须在 [${stat.minValue}, ${stat.maxValue}] 之间`
    }
  }

  for (const [idx, rule] of schema.triggerRules.entries()) {
    const label = rule.name?.trim() || `规则 #${idx + 1}`
    if (!rule.milestoneTitle?.trim()) {
      return `触发规则「${label}」缺少里程碑标题`
    }
    if (!rule.hiddenPersonaInjection?.trim()) {
      return `触发规则「${label}」缺少隐藏人设注入指令`
    }
    if (rule.condition.type === 'STAT_COMPARE') {
      if (!rule.condition.statKey?.trim()) {
        return `触发规则「${label}」请选择或输入目标属性 Key`
      }
      if (rule.condition.targetValue === null || rule.condition.targetValue === undefined || Number.isNaN(rule.condition.targetValue)) {
        return `触发规则「${label}」缺少比较阈值`
      }
    } else if (!rule.condition.tagOrItem?.trim()) {
      return `触发规则「${label}」缺少匹配的状态标签或道具名称`
    }
  }

  return null
}

function buildPayload(): CharacterCardRequest {
  const cleanedSprites: Record<string, string> = {}
  for (const [key, url] of Object.entries(form.emotionSprites || {})) {
    const normKey = key.trim().toLowerCase()
    const normUrl = url?.trim()
    if (normKey && normUrl) {
      cleanedSprites[normKey] = normUrl
    }
  }

  const cleanedTags = Array.from(
    new Set(form.tags.map((t) => t.trim()).filter(Boolean))
  )

  const cleanedSchema = cloneRpgSchema(form.rpgSchema)
  cleanedSchema.stats = cleanedSchema.stats.map((s) => ({
    ...s,
    key: s.key.trim(),
    label: s.label.trim() || s.key.trim()
  }))
  cleanedSchema.statusTags = cleanedSchema.statusTags.map((t) => t.trim()).filter(Boolean)
  cleanedSchema.initialItems = cleanedSchema.initialItems.map((i) => i.trim()).filter(Boolean)
  cleanedSchema.triggerRules = cleanedSchema.triggerRules.map((r) => ({
    ...r,
    name: r.name.trim() || r.milestoneTitle.trim(),
    milestoneTitle: r.milestoneTitle.trim(),
    hiddenPersonaInjection: r.hiddenPersonaInjection.trim(),
    condition: {
      ...r.condition,
      statKey: r.condition.type === 'STAT_COMPARE' ? r.condition.statKey?.trim() || null : null,
      operator: r.condition.type === 'STAT_COMPARE' ? r.condition.operator || '>=' : null,
      targetValue: r.condition.type === 'STAT_COMPARE' ? Number(r.condition.targetValue ?? 0) : null,
      tagOrItem: r.condition.type !== 'STAT_COMPARE' ? r.condition.tagOrItem?.trim() || null : null
    }
  }))

  return {
    name: form.name.trim(),
    avatarUrl: form.avatarUrl || null,
    tags: cleanedTags,
    description: form.description.trim() || null,
    personality: form.personality.trim() || null,
    scenario: form.scenario.trim() || null,
    firstMessage: form.firstMessage.trim() || null,
    exampleDialogue: form.exampleDialogue.trim() || null,
    systemPrompt: form.systemPrompt.trim() || null,
    emotionSprites: cleanedSprites,
    rpgSchema: cleanedSchema,
    defaultWorldbookId: form.defaultWorldbookId
  }
}

async function handleSave() {
  if (!form.name.trim()) {
    activeTab.value = 'basic'
    ElMessage.warning('请输入角色名称')
    return
  }

  const rpgError = validateRpgSchema(form.rpgSchema)
  if (rpgError) {
    activeTab.value = 'rpg'
    ElMessage.warning(rpgError)
    return
  }

  saving.value = true
  try {
    const payload = buildPayload()
    const saved = props.character
      ? await updateCharacterApi(props.character.id, payload)
      : await createCharacterApi(payload)

    ElMessage.success(props.character ? '角色卡已更新' : '角色卡已创建')
    emit('saved', saved)
    emit('update:visible', false)
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '保存角色卡失败')
  } finally {
    saving.value = false
  }
}

function closeDialog() {
  emit('update:visible', false)
}
</script>

<template>
  <el-dialog
    :model-value="visible"
    :title="character ? `编辑角色卡 · ${character.name}` : '新建角色卡'"
    width="880px"
    style="max-width: 95vw"
    top="4vh"
    destroy-on-close
    @update:model-value="(val: boolean) => emit('update:visible', val)"
  >
    <el-tabs v-model="activeTab" class="character-editor-tabs">
      <!-- TAB 1: Basic Info & Avatar -->
      <el-tab-pane label="基础设定与头像" name="basic">
        <div class="space-y-5 py-1">
          <!-- Avatar Upload + System Preset Gallery -->
          <div
            class="rounded-xl p-4 border space-y-4"
            style="background: var(--tavern-surface); border-color: var(--tavern-border-subtle)"
          >
            <div class="grid grid-cols-1 lg:grid-cols-12 gap-5 items-start">
              <div class="lg:col-span-5 space-y-2">
                <div class="text-xs font-semibold" style="color: var(--tavern-text-secondary)">
                  自定义主头像
                </div>
                <AvatarUploader
                  v-model="form.avatarUrl"
                  label="上传角色头像"
                  :fallback-text="form.name || '角'"
                  :size="88"
                />
              </div>

              <div class="lg:col-span-7 space-y-2">
                <div class="flex items-center justify-between">
                  <span class="text-xs font-semibold" style="color: var(--tavern-text-secondary)">
                    或选用酒馆预设头像
                  </span>
                  <span v-if="presetsLoading" class="text-[11px]" style="color: var(--tavern-text-muted)">
                    加载中...
                  </span>
                </div>

                <div v-if="avatarPresets.length > 0" class="grid grid-cols-3 sm:grid-cols-6 gap-2.5">
                  <button
                    v-for="preset in avatarPresets"
                    :key="preset.key"
                    type="button"
                    class="group rounded-xl p-1.5 border text-center cursor-pointer transition-all bg-transparent"
                    :style="
                      form.avatarUrl === preset.url
                        ? {
                            borderColor: 'var(--tavern-accent)',
                            background: 'var(--tavern-accent-soft)',
                            boxShadow: '0 0 0 1px var(--tavern-accent)'
                          }
                        : {
                            borderColor: 'var(--tavern-border-subtle)'
                          }
                    "
                    @click="selectPresetAvatar(preset.url)"
                  >
                    <div class="w-full aspect-square rounded-lg overflow-hidden mb-1">
                      <img
                        :src="resolveMediaUrl(preset.url)"
                        :alt="preset.label"
                        class="w-full h-full object-cover group-hover:scale-105 transition-transform"
                      />
                    </div>
                    <div
                      class="text-[11px] truncate font-medium"
                      :style="{
                        color:
                          form.avatarUrl === preset.url
                            ? 'var(--tavern-accent-bright)'
                            : 'var(--tavern-text-secondary)'
                      }"
                    >
                      {{ preset.label }}
                    </div>
                  </button>
                </div>

                <div v-else-if="!presetsLoading" class="text-xs" style="color: var(--tavern-text-muted)">
                  暂无系统预设头像，可直接上传本地图片。
                </div>
              </div>
            </div>
          </div>

          <!-- Name & Tags -->
          <div class="grid grid-cols-1 md:grid-cols-2 gap-4">
            <div>
              <div class="text-xs font-semibold mb-1.5" style="color: var(--tavern-text-secondary)">
                角色名称 <span class="text-amber-400">*</span>
              </div>
              <el-input
                v-model="form.name"
                maxlength="128"
                show-word-limit
                placeholder="例如：艾琳娜 · 银霜、赛博义体酒保 K"
              />
            </div>

            <div>
              <div class="text-xs font-semibold mb-1.5" style="color: var(--tavern-text-secondary)">
                题材标签
              </div>
              <div class="flex items-center gap-2">
                <el-input
                  v-model="newTagInput"
                  placeholder="输入标签后回车或点击添加，如 奇幻、恋爱"
                  @keyup.enter="addTag"
                />
                <el-button :icon="Plus" plain @click="addTag">添加</el-button>
              </div>
              <div class="flex flex-wrap gap-1.5 mt-2">
                <el-tag
                  v-for="(tag, idx) in form.tags"
                  :key="`${tag}-${idx}`"
                  closable
                  effect="dark"
                  @close="removeTag(idx)"
                >
                  {{ tag }}
                </el-tag>
              </div>
            </div>
          </div>

          <!-- Default Worldbook Binding -->
          <div
            class="rounded-xl p-4 border space-y-2"
            style="background: var(--tavern-surface); border-color: var(--tavern-border-subtle)"
          >
            <div class="flex flex-wrap items-center justify-between gap-2">
              <div class="flex items-center gap-1.5 text-xs font-semibold" style="color: var(--tavern-text-secondary)">
                <el-icon style="color: var(--tavern-accent-bright)"><Reading /></el-icon>
                <span>默认关联世界书</span>
              </div>
              <el-button link size="small" type="primary" @click="goManageWorldbooks">
                前往管理世界书
              </el-button>
            </div>

            <div class="flex flex-col sm:flex-row sm:items-center gap-2">
              <el-select
                v-model="form.defaultWorldbookId"
                clearable
                filterable
                :loading="worldbooksLoading"
                placeholder="不绑定默认世界书（开聊时不自动加载）"
                class="flex-1"
                @clear="form.defaultWorldbookId = null"
              >
                <el-option
                  v-for="wb in worldbooks"
                  :key="wb.id"
                  :label="`${wb.title}（${wb.entryCount} 条词条）`"
                  :value="wb.id"
                >
                  <div class="flex items-center justify-between gap-3">
                    <span class="truncate">{{ wb.title }}</span>
                    <span class="text-xs opacity-70 shrink-0">
                      {{ wb.entryCount }} 条词条 · {{ wb.constantEntryCount }} 常驻
                    </span>
                  </div>
                </el-option>
              </el-select>

              <el-button
                v-if="form.defaultWorldbookId !== null"
                plain
                size="small"
                @click="form.defaultWorldbookId = null"
              >
                解除绑定
              </el-button>
            </div>

            <p class="text-[11px] m-0" style="color: var(--tavern-text-muted)">
              {{
                worldbooks.length > 0
                  ? '仅展示归属当前账号的世界书；绑定后开启该角色新会话时将自动加载对应世界观词条。'
                  : '你尚未创建个人世界书，可点击右上角「前往管理世界书」创建后再回来绑定。'
              }}
            </p>
          </div>

          <!-- Description & Personality -->
          <div class="grid grid-cols-1 md:grid-cols-2 gap-4">
            <div>
              <div class="text-xs font-semibold mb-1.5" style="color: var(--tavern-text-secondary)">
                角色简介 (Description)
              </div>
              <el-input
                v-model="form.description"
                type="textarea"
                :rows="4"
                placeholder="简述角色的外貌、身份背景与核心魅力..."
              />
            </div>

            <div>
              <div class="text-xs font-semibold mb-1.5" style="color: var(--tavern-text-secondary)">
                性格设定 (Personality)
              </div>
              <el-input
                v-model="form.personality"
                type="textarea"
                :rows="4"
                placeholder="描述角色的说话语气、行事风格、弱点与偏好..."
              />
            </div>
          </div>

          <!-- Scenario & First Message -->
          <div class="grid grid-cols-1 md:grid-cols-2 gap-4">
            <div>
              <div class="text-xs font-semibold mb-1.5" style="color: var(--tavern-text-secondary)">
                初始场景 (Scenario)
              </div>
              <el-input
                v-model="form.scenario"
                type="textarea"
                :rows="3"
                placeholder="故事发生在何时何地？双方当前是什么关系？"
              />
            </div>

            <div>
              <div class="text-xs font-semibold mb-1.5" style="color: var(--tavern-text-secondary)">
                开场白 (First Message)
              </div>
              <el-input
                v-model="form.firstMessage"
                type="textarea"
                :rows="3"
                placeholder="角色在对话开始时说的第一句话与动作描写..."
              />
            </div>
          </div>

          <!-- Example Dialogue & System Prompt -->
          <div class="grid grid-cols-1 md:grid-cols-2 gap-4">
            <div>
              <div class="text-xs font-semibold mb-1.5" style="color: var(--tavern-text-secondary)">
                示例对话 (Example Dialogue)
              </div>
              <el-input
                v-model="form.exampleDialogue"
                type="textarea"
                :rows="3"
                placeholder="可用 <START>\n{{user}}: ...\n{{char}}: ... 锚定文风与人称"
              />
            </div>

            <div>
              <div class="text-xs font-semibold mb-1.5" style="color: var(--tavern-text-secondary)">
                系统提示词 (System Prompt)
              </div>
              <el-input
                v-model="form.systemPrompt"
                type="textarea"
                :rows="3"
                placeholder="高优先级扮演约束或叙事规则（如视角、文风、禁令）..."
              />
            </div>
          </div>
        </div>
      </el-tab-pane>

      <!-- TAB 2: Emotion Sprites -->
      <el-tab-pane label="情绪差分立绘" name="sprites">
        <div class="py-1">
          <EmotionSpritesEditor v-model="form.emotionSprites" />
        </div>
      </el-tab-pane>

      <!-- TAB 3: RPG Rules & Triggers -->
      <el-tab-pane label="RPG 规则与触发器" name="rpg">
        <div class="py-1">
          <RpgSchemaEditor
            v-model="form.rpgSchema"
            :templates="rpgTemplates"
            :templates-loading="templatesLoading"
          />
        </div>
      </el-tab-pane>
    </el-tabs>

    <template #footer>
      <div class="flex items-center justify-end gap-2">
        <el-button @click="closeDialog">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">
          {{ character ? '保存修改' : '创建角色卡' }}
        </el-button>
      </div>
    </template>
  </el-dialog>
</template>
