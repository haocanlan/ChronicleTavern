import { defineStore } from 'pinia'
import { ref } from 'vue'
import { isModelNotConfiguredError } from '@/api/http'
import { listModelPresetsApi, listModelsApi } from '@/api/model'
import type { ModelConfigResponse, ModelProviderPreset } from '@/types/model'

export type ModelDialogMode = 'onboarding' | 'create' | 'edit'

export const FALLBACK_MODEL_PRESETS: ModelProviderPreset[] = [
  {
    providerKey: 'deepseek',
    displayName: 'DeepSeek',
    description: '中文叙事与角色扮演口碑之选，性价比极高',
    baseUrl: 'https://api.deepseek.com/v1',
    custom: false,
    recommendedModels: [
      { modelName: 'deepseek-chat', label: 'DeepSeek-V3', tag: '推荐' },
      { modelName: 'deepseek-reasoner', label: 'DeepSeek-R1', tag: '深度推理' }
    ]
  },
  {
    providerKey: 'openai',
    displayName: 'OpenAI',
    description: '稳定均衡的通用旗舰与轻快对话模型',
    baseUrl: 'https://api.openai.com/v1',
    custom: false,
    recommendedModels: [
      { modelName: 'gpt-4o-mini', label: 'GPT-4o mini', tag: '高性价比' },
      { modelName: 'gpt-4o', label: 'GPT-4o', tag: '旗舰' },
      { modelName: 'gpt-4.1-mini', label: 'GPT-4.1 mini', tag: '均衡' }
    ]
  },
  {
    providerKey: 'siliconflow',
    displayName: '硅基流动',
    description: '国内直连聚合多家开源大模型，响应迅速',
    baseUrl: 'https://api.siliconflow.cn/v1',
    custom: false,
    recommendedModels: [
      { modelName: 'deepseek-ai/DeepSeek-V3', label: 'DeepSeek-V3', tag: '推荐' },
      { modelName: 'Qwen/Qwen2.5-72B-Instruct', label: 'Qwen 2.5 72B', tag: '中文强' },
      { modelName: 'deepseek-ai/DeepSeek-R1', label: 'DeepSeek-R1', tag: '深度推理' }
    ]
  },
  {
    providerKey: 'zhipu',
    displayName: '智谱 AI',
    description: 'GLM 系列中文语境自然，支持免费极速通道',
    baseUrl: 'https://open.bigmodel.cn/api/paas/v4',
    custom: false,
    recommendedModels: [
      { modelName: 'glm-4-plus', label: 'GLM-4 Plus', tag: '旗舰' },
      { modelName: 'glm-4-flash', label: 'GLM-4 Flash', tag: '极速' },
      { modelName: 'glm-4-air', label: 'GLM-4 Air', tag: '轻快' }
    ]
  },
  {
    providerKey: 'moonshot',
    displayName: 'Moonshot (Kimi)',
    description: '擅长长上下文连续剧情与细腻对话文风',
    baseUrl: 'https://api.moonshot.cn/v1',
    custom: false,
    recommendedModels: [
      { modelName: 'moonshot-v1-8k', label: 'Kimi 8K', tag: '推荐' },
      { modelName: 'moonshot-v1-32k', label: 'Kimi 32K', tag: '长上下文' },
      { modelName: 'kimi-k2-0711-preview', label: 'Kimi K2', tag: '新一代' }
    ]
  },
  {
    providerKey: 'custom',
    displayName: '自定义兼容接口',
    description: '支持第三方中转站、OpenRouter、本地 Ollama 等 OpenAI 兼容服务',
    baseUrl: '',
    custom: true,
    recommendedModels: []
  }
]

export const useModelSetupStore = defineStore('modelSetup', () => {
  const presets = ref<ModelProviderPreset[]>([...FALLBACK_MODEL_PRESETS])
  const presetsLoaded = ref(false)
  const models = ref<ModelConfigResponse[]>([])
  const modelsLoaded = ref(false)

  const dialogVisible = ref(false)
  const dialogMode = ref<ModelDialogMode>('create')
  const editingModel = ref<ModelConfigResponse | null>(null)
  const onboardingHeading = ref('先配置一个可用模型')
  const onboardingSubtitle = ref('只需选择厂商并粘贴 API Key，校验通过后将自动继续刚才的操作。')

  let pendingResolver: ((saved: ModelConfigResponse | null) => void) | null = null

  async function loadPresets(force = false): Promise<ModelProviderPreset[]> {
    if (presetsLoaded.value && !force) {
      return presets.value
    }
    try {
      const data = await listModelPresetsApi()
      if (Array.isArray(data) && data.length > 0) {
        presets.value = data
        presetsLoaded.value = true
      }
    } catch {
      // Keep fallback presets silently
    }
    return presets.value
  }

  async function refreshModels(): Promise<ModelConfigResponse[]> {
    const list = await listModelsApi()
    models.value = list
    modelsLoaded.value = true
    return list
  }

  async function hasConfiguredModel(): Promise<boolean> {
    try {
      const list = await refreshModels()
      return list.length > 0
    } catch {
      return models.value.length > 0
    }
  }

  function openDialogInternal(
    mode: ModelDialogMode,
    target: ModelConfigResponse | null,
    options?: { heading?: string; subtitle?: string }
  ): Promise<ModelConfigResponse | null> {
    if (pendingResolver) {
      pendingResolver(null)
      pendingResolver = null
    }
    dialogMode.value = mode
    editingModel.value = target
    onboardingHeading.value = options?.heading || '先配置一个可用模型'
    onboardingSubtitle.value =
      options?.subtitle || '只需选择厂商并粘贴 API Key，校验通过后将自动继续刚才的操作。'
    void loadPresets()
    dialogVisible.value = true

    return new Promise((resolve) => {
      pendingResolver = resolve
    })
  }

  function openOnboardingModal(options?: {
    heading?: string
    subtitle?: string
  }): Promise<ModelConfigResponse | null> {
    return openDialogInternal('onboarding', null, options)
  }

  function openCreateModal(): Promise<ModelConfigResponse | null> {
    return openDialogInternal('create', null)
  }

  function openEditModal(target: ModelConfigResponse): Promise<ModelConfigResponse | null> {
    return openDialogInternal('edit', target)
  }

  async function handleDialogSaved(saved: ModelConfigResponse) {
    dialogVisible.value = false
    editingModel.value = null
    try {
      await refreshModels()
    } catch {
      // non-fatal cache refresh
    }
    const resolver = pendingResolver
    pendingResolver = null
    resolver?.(saved)
  }

  function handleDialogCancelled() {
    dialogVisible.value = false
    editingModel.value = null
    const resolver = pendingResolver
    pendingResolver = null
    resolver?.(null)
  }

  async function runWithModelGuard<T>(
    action: () => Promise<T>,
    options?: { heading?: string; subtitle?: string }
  ): Promise<{ executed: boolean; result: T | null }> {
    try {
      const result = await action()
      return { executed: true, result }
    } catch (err) {
      if (!isModelNotConfiguredError(err)) {
        throw err
      }
      const configured = await openOnboardingModal(options)
      if (!configured) {
        return { executed: false, result: null }
      }
      const retryResult = await action()
      return { executed: true, result: retryResult }
    }
  }

  return {
    presets,
    models,
    modelsLoaded,
    dialogVisible,
    dialogMode,
    editingModel,
    onboardingHeading,
    onboardingSubtitle,
    loadPresets,
    refreshModels,
    hasConfiguredModel,
    openOnboardingModal,
    openCreateModal,
    openEditModal,
    handleDialogSaved,
    handleDialogCancelled,
    runWithModelGuard
  }
})
