<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  Close,
  Delete,
  Edit,
  MagicStick,
  Plus,
  Reading,
  Search
} from '@element-plus/icons-vue'
import WorldbookEditorDialog from '@/components/worldbooks/WorldbookEditorDialog.vue'
import WorldbookEntryDialog from '@/components/worldbooks/WorldbookEntryDialog.vue'
import {
  deleteWorldbookApi,
  deleteWorldbookEntryApi,
  generateWorldbookEntriesApi,
  getWorldbookApi,
  listWorldbooksApi,
  toggleWorldbookEntryEnabledApi
} from '@/api/worldbook'
import { useModelSetupStore } from '@/stores/modelSetup'
import type {
  WorldbookDetailResponse,
  WorldbookEntryResponse,
  WorldbookResponse
} from '@/types/worldbook'

const modelSetupStore = useModelSetupStore()

const worldbooks = ref<WorldbookResponse[]>([])
const listLoading = ref(false)
const keyword = ref('')

const selectedWorldbookId = ref<number | null>(null)
const selectedDetail = ref<WorldbookDetailResponse | null>(null)
const detailLoading = ref(false)
const entriesScrollRef = ref<HTMLElement | null>(null)
const togglingEntryIds = ref<Set<number>>(new Set())

// Spotlight one-line AI expansion
const aiPrompt = ref('')
const aiExpanding = ref(false)

// Dialogs
const worldbookDialogVisible = ref(false)
const editingWorldbook = ref<WorldbookResponse | null>(null)
const entryDialogVisible = ref(false)
const editingEntry = ref<WorldbookEntryResponse | null>(null)

let searchTimer: ReturnType<typeof setTimeout> | null = null

const hasSearch = computed(() => Boolean(keyword.value.trim()))

async function fetchWorldbooks(preferredSelectId?: number | null) {
  listLoading.value = true
  try {
    const list = await listWorldbooksApi({
      keyword: keyword.value.trim() || undefined
    })
    worldbooks.value = list

    const targetId =
      preferredSelectId !== undefined ? preferredSelectId : selectedWorldbookId.value

    if (targetId && list.some((wb) => wb.id === targetId)) {
      await selectWorldbook(targetId)
    } else if (list.length > 0) {
      await selectWorldbook(list[0].id)
    } else {
      selectedWorldbookId.value = null
      selectedDetail.value = null
    }
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '加载世界观列表失败')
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
      aiPrompt.value = ''
      entriesScrollRef.value?.scrollTo({ top: 0 })
    }
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '加载世界观详情失败')
  } finally {
    detailLoading.value = false
  }
}

function handleKeywordInput() {
  if (searchTimer) clearTimeout(searchTimer)
  searchTimer = setTimeout(() => {
    fetchWorldbooks()
  }, 240)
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
  await fetchWorldbooks(saved.id)
}

async function handleDeleteWorldbook(wb: WorldbookResponse) {
  try {
    await ElMessageBox.confirm(
      `确定删除世界观「${wb.title}」吗？其下属全部 ${wb.entryCount} 条设定将一并删除，已关联的剧本会自动解除绑定。`,
      '删除世界观',
      {
        confirmButtonText: '确认删除',
        cancelButtonText: '取消',
        type: 'warning'
      }
    )
    await deleteWorldbookApi(wb.id)
    ElMessage.success(`已删除「${wb.title}」`)
    const nextId = selectedWorldbookId.value === wb.id ? null : selectedWorldbookId.value
    await fetchWorldbooks(nextId)
  } catch (err) {
    if (err !== 'cancel' && err !== 'close') {
      ElMessage.error(err instanceof Error ? err.message : '删除世界观失败')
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
  await fetchWorldbooks(selectedWorldbookId.value)
}

async function handleAiExpand() {
  const wbId = selectedWorldbookId.value
  const prompt = aiPrompt.value.trim()
  if (!wbId) return
  if (!prompt) {
    ElMessage.warning('先输入一句话设定灵感，例如：补充地下黑市诊所的规矩')
    return
  }

  aiExpanding.value = true
  try {
    const guarded = await modelSetupStore.runWithModelGuard(
      () => generateWorldbookEntriesApi(wbId, prompt),
      {
        heading: '先配置一个可用模型',
        subtitle: '粘贴 API Key 完成验证后，将自动为你扩写这段世界观设定。'
      }
    )
    if (!guarded.executed || !guarded.result) return
    const count = guarded.result.entries?.length ?? 0
    aiPrompt.value = ''
    ElMessage.success(`AI 已扩写并新增 ${count} 条世界观设定`)
    await fetchWorldbooks(wbId)
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : 'AI 扩写设定失败')
  } finally {
    aiExpanding.value = false
  }
}

async function handleToggleEntryEnabled(
  entry: WorldbookEntryResponse,
  nextVal: string | number | boolean
) {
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
    await ElMessageBox.confirm(`确定删除设定「${entry.title}」吗？`, '删除设定', {
      confirmButtonText: '确认删除',
      cancelButtonText: '取消',
      type: 'warning'
    })
    await deleteWorldbookEntryApi(selectedWorldbookId.value, entry.id)
    ElMessage.success(`已删除「${entry.title}」`)
    await fetchWorldbooks(selectedWorldbookId.value)
  } catch (err) {
    if (err !== 'cancel' && err !== 'close') {
      ElMessage.error(err instanceof Error ? err.message : '删除设定失败')
    }
  }
}

onMounted(() => {
  fetchWorldbooks()
})

onBeforeUnmount(() => {
  if (searchTimer) clearTimeout(searchTimer)
})
</script>

<template>
  <div
    class="flex flex-col lg:flex-row flex-1 min-h-0 h-full overflow-hidden"
    style="background: var(--tavern-bg-base)"
  >
    <!-- Left Rail: 284px Celestial Lore Atlas Index -->
    <aside
      class="w-full lg:w-[284px] shrink-0 flex flex-col border-b lg:border-b-0 lg:border-r lg:h-full lg:min-h-0 overflow-hidden"
      style="background: var(--tavern-bg-sidebar); border-color: var(--tavern-border)"
      data-testid="worldbooks-list-pane"
    >
      <!-- Top Search + Add Button -->
      <div
        class="px-3.5 py-3 flex items-center gap-2 border-b shrink-0"
        style="border-color: var(--tavern-border-subtle)"
      >
        <div
          class="flex-1 min-w-0 flex items-center gap-2 h-8 px-2.5 rounded-[6px] border transition-colors focus-within:border-[var(--tavern-accent)]"
          style="background: var(--tavern-bg-input); border-color: var(--tavern-border-subtle)"
        >
          <el-icon :size="13" class="shrink-0" style="color: var(--tavern-text-muted)">
            <Search />
          </el-icon>
          <input
            v-model="keyword"
            type="text"
            placeholder="搜索世界观"
            class="w-full bg-transparent border-0 outline-none text-[13px]"
            style="color: var(--tavern-text-primary)"
            data-testid="worldbook-search-input"
            @input="handleKeywordInput"
          />
          <button
            v-if="hasSearch"
            type="button"
            class="w-5 h-5 rounded-[4px] flex items-center justify-center bg-transparent border-0 cursor-pointer transition-colors hover:bg-[var(--tavern-bg-hover)]"
            style="color: var(--tavern-text-muted)"
            aria-label="清除搜索"
            @click="keyword = ''; fetchWorldbooks()"
          >
            <el-icon :size="11"><Close /></el-icon>
          </button>
        </div>

        <button
          type="button"
          class="w-8 h-8 rounded-[6px] border flex items-center justify-center shrink-0 cursor-pointer transition-colors hover:bg-[var(--tavern-bg-hover)]"
          style="
            background: var(--tavern-bg-elevated);
            border-color: var(--tavern-border-subtle);
            color: var(--tavern-accent);
          "
          title="新建世界观"
          data-testid="create-worldbook-btn"
          @click="openCreateWorldbook"
        >
          <el-icon :size="15"><Plus /></el-icon>
        </button>
      </div>

      <!-- Directory List -->
      <div class="flex-1 min-h-0 max-h-60 lg:max-h-none overflow-y-auto overscroll-contain p-2 space-y-0.5">
        <div
          v-if="listLoading && worldbooks.length === 0"
          class="py-10 text-center text-xs"
          style="color: var(--tavern-text-muted)"
        >
          正在加载世界观...
        </div>

        <div
          v-else-if="worldbooks.length === 0"
          class="py-10 px-4 text-center space-y-2"
        >
          <p class="text-xs m-0" style="color: var(--tavern-text-muted)">
            {{ hasSearch ? '未找到匹配的世界观' : '暂无世界观文档' }}
          </p>
        </div>

        <article
          v-for="wb in worldbooks"
          :key="wb.id"
          class="group rounded-[6px] px-3 py-2.5 cursor-pointer border transition-colors"
          :style="
            selectedWorldbookId === wb.id
              ? {
                  background: 'var(--tavern-accent-soft)',
                  borderColor: 'var(--tavern-accent-border)'
                }
              : {
                  background: 'transparent',
                  borderColor: 'transparent'
                }
          "
          :class="selectedWorldbookId === wb.id ? '' : 'hover:bg-[var(--tavern-bg-elevated)] hover:border-[var(--tavern-border-subtle)]'"
          :data-testid="`worldbook-item-${wb.id}`"
          @click="selectWorldbook(wb.id)"
        >
          <div class="flex items-start justify-between gap-2">
            <div class="flex items-center gap-2 min-w-0">
              <span
                class="atlas-mag-dot shrink-0"
                :class="selectedWorldbookId === wb.id ? 'w-2 h-2 is-active' : 'w-1.5 h-1.5'"
                aria-hidden="true"
              />
              <h3
                class="text-[13.5px] m-0 truncate leading-snug"
                :class="selectedWorldbookId === wb.id ? 'font-semibold' : 'font-medium'"
                style="color: var(--tavern-text-primary)"
              >
                {{ wb.title }}
              </h3>
            </div>

            <div
              class="flex items-center gap-0.5 shrink-0 opacity-0 group-hover:opacity-100 transition-opacity"
              @click.stop
            >
              <button
                type="button"
                class="w-6 h-6 rounded-md border-0 bg-transparent flex items-center justify-center cursor-pointer hover:bg-[var(--tavern-bg-pill)]"
                style="color: var(--tavern-text-secondary)"
                title="编辑世界观"
                @click="openEditWorldbook(wb)"
              >
                <el-icon :size="12"><Edit /></el-icon>
              </button>
              <button
                type="button"
                class="w-6 h-6 rounded-md border-0 bg-transparent flex items-center justify-center cursor-pointer hover:bg-[var(--tavern-negative-soft)]"
                style="color: var(--tavern-text-muted)"
                title="删除世界观"
                @click="handleDeleteWorldbook(wb)"
              >
                <el-icon :size="12"><Delete /></el-icon>
              </button>
            </div>
          </div>

          <p
            class="text-[12px] m-0 mt-1 line-clamp-1 leading-relaxed"
            style="color: var(--tavern-text-secondary)"
          >
            {{ wb.description || '暂无简介' }}
          </p>

          <div
            class="mt-1.5 text-[11px] tabular-nums"
            :style="{
              color:
                selectedWorldbookId === wb.id
                  ? 'var(--tavern-accent)'
                  : 'var(--tavern-text-muted)'
            }"
          >
            {{ wb.entryCount }} 条设定
          </div>
        </article>
      </div>
    </aside>

    <!-- Right Canvas: Celestial Lore Reading & AI Expansion Atlas -->
    <section
      ref="entriesScrollRef"
      class="flex-1 min-w-0 min-h-0 overflow-y-auto overscroll-contain atlas-canvas"
      style="background-color: var(--tavern-bg-base)"
      data-testid="worldbooks-entries-pane"
    >
      <!-- Empty Worldbooks Canvas -->
      <div
        v-if="!listLoading && worldbooks.length === 0"
        class="h-full min-h-[380px] flex flex-col items-center justify-center px-6 text-center space-y-5"
      >
        <div
          class="w-12 h-12 rounded-full border flex items-center justify-center"
          style="
            background: var(--tavern-accent-soft);
            border-color: var(--tavern-accent-border);
            color: var(--tavern-accent);
          "
        >
          <el-icon :size="22"><Reading /></el-icon>
        </div>
        <div class="space-y-2 max-w-md">
          <h2
            class="atlas-display text-[26px] font-bold tracking-[0.01em] m-0"
            style="color: var(--tavern-accent)"
          >
            {{ hasSearch ? '没有找到匹配的世界观' : '绘录属于你的故事星域' }}
          </h2>
          <p class="text-[14px] leading-relaxed m-0" style="color: var(--tavern-text-secondary)">
            {{
              hasSearch
                ? '换个关键词试试，或者新建一本世界观文档。'
                : '用自然语言写下或让 AI 扩写背景设定，多个剧本可随时复用，聊到相关话题时自动生效。'
            }}
          </p>
        </div>
        <el-button
          v-if="hasSearch"
          @click="keyword = ''; fetchWorldbooks()"
        >
          清除搜索
        </el-button>
        <el-button
          v-else
          type="primary"
          round
          :icon="Plus"
          @click="openCreateWorldbook"
        >
          新建第一本世界观
        </el-button>
      </div>

      <!-- Loading Detail -->
      <div
        v-else-if="detailLoading && !selectedDetail"
        class="h-full min-h-[320px] flex items-center justify-center text-sm"
        style="color: var(--tavern-text-muted)"
      >
        正在打开世界观...
      </div>

      <!-- Selected Worldbook Reading Document -->
      <div
        v-else-if="selectedDetail"
        class="max-w-[760px] mx-auto px-6 sm:px-10 py-8 sm:py-10 space-y-7"
      >
        <!-- Document Title & Description Header -->
        <header class="space-y-3 pb-4 border-b" style="border-color: var(--tavern-border)">
          <div class="flex items-start justify-between gap-4">
            <h1
              class="atlas-display text-[30px] sm:text-[34px] font-bold tracking-[0.01em] leading-tight m-0"
              style="color: var(--tavern-accent)"
              data-testid="worldbook-doc-title"
            >
              {{ selectedDetail.title }}
            </h1>

            <div class="flex items-center gap-1.5 pt-1 shrink-0">
              <button
                type="button"
                class="h-8 px-2.5 rounded-[6px] border border-transparent bg-transparent text-[12.5px] font-medium inline-flex items-center gap-1.5 cursor-pointer transition-colors hover:bg-[var(--tavern-bg-hover)] hover:border-[var(--tavern-border-subtle)]"
                style="color: var(--tavern-text-secondary)"
                @click="openEditWorldbook(selectedDetail)"
              >
                <el-icon :size="13"><Edit /></el-icon>
                <span>编辑</span>
              </button>
              <button
                type="button"
                class="h-8 px-2.5 rounded-[6px] border border-transparent bg-transparent text-[12.5px] font-medium inline-flex items-center gap-1.5 cursor-pointer transition-colors hover:bg-[var(--tavern-bg-hover)] hover:border-[var(--tavern-border-subtle)]"
                style="color: var(--tavern-text-secondary)"
                data-testid="add-manual-entry-btn"
                @click="openCreateEntry"
              >
                <el-icon :size="13"><Plus /></el-icon>
                <span>手动添加</span>
              </button>
            </div>
          </div>

          <p
            v-if="selectedDetail.description"
            class="text-[15px] leading-[1.68] m-0 whitespace-pre-wrap"
            style="color: var(--tavern-text-secondary)"
          >
            {{ selectedDetail.description }}
          </p>
          <p
            v-else
            class="text-[14px] m-0 cursor-pointer transition-colors hover:text-[var(--tavern-text-secondary)]"
            style="color: var(--tavern-text-muted)"
            @click="openEditWorldbook(selectedDetail)"
          >
            点击添加一句话世界观简介...
          </p>
        </header>

        <!-- Star Atlas One-Line AI Lore Expansion Plate -->
        <div
          class="rounded-[8px] p-2 pl-4 flex items-center gap-2.5 border transition-all focus-within:border-[var(--tavern-accent)]"
          style="
            background: var(--tavern-bg-elevated);
            border-color: var(--tavern-border);
            box-shadow: var(--tavern-shadow-sm);
          "
          data-testid="worldbook-ai-expand-bar"
        >
          <el-icon :size="16" class="shrink-0" style="color: var(--tavern-accent)">
            <MagicStick />
          </el-icon>
          <input
            v-model="aiPrompt"
            type="text"
            maxlength="500"
            :disabled="aiExpanding"
            placeholder="一句话让 AI 生成或扩写设定，例如：补充地下黑市诊所的潜规则..."
            class="flex-1 min-w-0 bg-transparent border-0 outline-none text-[14px]"
            style="color: var(--tavern-text-primary)"
            data-testid="worldbook-ai-expand-input"
            @keyup.enter="handleAiExpand"
          />
          <el-button
            type="primary"
            round
            size="default"
            :loading="aiExpanding"
            :disabled="!aiPrompt.trim()"
            data-testid="worldbook-ai-expand-submit"
            @click="handleAiExpand"
          >
            {{ aiExpanding ? '扩写中...' : 'AI 扩写' }}
          </el-button>
        </div>

        <!-- Subtle Entries Section Divider -->
        <div
          class="flex items-center justify-between pt-1 pb-2 border-b text-[12px]"
          style="border-color: var(--tavern-border-subtle); color: var(--tavern-text-muted)"
        >
          <span class="tabular-nums">
            共 {{ selectedDetail.entryCount }} 条设定 · {{ selectedDetail.enabledEntryCount }} 条启用中
          </span>
          <span>对话涉及相关设定时将自动按需生效</span>
        </div>

        <!-- Entries Empty State -->
        <div
          v-if="selectedDetail.entries.length === 0"
          class="atlas-plate px-6 py-12 text-center space-y-3"
        >
          <div class="text-[15px] font-medium" style="color: var(--tavern-text-primary)">
            这本世界观还没有设定条目
          </div>
          <p class="text-[13.5px] m-0 leading-relaxed" style="color: var(--tavern-text-secondary)">
            在上方输入一句话让 AI 帮你自动扩写设定，或者手动写下第一条背景说明。
          </p>
          <div class="pt-1">
            <el-button size="small" plain :icon="Plus" @click="openCreateEntry">
              手动添加设定
            </el-button>
          </div>
        </div>

        <!-- Star Atlas Coordinate Entry Plates -->
        <div v-else class="space-y-3.5 pb-8">
          <article
            v-for="entry in selectedDetail.entries"
            :key="entry.id"
            class="group atlas-plate px-5 py-4.5 transition-all"
            :class="entry.enabled ? 'opacity-100' : 'opacity-55'"
            :data-testid="`worldbook-entry-card-${entry.id}`"
          >
            <div class="flex items-start justify-between gap-3">
              <div class="flex items-center gap-2.5 min-w-0">
                <span
                  class="atlas-mag-dot w-1.5 h-1.5 shrink-0"
                  :class="entry.enabled ? 'is-lit' : ''"
                  aria-hidden="true"
                />
                <h3
                  class="atlas-display text-[16px] font-bold tracking-[0.01em] m-0 leading-snug"
                  style="color: var(--tavern-text-primary)"
                >
                  {{ entry.title }}
                </h3>
              </div>

              <div class="flex items-center gap-1.5 shrink-0">
                <div class="flex items-center gap-0.5 opacity-0 group-hover:opacity-100 focus-within:opacity-100 transition-opacity">
                  <button
                    type="button"
                    class="w-7 h-7 rounded-lg border-0 bg-transparent flex items-center justify-center cursor-pointer transition-colors hover:bg-[var(--tavern-bg-hover)]"
                    style="color: var(--tavern-text-secondary)"
                    title="编辑设定"
                    data-testid="entry-edit-btn"
                    @click="openEditEntry(entry)"
                  >
                    <el-icon :size="13"><Edit /></el-icon>
                  </button>
                  <button
                    type="button"
                    class="w-7 h-7 rounded-lg border-0 bg-transparent flex items-center justify-center cursor-pointer transition-colors hover:bg-[var(--tavern-negative-soft)]"
                    style="color: var(--tavern-text-muted)"
                    title="删除设定"
                    data-testid="entry-delete-btn"
                    @click="handleDeleteEntry(entry)"
                  >
                    <el-icon :size="13"><Delete /></el-icon>
                  </button>
                </div>

                <el-switch
                  :model-value="entry.enabled"
                  :loading="togglingEntryIds.has(entry.id)"
                  size="small"
                  :aria-label="`切换启用 ${entry.title}`"
                  @change="(val: string | number | boolean) => handleToggleEntryEnabled(entry, val)"
                />
              </div>
            </div>

            <p
              class="text-[14.5px] leading-[1.74] m-0 mt-2.5 whitespace-pre-wrap"
              style="color: var(--tavern-text-secondary)"
            >
              {{ entry.content }}
            </p>
          </article>
        </div>
      </div>
    </section>

    <!-- Worldbook Create / Edit Dialog -->
    <WorldbookEditorDialog
      v-model:visible="worldbookDialogVisible"
      :worldbook="editingWorldbook"
      @saved="handleWorldbookSaved"
    />

    <!-- Entry Create / Edit Dialog (Simplified: Title + Content + Enabled only) -->
    <WorldbookEntryDialog
      v-model:visible="entryDialogVisible"
      :worldbook-id="selectedWorldbookId"
      :entry="editingEntry"
      @saved="handleEntrySaved"
    />
  </div>
</template>
