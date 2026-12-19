<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  ChatDotRound,
  Delete,
  Download,
  Edit,
  Picture,
  Plus,
  Reading,
  Search,
  UploadFilled,
  UserFilled
} from '@element-plus/icons-vue'
import CharacterEditorDialog from '@/components/characters/CharacterEditorDialog.vue'
import {
  deleteCharacterApi,
  exportCharacterJsonApi,
  exportCharacterPngApi,
  importCharacterFileApi,
  listCharactersApi
} from '@/api/character'
import { resolveMediaUrl } from '@/api/http'
import { useModelSetupStore } from '@/stores/modelSetup'
import type { CharacterCardResponse } from '@/types/character'

const router = useRouter()
const modelSetupStore = useModelSetupStore()
const cards = ref<CharacterCardResponse[]>([])
const loading = ref(false)
const keyword = ref('')
const selectedTag = ref('')
const knownTags = ref<string[]>([])

const editorVisible = ref(false)
const editingCard = ref<CharacterCardResponse | null>(null)

const importInputRef = ref<HTMLInputElement | null>(null)
const importing = ref(false)
const exportingKey = ref<string | null>(null)

let searchTimer: ReturnType<typeof setTimeout> | null = null

const hasActiveFilter = computed(() => Boolean(keyword.value.trim() || selectedTag.value.trim()))

function collectTags(list: CharacterCardResponse[]): string[] {
  const tagSet = new Set<string>()
  for (const card of list) {
    for (const tag of card.tags || []) {
      const trimmed = tag.trim()
      if (trimmed) tagSet.add(trimmed)
    }
  }
  return Array.from(tagSet)
}

async function fetchCharacters(refreshTags = false) {
  loading.value = true
  try {
    const result = await listCharactersApi({
      keyword: keyword.value.trim() || undefined,
      tag: selectedTag.value.trim() || undefined
    })
    cards.value = result
    if (refreshTags || (!keyword.value.trim() && !selectedTag.value.trim())) {
      knownTags.value = collectTags(result)
    } else {
      const merged = new Set([...knownTags.value, ...collectTags(result)])
      if (selectedTag.value.trim()) {
        merged.add(selectedTag.value.trim())
      }
      knownTags.value = Array.from(merged)
    }
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '加载角色库失败')
  } finally {
    loading.value = false
  }
}

function handleKeywordInput() {
  if (searchTimer) {
    clearTimeout(searchTimer)
  }
  searchTimer = setTimeout(() => {
    fetchCharacters(false)
  }, 250)
}

function selectTagFilter(tag: string) {
  selectedTag.value = selectedTag.value === tag ? '' : tag
  fetchCharacters(false)
}

function clearFilters() {
  keyword.value = ''
  selectedTag.value = ''
  fetchCharacters(true)
}

function openCreateDialog() {
  editingCard.value = null
  editorVisible.value = true
}

function openEditDialog(card: CharacterCardResponse) {
  editingCard.value = card
  editorVisible.value = true
}

async function handleEditorSaved() {
  await fetchCharacters(true)
}

function triggerImportFile() {
  if (importing.value) return
  importInputRef.value?.click()
}

async function handleImportFileChange(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return

  const lower = file.name.toLowerCase()
  if (!lower.endsWith('.png') && !lower.endsWith('.json')) {
    ElMessage.warning('请选择 SillyTavern V2 格式的 .png 或 .json 文件')
    return
  }
  if (file.size > 5 * 1024 * 1024) {
    ElMessage.warning('导入文件大小不能超过 5MB')
    return
  }

  importing.value = true
  try {
    const imported = await importCharacterFileApi(file)
    ElMessage.success(`成功导入角色卡「${imported.name}」`)
    keyword.value = ''
    selectedTag.value = ''
    await fetchCharacters(true)
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '导入角色卡失败')
  } finally {
    importing.value = false
  }
}

async function handleExportPng(card: CharacterCardResponse) {
  const key = `png-${card.id}`
  if (exportingKey.value) return
  exportingKey.value = key
  try {
    await exportCharacterPngApi(card.id, card.name)
    ElMessage.success(`已导出「${card.name}」V2 PNG 隐写角色卡`)
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '导出 PNG 失败')
  } finally {
    exportingKey.value = null
  }
}

async function handleExportJson(card: CharacterCardResponse) {
  const key = `json-${card.id}`
  if (exportingKey.value) return
  exportingKey.value = key
  try {
    await exportCharacterJsonApi(card.id, card.name)
    ElMessage.success(`已导出「${card.name}」V2 JSON 角色卡`)
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '导出 JSON 失败')
  } finally {
    exportingKey.value = null
  }
}

async function handleDelete(card: CharacterCardResponse) {
  try {
    await ElMessageBox.confirm(
      `确定删除角色卡「${card.name}」吗？删除后无法恢复。`,
      '删除角色卡确认',
      {
        confirmButtonText: '确认删除',
        cancelButtonText: '取消',
        type: 'warning'
      }
    )
    await deleteCharacterApi(card.id)
    ElMessage.success(`已删除角色卡「${card.name}」`)
    await fetchCharacters(true)
  } catch (err) {
    if (err !== 'cancel' && err !== 'close') {
      ElMessage.error(err instanceof Error ? err.message : '删除角色卡失败')
    }
  }
}

async function startChatWithCard(card: CharacterCardResponse) {
  const ready = await modelSetupStore.hasConfiguredModel()
  if (!ready) {
    const configured = await modelSetupStore.openOnboardingModal({
      heading: '先配置一个可用模型',
      subtitle: `配置并校验通过后，将立即为你开启与「${card.name}」的对话。`
    })
    if (!configured) return
  }
  const target = { path: '/chat', query: { characterId: String(card.id) } }
  const href = router.resolve(target).href
  const opened = window.open(href, '_blank', 'noopener,noreferrer')
  if (!opened) {
    router.push(target)
  }
}

function getRpgModeBadge(card: CharacterCardResponse): { label: string; active: boolean } {
  const schema = card.rpgSchema
  if (!schema || !schema.enabled) {
    return { label: '纯扮演', active: false }
  }
  switch (schema.mode) {
    case 'ROMANCE':
      return { label: '恋爱养成', active: true }
    case 'TRPG':
      return { label: '跑团冒险', active: true }
    default:
      return { label: '自定义 RPG', active: true }
  }
}

function getSpriteCount(card: CharacterCardResponse): number {
  return Object.values(card.emotionSprites || {}).filter((url) => Boolean(url && url.trim())).length
}

onMounted(() => {
  fetchCharacters(true)
})

onBeforeUnmount(() => {
  if (searchTimer) {
    clearTimeout(searchTimer)
  }
})
</script>

<template>
  <div class="space-y-6">
    <!-- Library Header & Actions -->
    <section class="tavern-glass rounded-2xl p-5 space-y-4">
      <div class="flex flex-col lg:flex-row lg:items-center justify-between gap-4">
        <div>
          <h2 class="text-lg font-bold m-0" style="color: var(--tavern-text-primary)">
            我的角色库 ({{ cards.length }})
          </h2>
          <p class="text-sm m-0 mt-1" style="color: var(--tavern-text-secondary)">
            创作原创角色卡、配置情绪差分立绘与 RPG 数值触发规则，全面兼容 SillyTavern V2 PNG / JSON 双向导入导出。
          </p>
        </div>

        <div class="flex flex-wrap items-center gap-2.5 shrink-0">
          <el-button
            plain
            :loading="importing"
            :icon="UploadFilled"
            @click="triggerImportFile"
          >
            {{ importing ? '正在解析导入...' : '导入 SillyTavern V2 (JSON / PNG)' }}
          </el-button>

          <el-button type="primary" :icon="Plus" @click="openCreateDialog">
            新建角色卡
          </el-button>
        </div>
      </div>

      <!-- Search & Tag Filters -->
      <div
        class="pt-4 border-t flex flex-col md:flex-row md:items-center gap-3"
        style="border-color: var(--tavern-border-subtle)"
      >
        <el-input
          v-model="keyword"
          clearable
          placeholder="搜索角色名称、简介、性格或设定关键词..."
          :prefix-icon="Search"
          class="md:w-80!"
          @input="handleKeywordInput"
          @clear="fetchCharacters(false)"
        />

        <div class="flex flex-wrap items-center gap-1.5 flex-1">
          <button
            type="button"
            class="px-3 py-1 rounded-full text-xs font-medium border cursor-pointer transition-all"
            :style="
              !selectedTag
                ? {
                    background: 'var(--tavern-accent)',
                    borderColor: 'var(--tavern-accent)',
                    color: '#16100a'
                  }
                : {
                    background: 'transparent',
                    borderColor: 'var(--tavern-border-subtle)',
                    color: 'var(--tavern-text-secondary)'
                  }
            "
            @click="selectTagFilter('')"
          >
            全部标签
          </button>

          <button
            v-for="tag in knownTags"
            :key="tag"
            type="button"
            class="px-3 py-1 rounded-full text-xs font-medium border cursor-pointer transition-all"
            :style="
              selectedTag === tag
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
            @click="selectTagFilter(tag)"
          >
            # {{ tag }}
          </button>

          <el-button
            v-if="hasActiveFilter"
            link
            size="small"
            type="primary"
            @click="clearFilters"
          >
            重置筛选
          </el-button>
        </div>
      </div>

      <input
        ref="importInputRef"
        type="file"
        accept=".png,.json,image/png,application/json"
        class="hidden"
        @change="handleImportFileChange"
      />
    </section>

    <!-- Loading State -->
    <div
      v-if="loading"
      class="tavern-glass rounded-2xl p-12 text-center text-sm"
      style="color: var(--tavern-text-secondary)"
    >
      正在翻阅酒馆角色档案...
    </div>

    <!-- Empty State -->
    <div
      v-else-if="cards.length === 0"
      class="tavern-glass rounded-2xl p-12 text-center space-y-4"
    >
      <div class="w-16 h-16 mx-auto rounded-2xl flex items-center justify-center tavern-badge-gold">
        <el-icon :size="30"><UserFilled /></el-icon>
      </div>
      <div>
        <h3 class="text-base font-semibold m-0" style="color: var(--tavern-text-primary)">
          {{ hasActiveFilter ? '没有匹配当前筛选条件的角色卡' : '你的角色库还是空的' }}
        </h3>
        <p class="text-sm m-0 mt-1.5" style="color: var(--tavern-text-secondary)">
          {{
            hasActiveFilter
              ? '尝试更换关键词或清除标签筛选条件。'
              : '点击「新建角色卡」亲手塑造第一位伙伴，或直接导入现有的 SillyTavern V2 PNG / JSON 角色卡。'
          }}
        </p>
      </div>
      <div class="flex flex-wrap items-center justify-center gap-3">
        <el-button v-if="hasActiveFilter" @click="clearFilters">查看全部角色</el-button>
        <template v-else>
          <el-button plain :icon="UploadFilled" @click="triggerImportFile">
            导入 V2 角色卡
          </el-button>
          <el-button type="primary" :icon="Plus" @click="openCreateDialog">
            新建第一张角色卡
          </el-button>
        </template>
      </div>
    </div>

    <!-- Character Card Grid -->
    <div v-else class="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-5">
      <article
        v-for="card in cards"
        :key="card.id"
        class="tavern-glass rounded-2xl p-5 flex flex-col justify-between gap-4 tavern-card-hover"
      >
        <div class="space-y-3.5">
          <!-- Top Row: Avatar + Name + Badges -->
          <div class="flex items-start gap-3.5">
            <div
              class="w-16 h-16 rounded-2xl overflow-hidden shrink-0 flex items-center justify-center border"
              style="border-color: var(--tavern-border); background: var(--tavern-accent-soft)"
            >
              <img
                v-if="card.avatarUrl"
                :src="resolveMediaUrl(card.avatarUrl)"
                :alt="card.name"
                class="w-full h-full object-cover"
              />
              <span v-else class="text-2xl font-bold" style="color: var(--tavern-accent-bright)">
                {{ card.name.slice(0, 1).toUpperCase() }}
              </span>
            </div>

            <div class="min-w-0 flex-1 space-y-1.5">
              <h3 class="text-base font-bold m-0 truncate" style="color: var(--tavern-text-primary)">
                {{ card.name }}
              </h3>

              <div class="flex flex-wrap items-center gap-1.5">
                <span
                  class="px-2 py-0.5 rounded-full text-[11px] font-semibold"
                  :class="getRpgModeBadge(card).active ? 'tavern-badge-gold' : ''"
                  :style="
                    !getRpgModeBadge(card).active
                      ? {
                          background: 'rgba(255, 255, 255, 0.06)',
                          color: 'var(--tavern-text-secondary)',
                          border: '1px solid var(--tavern-border-subtle)'
                        }
                      : undefined
                  "
                >
                  {{ getRpgModeBadge(card).label }}
                </span>

                <span
                  class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px]"
                  style="
                    background: rgba(255, 255, 255, 0.04);
                    color: var(--tavern-text-secondary);
                    border: 1px solid var(--tavern-border-subtle);
                  "
                >
                  <el-icon :size="11"><Picture /></el-icon>
                  {{ getSpriteCount(card) }} 张差分立绘
                </span>

                <span
                  v-if="card.defaultWorldbookTitle"
                  class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] max-w-44 truncate tavern-badge-keyword"
                  :title="`默认世界书：${card.defaultWorldbookTitle}`"
                >
                  <el-icon :size="11" class="shrink-0"><Reading /></el-icon>
                  <span class="truncate">{{ card.defaultWorldbookTitle }}</span>
                </span>
              </div>
            </div>
          </div>

          <!-- Tags -->
          <div v-if="card.tags && card.tags.length > 0" class="flex flex-wrap gap-1.5">
            <span
              v-for="tag in card.tags.slice(0, 5)"
              :key="tag"
              class="px-2 py-0.5 rounded-md text-[11px]"
              style="
                background: var(--tavern-accent-soft);
                color: var(--tavern-accent-bright);
              "
            >
              # {{ tag }}
            </span>
            <span
              v-if="card.tags.length > 5"
              class="text-[11px] px-1"
              style="color: var(--tavern-text-muted)"
            >
              +{{ card.tags.length - 5 }}
            </span>
          </div>

          <!-- Description -->
          <p
            class="text-sm leading-relaxed m-0 line-clamp-3 min-h-14 whitespace-pre-wrap"
            style="color: var(--tavern-text-secondary)"
          >
            {{ card.description || card.personality || '暂无角色简介，点击「编辑」补充背景故事、开场白与 RPG 规则。' }}
          </p>
        </div>

        <!-- Footer Actions -->
        <div
          class="pt-3.5 border-t flex flex-wrap items-center justify-between gap-2"
          style="border-color: var(--tavern-border-subtle)"
        >
          <div class="flex flex-wrap items-center gap-1.5">
            <el-button
              size="small"
              type="primary"
              :icon="ChatDotRound"
              @click="startChatWithCard(card)"
            >
              开始对话
            </el-button>
            <el-button size="small" type="primary" plain :icon="Edit" @click="openEditDialog(card)">
              编辑
            </el-button>
            <el-button
              size="small"
              plain
              :icon="Download"
              :loading="exportingKey === `png-${card.id}`"
              @click="handleExportPng(card)"
            >
              导出 PNG
            </el-button>
            <el-button
              size="small"
              plain
              :icon="Download"
              :loading="exportingKey === `json-${card.id}`"
              @click="handleExportJson(card)"
            >
              导出 JSON
            </el-button>
          </div>

          <el-button
            size="small"
            type="danger"
            plain
            :icon="Delete"
            @click="handleDelete(card)"
          >
            删除
          </el-button>
        </div>
      </article>
    </div>

    <!-- Create / Edit Modal -->
    <CharacterEditorDialog
      v-model:visible="editorVisible"
      :character="editingCard"
      @saved="handleEditorSaved"
    />
  </div>
</template>
