<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  Collection,
  Delete,
  Edit,
  Key,
  Plus,
  Reading,
  Search,
  Star
} from '@element-plus/icons-vue'
import WorldbookEditorDialog from '@/components/worldbooks/WorldbookEditorDialog.vue'
import WorldbookEntryDialog from '@/components/worldbooks/WorldbookEntryDialog.vue'
import {
  deleteWorldbookApi,
  deleteWorldbookEntryApi,
  getWorldbookApi,
  listWorldbooksApi,
  toggleWorldbookEntryEnabledApi
} from '@/api/worldbook'
import type {
  WorldbookDetailResponse,
  WorldbookEntryResponse,
  WorldbookResponse,
  WorldbookTriggerMode
} from '@/types/worldbook'

const worldbooks = ref<WorldbookResponse[]>([])
const listLoading = ref(false)
const keyword = ref('')
const selectedTag = ref('')
const knownTags = ref<string[]>([])

const selectedWorldbookId = ref<number | null>(null)
const selectedDetail = ref<WorldbookDetailResponse | null>(null)
const detailLoading = ref(false)
const entriesScrollRef = ref<HTMLElement | null>(null)

const entryKeyword = ref('')
const entryModeFilter = ref<'ALL' | WorldbookTriggerMode>('ALL')
const entryStatusFilter = ref<'ALL' | 'ENABLED' | 'DISABLED'>('ALL')
const togglingEntryIds = ref<Set<number>>(new Set())

const worldbookDialogVisible = ref(false)
const editingWorldbook = ref<WorldbookResponse | null>(null)

const entryDialogVisible = ref(false)
const editingEntry = ref<WorldbookEntryResponse | null>(null)

let searchTimer: ReturnType<typeof setTimeout> | null = null

const hasActiveFilter = computed(() => Boolean(keyword.value.trim() || selectedTag.value.trim()))

const filteredEntries = computed(() => {
  const entries = selectedDetail.value?.entries || []
  const kw = entryKeyword.value.trim().toLowerCase()
  return entries.filter((entry) => {
    if (entryModeFilter.value !== 'ALL' && entry.triggerMode !== entryModeFilter.value) {
      return false
    }
    if (entryStatusFilter.value === 'ENABLED' && !entry.enabled) {
      return false
    }
    if (entryStatusFilter.value === 'DISABLED' && entry.enabled) {
      return false
    }
    if (kw) {
      const inTitle = entry.title.toLowerCase().includes(kw)
      const inContent = entry.content.toLowerCase().includes(kw)
      const inKeywords = (entry.keywords || []).some((item) => item.toLowerCase().includes(kw))
      if (!inTitle && !inContent && !inKeywords) {
        return false
      }
    }
    return true
  })
})

function collectTags(list: WorldbookResponse[]): string[] {
  const set = new Set<string>()
  for (const wb of list) {
    for (const tag of wb.tags || []) {
      const trimmed = tag.trim()
      if (trimmed) set.add(trimmed)
    }
  }
  return Array.from(set)
}

async function fetchWorldbooks(refreshTags = false, preferredSelectId?: number | null) {
  listLoading.value = true
  try {
    const list = await listWorldbooksApi({
      keyword: keyword.value.trim() || undefined,
      tag: selectedTag.value.trim() || undefined
    })
    worldbooks.value = list

    if (refreshTags || (!keyword.value.trim() && !selectedTag.value.trim())) {
      knownTags.value = collectTags(list)
    } else {
      const merged = new Set([...knownTags.value, ...collectTags(list)])
      if (selectedTag.value.trim()) {
        merged.add(selectedTag.value.trim())
      }
      knownTags.value = Array.from(merged)
    }

    const targetId =
      preferredSelectId !== undefined
        ? preferredSelectId
        : selectedWorldbookId.value

    if (targetId && list.some((wb) => wb.id === targetId)) {
      await selectWorldbook(targetId)
    } else if (list.length > 0) {
      await selectWorldbook(list[0].id)
    } else {
      selectedWorldbookId.value = null
      selectedDetail.value = null
    }
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '加载世界书列表失败')
  } finally {
    listLoading.value = false
  }
}

async function selectWorldbook(id: number) {
  const switched = selectedWorldbookId.value !== id
  selectedWorldbookId.value = id
  detailLoading.value = true
  try {
    selectedDetail.value = await getWorldbookApi(id)
    if (switched) {
      entriesScrollRef.value?.scrollTo({ top: 0 })
    }
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '加载世界书详情失败')
  } finally {
    detailLoading.value = false
  }
}

function handleKeywordInput() {
  if (searchTimer) clearTimeout(searchTimer)
  searchTimer = setTimeout(() => {
    fetchWorldbooks(false)
  }, 250)
}

function selectTagFilter(tag: string) {
  selectedTag.value = selectedTag.value === tag ? '' : tag
  fetchWorldbooks(false)
}

function clearFilters() {
  keyword.value = ''
  selectedTag.value = ''
  fetchWorldbooks(true)
}

function openCreateWorldbook() {
  editingWorldbook.value = null
  worldbookDialogVisible.value = true
}

function openEditWorldbook(wb: WorldbookResponse) {
  editingWorldbook.value = wb
  worldbookDialogVisible.value = true
}

async function handleWorldbookSaved(saved: WorldbookDetailResponse) {
  keyword.value = ''
  selectedTag.value = ''
  await fetchWorldbooks(true, saved.id)
}

async function handleDeleteWorldbook(wb: WorldbookResponse) {
  try {
    await ElMessageBox.confirm(
      `确定删除世界书「${wb.title}」吗？其下属全部 ${wb.entryCount} 条词条将被一并清理，且绑定该世界书的角色卡将自动解除绑定。`,
      '删除世界书确认',
      {
        confirmButtonText: '确认删除',
        cancelButtonText: '取消',
        type: 'warning'
      }
    )
    await deleteWorldbookApi(wb.id)
    ElMessage.success(`已删除世界书「${wb.title}」`)
    const nextId = selectedWorldbookId.value === wb.id ? null : selectedWorldbookId.value
    await fetchWorldbooks(true, nextId)
  } catch (err) {
    if (err !== 'cancel' && err !== 'close') {
      ElMessage.error(err instanceof Error ? err.message : '删除世界书失败')
    }
  }
}

function openCreateEntry() {
  if (!selectedWorldbookId.value) return
  editingEntry.value = null
  entryDialogVisible.value = true
}

function openEditEntry(entry: WorldbookEntryResponse) {
  editingEntry.value = entry
  entryDialogVisible.value = true
}

async function handleEntrySaved() {
  if (!selectedWorldbookId.value) return
  await fetchWorldbooks(false, selectedWorldbookId.value)
}

async function handleToggleEntryEnabled(entry: WorldbookEntryResponse, nextVal: string | number | boolean) {
  if (!selectedWorldbookId.value) return
  const enabled = Boolean(nextVal)
  const wbId = selectedWorldbookId.value

  const nextSet = new Set(togglingEntryIds.value)
  nextSet.add(entry.id)
  togglingEntryIds.value = nextSet

  try {
    const updated = await toggleWorldbookEntryEnabledApi(wbId, entry.id, enabled)
    if (selectedDetail.value && selectedDetail.value.id === wbId) {
      const idx = selectedDetail.value.entries.findIndex((item) => item.id === entry.id)
      if (idx !== -1) {
        selectedDetail.value.entries[idx] = updated
      }
      const enabledCount = selectedDetail.value.entries.filter((e) => e.enabled).length
      selectedDetail.value.enabledEntryCount = enabledCount
      const listItem = worldbooks.value.find((wb) => wb.id === wbId)
      if (listItem) {
        listItem.enabledEntryCount = enabledCount
      }
    }
    ElMessage.success(enabled ? `已启用词条「${entry.title}」` : `已停用词条「${entry.title}」`)
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '切换启用状态失败')
    await selectWorldbook(wbId)
  } finally {
    const cleaned = new Set(togglingEntryIds.value)
    cleaned.delete(entry.id)
    togglingEntryIds.value = cleaned
  }
}

async function handleDeleteEntry(entry: WorldbookEntryResponse) {
  if (!selectedWorldbookId.value) return
  try {
    await ElMessageBox.confirm(
      `确定删除设定词条「${entry.title}」吗？删除后无法恢复。`,
      '删除词条确认',
      {
        confirmButtonText: '确认删除',
        cancelButtonText: '取消',
        type: 'warning'
      }
    )
    await deleteWorldbookEntryApi(selectedWorldbookId.value, entry.id)
    ElMessage.success(`已删除词条「${entry.title}」`)
    await fetchWorldbooks(false, selectedWorldbookId.value)
  } catch (err) {
    if (err !== 'cancel' && err !== 'close') {
      ElMessage.error(err instanceof Error ? err.message : '删除词条失败')
    }
  }
}

onMounted(() => {
  fetchWorldbooks(true)
})

onBeforeUnmount(() => {
  if (searchTimer) clearTimeout(searchTimer)
})
</script>

<template>
  <div class="flex flex-col gap-4 lg:flex-1 lg:min-h-0 lg:h-full lg:overflow-hidden">
    <!-- Top Header & Filter Bar -->
    <section class="tavern-glass rounded-2xl p-4 space-y-3 shrink-0">
      <div class="flex flex-col lg:flex-row lg:items-center justify-between gap-3">
        <div>
          <h2 class="text-lg font-bold m-0" style="color: var(--tavern-text-primary)">
            世界书管理 ({{ worldbooks.length }})
          </h2>
          <p class="text-sm m-0 mt-1" style="color: var(--tavern-text-secondary)">
            将世界观设定拆解为常驻总纲与关键词动态触发词条，按优先级注入剧情上下文，并可在角色卡中设为默认世界书。
          </p>
        </div>

        <div class="flex items-center gap-2.5 shrink-0">
          <el-button type="primary" :icon="Plus" @click="openCreateWorldbook">
            新建世界书
          </el-button>
        </div>
      </div>

      <!-- Search & Tag Filters -->
      <div
        class="pt-3 border-t flex flex-col md:flex-row md:items-center gap-3"
        style="border-color: var(--tavern-border-subtle)"
      >
        <el-input
          v-model="keyword"
          clearable
          placeholder="搜索世界书标题、简介或标签..."
          :prefix-icon="Search"
          class="md:w-80!"
          @input="handleKeywordInput"
          @clear="fetchWorldbooks(false)"
        />

        <div class="flex flex-wrap items-center gap-1.5 flex-1 max-h-20 overflow-y-auto">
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
    </section>

    <!-- Loading State -->
    <div
      v-if="listLoading && worldbooks.length === 0"
      class="tavern-glass rounded-2xl p-12 text-center text-sm"
      style="color: var(--tavern-text-secondary)"
    >
      正在整理书架上的世界观典籍...
    </div>

    <!-- Empty Worldbooks State -->
    <div
      v-else-if="worldbooks.length === 0"
      class="tavern-glass rounded-2xl p-12 text-center space-y-4"
    >
      <div class="w-16 h-16 mx-auto rounded-2xl flex items-center justify-center tavern-badge-gold">
        <el-icon :size="30"><Reading /></el-icon>
      </div>
      <div>
        <h3 class="text-base font-semibold m-0" style="color: var(--tavern-text-primary)">
          {{ hasActiveFilter ? '没有匹配当前筛选条件的世界书' : '你的世界书库还是空的' }}
        </h3>
        <p class="text-sm m-0 mt-1.5" style="color: var(--tavern-text-secondary)">
          {{
            hasActiveFilter
              ? '尝试更换关键词或清除标签筛选条件。'
              : '点击「新建世界书」创建第一本世界观设定集，并添加常驻总纲或关键词动态触发词条。'
          }}
        </p>
      </div>
      <div class="flex items-center justify-center gap-3">
        <el-button v-if="hasActiveFilter" @click="clearFilters">查看全部世界书</el-button>
        <el-button v-else type="primary" :icon="Plus" @click="openCreateWorldbook">
          新建第一本世界书
        </el-button>
      </div>
    </div>

    <!-- Master-Detail Independent Two-Pane Workspace -->
    <div
      v-else
      class="grid grid-cols-1 lg:grid-cols-12 gap-5 lg:flex-1 lg:min-h-0 lg:overflow-hidden"
    >
      <!-- Left Pane: Worldbook Shelf (independently scrollable) -->
      <aside
        class="lg:col-span-4 tavern-glass rounded-2xl flex flex-col lg:h-full lg:min-h-0 overflow-hidden"
        data-testid="worldbooks-list-pane"
      >
        <div
          class="px-4 py-3 border-b flex items-center justify-between gap-2 shrink-0"
          style="border-color: var(--tavern-border-subtle)"
        >
          <div class="flex items-center gap-2 min-w-0">
            <el-icon class="shrink-0" style="color: var(--tavern-accent-bright)">
              <Collection />
            </el-icon>
            <span class="text-sm font-bold truncate" style="color: var(--tavern-text-primary)">
              世界书列表
            </span>
          </div>
          <span class="px-2 py-0.5 rounded-full text-[11px] font-semibold tavern-badge-gold shrink-0">
            {{ worldbooks.length }} 本
          </span>
        </div>

        <div class="flex-1 min-h-0 overflow-y-auto overscroll-contain p-3 space-y-2.5">
          <article
            v-for="wb in worldbooks"
            :key="wb.id"
            class="rounded-xl p-3.5 border cursor-pointer transition-all space-y-2.5"
            :style="
              selectedWorldbookId === wb.id
                ? {
                    borderColor: 'var(--tavern-accent)',
                    background: 'var(--tavern-surface-hover)',
                    boxShadow: '0 0 0 1px var(--tavern-accent)'
                  }
                : {
                    borderColor: 'var(--tavern-border-subtle)',
                    background: 'var(--tavern-surface)'
                  }
            "
            @click="selectWorldbook(wb.id)"
          >
            <div class="flex items-start justify-between gap-2">
              <div class="min-w-0 flex-1">
                <div class="flex items-center gap-2">
                  <el-icon class="shrink-0" style="color: var(--tavern-accent-bright)">
                    <Collection />
                  </el-icon>
                  <h3 class="text-sm font-bold m-0 truncate" style="color: var(--tavern-text-primary)">
                    {{ wb.title }}
                  </h3>
                </div>
                <p
                  class="text-xs m-0 mt-1.5 line-clamp-2 leading-relaxed"
                  style="color: var(--tavern-text-secondary)"
                >
                  {{ wb.description || '暂无简介' }}
                </p>
              </div>

              <div class="flex items-center gap-1 shrink-0" @click.stop>
                <el-button
                  size="small"
                  text
                  :icon="Edit"
                  title="编辑世界书"
                  @click="openEditWorldbook(wb)"
                />
                <el-button
                  size="small"
                  text
                  type="danger"
                  :icon="Delete"
                  title="删除世界书"
                  @click="handleDeleteWorldbook(wb)"
                />
              </div>
            </div>

            <div v-if="wb.tags && wb.tags.length > 0" class="flex flex-wrap gap-1">
              <span
                v-for="tag in wb.tags.slice(0, 4)"
                :key="tag"
                class="px-2 py-0.5 rounded-md text-[11px]"
                style="background: var(--tavern-accent-soft); color: var(--tavern-accent-bright)"
              >
                # {{ tag }}
              </span>
            </div>

            <div
              class="pt-2 border-t flex items-center justify-between text-[11px]"
              style="border-color: var(--tavern-border-subtle); color: var(--tavern-text-muted)"
            >
              <span>共 {{ wb.entryCount }} 条词条</span>
              <span>{{ wb.constantEntryCount }} 常驻 · {{ wb.enabledEntryCount }} 启用</span>
            </div>
          </article>
        </div>
      </aside>

      <!-- Right Pane: Selected Worldbook Detail & Entries (independently scrollable) -->
      <section
        class="lg:col-span-8 tavern-glass rounded-2xl flex flex-col lg:h-full lg:min-h-0 overflow-hidden"
        data-testid="worldbooks-entries-pane"
      >
        <div
          v-if="detailLoading && !selectedDetail"
          class="flex-1 flex items-center justify-center p-10 text-center text-sm"
          style="color: var(--tavern-text-secondary)"
        >
          正在展开世界书词条...
        </div>

        <template v-else-if="selectedDetail">
          <!-- Pinned Right Pane Header & Entry Filters -->
          <div
            class="px-5 py-3.5 border-b space-y-3 shrink-0"
            style="border-color: var(--tavern-border-subtle)"
          >
            <div class="flex flex-col sm:flex-row sm:items-center justify-between gap-2.5">
              <div class="flex flex-wrap items-center gap-2 min-w-0">
                <h3 class="text-base font-bold m-0 truncate" style="color: var(--tavern-text-primary)">
                  {{ selectedDetail.title }}
                </h3>
                <span class="px-2.5 py-0.5 rounded-full text-[11px] font-semibold tavern-badge-gold shrink-0">
                  {{ selectedDetail.entryCount }} 条词条
                </span>
                <span
                  class="px-2.5 py-0.5 rounded-full text-[11px] shrink-0"
                  style="
                    background: rgba(255, 255, 255, 0.05);
                    color: var(--tavern-text-secondary);
                    border: 1px solid var(--tavern-border-subtle);
                  "
                >
                  {{ selectedDetail.constantEntryCount }} 常驻 / {{ selectedDetail.entryCount - selectedDetail.constantEntryCount }} 关键词触发
                </span>
              </div>

              <div class="flex flex-wrap items-center gap-2 shrink-0">
                <el-button size="small" plain :icon="Edit" @click="openEditWorldbook(selectedDetail)">
                  编辑信息
                </el-button>
                <el-button type="primary" size="small" :icon="Plus" @click="openCreateEntry">
                  新增词条
                </el-button>
              </div>
            </div>

            <!-- Entry Filters -->
            <div class="flex flex-col sm:flex-row sm:items-center gap-2">
              <el-input
                v-model="entryKeyword"
                clearable
                size="small"
                placeholder="筛选词条标题、关键词或正文..."
                :prefix-icon="Search"
                class="sm:w-64!"
              />

              <el-select v-model="entryModeFilter" size="small" class="sm:w-40!">
                <el-option label="全部生效模式" value="ALL" />
                <el-option label="常驻生效 (CONSTANT)" value="CONSTANT" />
                <el-option label="关键词触发 (KEYWORD)" value="KEYWORD" />
              </el-select>

              <el-select v-model="entryStatusFilter" size="small" class="sm:w-32!">
                <el-option label="全部状态" value="ALL" />
                <el-option label="仅已启用" value="ENABLED" />
                <el-option label="仅已停用" value="DISABLED" />
              </el-select>
            </div>
          </div>

          <!-- Independently Scrollable Worldbook Overview + Entries List -->
          <div
            ref="entriesScrollRef"
            class="flex-1 min-h-0 overflow-y-auto overscroll-contain p-4 space-y-3"
          >
            <!-- Worldbook Description & Tags Summary -->
            <div
              class="rounded-xl px-4 py-3 border space-y-2"
              style="
                background: var(--tavern-surface);
                border-color: var(--tavern-border-subtle);
              "
            >
              <p
                class="text-xs m-0 leading-relaxed whitespace-pre-wrap"
                style="color: var(--tavern-text-secondary)"
              >
                {{ selectedDetail.description || '暂无世界观简介，可点击「编辑信息」补充背景说明。' }}
              </p>

              <div v-if="selectedDetail.tags.length > 0" class="flex flex-wrap gap-1.5">
                <span
                  v-for="tag in selectedDetail.tags"
                  :key="tag"
                  class="px-2 py-0.5 rounded-md text-[11px]"
                  style="background: var(--tavern-accent-soft); color: var(--tavern-accent-bright)"
                >
                  # {{ tag }}
                </span>
              </div>
            </div>

            <!-- Entries Empty State -->
            <div
              v-if="selectedDetail.entries.length === 0"
              class="rounded-xl p-10 border text-center space-y-3"
              style="
                background: var(--tavern-surface);
                border-color: var(--tavern-border-subtle);
              "
            >
              <div class="text-sm font-semibold" style="color: var(--tavern-text-primary)">
                这本世界书还没有设定词条
              </div>
              <p class="text-xs m-0" style="color: var(--tavern-text-secondary)">
                添加「常驻生效」词条锚定核心世界观，或添加「关键词动态触发」词条在特定话题出现时按需注入细节。
              </p>
              <el-button type="primary" size="small" :icon="Plus" @click="openCreateEntry">
                添加第一条词条
              </el-button>
            </div>

            <div
              v-else-if="filteredEntries.length === 0"
              class="rounded-xl p-8 border text-center text-sm"
              style="
                background: var(--tavern-surface);
                border-color: var(--tavern-border-subtle);
                color: var(--tavern-text-secondary);
              "
            >
              没有符合当前筛选条件的设定词条。
            </div>

            <!-- Entries List (sorted by priority DESC, id ASC) -->
            <template v-else>
              <article
                v-for="entry in filteredEntries"
                :key="entry.id"
                class="rounded-xl p-4 border space-y-3 transition-opacity"
                :class="entry.enabled ? 'opacity-100' : 'opacity-65'"
                style="
                  background: var(--tavern-surface);
                  border-color: var(--tavern-border-subtle);
                "
              >
                <div class="flex flex-wrap items-start justify-between gap-3">
                  <div class="min-w-0 flex-1 space-y-1.5">
                    <div class="flex flex-wrap items-center gap-2">
                      <h4 class="text-sm font-bold m-0" style="color: var(--tavern-text-primary)">
                        {{ entry.title }}
                      </h4>

                      <span
                        v-if="entry.triggerMode === 'CONSTANT'"
                        class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-semibold tavern-badge-gold"
                      >
                        <el-icon :size="11"><Star /></el-icon>
                        常驻生效
                      </span>
                      <span
                        v-else
                        class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-semibold tavern-badge-keyword"
                      >
                        <el-icon :size="11"><Key /></el-icon>
                        关键词触发
                      </span>

                      <span
                        class="px-2 py-0.5 rounded-full text-[11px] font-mono"
                        style="
                          background: rgba(255, 255, 255, 0.05);
                          color: var(--tavern-text-secondary);
                          border: 1px solid var(--tavern-border-subtle);
                        "
                      >
                        优先级 {{ entry.priority }}
                      </span>
                    </div>

                    <!-- Trigger Keywords -->
                    <div
                      v-if="entry.triggerMode === 'KEYWORD' && entry.keywords.length > 0"
                      class="flex flex-wrap items-center gap-1.5 pt-0.5"
                    >
                      <span class="text-[11px]" style="color: var(--tavern-text-muted)">触发词：</span>
                      <span
                        v-for="kw in entry.keywords"
                        :key="kw"
                        class="px-2 py-0.5 rounded-md text-[11px]"
                        style="
                          background: var(--tavern-accent-soft);
                          color: var(--tavern-accent-bright);
                        "
                      >
                        {{ kw }}
                      </span>
                    </div>
                  </div>

                  <!-- Right Controls: Enabled Switch + Edit + Delete -->
                  <div class="flex items-center gap-2 shrink-0">
                    <el-switch
                      :model-value="entry.enabled"
                      :loading="togglingEntryIds.has(entry.id)"
                      size="small"
                      inline-prompt
                      active-text="启"
                      inactive-text="停"
                      @change="(val: string | number | boolean) => handleToggleEntryEnabled(entry, val)"
                    />
                    <el-button size="small" plain :icon="Edit" @click="openEditEntry(entry)">
                      编辑
                    </el-button>
                    <el-button
                      size="small"
                      type="danger"
                      plain
                      :icon="Delete"
                      @click="handleDeleteEntry(entry)"
                    >
                      删除
                    </el-button>
                  </div>
                </div>

                <!-- Entry Content -->
                <p
                  class="text-xs leading-relaxed m-0 whitespace-pre-wrap rounded-xl p-3 border"
                  style="
                    background: var(--tavern-surface-strong);
                    border-color: var(--tavern-border-subtle);
                    color: var(--tavern-text-secondary);
                  "
                >
                  {{ entry.content }}
                </p>
              </article>
            </template>
          </div>
        </template>
      </section>
    </div>

    <!-- Worldbook Create / Edit Dialog -->
    <WorldbookEditorDialog
      v-model:visible="worldbookDialogVisible"
      :worldbook="editingWorldbook"
      @saved="handleWorldbookSaved"
    />

    <!-- Entry Create / Edit Dialog -->
    <WorldbookEntryDialog
      v-model:visible="entryDialogVisible"
      :worldbook-id="selectedWorldbookId"
      :entry="editingEntry"
      @saved="handleEntrySaved"
    />
  </div>
</template>
