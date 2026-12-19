<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  ChatDotRound,
  Check,
  Delete,
  MagicStick,
  Plus,
  Reading,
  Refresh,
  Setting,
  UserFilled
} from '@element-plus/icons-vue'
import AvatarUploader from '@/components/AvatarUploader.vue'
import RpgSchemaEditor from '@/components/characters/RpgSchemaEditor.vue'
import WorkshopPolishDialog from '@/components/workshop/WorkshopPolishDialog.vue'
import WorkshopWorldbookEditor from '@/components/workshop/WorkshopWorldbookEditor.vue'
import { getAvatarPresetsApi, getRpgTemplatesApi } from '@/api/character'
import { listModelsApi } from '@/api/model'
import { resolveMediaUrl } from '@/api/http'
import { commitWorkshopDraftApi, generateWorkshopDraftApi } from '@/api/workshop'
import {
  cloneRpgSchema,
  type CharacterAvatarPreset,
  type RpgSchemaConfig,
  type RpgTemplatePreset
} from '@/types/character'
import type { ModelConfigResponse } from '@/types/model'
import type {
  WorkshopCharacterDraft,
  WorkshopCommitResponse,
  WorkshopPolishContext,
  WorkshopRpgTemplateKey,
  WorkshopWorldbookDraft
} from '@/types/workshop'

const router = useRouter()

// Reference metadata
const models = ref<ModelConfigResponse[]>([])
const modelsLoading = ref(false)
const rpgTemplates = ref<RpgTemplatePreset[]>([])
const templatesLoading = ref(false)
const avatarPresets = ref<CharacterAvatarPreset[]>([])

// Wizard inputs
const wizard = reactive<{
  idea: string
  tags: string[]
  personalityKeywords: string[]
  modelConfigId: number | null
  rpgTemplateKey: WorkshopRpgTemplateKey
  styleHint: string
}>({
  idea: '',
  tags: [],
  personalityKeywords: [],
  modelConfigId: null,
  rpgTemplateKey: 'romance_sim',
  styleHint: ''
})

const customTagInput = ref('')
const customPersonalityInput = ref('')
const draftCardTagInput = ref('')

const PRESET_TAGS = ['奇幻', '恋爱', '跑团', '赛博朋克', '悬疑', '古风', '校园', '克苏鲁', '治愈', '冒险']
const PRESET_PERSONALITIES = ['外冷内热', '傲娇', '温柔腹黑', '神秘优雅', '毒舌', '冷静理智', '热血正直', '护短']

const INSPIRATION_EXAMPLES: {
  label: string
  idea: string
  tags: string[]
  personalityKeywords: string[]
  rpgTemplateKey: WorkshopRpgTemplateKey
  styleHint: string
}[] = [
  {
    label: '琥珀酒馆占星师',
    idea: '失忆的银月占星师在琥珀酒馆阁楼守护半卷星图，只向有缘旅人吐露命运伏笔',
    tags: ['奇幻', '恋爱', '酒馆'],
    personalityKeywords: ['外冷内热', '神秘优雅', '护短'],
    rpgTemplateKey: 'romance_sim',
    styleHint: '细腻奇幻酒馆叙事'
  },
  {
    label: '赛博雨夜义体医师',
    idea: '隐居新港下城区的地下义体医生，暴雨夜收留了携带巨企机密芯片的失忆雇佣兵',
    tags: ['赛博朋克', '悬疑', '跑团'],
    personalityKeywords: ['冷静理智', '毒舌', '嘴硬心软'],
    rpgTemplateKey: 'trpg_adventure',
    styleHint: '冷峻黑色电影质感'
  },
  {
    label: '禁书阁毒舌师姐',
    idea: '青崖书院掌管禁书阁的冷面师姐，表面严苛考较弟子，暗中调查十年前焚书惨案真相',
    tags: ['古风', '悬疑', '恋爱'],
    personalityKeywords: ['傲娇', '毒舌', '护短'],
    rpgTemplateKey: 'romance_sim',
    styleHint: '古典雅致兼轻快交锋'
  }
]

// Draft state
const generating = ref(false)
const committing = ref(false)
const draftSectionRef = ref<HTMLElement | null>(null)

type DraftTab = 'character' | 'rpg' | 'worldbook'
const activeDraftTab = ref<DraftTab>('character')

const hasDraft = ref(false)
const createWorldbook = ref(true)
const draftMeta = reactive<{
  usedModelName: string
  isBuiltinMock: boolean
  repaired: boolean
}>({
  usedModelName: '',
  isBuiltinMock: false,
  repaired: false
})

const draftCharacter = ref<WorkshopCharacterDraft | null>(null)
const draftWorldbook = ref<WorkshopWorldbookDraft | null>(null)

// Single-field AI polish dialog state
const polishDialog = reactive<{
  visible: boolean
  fieldPath: string
  fieldLabel: string
  currentValue: string
  entryIndex?: number
  ruleIndex?: number
}>({
  visible: false,
  fieldPath: '',
  fieldLabel: '',
  currentValue: ''
})

// Commit success dialog state
const commitSuccessVisible = ref(false)
const committedResult = ref<WorkshopCommitResponse | null>(null)

const selectedModel = computed(() =>
  models.value.find((m) => m.id === wizard.modelConfigId) ?? null
)

const templateChoices = computed(() => {
  const romance = rpgTemplates.value.find((t) => t.templateKey === 'romance_sim')
  const trpg = rpgTemplates.value.find((t) => t.templateKey === 'trpg_adventure')
  return [
    {
      key: 'romance_sim' as WorkshopRpgTemplateKey,
      title: romance?.name || '恋爱养成',
      desc: romance?.description || '好感度、信赖度与心情值三维情感追踪与 3 条心动里程碑。',
      badge: 'ROMANCE'
    },
    {
      key: 'trpg_adventure' as WorkshopRpgTemplateKey,
      title: trpg?.name || '跑团冒险',
      desc: trpg?.description || '生命值、理智值、金币与声望检定，配高能探索触发规则。',
      badge: 'TRPG'
    },
    {
      key: 'custom' as WorkshopRpgTemplateKey,
      title: '自定义 RPG 规则',
      desc: '由 AI 按题材自由设计专属数值维度与 2～3 条剧情触发器。',
      badge: 'CUSTOM'
    },
    {
      key: 'none' as WorkshopRpgTemplateKey,
      title: '纯角色扮演',
      desc: '不启用数值面板与触发规则，专注纯粹的人设与世界观对话体验。',
      badge: 'NONE'
    }
  ]
})

const polishContext = computed<WorkshopPolishContext>(() => {
  const card = draftCharacter.value
  const wb = draftWorldbook.value
  const entry =
    polishDialog.entryIndex !== undefined && wb?.entries[polishDialog.entryIndex]
      ? wb.entries[polishDialog.entryIndex]
      : null

  return {
    idea: wizard.idea.trim() || null,
    tags: card?.tags?.length ? [...card.tags] : [...wizard.tags],
    personalityKeywords: [...wizard.personalityKeywords],
    styleHint: wizard.styleHint.trim() || null,
    characterName: card?.name || null,
    characterDescription: card?.description || null,
    characterPersonality: card?.personality || null,
    characterScenario: card?.scenario || null,
    worldbookTitle: wb?.title || null,
    entryTitle: entry?.title || null,
    entryKeywords: entry?.keywords ? [...entry.keywords] : undefined
  }
})

async function loadInitialData() {
  modelsLoading.value = true
  templatesLoading.value = true
  try {
    const [modelList, templateList, presetList] = await Promise.all([
      listModelsApi().catch(() => [] as ModelConfigResponse[]),
      getRpgTemplatesApi().catch(() => [] as RpgTemplatePreset[]),
      getAvatarPresetsApi().catch(() => [] as CharacterAvatarPreset[])
    ])
    models.value = modelList
    rpgTemplates.value = templateList
    avatarPresets.value = presetList

    const defaultModel = modelList.find((m) => m.isDefault) || modelList[0] || null
    wizard.modelConfigId = defaultModel ? defaultModel.id : null
  } finally {
    modelsLoading.value = false
    templatesLoading.value = false
  }
}

function applyExample(example: (typeof INSPIRATION_EXAMPLES)[number]) {
  wizard.idea = example.idea
  wizard.tags = [...example.tags]
  wizard.personalityKeywords = [...example.personalityKeywords]
  wizard.rpgTemplateKey = example.rpgTemplateKey
  wizard.styleHint = example.styleHint
}

function toggleWizardTag(tag: string) {
  const idx = wizard.tags.indexOf(tag)
  if (idx >= 0) {
    wizard.tags.splice(idx, 1)
  } else {
    wizard.tags.push(tag)
  }
}

function addCustomTag() {
  const val = customTagInput.value.trim()
  if (!val) return
  if (!wizard.tags.includes(val)) {
    wizard.tags.push(val)
  }
  customTagInput.value = ''
}

function togglePersonalityKeyword(kw: string) {
  const idx = wizard.personalityKeywords.indexOf(kw)
  if (idx >= 0) {
    wizard.personalityKeywords.splice(idx, 1)
  } else {
    wizard.personalityKeywords.push(kw)
  }
}

function addCustomPersonality() {
  const val = customPersonalityInput.value.trim()
  if (!val) return
  if (!wizard.personalityKeywords.includes(val)) {
    wizard.personalityKeywords.push(val)
  }
  customPersonalityInput.value = ''
}

function addDraftCardTag() {
  if (!draftCharacter.value) return
  const val = draftCardTagInput.value.trim()
  if (!val) return
  if (!draftCharacter.value.tags.includes(val)) {
    draftCharacter.value.tags.push(val)
  }
  draftCardTagInput.value = ''
}

function removeDraftCardTag(idx: number) {
  draftCharacter.value?.tags.splice(idx, 1)
}

async function handleGenerateDraft() {
  if (!wizard.idea.trim()) {
    ElMessage.warning('请先输入一句话脑洞，或点击上方示例灵感快速填充')
    return
  }

  generating.value = true
  try {
    const res = await generateWorkshopDraftApi({
      modelConfigId: wizard.modelConfigId,
      idea: wizard.idea.trim(),
      tags: wizard.tags,
      personalityKeywords: wizard.personalityKeywords,
      rpgTemplateKey: wizard.rpgTemplateKey,
      styleHint: wizard.styleHint.trim() || null
    })

    draftCharacter.value = {
      ...res.characterCard,
      description: res.characterCard.description ?? '',
      personality: res.characterCard.personality ?? '',
      scenario: res.characterCard.scenario ?? '',
      firstMessage: res.characterCard.firstMessage ?? '',
      exampleDialogue: res.characterCard.exampleDialogue ?? '',
      systemPrompt: res.characterCard.systemPrompt ?? '',
      tags: [...(res.characterCard.tags || [])],
      rpgSchema: cloneRpgSchema(res.characterCard.rpgSchema)
    }

    draftWorldbook.value = {
      title: res.worldbook?.title || `${res.characterCard.name}·世界观设定集`,
      description: res.worldbook?.description ?? '',
      tags: [...(res.worldbook?.tags || [])],
      entries: (res.worldbook?.entries || []).map((e) => ({
        title: e.title || '',
        triggerMode: e.triggerMode === 'CONSTANT' ? 'CONSTANT' : 'KEYWORD',
        keywords: [...(e.keywords || [])],
        content: e.content || '',
        priority: Number(e.priority ?? 100),
        enabled: e.enabled !== false
      }))
    }

    draftMeta.usedModelName = res.usedModelName
    draftMeta.isBuiltinMock = res.isBuiltinMock
    draftMeta.repaired = res.repaired
    createWorldbook.value = true
    hasDraft.value = true
    activeDraftTab.value = 'character'

    ElMessage.success(
      `联合草稿已生成：${res.characterCard.rpgSchema?.triggerRules?.length || 0} 条触发规则 · ${res.worldbook?.entries?.length || 0} 条世界书词条`
    )

    await nextTick()
    draftSectionRef.value?.scrollIntoView({ behavior: 'smooth', block: 'start' })
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '联合生成草稿失败，请稍后重试')
  } finally {
    generating.value = false
  }
}

function openPolishForCharacterField(
  fieldKey:
    | 'name'
    | 'description'
    | 'personality'
    | 'scenario'
    | 'firstMessage'
    | 'exampleDialogue'
    | 'systemPrompt',
  fieldLabel: string
) {
  if (!draftCharacter.value) return
  polishDialog.fieldPath = `characterCard.${fieldKey}`
  polishDialog.fieldLabel = fieldLabel
  polishDialog.currentValue = String(draftCharacter.value[fieldKey] || '')
  polishDialog.entryIndex = undefined
  polishDialog.ruleIndex = undefined
  polishDialog.visible = true
}

function openPolishForTriggerRule(ruleIndex: number) {
  const rule = draftCharacter.value?.rpgSchema?.triggerRules?.[ruleIndex]
  if (!rule) return
  polishDialog.fieldPath = 'triggerRule.hiddenPersonaInjection'
  polishDialog.fieldLabel = `触发规则隐藏人设 · ${rule.name || rule.milestoneTitle || `#${ruleIndex + 1}`}`
  polishDialog.currentValue = rule.hiddenPersonaInjection || ''
  polishDialog.entryIndex = undefined
  polishDialog.ruleIndex = ruleIndex
  polishDialog.visible = true
}

function openPolishForWorldbook(payload: { fieldPath: string; fieldLabel: string; entryIndex?: number }) {
  if (!draftWorldbook.value) return
  polishDialog.fieldPath = payload.fieldPath
  polishDialog.fieldLabel = payload.fieldLabel
  polishDialog.entryIndex = payload.entryIndex
  polishDialog.ruleIndex = undefined

  if (payload.fieldPath === 'worldbook.title') {
    polishDialog.currentValue = draftWorldbook.value.title || ''
  } else if (payload.fieldPath === 'worldbook.description') {
    polishDialog.currentValue = draftWorldbook.value.description || ''
  } else if (payload.entryIndex !== undefined) {
    polishDialog.currentValue = draftWorldbook.value.entries[payload.entryIndex]?.content || ''
  } else {
    polishDialog.currentValue = ''
  }
  polishDialog.visible = true
}

function handlePolishApplied(newValue: string) {
  if (polishDialog.fieldPath.startsWith('characterCard.') && draftCharacter.value) {
    const key = polishDialog.fieldPath.replace('characterCard.', '') as
      | 'name'
      | 'description'
      | 'personality'
      | 'scenario'
      | 'firstMessage'
      | 'exampleDialogue'
      | 'systemPrompt'
    draftCharacter.value[key] = newValue
    return
  }

  if (
    polishDialog.fieldPath === 'triggerRule.hiddenPersonaInjection' &&
    polishDialog.ruleIndex !== undefined &&
    draftCharacter.value?.rpgSchema?.triggerRules?.[polishDialog.ruleIndex]
  ) {
    const updatedSchema = cloneRpgSchema(draftCharacter.value.rpgSchema)
    const targetRule = updatedSchema.triggerRules[polishDialog.ruleIndex]
    if (targetRule) {
      targetRule.hiddenPersonaInjection = newValue
    }
    draftCharacter.value.rpgSchema = updatedSchema
    return
  }

  if (draftWorldbook.value) {
    if (polishDialog.fieldPath === 'worldbook.title') {
      draftWorldbook.value.title = newValue
    } else if (polishDialog.fieldPath === 'worldbook.description') {
      draftWorldbook.value.description = newValue
    } else if (
      polishDialog.entryIndex !== undefined &&
      draftWorldbook.value.entries[polishDialog.entryIndex]
    ) {
      draftWorldbook.value.entries[polishDialog.entryIndex].content = newValue
    }
  }
}

function validateRpgSchema(schema: RpgSchemaConfig): string | null {
  if (!schema.enabled) return null
  const seenKeys = new Set<string>()
  for (const stat of schema.stats) {
    const k = stat.key.trim()
    if (!k) return 'RPG 数值属性存在空 Key，请完善或删除无效行'
    if (seenKeys.has(k)) return `RPG 数值属性 Key「${k}」重复`
    seenKeys.add(k)
    if (stat.minValue > stat.maxValue) {
      return `RPG 属性「${stat.label || k}」下限不能大于上限`
    }
    if (stat.initialValue < stat.minValue || stat.initialValue > stat.maxValue) {
      return `RPG 属性「${stat.label || k}」初始值必须在 [${stat.minValue}, ${stat.maxValue}] 之间`
    }
  }
  for (const [idx, rule] of schema.triggerRules.entries()) {
    const label = rule.name?.trim() || `规则 #${idx + 1}`
    if (!rule.milestoneTitle?.trim()) return `触发规则「${label}」缺少里程碑标题`
    if (!rule.hiddenPersonaInjection?.trim()) return `触发规则「${label}」缺少隐藏人设注入指令`
    if (rule.condition.type === 'STAT_COMPARE') {
      if (!rule.condition.statKey?.trim()) return `触发规则「${label}」缺少目标属性 Key`
    } else if (!rule.condition.tagOrItem?.trim()) {
      return `触发规则「${label}」缺少匹配的状态标签或道具名称`
    }
  }
  return null
}

function validateBeforeCommit(): boolean {
  if (!draftCharacter.value) return false
  if (!draftCharacter.value.name?.trim()) {
    activeDraftTab.value = 'character'
    ElMessage.warning('请填写角色名称')
    return false
  }
  const rpgErr = validateRpgSchema(draftCharacter.value.rpgSchema)
  if (rpgErr) {
    activeDraftTab.value = 'rpg'
    ElMessage.warning(rpgErr)
    return false
  }
  if (createWorldbook.value && draftWorldbook.value) {
    if (!draftWorldbook.value.title?.trim()) {
      activeDraftTab.value = 'worldbook'
      ElMessage.warning('请填写配套世界书标题')
      return false
    }
    for (const [idx, entry] of draftWorldbook.value.entries.entries()) {
      if (!entry.title?.trim()) {
        activeDraftTab.value = 'worldbook'
        ElMessage.warning(`世界书第 ${idx + 1} 条词条缺少标题`)
        return false
      }
      if (!entry.content?.trim()) {
        activeDraftTab.value = 'worldbook'
        ElMessage.warning(`世界书词条「${entry.title}」缺少正文内容`)
        return false
      }
      if (entry.triggerMode === 'KEYWORD') {
        const validKw = entry.keywords.map((k) => k.trim()).filter(Boolean)
        if (validKw.length === 0) {
          activeDraftTab.value = 'worldbook'
          ElMessage.warning(`关键词触发词条「${entry.title}」至少需要配置 1 个触发关键词`)
          return false
        }
      }
    }
  }
  return true
}

async function handleCommitDraft() {
  if (!draftCharacter.value) return
  if (!validateBeforeCommit()) return

  committing.value = true
  try {
    const cleanedCard: WorkshopCharacterDraft = {
      ...draftCharacter.value,
      name: draftCharacter.value.name.trim(),
      description: draftCharacter.value.description?.trim() || null,
      personality: draftCharacter.value.personality?.trim() || null,
      scenario: draftCharacter.value.scenario?.trim() || null,
      firstMessage: draftCharacter.value.firstMessage?.trim() || null,
      exampleDialogue: draftCharacter.value.exampleDialogue?.trim() || null,
      systemPrompt: draftCharacter.value.systemPrompt?.trim() || null,
      tags: Array.from(new Set(draftCharacter.value.tags.map((t) => t.trim()).filter(Boolean))),
      rpgSchema: cloneRpgSchema(draftCharacter.value.rpgSchema)
    }

    const cleanedWorldbook: WorkshopWorldbookDraft | null =
      createWorldbook.value && draftWorldbook.value
        ? {
            title: draftWorldbook.value.title.trim(),
            description: draftWorldbook.value.description?.trim() || null,
            tags: Array.from(new Set(draftWorldbook.value.tags.map((t) => t.trim()).filter(Boolean))),
            entries: draftWorldbook.value.entries.map((entry) => ({
              title: entry.title.trim(),
              triggerMode: entry.triggerMode,
              keywords:
                entry.triggerMode === 'CONSTANT'
                  ? []
                  : Array.from(new Set(entry.keywords.map((k) => k.trim()).filter(Boolean))),
              content: entry.content.trim(),
              priority: Math.min(9999, Math.max(0, Math.round(Number(entry.priority ?? 100)))),
              enabled: entry.enabled !== false
            }))
          }
        : null

    const result = await commitWorkshopDraftApi({
      characterCard: cleanedCard,
      worldbook: cleanedWorldbook,
      createWorldbook: createWorldbook.value
    })

    committedResult.value = result
    commitSuccessVisible.value = true
    ElMessage.success(
      result.worldbook
        ? `已入库角色卡「${result.characterCard.name}」并自动绑定世界书「${result.worldbook.title}」`
        : `已入库角色卡「${result.characterCard.name}」`
    )
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '一键入库失败，请检查草稿字段')
  } finally {
    committing.value = false
  }
}

async function handleClearDraft() {
  try {
    await ElMessageBox.confirm('确定清空当前未入库的草稿吗？', '清空草稿', {
      confirmButtonText: '确认清空',
      cancelButtonText: '取消',
      type: 'warning'
    })
    hasDraft.value = false
    draftCharacter.value = null
    draftWorldbook.value = null
  } catch {
    // cancelled
  }
}

function resetForNewCreation() {
  commitSuccessVisible.value = false
  hasDraft.value = false
  draftCharacter.value = null
  draftWorldbook.value = null
  wizard.idea = ''
}

function goToCharacters() {
  commitSuccessVisible.value = false
  router.push('/characters')
}

function goToWorldbooks() {
  commitSuccessVisible.value = false
  router.push('/worldbooks')
}

function goToChatWithCharacter() {
  const cardId = committedResult.value?.characterCard?.id
  commitSuccessVisible.value = false
  const target = cardId ? { path: '/chat', query: { characterId: String(cardId) } } : '/chat'
  const href = router.resolve(target).href
  const opened = window.open(href, '_blank', 'noopener,noreferrer')
  if (!opened) {
    router.push(target)
  }
}

onMounted(() => {
  loadInitialData()
})
</script>

<template>
  <div class="space-y-6">
    <!-- STEP 1: Inspiration Wizard Card -->
    <section class="tavern-glass rounded-2xl p-6 space-y-5">
      <div class="flex flex-col lg:flex-row lg:items-start justify-between gap-4">
        <div class="space-y-1.5">
          <div class="inline-flex items-center gap-2 px-3 py-1 rounded-full text-xs font-semibold tavern-badge-gold">
            <el-icon><MagicStick /></el-icon>
            <span>AI 联合创作向导</span>
          </div>
          <h2 class="text-xl font-bold m-0" style="color: var(--tavern-text-primary)">
            一句话脑洞，一键生成「角色卡 + RPG 规则 + 世界书」
          </h2>
          <p class="text-sm m-0" style="color: var(--tavern-text-secondary)">
            支持选用内置免 Key Demo Mock 模型或任意已配置的 OpenAI 兼容模型；生成后可自由编辑、逐字段 AI 润色，并在单事务中一键入库自动绑定。
          </p>
        </div>

        <!-- Quick-fill inspiration examples -->
        <div class="flex flex-wrap items-center gap-2 shrink-0">
          <span class="text-xs" style="color: var(--tavern-text-muted)">快速试玩示例：</span>
          <button
            v-for="example in INSPIRATION_EXAMPLES"
            :key="example.label"
            type="button"
            class="px-3 py-1.5 rounded-xl text-xs font-medium border cursor-pointer transition-all"
            style="
              background: var(--tavern-surface);
              border-color: var(--tavern-border);
              color: var(--tavern-accent-bright);
            "
            @click="applyExample(example)"
          >
            ✦ {{ example.label }}
          </button>
        </div>
      </div>

      <!-- Core Idea Input -->
      <div>
        <div class="text-xs font-semibold mb-1.5" style="color: var(--tavern-text-secondary)">
          一句话脑洞 / 核心创意 <span class="text-amber-400">*</span>
        </div>
        <el-input
          v-model="wizard.idea"
          type="textarea"
          :rows="3"
          maxlength="2000"
          show-word-limit
          placeholder="例如：失忆的银月占星师在琥珀酒馆阁楼守护半卷星图，表面冷淡毒舌，实则在等待能读懂星象的契约者..."
          data-testid="workshop-idea-input"
        />
      </div>

      <!-- Genre Tags & Personality Keywords -->
      <div class="grid grid-cols-1 lg:grid-cols-2 gap-5">
        <!-- Genre Tags -->
        <div
          class="rounded-xl p-4 border space-y-3"
          style="background: var(--tavern-surface); border-color: var(--tavern-border-subtle)"
        >
          <div class="flex items-center justify-between">
            <span class="text-xs font-semibold" style="color: var(--tavern-text-secondary)">
              题材标签 ({{ wizard.tags.length }})
            </span>
            <span class="text-[11px]" style="color: var(--tavern-text-muted)">点选或自定义输入</span>
          </div>

          <div class="flex flex-wrap gap-1.5">
            <button
              v-for="tag in PRESET_TAGS"
              :key="tag"
              type="button"
              class="px-2.5 py-1 rounded-full text-xs border cursor-pointer transition-all"
              :style="
                wizard.tags.includes(tag)
                  ? {
                      background: 'var(--tavern-accent-soft)',
                      borderColor: 'var(--tavern-accent)',
                      color: 'var(--tavern-accent-bright)'
                    }
                  : {
                      background: 'transparent',
                      borderColor: 'var(--tavern-border-subtle)',
                      color: 'var(--tavern-text-secondary)'
                    }
              "
              @click="toggleWizardTag(tag)"
            >
              # {{ tag }}
            </button>
          </div>

          <div class="flex items-center gap-2">
            <el-input
              v-model="customTagInput"
              size="small"
              placeholder="自定义题材标签，回车添加"
              @keyup.enter="addCustomTag"
            />
            <el-button size="small" plain :icon="Plus" @click="addCustomTag">添加</el-button>
          </div>

          <div v-if="wizard.tags.length > 0" class="flex flex-wrap gap-1.5">
            <el-tag
              v-for="(tag, idx) in wizard.tags"
              :key="tag"
              size="small"
              closable
              disable-transitions
              effect="dark"
              @close="wizard.tags.splice(idx, 1)"
            >
              {{ tag }}
            </el-tag>
          </div>
        </div>

        <!-- Personality Keywords -->
        <div
          class="rounded-xl p-4 border space-y-3"
          style="background: var(--tavern-surface); border-color: var(--tavern-border-subtle)"
        >
          <div class="flex items-center justify-between">
            <span class="text-xs font-semibold" style="color: var(--tavern-text-secondary)">
              性格关键词 ({{ wizard.personalityKeywords.length }})
            </span>
            <span class="text-[11px]" style="color: var(--tavern-text-muted)">锚定角色反差与口吻</span>
          </div>

          <div class="flex flex-wrap gap-1.5">
            <button
              v-for="kw in PRESET_PERSONALITIES"
              :key="kw"
              type="button"
              class="px-2.5 py-1 rounded-full text-xs border cursor-pointer transition-all"
              :style="
                wizard.personalityKeywords.includes(kw)
                  ? {
                      background: 'var(--tavern-accent-soft)',
                      borderColor: 'var(--tavern-accent)',
                      color: 'var(--tavern-accent-bright)'
                    }
                  : {
                      background: 'transparent',
                      borderColor: 'var(--tavern-border-subtle)',
                      color: 'var(--tavern-text-secondary)'
                    }
              "
              @click="togglePersonalityKeyword(kw)"
            >
              {{ kw }}
            </button>
          </div>

          <div class="flex items-center gap-2">
            <el-input
              v-model="customPersonalityInput"
              size="small"
              placeholder="自定义性格关键词，回车添加"
              @keyup.enter="addCustomPersonality"
            />
            <el-button size="small" plain :icon="Plus" @click="addCustomPersonality">添加</el-button>
          </div>

          <div v-if="wizard.personalityKeywords.length > 0" class="flex flex-wrap gap-1.5">
            <el-tag
              v-for="(kw, idx) in wizard.personalityKeywords"
              :key="kw"
              size="small"
              type="warning"
              closable
              disable-transitions
              effect="dark"
              @close="wizard.personalityKeywords.splice(idx, 1)"
            >
              {{ kw }}
            </el-tag>
          </div>
        </div>
      </div>

      <!-- RPG Template Selection -->
      <div class="space-y-2.5">
        <div class="flex items-center justify-between">
          <span class="text-xs font-semibold" style="color: var(--tavern-text-secondary)">
            配套 RPG 属性与触发规则模板
          </span>
          <span v-if="templatesLoading" class="text-xs" style="color: var(--tavern-text-muted)">
            加载模板中...
          </span>
        </div>

        <div class="grid grid-cols-1 sm:grid-cols-2 xl:grid-cols-4 gap-3">
          <button
            v-for="tpl in templateChoices"
            :key="tpl.key"
            type="button"
            class="rounded-xl p-3.5 border text-left cursor-pointer transition-all bg-transparent"
            :style="
              wizard.rpgTemplateKey === tpl.key
                ? {
                    borderColor: 'var(--tavern-accent)',
                    background: 'var(--tavern-accent-soft)',
                    boxShadow: '0 0 0 1px var(--tavern-accent)'
                  }
                : {
                    borderColor: 'var(--tavern-border-subtle)',
                    background: 'var(--tavern-surface)'
                  }
            "
            :data-testid="`template-${tpl.key}`"
            @click="wizard.rpgTemplateKey = tpl.key"
          >
            <div class="flex items-center justify-between gap-2">
              <span class="text-sm font-bold" style="color: var(--tavern-text-primary)">
                {{ tpl.title }}
              </span>
              <span class="px-2 py-0.5 rounded-full text-[10px] font-semibold tavern-badge-gold">
                {{ tpl.badge }}
              </span>
            </div>
            <p class="text-xs m-0 mt-1.5 leading-relaxed" style="color: var(--tavern-text-secondary)">
              {{ tpl.desc }}
            </p>
          </button>
        </div>
      </div>

      <!-- Model Selector + Style Hint + Generate CTA -->
      <div
        class="pt-4 border-t grid grid-cols-1 lg:grid-cols-12 gap-4 items-end"
        style="border-color: var(--tavern-border-subtle)"
      >
        <div class="lg:col-span-5">
          <div class="flex items-center justify-between mb-1.5">
            <span class="text-xs font-semibold" style="color: var(--tavern-text-secondary)">
              选择创作模型（支持 Demo Mock 免 Key）
            </span>
            <el-button link size="small" type="primary" :icon="Setting" @click="router.push('/settings')">
              管理模型
            </el-button>
          </div>
          <el-select
            v-model="wizard.modelConfigId"
            :loading="modelsLoading"
            class="w-full!"
            placeholder="请选择生成模型"
            data-testid="workshop-model-select"
          >
            <el-option
              v-for="m in models"
              :key="m.id"
              :label="m.isBuiltinMock ? `${m.name}（内置 Demo Mock · 免 Key）` : `${m.name} (${m.modelName})`"
              :value="m.id"
            >
              <div class="flex items-center justify-between gap-2">
                <span class="truncate">{{ m.name }}</span>
                <span class="text-xs opacity-75 shrink-0">
                  {{ m.isBuiltinMock ? '内置 Demo Mock' : m.modelName }}
                </span>
              </div>
            </el-option>
          </el-select>
        </div>

        <div class="lg:col-span-4">
          <div class="text-xs font-semibold mb-1.5" style="color: var(--tavern-text-secondary)">
            文风偏好补充（可选）
          </div>
          <el-input
            v-model="wizard.styleHint"
            placeholder="如：轻小说吐槽风、古典雅致、冷峻克苏鲁..."
            clearable
          />
        </div>

        <div class="lg:col-span-3 flex justify-end">
          <el-button
            type="primary"
            size="large"
            class="w-full! tavern-amber-glow"
            :icon="MagicStick"
            :loading="generating"
            data-testid="workshop-generate-btn"
            @click="handleGenerateDraft"
          >
            {{ generating ? 'AI 正在联合构思草稿...' : hasDraft ? '重新联合生成草稿' : '一键联合生成草稿' }}
          </el-button>
        </div>
      </div>

      <div
        v-if="selectedModel?.isBuiltinMock"
        class="text-xs flex items-center gap-2"
        style="color: var(--tavern-text-muted)"
      >
        <span class="px-2 py-0.5 rounded-full tavern-badge-gold text-[11px]">Demo Mock</span>
        <span>当前选用内置免 Key 演示模型，无需外部 API Key 即可完整生成结构化角色卡、RPG 规则与 4 条世界书词条。</span>
      </div>
    </section>

    <!-- STEP 2: Editable Draft Workspace -->
    <section
      v-if="hasDraft && draftCharacter && draftWorldbook"
      ref="draftSectionRef"
      class="tavern-glass rounded-2xl p-6 space-y-5"
      data-testid="workshop-draft-workspace"
    >
      <!-- Draft Summary & Commit Toolbar -->
      <div
        class="pb-4 border-b flex flex-col lg:flex-row lg:items-center justify-between gap-4"
        style="border-color: var(--tavern-border-subtle)"
      >
        <div class="space-y-1.5">
          <div class="flex flex-wrap items-center gap-2">
            <h3 class="text-lg font-bold m-0" style="color: var(--tavern-text-primary)">
              可编辑联合草稿 · {{ draftCharacter.name || '未命名角色' }}
            </h3>
            <span class="px-2.5 py-0.5 rounded-full text-[11px] font-semibold tavern-badge-gold">
              {{ draftMeta.usedModelName }}{{ draftMeta.isBuiltinMock ? ' · Mock' : '' }}
            </span>
            <span
              v-if="draftMeta.repaired"
              class="px-2.5 py-0.5 rounded-full text-[11px] tavern-badge-keyword"
            >
              已自动容错剥离围栏 / 修复 JSON
            </span>
          </div>
          <p class="text-xs m-0" style="color: var(--tavern-text-secondary)">
            可自由修改任意字段或点击字段旁的「AI 润色/重写」局部优化；确认无误后点击右侧按钮一键入库并自动绑定默认世界书。
          </p>
        </div>

        <div class="flex flex-wrap items-center gap-2.5 shrink-0">
          <el-button plain :icon="Delete" @click="handleClearDraft">
            清空草稿
          </el-button>
          <el-button plain :icon="Refresh" :loading="generating" @click="handleGenerateDraft">
            重生成
          </el-button>
          <el-button
            type="primary"
            size="large"
            class="tavern-amber-glow"
            :icon="Check"
            :loading="committing"
            data-testid="workshop-commit-btn"
            @click="handleCommitDraft"
          >
            {{
              committing
                ? '正在单事务入库...'
                : createWorldbook
                  ? '一键入库（角色卡 + 绑定世界书）'
                  : '一键入库（仅角色卡）'
            }}
          </el-button>
        </div>
      </div>

      <!-- Quick Stats Strip -->
      <div class="grid grid-cols-2 sm:grid-cols-4 gap-3">
        <div
          class="rounded-xl px-4 py-3 border"
          style="background: var(--tavern-surface); border-color: var(--tavern-border-subtle)"
        >
          <div class="text-[11px]" style="color: var(--tavern-text-muted)">RPG 模式</div>
          <div class="text-sm font-bold mt-0.5" style="color: var(--tavern-accent-bright)">
            {{ draftCharacter.rpgSchema.enabled ? draftCharacter.rpgSchema.mode : '纯扮演（未启用）' }}
          </div>
        </div>
        <div
          class="rounded-xl px-4 py-3 border"
          style="background: var(--tavern-surface); border-color: var(--tavern-border-subtle)"
        >
          <div class="text-[11px]" style="color: var(--tavern-text-muted)">RPG 数值属性</div>
          <div class="text-sm font-bold mt-0.5" style="color: var(--tavern-text-primary)">
            {{ draftCharacter.rpgSchema.enabled ? draftCharacter.rpgSchema.stats.length : 0 }} 项
          </div>
        </div>
        <div
          class="rounded-xl px-4 py-3 border"
          style="background: var(--tavern-surface); border-color: var(--tavern-border-subtle)"
        >
          <div class="text-[11px]" style="color: var(--tavern-text-muted)">RPG 触发规则</div>
          <div class="text-sm font-bold mt-0.5" style="color: var(--tavern-text-primary)">
            {{ draftCharacter.rpgSchema.enabled ? draftCharacter.rpgSchema.triggerRules.length : 0 }} 条
          </div>
        </div>
        <div
          class="rounded-xl px-4 py-3 border"
          style="background: var(--tavern-surface); border-color: var(--tavern-border-subtle)"
        >
          <div class="text-[11px]" style="color: var(--tavern-text-muted)">配套世界书词条</div>
          <div class="text-sm font-bold mt-0.5" style="color: var(--tavern-text-primary)">
            {{ createWorldbook ? `${draftWorldbook.entries.length} 条` : '已关闭同步创建' }}
          </div>
        </div>
      </div>

      <!-- 3-Tab Draft Editor -->
      <el-tabs v-model="activeDraftTab">
        <!-- TAB 1: Character Card Fields -->
        <el-tab-pane label="角色卡核心设定" name="character">
          <div class="space-y-5 py-2">
            <!-- Avatar Picker -->
            <div
              class="rounded-xl p-4 border grid grid-cols-1 lg:grid-cols-12 gap-5 items-start"
              style="background: var(--tavern-surface); border-color: var(--tavern-border-subtle)"
            >
              <div class="lg:col-span-5 space-y-2">
                <div class="text-xs font-semibold" style="color: var(--tavern-text-secondary)">
                  角色主头像（支持本地上传）
                </div>
                <AvatarUploader
                  v-model="draftCharacter.avatarUrl"
                  label="上传角色头像"
                  :fallback-text="draftCharacter.name || '角'"
                  :size="84"
                />
              </div>

              <div class="lg:col-span-7 space-y-2">
                <div class="text-xs font-semibold" style="color: var(--tavern-text-secondary)">
                  或切换酒馆预设头像
                </div>
                <div class="grid grid-cols-3 sm:grid-cols-6 gap-2.5">
                  <button
                    v-for="preset in avatarPresets"
                    :key="preset.key"
                    type="button"
                    class="group rounded-xl p-1.5 border text-center cursor-pointer transition-all bg-transparent"
                    :style="
                      draftCharacter.avatarUrl === preset.url
                        ? {
                            borderColor: 'var(--tavern-accent)',
                            background: 'var(--tavern-accent-soft)',
                            boxShadow: '0 0 0 1px var(--tavern-accent)'
                          }
                        : {
                            borderColor: 'var(--tavern-border-subtle)'
                          }
                    "
                    @click="draftCharacter.avatarUrl = preset.url"
                  >
                    <div class="w-full aspect-square rounded-lg overflow-hidden mb-1">
                      <img
                        :src="resolveMediaUrl(preset.url)"
                        :alt="preset.label"
                        class="w-full h-full object-cover"
                      />
                    </div>
                    <div class="text-[11px] truncate" style="color: var(--tavern-text-secondary)">
                      {{ preset.label }}
                    </div>
                  </button>
                </div>
              </div>
            </div>

            <!-- Name & Tags -->
            <div class="grid grid-cols-1 md:grid-cols-2 gap-4">
              <div>
                <div class="flex items-center justify-between mb-1.5">
                  <span class="text-xs font-semibold" style="color: var(--tavern-text-secondary)">
                    角色名称 <span class="text-amber-400">*</span>
                  </span>
                  <el-button
                    link
                    size="small"
                    type="primary"
                    :icon="MagicStick"
                    @click="openPolishForCharacterField('name', '角色名称')"
                  >
                    AI 润色
                  </el-button>
                </div>
                <el-input
                  v-model="draftCharacter.name"
                  maxlength="128"
                  show-word-limit
                  data-testid="draft-char-name"
                />
              </div>

              <div>
                <div class="text-xs font-semibold mb-1.5" style="color: var(--tavern-text-secondary)">
                  角色题材标签
                </div>
                <div class="flex items-center gap-2">
                  <el-input
                    v-model="draftCardTagInput"
                    placeholder="回车添加标签"
                    @keyup.enter="addDraftCardTag"
                  />
                  <el-button plain :icon="Plus" @click="addDraftCardTag">添加</el-button>
                </div>
                <div v-if="draftCharacter.tags.length > 0" class="flex flex-wrap gap-1.5 mt-2">
                  <el-tag
                    v-for="(tag, idx) in draftCharacter.tags"
                    :key="tag"
                    closable
                    disable-transitions
                    effect="dark"
                    @close="removeDraftCardTag(idx)"
                  >
                    {{ tag }}
                  </el-tag>
                </div>
              </div>
            </div>

            <!-- Description & Personality -->
            <div class="grid grid-cols-1 md:grid-cols-2 gap-4">
              <div>
                <div class="flex items-center justify-between mb-1.5">
                  <span class="text-xs font-semibold" style="color: var(--tavern-text-secondary)">
                    角色简介 (Description)
                  </span>
                  <el-button
                    size="small"
                    type="primary"
                    plain
                    :icon="MagicStick"
                    data-testid="polish-description-btn"
                    @click="openPolishForCharacterField('description', '角色简介')"
                  >
                    AI 润色/重写
                  </el-button>
                </div>
                <el-input v-model="draftCharacter.description" type="textarea" :rows="4" />
              </div>

              <div>
                <div class="flex items-center justify-between mb-1.5">
                  <span class="text-xs font-semibold" style="color: var(--tavern-text-secondary)">
                    性格设定 (Personality)
                  </span>
                  <el-button
                    size="small"
                    type="primary"
                    plain
                    :icon="MagicStick"
                    data-testid="polish-personality-btn"
                    @click="openPolishForCharacterField('personality', '性格设定')"
                  >
                    AI 润色/重写
                  </el-button>
                </div>
                <el-input v-model="draftCharacter.personality" type="textarea" :rows="4" />
              </div>
            </div>

            <!-- Scenario & First Message -->
            <div class="grid grid-cols-1 md:grid-cols-2 gap-4">
              <div>
                <div class="flex items-center justify-between mb-1.5">
                  <span class="text-xs font-semibold" style="color: var(--tavern-text-secondary)">
                    初始场景 (Scenario)
                  </span>
                  <el-button
                    size="small"
                    type="primary"
                    plain
                    :icon="MagicStick"
                    data-testid="polish-scenario-btn"
                    @click="openPolishForCharacterField('scenario', '初始场景')"
                  >
                    AI 润色/重写
                  </el-button>
                </div>
                <el-input v-model="draftCharacter.scenario" type="textarea" :rows="4" />
              </div>

              <div>
                <div class="flex items-center justify-between mb-1.5">
                  <span class="text-xs font-semibold" style="color: var(--tavern-text-secondary)">
                    开场白 (First Message)
                  </span>
                  <el-button
                    size="small"
                    type="primary"
                    plain
                    :icon="MagicStick"
                    data-testid="polish-first-message-btn"
                    @click="openPolishForCharacterField('firstMessage', '开场白')"
                  >
                    AI 润色/重写
                  </el-button>
                </div>
                <el-input
                  v-model="draftCharacter.firstMessage"
                  type="textarea"
                  :rows="4"
                  data-testid="draft-first-message"
                />
              </div>
            </div>

            <!-- Example Dialogue & System Prompt -->
            <div class="grid grid-cols-1 md:grid-cols-2 gap-4">
              <div>
                <div class="flex items-center justify-between mb-1.5">
                  <span class="text-xs font-semibold" style="color: var(--tavern-text-secondary)">
                    示例对话 (Example Dialogue)
                  </span>
                  <el-button
                    size="small"
                    type="primary"
                    plain
                    :icon="MagicStick"
                    @click="openPolishForCharacterField('exampleDialogue', '示例对话')"
                  >
                    AI 润色/重写
                  </el-button>
                </div>
                <el-input v-model="draftCharacter.exampleDialogue" type="textarea" :rows="4" />
              </div>

              <div>
                <div class="flex items-center justify-between mb-1.5">
                  <span class="text-xs font-semibold" style="color: var(--tavern-text-secondary)">
                    系统提示词 (System Prompt)
                  </span>
                  <el-button
                    size="small"
                    type="primary"
                    plain
                    :icon="MagicStick"
                    @click="openPolishForCharacterField('systemPrompt', '系统提示词')"
                  >
                    AI 润色/重写
                  </el-button>
                </div>
                <el-input v-model="draftCharacter.systemPrompt" type="textarea" :rows="4" />
              </div>
            </div>
          </div>
        </el-tab-pane>

        <!-- TAB 2: RPG Schema & Trigger Rules -->
        <el-tab-pane
          :label="`RPG 属性与触发规则 (${draftCharacter.rpgSchema.enabled ? draftCharacter.rpgSchema.triggerRules.length : 0})`"
          name="rpg"
        >
          <div class="space-y-4 py-2">
            <!-- Quick AI Polish Strip for Trigger Rules -->
            <div
              v-if="draftCharacter.rpgSchema.enabled && draftCharacter.rpgSchema.triggerRules.length > 0"
              class="rounded-xl p-3.5 border flex flex-wrap items-center gap-2"
              style="background: var(--tavern-surface); border-color: var(--tavern-border-subtle)"
            >
              <span class="text-xs font-semibold" style="color: var(--tavern-text-secondary)">
                快捷 AI 润色隐藏人设注入：
              </span>
              <el-button
                v-for="(rule, rIdx) in draftCharacter.rpgSchema.triggerRules"
                :key="rule.id || rIdx"
                size="small"
                type="primary"
                plain
                :icon="MagicStick"
                @click="openPolishForTriggerRule(rIdx)"
              >
                润色「{{ rule.name || rule.milestoneTitle || `规则 #${rIdx + 1}` }}」
              </el-button>
            </div>

            <RpgSchemaEditor
              v-model="draftCharacter.rpgSchema"
              :templates="rpgTemplates"
              :templates-loading="templatesLoading"
            />
          </div>
        </el-tab-pane>

        <!-- TAB 3: Companion Worldbook & Entries -->
        <el-tab-pane
          :label="`配套世界书与词条 (${draftWorldbook.entries.length})`"
          name="worldbook"
        >
          <div class="py-2">
            <WorkshopWorldbookEditor
              :worldbook="draftWorldbook"
              :create-worldbook="createWorldbook"
              @update:create-worldbook="(val: boolean) => (createWorldbook = val)"
              @polish="openPolishForWorldbook"
            />
          </div>
        </el-tab-pane>
      </el-tabs>
    </section>

    <!-- Single-Field AI Polish Modal -->
    <WorkshopPolishDialog
      v-model:visible="polishDialog.visible"
      :field-path="polishDialog.fieldPath"
      :field-label="polishDialog.fieldLabel"
      :current-value="polishDialog.currentValue"
      :model-config-id="wizard.modelConfigId"
      :models="models"
      :context="polishContext"
      @applied="handlePolishApplied"
    />

    <!-- Post-Commit Success Modal -->
    <el-dialog
      v-model="commitSuccessVisible"
      title="灵感草稿已成功入库"
      width="560px"
      style="max-width: 94vw"
      align-center
    >
      <div v-if="committedResult" class="space-y-4 py-1">
        <div
          class="rounded-xl p-4 border flex items-center gap-4"
          style="background: var(--tavern-surface); border-color: var(--tavern-border)"
        >
          <div
            class="w-14 h-14 rounded-2xl overflow-hidden shrink-0 flex items-center justify-center border"
            style="border-color: var(--tavern-border); background: var(--tavern-accent-soft)"
          >
            <img
              v-if="committedResult.characterCard.avatarUrl"
              :src="resolveMediaUrl(committedResult.characterCard.avatarUrl)"
              :alt="committedResult.characterCard.name"
              class="w-full h-full object-cover"
            />
            <span v-else class="text-xl font-bold" style="color: var(--tavern-accent-bright)">
              {{ committedResult.characterCard.name.slice(0, 1) }}
            </span>
          </div>

          <div class="min-w-0 flex-1 space-y-1">
            <div class="text-base font-bold truncate" style="color: var(--tavern-text-primary)">
              {{ committedResult.characterCard.name }}
            </div>
            <div class="text-xs" style="color: var(--tavern-text-secondary)">
              角色卡已入库 ·
              {{
                committedResult.characterCard.rpgSchema?.enabled
                  ? `${committedResult.characterCard.rpgSchema.stats.length} 项属性 · ${committedResult.characterCard.rpgSchema.triggerRules.length} 条触发规则`
                  : '纯扮演模式'
              }}
            </div>
            <div
              v-if="committedResult.worldbook"
              class="inline-flex items-center gap-1.5 px-2.5 py-0.5 rounded-full text-[11px] tavern-badge-keyword"
            >
              <el-icon :size="12"><Reading /></el-icon>
              <span>已自动绑定世界书：{{ committedResult.worldbook.title }}（{{ committedResult.worldbook.entryCount }} 条词条）</span>
            </div>
          </div>
        </div>

        <p class="text-xs m-0 leading-relaxed" style="color: var(--tavern-text-secondary)">
          你可以立刻前往「我的角色库」继续细化立绘或导出 SillyTavern V2 PNG，或直接进入「对话工作台」开启第一段平行宇宙旅程。
        </p>
      </div>

      <template #footer>
        <div class="flex flex-wrap items-center justify-end gap-2">
          <el-button @click="resetForNewCreation">继续创作下一个</el-button>
          <el-button v-if="committedResult?.worldbook" plain :icon="Reading" @click="goToWorldbooks">
            查看世界书
          </el-button>
          <el-button plain :icon="UserFilled" data-testid="commit-go-characters-btn" @click="goToCharacters">
            前往我的角色库
          </el-button>
          <el-button type="primary" :icon="ChatDotRound" data-testid="commit-go-chat-btn" @click="goToChatWithCharacter">
            立即开聊
          </el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>
