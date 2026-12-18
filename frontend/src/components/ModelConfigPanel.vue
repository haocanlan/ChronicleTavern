<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import {
  Plus,
  Edit,
  Delete,
  Star,
  StarFilled,
  Connection,
  Cpu,
  MagicStick,
  SuccessFilled,
  WarningFilled,
  RefreshRight,
  VideoPlay,
  CircleClose
} from '@element-plus/icons-vue'
import {
  createModelApi,
  deleteModelApi,
  generateGatewayWorkshopDraftApi,
  listModelsApi,
  setDefaultModelApi,
  streamGatewayChatApi,
  testModelConnectivityApi,
  updateModelApi
} from '@/api/model'
import {
  DEFAULT_SAMPLING_PARAMS,
  type GatewayRpgStatePayload,
  type ModelConfigResponse,
  type ModelConnectivityResponse,
  type SamplingParams
} from '@/types/model'

interface PresetEndpoint {
  label: string
  baseUrl: string
  modelName: string
}

const ENDPOINT_PRESETS: PresetEndpoint[] = [
  { label: 'DeepSeek', baseUrl: 'https://api.deepseek.com/v1', modelName: 'deepseek-chat' },
  { label: 'OpenAI', baseUrl: 'https://api.openai.com/v1', modelName: 'gpt-4o-mini' },
  { label: '硅基流动', baseUrl: 'https://api.siliconflow.cn/v1', modelName: 'Qwen/Qwen2.5-72B-Instruct' },
  { label: '本地 Ollama', baseUrl: 'http://127.0.0.1:11434/v1', modelName: 'qwen2.5:7b' }
]

const SAMPLE_RPG_SCHEMA: Record<string, unknown> = {
  enabled: true,
  mode: 'ROMANCE',
  templateKey: 'romance_sim',
  stats: [
    { key: 'affection', label: '好感度', initialValue: 20, minValue: 0, maxValue: 100 },
    { key: 'trust', label: '信赖度', initialValue: 15, minValue: 0, maxValue: 100 }
  ],
  statusTags: ['初识旅人'],
  initialItems: ['琥珀酒馆贵宾券'],
  triggerRules: [
    {
      id: 'demo-rule-1',
      name: '心防松动',
      enabled: true,
      triggerMode: 'ONCE',
      condition: {
        type: 'STAT_COMPARE',
        statKey: 'affection',
        operator: '>=',
        targetValue: 25
      },
      hiddenPersonaInjection: '语气变得柔和而坦诚，愿意分享酒馆往事。',
      milestoneTitle: '心防松动：微光下的坦白'
    }
  ]
}

const models = ref<ModelConfigResponse[]>([])
const loading = ref(false)
const probingIds = ref<Set<number>>(new Set())
const probeResults = ref<Record<number, ModelConnectivityResponse>>({})

// ---------------- Create / Edit Modal ----------------
const dialogVisible = ref(false)
const dialogSaving = ref(false)
const editingModel = ref<ModelConfigResponse | null>(null)
const modelFormRef = ref<FormInstance>()

const isEditingBuiltinMock = computed(() => Boolean(editingModel.value?.isBuiltinMock))

const modelForm = reactive({
  name: '',
  baseUrl: '',
  apiKey: '',
  modelName: '',
  isDefault: false,
  samplingParams: { ...DEFAULT_SAMPLING_PARAMS } as SamplingParams
})

function validateHttpUrl(_rule: unknown, value: string, callback: (error?: Error) => void) {
  if (isEditingBuiltinMock.value) {
    callback()
    return
  }
  const trimmed = (value || '').trim()
  if (!trimmed) {
    callback(new Error('请输入 Base URL'))
    return
  }
  try {
    const parsed = new URL(trimmed)
    if (parsed.protocol !== 'http:' && parsed.protocol !== 'https:') {
      callback(new Error('Base URL 必须以 http:// 或 https:// 开头'))
      return
    }
    callback()
  } catch {
    callback(new Error('请输入合法的 HTTP/HTTPS URL'))
  }
}

function validateApiKey(_rule: unknown, value: string, callback: (error?: Error) => void) {
  if (editingModel.value !== null) {
    callback()
    return
  }
  if (!value || !value.trim()) {
    callback(new Error('请输入 API Key'))
    return
  }
  callback()
}

const modelRules: FormRules = {
  name: [
    { required: true, message: '请输入配置名称', trigger: 'blur' },
    { max: 100, message: '配置名称最长 100 个字符', trigger: 'blur' }
  ],
  baseUrl: [
    { validator: validateHttpUrl, trigger: 'blur' },
    { max: 512, message: 'Base URL 最长 512 个字符', trigger: 'blur' }
  ],
  modelName: [
    { required: true, message: '请输入 Model Name', trigger: 'blur' },
    { max: 128, message: 'Model Name 最长 128 个字符', trigger: 'blur' }
  ],
  apiKey: [
    { validator: validateApiKey, trigger: 'blur' },
    { max: 512, message: 'API Key 最长 512 个字符', trigger: 'blur' }
  ]
}

async function fetchModels() {
  loading.value = true
  try {
    models.value = await listModelsApi()
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '加载模型配置失败')
  } finally {
    loading.value = false
  }
}

function resetSamplingParams() {
  modelForm.samplingParams = { ...DEFAULT_SAMPLING_PARAMS }
}

function applyPreset(preset: PresetEndpoint) {
  modelForm.baseUrl = preset.baseUrl
  modelForm.modelName = preset.modelName
  if (!modelForm.name.trim()) {
    modelForm.name = `${preset.label} · ${preset.modelName}`
  }
}

function openCreateModal() {
  editingModel.value = null
  modelForm.name = ''
  modelForm.baseUrl = ''
  modelForm.apiKey = ''
  modelForm.modelName = ''
  modelForm.isDefault = models.value.length === 0
  modelForm.samplingParams = { ...DEFAULT_SAMPLING_PARAMS }
  dialogVisible.value = true
}

function openEditModal(item: ModelConfigResponse) {
  editingModel.value = item
  modelForm.name = item.name
  modelForm.baseUrl = item.baseUrl
  modelForm.apiKey = ''
  modelForm.modelName = item.modelName
  modelForm.isDefault = item.isDefault
  modelForm.samplingParams = {
    temperature: item.samplingParams?.temperature ?? DEFAULT_SAMPLING_PARAMS.temperature,
    topP: item.samplingParams?.topP ?? DEFAULT_SAMPLING_PARAMS.topP,
    maxTokens: item.samplingParams?.maxTokens ?? DEFAULT_SAMPLING_PARAMS.maxTokens,
    frequencyPenalty:
      item.samplingParams?.frequencyPenalty ?? DEFAULT_SAMPLING_PARAMS.frequencyPenalty,
    presencePenalty:
      item.samplingParams?.presencePenalty ?? DEFAULT_SAMPLING_PARAMS.presencePenalty
  }
  dialogVisible.value = true
}

async function submitModel() {
  if (!modelFormRef.value) return
  const valid = await modelFormRef.value.validate().catch(() => false)
  if (!valid) return

  dialogSaving.value = true
  try {
    const samplingPayload: SamplingParams = {
      temperature: Number(modelForm.samplingParams.temperature),
      topP: Number(modelForm.samplingParams.topP),
      maxTokens: Math.round(Number(modelForm.samplingParams.maxTokens)),
      frequencyPenalty: Number(modelForm.samplingParams.frequencyPenalty),
      presencePenalty: Number(modelForm.samplingParams.presencePenalty)
    }

    if (editingModel.value === null) {
      await createModelApi({
        name: modelForm.name.trim(),
        baseUrl: modelForm.baseUrl.trim(),
        apiKey: modelForm.apiKey.trim(),
        modelName: modelForm.modelName.trim(),
        samplingParams: samplingPayload,
        isDefault: modelForm.isDefault
      })
      ElMessage.success('模型配置已创建，API Key 已通过 AES-GCM 加密保管')
    } else {
      const target = editingModel.value
      const trimmedKey = modelForm.apiKey.trim()
      await updateModelApi(target.id, {
        name: modelForm.name.trim(),
        baseUrl: target.isBuiltinMock ? target.baseUrl : modelForm.baseUrl.trim(),
        modelName: target.isBuiltinMock ? target.modelName : modelForm.modelName.trim(),
        apiKey: !target.isBuiltinMock && trimmedKey ? trimmedKey : undefined,
        samplingParams: samplingPayload,
        isDefault: modelForm.isDefault
      })
      ElMessage.success('模型配置已更新')
    }

    dialogVisible.value = false
    await fetchModels()
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '保存模型配置失败')
  } finally {
    dialogSaving.value = false
  }
}

async function handleSetDefault(item: ModelConfigResponse) {
  if (item.isDefault) return
  try {
    await setDefaultModelApi(item.id)
    ElMessage.success(`已将「${item.name}」设为默认模型`)
    await fetchModels()
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '设置默认模型失败')
  }
}

async function handleDelete(item: ModelConfigResponse) {
  if (item.isBuiltinMock) {
    ElMessage.warning('内置 Demo Mock 模型方案不可删除')
    return
  }
  try {
    await ElMessageBox.confirm(
      `确定删除模型配置「${item.name}」吗？删除后加密密钥将一并移除且无法恢复。`,
      '删除模型配置',
      {
        confirmButtonText: '确认删除',
        cancelButtonText: '取消',
        type: 'warning'
      }
    )
    await deleteModelApi(item.id)
    const nextResults = { ...probeResults.value }
    delete nextResults[item.id]
    probeResults.value = nextResults
    ElMessage.success('模型配置已删除')
    await fetchModels()
  } catch (err) {
    if (err !== 'cancel' && err !== 'close') {
      ElMessage.error(err instanceof Error ? err.message : '删除模型配置失败')
    }
  }
}

async function handleProbe(item: ModelConfigResponse) {
  if (probingIds.value.has(item.id)) return
  const nextProbing = new Set(probingIds.value)
  nextProbing.add(item.id)
  probingIds.value = nextProbing

  try {
    const result = await testModelConnectivityApi(item.id)
    probeResults.value = {
      ...probeResults.value,
      [item.id]: result
    }
    if (result.success) {
      ElMessage.success(`${item.name}：${result.message}（${result.elapsedMs} ms）`)
    } else {
      ElMessage.warning(`${item.name}：${result.message}`)
    }
  } catch (err) {
    const fallbackMsg = err instanceof Error ? err.message : '连通性测试请求失败'
    probeResults.value = {
      ...probeResults.value,
      [item.id]: {
        success: false,
        elapsedMs: 0,
        httpStatus: null,
        errorType: 'NETWORK_ERROR',
        message: fallbackMsg
      }
    }
    ElMessage.error(fallbackMsg)
  } finally {
    const doneSet = new Set(probingIds.value)
    doneSet.delete(item.id)
    probingIds.value = doneSet
  }
}

// ---------------- Demo Mock / Gateway Live Trial Drawer ----------------
const trialVisible = ref(false)
const trialTab = ref<'stream' | 'workshop'>('stream')
const trialModelId = ref<number | null>(null)

// Stream chat state
const streamCharacterName = ref('琥珀酒馆老板娘 · 莉莉娅')
const streamPrompt = ref('我推开酒馆木门，递上一份神秘礼物，想和她聊聊天。')
const streamIncludeRpgSchema = ref(true)
const streamRunning = ref(false)
const streamStatus = ref<'idle' | 'streaming' | 'done' | 'error'>('idle')
const streamProse = ref('')
const streamRpgState = ref<GatewayRpgStatePayload | null>(null)
const streamError = ref('')
let streamAbortController: AbortController | null = null

// Workshop draft state
const workshopPrompt = ref('一位在雾夜灯塔守望记忆的银发少女，擅长星象占卜与古老契约')
const workshopTagsInput = ref('奇幻, 悬疑, 治愈')
const workshopStyleHint = ref('细腻抒情 · 琥珀酒馆风格')
const workshopLoading = ref(false)
const workshopDraftJson = ref('')
const workshopError = ref('')

function openTrialModal(preferredModelId?: number) {
  if (preferredModelId !== undefined) {
    trialModelId.value = preferredModelId
  } else {
    const builtin = models.value.find((m) => m.isBuiltinMock)
    const def = models.value.find((m) => m.isDefault)
    trialModelId.value = builtin?.id ?? def?.id ?? models.value[0]?.id ?? null
  }
  trialVisible.value = true
}

function stopStreamTrial() {
  if (streamAbortController) {
    streamAbortController.abort()
    streamAbortController = null
  }
  streamRunning.value = false
}

async function runStreamTrial() {
  if (!streamPrompt.value.trim()) {
    ElMessage.warning('请输入测试对话内容')
    return
  }
  stopStreamTrial()

  streamRunning.value = true
  streamStatus.value = 'streaming'
  streamProse.value = ''
  streamRpgState.value = null
  streamError.value = ''

  const controller = new AbortController()
  streamAbortController = controller

  try {
    await streamGatewayChatApi(
      {
        modelConfigId: trialModelId.value,
        characterName: streamCharacterName.value.trim() || '旅馆向导',
        messages: [
          {
            role: 'user',
            content: streamPrompt.value.trim()
          }
        ],
        rpgSchema: streamIncludeRpgSchema.value ? SAMPLE_RPG_SCHEMA : null,
        rpgState: streamIncludeRpgSchema.value
          ? { stats: { affection: 20, trust: 15 }, statusTags: ['初识旅人'] }
          : null
      },
      {
        onChunk: (text) => {
          streamProse.value += text
        },
        onRpgState: (payload) => {
          streamRpgState.value = payload
        },
        onDone: () => {
          if (streamStatus.value !== 'error') {
            streamStatus.value = 'done'
          }
        },
        onError: (msg) => {
          streamStatus.value = 'error'
          streamError.value = msg
        }
      },
      controller.signal
    )
  } catch (err) {
    if (err instanceof DOMException && err.name === 'AbortError') {
      streamStatus.value = 'idle'
    } else {
      streamStatus.value = 'error'
      streamError.value = err instanceof Error ? err.message : '流式试跑失败'
    }
  } finally {
    if (streamAbortController === controller) {
      streamAbortController = null
    }
    streamRunning.value = false
  }
}

async function runWorkshopTrial() {
  if (!workshopPrompt.value.trim()) {
    ElMessage.warning('请输入灵感提示词')
    return
  }
  workshopLoading.value = true
  workshopError.value = ''
  workshopDraftJson.value = ''

  try {
    const tags = workshopTagsInput.value
      .split(/[,，\s]+/)
      .map((t) => t.trim())
      .filter(Boolean)

    const result = await generateGatewayWorkshopDraftApi({
      modelConfigId: trialModelId.value,
      prompt: workshopPrompt.value.trim(),
      tags,
      styleHint: workshopStyleHint.value.trim() || undefined
    })
    workshopDraftJson.value = JSON.stringify(result, null, 2)
  } catch (err) {
    workshopError.value = err instanceof Error ? err.message : '生成工坊草稿失败'
  } finally {
    workshopLoading.value = false
  }
}

onBeforeUnmount(() => {
  stopStreamTrial()
})

onMounted(() => {
  fetchModels()
})
</script>

<template>
  <div class="space-y-5">
    <!-- Top Action Header -->
    <div class="tavern-glass rounded-2xl p-5 flex flex-col lg:flex-row lg:items-center justify-between gap-4">
      <div class="space-y-1">
        <div class="flex items-center gap-2.5 flex-wrap">
          <h2 class="text-lg font-bold m-0" style="color: var(--tavern-text-primary)">
            OpenAI 兼容模型与 Demo Mock 网关
          </h2>
          <span class="px-2.5 py-0.5 rounded-full text-xs font-semibold tavern-badge-gold">
            AES-GCM 密钥加密保管
          </span>
        </div>
        <p class="text-sm m-0" style="color: var(--tavern-text-secondary)">
          配置 DeepSeek、OpenAI、硅基流动或本地 Ollama 等 OpenAI 兼容接口；服务端以 AES-GCM 加密存储密钥并仅展示脱敏摘要，内置免 Key Demo Mock 网关可直接验证流式输出与 RPG 状态块。
        </p>
      </div>

      <div class="flex flex-wrap items-center gap-2.5 shrink-0">
        <el-button plain :icon="MagicStick" @click="openTrialModal()">
          Demo Mock 试跑验证
        </el-button>
        <el-button type="primary" :icon="Plus" @click="openCreateModal">
          添加模型配置
        </el-button>
      </div>
    </div>

    <!-- Loading -->
    <div
      v-if="loading"
      class="tavern-glass rounded-2xl p-10 text-center text-sm"
      style="color: var(--tavern-text-secondary)"
    >
      正在读取模型配置与安全摘要...
    </div>

    <!-- Empty fallback -->
    <div
      v-else-if="models.length === 0"
      class="tavern-glass rounded-2xl p-12 text-center space-y-4"
    >
      <div class="w-16 h-16 mx-auto rounded-2xl flex items-center justify-center tavern-badge-gold">
        <el-icon :size="30"><Cpu /></el-icon>
      </div>
      <div>
        <h3 class="text-base font-semibold m-0" style="color: var(--tavern-text-primary)">
          尚未获取到可用模型配置
        </h3>
        <p class="text-sm m-0 mt-1.5" style="color: var(--tavern-text-secondary)">
          点击下方按钮添加你的首个 OpenAI 兼容模型，或刷新以初始化内置 Demo Mock 演示网关。
        </p>
      </div>
      <div class="flex justify-center gap-2">
        <el-button plain :icon="RefreshRight" @click="fetchModels">刷新列表</el-button>
        <el-button type="primary" :icon="Plus" @click="openCreateModal">添加模型配置</el-button>
      </div>
    </div>

    <!-- Model Cards Grid -->
    <div v-else class="grid grid-cols-1 xl:grid-cols-2 gap-5">
      <article
        v-for="item in models"
        :key="item.id"
        class="tavern-glass rounded-2xl p-5 flex flex-col justify-between gap-4 tavern-card-hover"
        :class="item.isDefault ? 'tavern-amber-glow' : ''"
      >
        <div class="space-y-3.5">
          <!-- Title & Badges -->
          <div class="flex items-start justify-between gap-3">
            <div class="min-w-0 flex-1 space-y-1.5">
              <div class="flex items-center gap-2 flex-wrap">
                <h3 class="text-base font-bold m-0 truncate" style="color: var(--tavern-text-primary)">
                  {{ item.name }}
                </h3>
                <span
                  v-if="item.isDefault"
                  class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-semibold tavern-badge-gold"
                >
                  <el-icon :size="12"><StarFilled /></el-icon>
                  默认模型
                </span>
                <span
                  v-if="item.isBuiltinMock"
                  class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-semibold border"
                  style="
                    background: rgba(52, 211, 153, 0.12);
                    color: #6ee7b7;
                    border-color: rgba(52, 211, 153, 0.28);
                  "
                >
                  内置免 Key 演示网关
                </span>
              </div>

              <div class="flex items-center gap-2 flex-wrap text-xs" style="color: var(--tavern-text-muted)">
                <span
                  class="px-2 py-0.5 rounded-md font-mono"
                  style="background: var(--tavern-accent-soft); color: var(--tavern-accent-bright)"
                >
                  {{ item.modelName }}
                </span>
                <span>更新于 {{ item.updatedAt }}</span>
              </div>
            </div>
          </div>

          <!-- Endpoint & Masked Key Info -->
          <div
            class="rounded-xl p-3 space-y-2 text-xs border"
            style="background: rgba(0, 0, 0, 0.16); border-color: var(--tavern-border-subtle)"
          >
            <div class="flex items-center justify-between gap-3">
              <span class="shrink-0" style="color: var(--tavern-text-muted)">接入端点</span>
              <span
                v-if="item.isBuiltinMock"
                class="font-medium truncate"
                style="color: var(--tavern-text-secondary)"
              >
                内置免 Key 演示网关（{{ item.baseUrl }}）
              </span>
              <span
                v-else
                class="font-mono truncate"
                style="color: var(--tavern-text-secondary)"
                :title="item.baseUrl"
              >
                {{ item.baseUrl }}
              </span>
            </div>

            <div class="flex items-center justify-between gap-3">
              <span class="shrink-0" style="color: var(--tavern-text-muted)">API 密钥摘要</span>
              <span class="font-mono" style="color: var(--tavern-text-primary)">
                {{ item.apiKeyMasked || (item.hasApiKey ? '已加密保管' : '未配置密钥') }}
              </span>
            </div>

            <div class="flex items-center justify-between gap-3 flex-wrap">
              <span class="shrink-0" style="color: var(--tavern-text-muted)">采样参数</span>
              <span style="color: var(--tavern-text-secondary)">
                Temp {{ item.samplingParams?.temperature ?? 0.7 }} · Top-P
                {{ item.samplingParams?.topP ?? 0.9 }} · Max
                {{ item.samplingParams?.maxTokens ?? 2048 }}
                <template
                  v-if="
                    (item.samplingParams?.frequencyPenalty ?? 0) !== 0 ||
                    (item.samplingParams?.presencePenalty ?? 0) !== 0
                  "
                >
                  · FP {{ item.samplingParams?.frequencyPenalty ?? 0 }} · PP
                  {{ item.samplingParams?.presencePenalty ?? 0 }}
                </template>
              </span>
            </div>
          </div>

          <!-- Inline Connectivity Test Result -->
          <div
            v-if="probingIds.has(item.id)"
            class="rounded-xl px-3 py-2 text-xs flex items-center gap-2 border"
            style="
              background: var(--tavern-accent-soft);
              border-color: var(--tavern-border);
              color: var(--tavern-accent-bright);
            "
          >
            <el-icon class="is-loading"><Connection /></el-icon>
            <span>正在向目标模型接口发起轻量连通性探活...</span>
          </div>

          <div
            v-else-if="probeResults[item.id]"
            class="rounded-xl px-3 py-2 text-xs flex items-start gap-2 border"
            :style="
              probeResults[item.id].success
                ? {
                    background: 'rgba(16, 185, 129, 0.12)',
                    borderColor: 'rgba(16, 185, 129, 0.32)',
                    color: '#6ee7b7'
                  }
                : {
                    background: 'rgba(239, 68, 68, 0.12)',
                    borderColor: 'rgba(239, 68, 68, 0.32)',
                    color: '#fca5a5'
                  }
            "
          >
            <el-icon class="mt-0.5 shrink-0" :size="14">
              <SuccessFilled v-if="probeResults[item.id].success" />
              <WarningFilled v-else />
            </el-icon>
            <div class="min-w-0 flex-1 space-y-0.5">
              <div class="font-semibold flex items-center gap-2 flex-wrap">
                <span v-if="probeResults[item.id].success">
                  成功 · {{ probeResults[item.id].elapsedMs }} ms
                </span>
                <span v-else>
                  连通失败 · {{ probeResults[item.id].errorType }}
                  <template v-if="probeResults[item.id].httpStatus">
                    (HTTP {{ probeResults[item.id].httpStatus }})
                  </template>
                </span>
              </div>
              <div class="opacity-90 break-words">
                {{ probeResults[item.id].message }}
              </div>
            </div>
          </div>
        </div>

        <!-- Card Actions Footer -->
        <div
          class="pt-3.5 border-t flex items-center justify-between gap-2 flex-wrap"
          style="border-color: var(--tavern-border-subtle)"
        >
          <div class="flex items-center gap-1.5 flex-wrap">
            <el-button
              size="small"
              plain
              :icon="Connection"
              :loading="probingIds.has(item.id)"
              @click="handleProbe(item)"
            >
              连通性测试
            </el-button>

            <el-button
              v-if="!item.isDefault"
              size="small"
              plain
              :icon="Star"
              @click="handleSetDefault(item)"
            >
              设为默认
            </el-button>
            <span v-else class="text-xs font-medium px-1.5" style="color: var(--tavern-accent-bright)">
              当前默认
            </span>

            <el-button
              v-if="item.isBuiltinMock"
              size="small"
              plain
              :icon="MagicStick"
              @click="openTrialModal(item.id)"
            >
              试跑验证
            </el-button>
          </div>

          <div class="flex items-center gap-1.5">
            <el-button size="small" plain :icon="Edit" @click="openEditModal(item)">
              编辑
            </el-button>
            <el-button
              size="small"
              plain
              type="danger"
              :icon="Delete"
              :disabled="item.isBuiltinMock"
              :title="item.isBuiltinMock ? '内置 Demo Mock 模型方案不可删除' : '删除配置'"
              @click="handleDelete(item)"
            >
              删除
            </el-button>
          </div>
        </div>
      </article>
    </div>

    <!-- Create / Edit Model Dialog -->
    <el-dialog
      v-model="dialogVisible"
      :title="
        editingModel === null
          ? '添加 OpenAI 兼容模型配置'
          : isEditingBuiltinMock
            ? '编辑内置 Demo Mock 配置'
            : '编辑模型配置'
      "
      width="620px"
      destroy-on-close
    >
      <div class="space-y-4">
        <div
          v-if="isEditingBuiltinMock"
          class="rounded-xl px-3.5 py-2.5 text-xs border"
          style="
            background: var(--tavern-accent-soft);
            border-color: var(--tavern-border);
            color: var(--tavern-accent-bright);
          "
        >
          内置 Demo Mock 演示网关的 Base URL、Model Name 与免 Key 凭据由系统锁定，你仍可调整显示名称、采样参数及默认状态。
        </div>

        <div v-else-if="editingModel === null" class="flex items-center gap-2 flex-wrap">
          <span class="text-xs" style="color: var(--tavern-text-muted)">快速填入模板：</span>
          <el-button
            v-for="preset in ENDPOINT_PRESETS"
            :key="preset.label"
            size="small"
            plain
            @click="applyPreset(preset)"
          >
            {{ preset.label }}
          </el-button>
        </div>

        <el-form
          ref="modelFormRef"
          :model="modelForm"
          :rules="modelRules"
          label-position="top"
        >
          <div class="grid grid-cols-1 sm:grid-cols-2 gap-x-4">
            <el-form-item label="配置名称" prop="name">
              <el-input
                v-model="modelForm.name"
                maxlength="100"
                placeholder="例如：DeepSeek Chat 主力"
              />
            </el-form-item>

            <el-form-item label="Model Name" prop="modelName">
              <el-input
                v-model="modelForm.modelName"
                maxlength="128"
                :disabled="isEditingBuiltinMock"
                placeholder="例如：deepseek-chat / gpt-4o-mini"
              />
            </el-form-item>
          </div>

          <el-form-item label="Base URL" prop="baseUrl" :required="!isEditingBuiltinMock">
            <el-input
              v-model="modelForm.baseUrl"
              maxlength="512"
              :disabled="isEditingBuiltinMock"
              placeholder="例如：https://api.deepseek.com/v1"
            />
          </el-form-item>

          <el-form-item label="API Key" prop="apiKey" :required="editingModel === null">
            <el-input
              v-model="modelForm.apiKey"
              type="password"
              show-password
              autocomplete="new-password"
              maxlength="512"
              :disabled="isEditingBuiltinMock"
              :placeholder="
                isEditingBuiltinMock
                  ? '内置 Demo Mock 免 Key 无需填写'
                  : editingModel !== null
                    ? '留空则保持原密钥不变'
                    : '请输入你的 API Key'
              "
            />
          </el-form-item>

          <!-- Sampling Params -->
          <div
            class="rounded-xl p-4 space-y-3 border mb-4"
            style="background: rgba(0, 0, 0, 0.14); border-color: var(--tavern-border-subtle)"
          >
            <div class="flex items-center justify-between">
              <span class="text-sm font-semibold" style="color: var(--tavern-text-primary)">
                采样参数（Sampling Parameters）
              </span>
              <el-button size="small" link type="primary" @click="resetSamplingParams">
                恢复默认
              </el-button>
            </div>

            <div class="grid grid-cols-1 sm:grid-cols-2 gap-4">
              <div>
                <div class="flex justify-between text-xs mb-1" style="color: var(--tavern-text-secondary)">
                  <span>Temperature</span>
                  <span class="font-mono">{{ modelForm.samplingParams.temperature }}</span>
                </div>
                <el-slider
                  v-model="modelForm.samplingParams.temperature"
                  :min="0"
                  :max="2"
                  :step="0.1"
                />
              </div>

              <div>
                <div class="flex justify-between text-xs mb-1" style="color: var(--tavern-text-secondary)">
                  <span>Top-P</span>
                  <span class="font-mono">{{ modelForm.samplingParams.topP }}</span>
                </div>
                <el-slider
                  v-model="modelForm.samplingParams.topP"
                  :min="0"
                  :max="1"
                  :step="0.05"
                />
              </div>
            </div>

            <div class="grid grid-cols-1 sm:grid-cols-3 gap-3">
              <div>
                <div class="text-xs mb-1.5" style="color: var(--tavern-text-secondary)">
                  Max Tokens (1 - 128000)
                </div>
                <el-input-number
                  v-model="modelForm.samplingParams.maxTokens"
                  :min="1"
                  :max="128000"
                  :step="128"
                  style="width: 100%"
                />
              </div>

              <div>
                <div class="text-xs mb-1.5" style="color: var(--tavern-text-secondary)">
                  Frequency Penalty
                </div>
                <el-input-number
                  v-model="modelForm.samplingParams.frequencyPenalty"
                  :min="-2"
                  :max="2"
                  :step="0.1"
                  :precision="1"
                  style="width: 100%"
                />
              </div>

              <div>
                <div class="text-xs mb-1.5" style="color: var(--tavern-text-secondary)">
                  Presence Penalty
                </div>
                <el-input-number
                  v-model="modelForm.samplingParams.presencePenalty"
                  :min="-2"
                  :max="2"
                  :step="0.1"
                  :precision="1"
                  style="width: 100%"
                />
              </div>
            </div>
          </div>

          <el-form-item class="mb-0">
            <el-switch v-model="modelForm.isDefault" active-text="设为默认模型" />
          </el-form-item>
        </el-form>
      </div>

      <template #footer>
        <div class="flex justify-end gap-2">
          <el-button @click="dialogVisible = false">取消</el-button>
          <el-button type="primary" :loading="dialogSaving" @click="submitModel">
            {{ editingModel === null ? '创建配置' : '保存修改' }}
          </el-button>
        </div>
      </template>
    </el-dialog>

    <!-- Demo Mock / Unified Gateway Live Trial Modal -->
    <el-dialog
      v-model="trialVisible"
      title="统一 LLM 网关 & Demo Mock 试跑验证"
      width="760px"
      destroy-on-close
      @closed="stopStreamTrial"
    >
      <div class="space-y-4">
        <div class="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
          <div class="flex-1">
            <div class="text-xs mb-1" style="color: var(--tavern-text-muted)">选择试跑模型</div>
            <el-select v-model="trialModelId" class="w-full" placeholder="默认使用当前默认模型">
              <el-option
                v-for="m in models"
                :key="m.id"
                :label="`${m.name}${m.isBuiltinMock ? ' [内置免 Key]' : ''}${m.isDefault ? ' (默认)' : ''}`"
                :value="m.id"
              />
            </el-select>
          </div>

          <div class="flex items-center gap-1.5 pt-4 sm:pt-5">
            <el-button
              size="small"
              :type="trialTab === 'stream' ? 'primary' : 'default'"
              @click="trialTab = 'stream'"
            >
              SSE 流式对话与 RPG 状态块
            </el-button>
            <el-button
              size="small"
              :type="trialTab === 'workshop' ? 'primary' : 'default'"
              @click="trialTab = 'workshop'"
            >
              灵感工坊草稿 JSON
            </el-button>
          </div>
        </div>

        <!-- Stream Chat Trial -->
        <div v-if="trialTab === 'stream'" class="space-y-3.5">
          <div class="grid grid-cols-1 sm:grid-cols-2 gap-3">
            <div>
              <div class="text-xs mb-1" style="color: var(--tavern-text-secondary)">角色名</div>
              <el-input v-model="streamCharacterName" placeholder="角色名称" />
            </div>
            <div class="flex items-end pb-1">
              <el-switch
                v-model="streamIncludeRpgSchema"
                active-text="附带示例 RPG Schema（触发好感度与里程碑）"
              />
            </div>
          </div>

          <div>
            <div class="text-xs mb-1" style="color: var(--tavern-text-secondary)">玩家输入消息</div>
            <el-input
              v-model="streamPrompt"
              type="textarea"
              :rows="2"
              placeholder="输入一段测试对话..."
            />
          </div>

          <div class="flex items-center justify-between gap-2">
            <div class="flex items-center gap-2">
              <el-button
                type="primary"
                :icon="VideoPlay"
                :loading="streamRunning"
                @click="runStreamTrial"
              >
                开始流式试跑
              </el-button>
              <el-button
                v-if="streamRunning"
                plain
                type="danger"
                :icon="CircleClose"
                @click="stopStreamTrial"
              >
                停止
              </el-button>
            </div>
            <span class="text-xs font-medium" style="color: var(--tavern-text-muted)">
              状态：{{
                streamStatus === 'idle'
                  ? '待命'
                  : streamStatus === 'streaming'
                    ? 'SSE 流式接收中...'
                    : streamStatus === 'done'
                      ? '流式完成'
                      : '发生错误'
              }}
            </span>
          </div>

          <div
            v-if="streamError"
            class="rounded-xl p-3 text-xs border"
            style="
              background: rgba(239, 68, 68, 0.12);
              border-color: rgba(239, 68, 68, 0.32);
              color: #fca5a5;
            "
          >
            {{ streamError }}
          </div>

          <div class="grid grid-cols-1 md:grid-cols-2 gap-3">
            <div
              class="rounded-xl p-3.5 border space-y-2 min-h-40"
              style="background: rgba(0, 0, 0, 0.2); border-color: var(--tavern-border-subtle)"
            >
              <div class="text-xs font-semibold" style="color: var(--tavern-accent-bright)">
                流式正文输出（已剥离 RPG 标记）
              </div>
              <div
                class="text-sm leading-relaxed whitespace-pre-wrap"
                style="color: var(--tavern-text-primary)"
              >
                {{ streamProse || '点击「开始流式试跑」查看实时 CHUNK 分片输出...' }}
              </div>
            </div>

            <div
              class="rounded-xl p-3.5 border space-y-2 min-h-40 overflow-auto max-h-64"
              style="background: rgba(0, 0, 0, 0.2); border-color: var(--tavern-border-subtle)"
            >
              <div class="text-xs font-semibold" style="color: var(--tavern-accent-bright)">
                尾部 RPG_STATE 结构化事件
              </div>
              <pre
                v-if="streamRpgState"
                class="text-xs m-0 font-mono whitespace-pre-wrap break-all"
                style="color: var(--tavern-text-secondary)"
              >{{ JSON.stringify(streamRpgState, null, 2) }}</pre>
              <div v-else class="text-xs" style="color: var(--tavern-text-muted)">
                等待流式尾部 RPG_STATE 事件...
              </div>
            </div>
          </div>
        </div>

        <!-- Workshop Draft Trial -->
        <div v-else class="space-y-3.5">
          <div>
            <div class="text-xs mb-1" style="color: var(--tavern-text-secondary)">灵感提示词</div>
            <el-input
              v-model="workshopPrompt"
              type="textarea"
              :rows="2"
              placeholder="描述你想生成的角色与世界观灵感..."
            />
          </div>

          <div class="grid grid-cols-1 sm:grid-cols-2 gap-3">
            <div>
              <div class="text-xs mb-1" style="color: var(--tavern-text-secondary)">题材标签（逗号分隔）</div>
              <el-input v-model="workshopTagsInput" placeholder="奇幻, 悬疑, 治愈" />
            </div>
            <div>
              <div class="text-xs mb-1" style="color: var(--tavern-text-secondary)">文风偏好</div>
              <el-input v-model="workshopStyleHint" placeholder="细腻抒情 / 硬核跑团" />
            </div>
          </div>

          <div>
            <el-button
              type="primary"
              :icon="MagicStick"
              :loading="workshopLoading"
              @click="runWorkshopTrial"
            >
              生成结构化草稿 JSON
            </el-button>
          </div>

          <div
            v-if="workshopError"
            class="rounded-xl p-3 text-xs border"
            style="
              background: rgba(239, 68, 68, 0.12);
              border-color: rgba(239, 68, 68, 0.32);
              color: #fca5a5;
            "
          >
            {{ workshopError }}
          </div>

          <div
            class="rounded-xl p-3.5 border max-h-72 overflow-auto"
            style="background: rgba(0, 0, 0, 0.2); border-color: var(--tavern-border-subtle)"
          >
            <pre
              v-if="workshopDraftJson"
              class="text-xs m-0 font-mono whitespace-pre-wrap break-words"
              style="color: var(--tavern-text-secondary)"
            >{{ workshopDraftJson }}</pre>
            <div v-else class="text-xs" style="color: var(--tavern-text-muted)">
              点击「生成结构化草稿 JSON」验证 Demo Mock 或兼容模型返回的角色卡与世界书草案。
            </div>
          </div>
        </div>
      </div>

      <template #footer>
        <div class="flex justify-end">
          <el-button @click="trialVisible = false">关闭</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>
