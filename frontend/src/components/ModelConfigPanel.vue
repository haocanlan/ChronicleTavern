<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  Connection,
  Cpu,
  Delete,
  Edit,
  Plus,
  Star,
  SuccessFilled,
  WarningFilled
} from '@element-plus/icons-vue'
import {
  deleteModelApi,
  setDefaultModelApi,
  testModelConnectivityApi
} from '@/api/model'
import { useModelSetupStore } from '@/stores/modelSetup'
import type { ModelConfigResponse, ModelConnectivityResponse } from '@/types/model'

const modelSetupStore = useModelSetupStore()

const loading = ref(false)
const probingIds = ref<Set<number>>(new Set())
const probeResults = ref<Record<number, ModelConnectivityResponse>>({})

function providerMonogram(providerKey: string): string {
  switch (providerKey) {
    case 'deepseek':
      return 'DS'
    case 'openai':
      return 'OA'
    case 'siliconflow':
      return 'SF'
    case 'zhipu':
      return 'ZP'
    case 'moonshot':
      return 'KM'
    default:
      return 'API'
  }
}

async function fetchModels() {
  loading.value = true
  try {
    await modelSetupStore.refreshModels()
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '加载模型配置失败')
  } finally {
    loading.value = false
  }
}

async function openCreateModal() {
  const saved = await modelSetupStore.openCreateModal()
  if (saved) {
    const nextResults = { ...probeResults.value }
    delete nextResults[saved.id]
    probeResults.value = nextResults
  }
}

async function openEditModal(item: ModelConfigResponse) {
  const saved = await modelSetupStore.openEditModal(item)
  if (saved) {
    const nextResults = { ...probeResults.value }
    delete nextResults[saved.id]
    probeResults.value = nextResults
  }
}

async function handleSetDefault(item: ModelConfigResponse) {
  if (item.isDefault) return
  try {
    await setDefaultModelApi(item.id)
    ElMessage.success(`已将「${item.name}」设为全站默认模型`)
    await modelSetupStore.refreshModels()
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '设置默认模型失败')
  }
}

async function handleDelete(item: ModelConfigResponse) {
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
    await modelSetupStore.refreshModels()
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

onMounted(() => {
  void modelSetupStore.loadPresets()
  void fetchModels()
})
</script>

<template>
  <div class="space-y-4">
    <!-- Section Header Row -->
    <div class="flex items-end justify-between gap-4 px-1">
      <div class="space-y-1">
        <h2 class="text-[15px] font-semibold m-0" style="color: var(--tavern-text-primary)">
          已配置的模型
        </h2>
        <p class="text-xs m-0" style="color: var(--tavern-text-muted)">
          全站对话与 AI 创作统一使用当前默认模型，API Key 经 AES-256-GCM 加密保管。
        </p>
      </div>
      <el-button
        type="primary"
        size="default"
        :icon="Plus"
        data-testid="add-model-btn"
        @click="openCreateModal"
      >
        添加模型
      </el-button>
    </div>

    <!-- Loading -->
    <div
      v-if="loading && modelSetupStore.models.length === 0"
      class="apple-inset-group px-6 py-10 text-center text-sm"
      style="color: var(--tavern-text-secondary)"
    >
      正在读取模型配置...
    </div>

    <!-- Empty State -->
    <div
      v-else-if="modelSetupStore.models.length === 0"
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
        <el-icon :size="22"><Cpu /></el-icon>
      </div>
      <div class="space-y-1">
        <h3 class="text-[15px] font-semibold m-0" style="color: var(--tavern-text-primary)">
          尚未配置任何模型
        </h3>
        <p class="text-xs m-0 max-w-md mx-auto leading-relaxed" style="color: var(--tavern-text-secondary)">
          选择 DeepSeek、OpenAI、硅基流动、智谱或 Moonshot 等常用厂商，粘贴 API Key 即可开始创作与对话。
        </p>
      </div>
      <el-button type="primary" :icon="Plus" @click="openCreateModal">
        添加第一个模型
      </el-button>
    </div>

    <!-- macOS Grouped Inset List of Models -->
    <div v-else class="apple-inset-group" data-testid="model-inset-list">
      <div
        v-for="item in modelSetupStore.models"
        :key="item.id"
        class="apple-inset-row px-5 py-4 space-y-3"
        :data-testid="`model-row-${item.id}`"
      >
        <div class="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
          <!-- Left Identity -->
          <div class="flex items-start sm:items-center gap-3.5 min-w-0 flex-1">
            <div
              class="w-9 h-9 rounded-[6px] flex items-center justify-center text-xs font-semibold shrink-0"
              :style="
                item.isDefault
                  ? {
                      background: 'var(--tavern-accent-soft)',
                      color: 'var(--tavern-accent)',
                      border: '1px solid var(--tavern-accent-border)'
                    }
                  : {
                      background: 'var(--tavern-bg-pill)',
                      color: 'var(--tavern-text-secondary)'
                    }
              "
            >
              {{ providerMonogram(item.providerKey) }}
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
                  style="
                    background: var(--tavern-accent-soft);
                    color: var(--tavern-accent);
                  "
                >
                  <span
                    class="w-1.5 h-1.5 rounded-full"
                    style="background: var(--tavern-accent)"
                  />
                  默认模型
                </span>
              </div>

              <div
                class="flex items-center gap-2 flex-wrap text-xs tabular-nums"
                style="color: var(--tavern-text-muted)"
              >
                <span>{{ item.providerLabel }}</span>
                <span>·</span>
                <span style="color: var(--tavern-text-secondary)">{{ item.modelName }}</span>
                <span>·</span>
                <span>{{ item.apiKeyMasked || (item.hasApiKey ? '已加密' : '未配密钥') }}</span>
              </div>

              <div
                v-if="item.providerKey === 'custom'"
                class="text-[11px] truncate pt-0.5"
                style="color: var(--tavern-text-muted)"
                :title="item.baseUrl"
              >
                {{ item.baseUrl }}
              </div>
            </div>
          </div>

          <!-- Right Actions -->
          <div class="flex items-center gap-1.5 shrink-0 flex-wrap">
            <el-button
              size="small"
              :icon="Connection"
              :loading="probingIds.has(item.id)"
              :data-testid="`probe-model-${item.id}`"
              @click="handleProbe(item)"
            >
              测试
            </el-button>

            <el-button
              v-if="!item.isDefault"
              size="small"
              :icon="Star"
              :data-testid="`set-default-model-${item.id}`"
              @click="handleSetDefault(item)"
            >
              设为默认
            </el-button>

            <el-button
              size="small"
              :icon="Edit"
              :data-testid="`edit-model-${item.id}`"
              @click="openEditModal(item)"
            >
              编辑
            </el-button>

            <el-button
              size="small"
              plain
              type="danger"
              :icon="Delete"
              title="删除配置"
              :data-testid="`delete-model-${item.id}`"
              @click="handleDelete(item)"
            />
          </div>
        </div>

        <!-- Inline Connectivity Probe Result -->
        <div
          v-if="probingIds.has(item.id)"
          class="rounded-xl px-3.5 py-2 text-xs flex items-center gap-2"
          style="background: var(--tavern-accent-soft); color: var(--tavern-accent)"
        >
          <el-icon class="is-loading"><Connection /></el-icon>
          <span>正在探测模型接口连通性...</span>
        </div>

        <div
          v-else-if="probeResults[item.id]"
          class="rounded-xl px-3.5 py-2 text-xs flex items-start gap-2"
          :style="
            probeResults[item.id].success
              ? {
                  background: 'var(--tavern-positive-soft)',
                  color: 'var(--tavern-positive)'
                }
              : {
                  background: 'var(--tavern-negative-soft)',
                  color: 'var(--tavern-negative)'
                }
          "
        >
          <el-icon class="mt-0.5 shrink-0" :size="14">
            <SuccessFilled v-if="probeResults[item.id].success" />
            <WarningFilled v-else />
          </el-icon>
          <div class="min-w-0 flex-1 tabular-nums">
            <span class="font-semibold">
              <template v-if="probeResults[item.id].success">
                连通成功 · {{ probeResults[item.id].elapsedMs }} ms
              </template>
              <template v-else>
                连通失败
                <template v-if="probeResults[item.id].httpStatus">
                  (HTTP {{ probeResults[item.id].httpStatus }})
                </template>
              </template>
            </span>
            <span class="mx-1.5 opacity-60">·</span>
            <span class="opacity-90 break-words">{{ probeResults[item.id].message }}</span>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>
