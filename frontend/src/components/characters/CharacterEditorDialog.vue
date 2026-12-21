<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ArrowDown, ArrowRight, ArrowUp, MagicStick, Plus, Reading, RefreshLeft } from '@element-plus/icons-vue'
import AvatarUploader from '@/components/AvatarUploader.vue'
import RpgSchemaEditor from './RpgSchemaEditor.vue'
import {
  createCharacterApi,
  getAvatarPresetsApi,
  getRpgTemplatesApi,
  updateCharacterApi
} from '@/api/character'
import { commitWorkshopDraftApi, generateWorkshopDraftApi } from '@/api/workshop'
import { listWorldbooksApi } from '@/api/worldbook'
import { resolveMediaUrl } from '@/api/http'
import { useModelSetupStore } from '@/stores/modelSetup'
import {
  cloneRpgSchema,
  createEmptyRpgSchema,
  type CharacterAvatarPreset,
  type CharacterCardRequest,
  type CharacterCardResponse,
  type RpgSchemaConfig,
  type RpgTemplatePreset
} from '@/types/character'
import type {
  WorkshopDraftResponse,
  WorkshopRpgTemplateKey,
  WorkshopWorldbookDraft
} from '@/types/workshop'
import type { WorldbookResponse } from '@/types/worldbook'

const props = withDefaults(
  defineProps<{
    visible: boolean
    character: CharacterCardResponse | null
    initialMode?: 'idea' | 'manual' | 'draft'
    initialDraft?: WorkshopDraftResponse | null
  }>(),
  {
    initialMode: 'idea',
    initialDraft: null
  }
)

const emit = defineEmits<{
  (e: 'update:visible', value: boolean): void
  (e: 'saved', card: CharacterCardResponse): void
}>()

const router = useRouter()
const modelSetupStore = useModelSetupStore()

type DialogStage = 'idea' | 'form'

const stage = ref<DialogStage>('idea')
const generating = ref(false)
const saving = ref(false)
const newTagInput = ref('')

// Quick AI Idea Stage State
const ideaInput = ref('')
const selectedTemplateKey = ref<WorkshopRpgTemplateKey>('romance_sim')
const ideaTagInput = ref('')
const ideaTags = ref<string[]>([])

// Companion AI Worldbook State (when generated from AI)
const generatedWorldbook = ref<WorkshopWorldbookDraft | null>(null)
const createCompanionWorldbook = ref(true)
const showWorldbookPreview = ref(false)
const draftUsedModelName = ref<string | null>(null)

// Reference Data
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
  storyGoal: string
  firstMessage: string
  defaultWorldbookId: number | null
  rpgSchema: RpgSchemaConfig
}>({
  name: '',
  avatarUrl: null,
  tags: [],
  description: '',
  personality: '',
  scenario: '',
  storyGoal: '',
  firstMessage: '',
  defaultWorldbookId: null,
  rpgSchema: createEmptyRpgSchema()
})

const templatePills: { key: WorkshopRpgTemplateKey; label: string; hint: string }[] = [
  { key: 'romance_sim', label: '恋爱', hint: '好感、信赖与情感拉扯' },
  { key: 'trpg_adventure', label: '冒险', hint: '生命、理智与悬疑破局' },
  { key: 'none', label: '纯剧情', hint: '无数值纯粹互动叙事' }
]

const isEditingExisting = computed(() => Boolean(props.character))

const dialogTitle = computed(() => {
  if (props.character) return `编辑短剧本 · ${props.character.name}`
  if (stage.value === 'idea') return '创建短剧本'
  return generatedWorldbook.value ? '微调并保存短剧本' : '手动创建短剧本'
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

function resetEmptyForm() {
  form.name = ''
  form.avatarUrl = null
  form.tags = []
  form.description = ''
  form.personality = ''
  form.scenario = ''
  form.storyGoal = ''
  form.firstMessage = ''
  form.defaultWorldbookId = null
  form.rpgSchema = createEmptyRpgSchema()
  newTagInput.value = ''
}

function hydrateFromCharacter(card: CharacterCardResponse) {
  form.name = card.name || ''
  form.avatarUrl = card.avatarUrl ?? null
  form.tags = [...(card.tags || [])]
  form.description = card.description || ''
  form.personality = card.personality || ''
  form.scenario = card.scenario || ''
  form.storyGoal = card.storyGoal || ''
  form.firstMessage = card.firstMessage || ''
  form.defaultWorldbookId = card.defaultWorldbookId ?? null
  form.rpgSchema = cloneRpgSchema(card.rpgSchema)
  newTagInput.value = ''
}

function hydrateFromDraft(draft: WorkshopDraftResponse) {
  const card = draft.characterCard
  form.name = card.name || ''
  form.avatarUrl = card.avatarUrl ?? null
  form.tags = [...(card.tags || [])]
  form.description = card.description || ''
  form.personality = card.personality || ''
  form.scenario = card.scenario || ''
  form.storyGoal = card.storyGoal || ''
  form.firstMessage = card.firstMessage || ''
  form.defaultWorldbookId = null
  form.rpgSchema = cloneRpgSchema(card.rpgSchema)
  generatedWorldbook.value = draft.worldbook
    ? {
        title: draft.worldbook.title,
        description: draft.worldbook.description,
        tags: [...(draft.worldbook.tags || [])],
        entries: (draft.worldbook.entries || []).map((e) => ({
          ...e,
          keywords: [...(e.keywords || [])]
        }))
      }
    : null
  createCompanionWorldbook.value = Boolean(generatedWorldbook.value)
  showWorldbookPreview.value = false
  draftUsedModelName.value = draft.usedModelName || null
  newTagInput.value = ''
}

watch(
  () => props.visible,
  (isOpen) => {
    if (!isOpen) return
    ensureMetadataLoaded()
    loadMyWorldbooks()
    ideaInput.value = ''
    ideaTagInput.value = ''
    ideaTags.value = []
    selectedTemplateKey.value = 'romance_sim'
    generatedWorldbook.value = null
    createCompanionWorldbook.value = false
    showWorldbookPreview.value = false
    draftUsedModelName.value = null

    if (props.character) {
      hydrateFromCharacter(props.character)
      stage.value = 'form'
    } else if (props.initialMode === 'draft' && props.initialDraft) {
      hydrateFromDraft(props.initialDraft)
      stage.value = 'form'
    } else if (props.initialMode === 'manual') {
      resetEmptyForm()
      stage.value = 'form'
    } else {
      resetEmptyForm()
      stage.value = 'idea'
    }
  },
  { immediate: true }
)

function addIdeaTag() {
  const val = ideaTagInput.value.trim()
  if (!val) return
  if (!ideaTags.value.includes(val)) {
    ideaTags.value.push(val)
  }
  ideaTagInput.value = ''
}

function removeIdeaTag(idx: number) {
  ideaTags.value.splice(idx, 1)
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

function switchToBlankManual() {
  generatedWorldbook.value = null
  createCompanionWorldbook.value = false
  draftUsedModelName.value = null
  resetEmptyForm()
  stage.value = 'form'
}

function backToIdeaStage() {
  stage.value = 'idea'
}

async function handleGenerateFromIdea() {
  const idea = ideaInput.value.trim()
  if (!idea) {
    ElMessage.warning('请先输入一句话短剧本想法')
    return
  }

  generating.value = true
  try {
    const { executed, result } = await modelSetupStore.runWithModelGuard(
      () =>
        generateWorkshopDraftApi({
          idea,
          tags: ideaTags.value.length > 0 ? ideaTags.value : undefined,
          rpgTemplateKey: selectedTemplateKey.value
        }),
      {
        heading: '先配置一个可用模型',
        subtitle: '配置并校验通过后，将立即为你生成短剧本、本局小目标与配套世界观。'
      }
    )

    if (!executed || !result) {
      return
    }

    hydrateFromDraft(result)
    stage.value = 'form'
    ElMessage.success('短剧本草稿已生成，微调后即可保存入库')
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : 'AI 生成短剧本失败')
  } finally {
    generating.value = false
  }
}

function goManageWorldbooks() {
  emit('update:visible', false)
  router.push('/worldbooks')
}

function validateRpgSchema(schema: RpgSchemaConfig): string | null {
  if (!schema.enabled) return null

  const seenKeys = new Set<string>()
  for (const stat of schema.stats) {
    const k = stat.key.trim()
    if (!k) {
      return 'RPG 核心数值存在空的标识，请填写或删除无效行'
    }
    if (seenKeys.has(k)) {
      return `RPG 核心数值标识「${k}」重复`
    }
    seenKeys.add(k)
    if (stat.minValue > stat.maxValue) {
      return `数值「${stat.label || k}」下限不能大于上限`
    }
    if (stat.initialValue < stat.minValue || stat.initialValue > stat.maxValue) {
      return `数值「${stat.label || k}」初始值必须在 [${stat.minValue}, ${stat.maxValue}] 之间`
    }
  }
  return null
}

function buildCleanedSchema(): RpgSchemaConfig {
  const cleaned = cloneRpgSchema(form.rpgSchema)
  cleaned.stats = cleaned.stats.map((s) => ({
    ...s,
    key: s.key.trim(),
    label: s.label.trim() || s.key.trim()
  }))
  cleaned.triggerRules = cleaned.triggerRules.map((r) => ({
    ...r,
    name: r.name.trim() || r.milestoneTitle.trim(),
    milestoneTitle: r.milestoneTitle.trim(),
    hiddenPersonaInjection: r.hiddenPersonaInjection.trim(),
    condition: {
      type: 'STAT_COMPARE',
      statKey: r.condition.statKey?.trim() || cleaned.stats[0]?.key || 'affection',
      operator: r.condition.operator || '>=',
      targetValue: Number(r.condition.targetValue ?? 60)
    }
  }))
  return cleaned
}

function buildCardPayload(): CharacterCardRequest {
  const cleanedTags = Array.from(new Set(form.tags.map((t) => t.trim()).filter(Boolean)))
  return {
    name: form.name.trim(),
    avatarUrl: form.avatarUrl || null,
    tags: cleanedTags,
    description: form.description.trim() || null,
    personality: form.personality.trim() || null,
    scenario: form.scenario.trim() || null,
    storyGoal: form.storyGoal.trim() || null,
    firstMessage: form.firstMessage.trim() || null,
    rpgSchema: buildCleanedSchema(),
    defaultWorldbookId: form.defaultWorldbookId
  }
}

async function handleSave() {
  if (!form.name.trim()) {
    ElMessage.warning('请输入剧本或角色名称')
    return
  }

  const rpgError = validateRpgSchema(form.rpgSchema)
  if (rpgError) {
    ElMessage.warning(rpgError)
    return
  }

  saving.value = true
  try {
    let saved: CharacterCardResponse

    if (!props.character && generatedWorldbook.value && createCompanionWorldbook.value) {
      const cleanedTags = Array.from(new Set(form.tags.map((t) => t.trim()).filter(Boolean)))
      const res = await commitWorkshopDraftApi({
        characterCard: {
          name: form.name.trim(),
          avatarUrl: form.avatarUrl || null,
          tags: cleanedTags,
          description: form.description.trim() || null,
          personality: form.personality.trim() || null,
          scenario: form.scenario.trim() || null,
          storyGoal: form.storyGoal.trim() || null,
          firstMessage: form.firstMessage.trim() || null,
          rpgSchema: buildCleanedSchema()
        },
        worldbook: generatedWorldbook.value,
        createWorldbook: true
      })
      saved = res.characterCard
      ElMessage.success(
        res.worldbook
          ? `已创建短剧本「${saved.name}」及配套世界观《${res.worldbook.title}》`
          : `已创建短剧本「${saved.name}」`
      )
    } else {
      const payload = buildCardPayload()
      saved = props.character
        ? await updateCharacterApi(props.character.id, payload)
        : await createCharacterApi(payload)
      ElMessage.success(props.character ? '短剧本已更新' : '短剧本已创建')
    }

    emit('saved', saved)
    emit('update:visible', false)
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '保存短剧本失败')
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
    :title="dialogTitle"
    :width="stage === 'idea' ? '620px' : '820px'"
    style="max-width: 95vw"
    top="5vh"
    destroy-on-close
    data-testid="character-editor-dialog"
    @update:model-value="(val: boolean) => emit('update:visible', val)"
  >
    <!-- STAGE 1: One-Line AI Idea Quick Creation -->
    <div v-if="stage === 'idea'" class="space-y-5 py-1" data-testid="editor-idea-stage">
      <div class="space-y-2">
        <label class="block text-[13px] font-medium" style="color: var(--tavern-text-secondary)">
          一句话想法
        </label>
        <el-input
          v-model="ideaInput"
          type="textarea"
          :rows="3"
          maxlength="300"
          show-word-limit
          placeholder="例如：雨夜古董书店，偶遇失忆的落魄贵族，在黎明前解开怀表的秘密"
          data-testid="dialog-idea-input"
          @keydown.meta.enter="handleGenerateFromIdea"
          @keydown.ctrl.enter="handleGenerateFromIdea"
        />
      </div>

      <!-- Mode Pills -->
      <div class="space-y-2">
        <div class="text-[13px] font-medium" style="color: var(--tavern-text-secondary)">
          选择剧本模式
        </div>
        <div class="grid grid-cols-3 gap-2.5">
          <button
            v-for="pill in templatePills"
            :key="pill.key"
            type="button"
            class="rounded-xl px-3.5 py-3 text-left border cursor-pointer transition-all"
            :style="
              selectedTemplateKey === pill.key
                ? {
                    background: 'var(--tavern-accent-soft)',
                    borderColor: 'var(--tavern-accent)',
                    color: 'var(--tavern-text-primary)'
                  }
                : {
                    background: 'var(--tavern-bg-elevated)',
                    borderColor: 'var(--tavern-border-subtle)',
                    color: 'var(--tavern-text-secondary)'
                  }
            "
            :data-testid="`dialog-template-${pill.key}`"
            @click="selectedTemplateKey = pill.key"
          >
            <div
              class="text-sm font-semibold"
              :style="{
                color:
                  selectedTemplateKey === pill.key
                    ? 'var(--tavern-accent)'
                    : 'var(--tavern-text-primary)'
              }"
            >
              {{ pill.label }}
            </div>
            <div class="text-[11px] mt-0.5 leading-snug" style="color: var(--tavern-text-muted)">
              {{ pill.hint }}
            </div>
          </button>
        </div>
      </div>

      <!-- Optional Tags -->
      <div class="space-y-2">
        <div class="text-xs font-medium" style="color: var(--tavern-text-muted)">
          题材标签（可选）
        </div>
        <div class="flex items-center gap-2">
          <el-input
            v-model="ideaTagInput"
            size="small"
            placeholder="输入后回车，如 悬疑、奇幻、都市"
            @keyup.enter="addIdeaTag"
          />
          <el-button size="small" :icon="Plus" @click="addIdeaTag">添加</el-button>
        </div>
        <div v-if="ideaTags.length > 0" class="flex flex-wrap gap-1.5">
          <el-tag
            v-for="(tag, idx) in ideaTags"
            :key="`${tag}-${idx}`"
            size="small"
            closable
            @close="removeIdeaTag(idx)"
          >
            {{ tag }}
          </el-tag>
        </div>
      </div>

      <div class="pt-2 flex flex-col sm:flex-row sm:items-center justify-between gap-3">
        <button
          type="button"
          class="inline-flex items-center gap-1.5 text-xs bg-transparent border-0 p-0 cursor-pointer transition-colors hover:text-[var(--tavern-accent)] text-left"
          style="color: var(--tavern-text-secondary)"
          data-testid="switch-to-manual-btn"
          @click="switchToBlankManual"
        >
          <span>或者，空白手动填写</span>
          <el-icon :size="12"><ArrowRight /></el-icon>
        </button>

        <div class="flex items-center justify-end gap-2">
          <el-button @click="closeDialog">取消</el-button>
          <el-button
            type="primary"
            :loading="generating"
            :icon="MagicStick"
            data-testid="dialog-ai-generate-btn"
            @click="handleGenerateFromIdea"
          >
            {{ generating ? '正在构思短剧本...' : 'AI 一键生成短剧本' }}
          </el-button>
        </div>
      </div>
    </div>

    <!-- STAGE 2: Refined Single-Page Tweak / Manual Edit Form (NO Tabs!) -->
    <div
      v-else
      class="space-y-5 max-h-[74vh] overflow-y-auto pr-1 py-1"
      data-testid="editor-form-stage"
    >
      <!-- AI Draft Companion Worldbook Banner -->
      <div
        v-if="!isEditingExisting && generatedWorldbook"
        class="rounded-[8px] p-4 border space-y-2.5"
        style="
          background: var(--tavern-bg-elevated);
          border-color: var(--tavern-accent-border);
        "
      >
        <div class="flex flex-wrap items-center justify-between gap-2">
          <div class="flex items-center gap-2 min-w-0">
            <span
              class="w-2 h-2 rounded-full shrink-0"
              style="background: var(--tavern-accent)"
            />
            <span class="text-xs font-semibold" style="color: var(--tavern-text-primary)">
              AI 已生成短剧本草稿
            </span>
            <span
              v-if="draftUsedModelName"
              class="text-[11px]"
              style="color: var(--tavern-text-muted)"
            >
              · {{ draftUsedModelName }}
            </span>
          </div>

          <button
            type="button"
            class="inline-flex items-center gap-1 text-xs bg-transparent border-0 p-0 cursor-pointer transition-opacity hover:opacity-80"
            style="color: var(--tavern-text-secondary)"
            @click="backToIdeaStage"
          >
            <el-icon :size="12"><RefreshLeft /></el-icon>
            <span>重新用一句话生成</span>
          </button>
        </div>

        <div
          class="pt-2 border-t flex flex-wrap items-center justify-between gap-2"
          style="border-color: var(--tavern-border-subtle)"
        >
          <div class="flex items-center gap-2.5 min-w-0">
            <el-switch v-model="createCompanionWorldbook" size="small" />
            <span class="text-xs truncate" style="color: var(--tavern-text-secondary)">
              同时保存配套世界观《{{ generatedWorldbook.title }}》（{{ generatedWorldbook.entries.length }} 条自动触发设定）
            </span>
          </div>

          <button
            v-if="generatedWorldbook.entries.length > 0"
            type="button"
            class="inline-flex items-center gap-1 text-[11px] bg-transparent border-0 p-0 cursor-pointer"
            style="color: var(--tavern-accent)"
            @click="showWorldbookPreview = !showWorldbookPreview"
          >
            <span>{{ showWorldbookPreview ? '收起设定预览' : '预览世界观设定' }}</span>
            <el-icon :size="11">
              <ArrowUp v-if="showWorldbookPreview" />
              <ArrowDown v-else />
            </el-icon>
          </button>
        </div>

        <div
          v-if="showWorldbookPreview && generatedWorldbook.entries.length > 0"
          class="pt-2 space-y-1.5"
        >
          <div
            v-for="(entry, eIdx) in generatedWorldbook.entries"
            :key="eIdx"
            class="rounded-lg px-3 py-2 text-xs"
            style="background: var(--tavern-bg-base); border: 1px solid var(--tavern-border-subtle)"
          >
            <div class="font-medium" style="color: var(--tavern-text-primary)">
              {{ entry.title }}
            </div>
            <div class="text-[11px] mt-0.5 line-clamp-2" style="color: var(--tavern-text-secondary)">
              {{ entry.content }}
            </div>
          </div>
        </div>
      </div>

      <!-- Single Avatar + Horizontal Row of 6 Built-in Presets -->
      <div
        class="rounded-[8px] p-4 border space-y-3"
        style="background: var(--tavern-bg-elevated); border-color: var(--tavern-border-subtle)"
      >
        <div class="flex flex-col lg:flex-row lg:items-center gap-4">
          <div class="shrink-0">
            <AvatarUploader
              v-model="form.avatarUrl"
              label="上传封面头像"
              :fallback-text="form.name || '剧'"
              :size="76"
            />
          </div>

          <div
            class="flex-1 min-w-0 lg:pl-4 lg:border-l space-y-2"
            style="border-color: var(--tavern-border-subtle)"
          >
            <div class="flex items-center justify-between">
              <span class="text-xs font-medium" style="color: var(--tavern-text-secondary)">
                或快速选用内置预设
              </span>
              <span v-if="presetsLoading" class="text-[11px]" style="color: var(--tavern-text-muted)">
                加载中...
              </span>
            </div>

            <div v-if="avatarPresets.length > 0" class="grid grid-cols-6 gap-2">
              <button
                v-for="preset in avatarPresets"
                :key="preset.key"
                type="button"
                class="group rounded-xl p-1 border text-center cursor-pointer transition-all bg-transparent"
                :style="
                  form.avatarUrl === preset.url
                    ? {
                        borderColor: 'var(--tavern-accent)',
                        background: 'var(--tavern-accent-soft)'
                      }
                    : {
                        borderColor: 'var(--tavern-border-subtle)'
                      }
                "
                :title="preset.label"
                @click="form.avatarUrl = preset.url"
              >
                <div class="w-full aspect-square rounded-lg overflow-hidden">
                  <img
                    :src="resolveMediaUrl(preset.url)"
                    :alt="preset.label"
                    class="w-full h-full object-cover group-hover:scale-105 transition-transform"
                  />
                </div>
                <div
                  class="text-[10px] truncate mt-1 font-medium"
                  :style="{
                    color:
                      form.avatarUrl === preset.url
                        ? 'var(--tavern-accent)'
                        : 'var(--tavern-text-muted)'
                  }"
                >
                  {{ preset.label }}
                </div>
              </button>
            </div>
          </div>
        </div>
      </div>

      <!-- Name & Tags -->
      <div class="grid grid-cols-1 md:grid-cols-2 gap-4">
        <div>
          <label class="block text-xs font-medium mb-1.5" style="color: var(--tavern-text-secondary)">
            角色 / 剧本名称 <span style="color: var(--tavern-accent)">*</span>
          </label>
          <el-input
            v-model="form.name"
            maxlength="128"
            placeholder="例如：雨夜书店掌柜·林序"
            data-testid="editor-name-input"
          />
        </div>

        <div>
          <label class="block text-xs font-medium mb-1.5" style="color: var(--tavern-text-secondary)">
            标签分类
          </label>
          <div class="flex items-center gap-2">
            <el-input
              v-model="newTagInput"
              placeholder="输入后回车添加，如 悬疑、恋爱"
              @keyup.enter="addTag"
            />
            <el-button :icon="Plus" @click="addTag">添加</el-button>
          </div>
          <div v-if="form.tags.length > 0" class="flex flex-wrap gap-1.5 mt-2">
            <el-tag
              v-for="(tag, idx) in form.tags"
              :key="`${tag}-${idx}`"
              size="small"
              closable
              @close="removeTag(idx)"
            >
              {{ tag }}
            </el-tag>
          </div>
        </div>
      </div>

      <!-- Story Goal (Highlighted with Warm Gold Dot) -->
      <div>
        <label
          class="flex items-center gap-1.5 text-xs font-semibold mb-1.5"
          style="color: var(--tavern-text-primary)"
        >
          <span class="w-1.5 h-1.5 rounded-full" style="background: var(--tavern-accent)" />
          <span>本局小目标</span>
          <span class="font-normal text-[11px]" style="color: var(--tavern-text-muted)">
            （引导 8–15 轮短剧本节奏推进）
          </span>
        </label>
        <el-input
          v-model="form.storyGoal"
          maxlength="500"
          placeholder="例如：在午夜钟声响起前赢得她的信任，查明失踪怀表的真正归属"
          data-testid="editor-story-goal-input"
        />
      </div>

      <!-- Description & Personality -->
      <div class="grid grid-cols-1 md:grid-cols-2 gap-4">
        <div>
          <label class="block text-xs font-medium mb-1.5" style="color: var(--tavern-text-secondary)">
            角色简介
          </label>
          <el-input
            v-model="form.description"
            type="textarea"
            :rows="3"
            placeholder="简述角色身份、外貌气质与背景..."
          />
        </div>

        <div>
          <label class="block text-xs font-medium mb-1.5" style="color: var(--tavern-text-secondary)">
            性格设定
          </label>
          <el-input
            v-model="form.personality"
            type="textarea"
            :rows="3"
            placeholder="描述说话语气、反差特质与行事风格..."
          />
        </div>
      </div>

      <!-- Scenario & First Message -->
      <div class="grid grid-cols-1 md:grid-cols-2 gap-4">
        <div>
          <label class="block text-xs font-medium mb-1.5" style="color: var(--tavern-text-secondary)">
            剧情场景
          </label>
          <el-input
            v-model="form.scenario"
            type="textarea"
            :rows="3"
            placeholder="故事发生在何时何地？双方此刻的关系前提..."
          />
        </div>

        <div>
          <label class="block text-xs font-medium mb-1.5" style="color: var(--tavern-text-secondary)">
            开场白
          </label>
          <el-input
            v-model="form.firstMessage"
            type="textarea"
            :rows="3"
            placeholder="开场第一句话与动作氛围描写..."
          />
        </div>
      </div>

      <!-- Existing Worldbook Binding (hidden when auto-creating companion worldbook) -->
      <div
        v-if="isEditingExisting || !generatedWorldbook || !createCompanionWorldbook"
        class="rounded-[8px] p-4 border space-y-2"
        style="background: var(--tavern-bg-elevated); border-color: var(--tavern-border-subtle)"
      >
        <div class="flex items-center justify-between gap-2">
          <div class="flex items-center gap-1.5 text-xs font-medium" style="color: var(--tavern-text-secondary)">
            <el-icon :size="13" style="color: var(--tavern-accent)"><Reading /></el-icon>
            <span>关联世界观</span>
          </div>
          <button
            type="button"
            class="text-xs bg-transparent border-0 p-0 cursor-pointer"
            style="color: var(--tavern-accent)"
            @click="goManageWorldbooks"
          >
            管理世界观
          </button>
        </div>
        <el-select
          v-model="form.defaultWorldbookId"
          clearable
          filterable
          :loading="worldbooksLoading"
          placeholder="不关联默认世界观"
          class="w-full"
          @clear="form.defaultWorldbookId = null"
        >
          <el-option
            v-for="wb in worldbooks"
            :key="wb.id"
            :label="`${wb.title}（${wb.entryCount} 条设定）`"
            :value="wb.id"
          />
        </el-select>
      </div>

      <!-- Slim RPG Section (Mode + 2-3 Core Stats + Read-Only Milestones) -->
      <div class="pt-2 border-t" style="border-color: var(--tavern-border-subtle)">
        <RpgSchemaEditor
          v-model="form.rpgSchema"
          :templates="rpgTemplates"
          :templates-loading="templatesLoading"
        />
      </div>
    </div>

    <template v-if="stage === 'form'" #footer>
      <div class="flex items-center justify-between gap-2">
        <button
          v-if="!isEditingExisting && !generatedWorldbook"
          type="button"
          class="text-xs bg-transparent border-0 p-0 cursor-pointer"
          style="color: var(--tavern-text-secondary)"
          @click="backToIdeaStage"
        >
          ← 返回一句话 AI 生成
        </button>
        <span v-else />

        <div class="flex items-center gap-2">
          <el-button @click="closeDialog">取消</el-button>
          <el-button
            type="primary"
            :loading="saving"
            data-testid="editor-save-btn"
            @click="handleSave"
          >
            {{ isEditingExisting ? '保存修改' : '保存并创建' }}
          </el-button>
        </div>
      </div>
    </template>
  </el-dialog>
</template>
