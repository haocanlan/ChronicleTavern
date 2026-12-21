<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowRight, Delete, Edit, MagicStick, MoreFilled, Plus, Search } from '@element-plus/icons-vue'
import CharacterEditorDialog from '@/components/characters/CharacterEditorDialog.vue'
import { deleteCharacterApi, listCharactersApi } from '@/api/character'
import { generateWorkshopDraftApi } from '@/api/workshop'
import { resolveMediaUrl } from '@/api/http'
import { useModelSetupStore } from '@/stores/modelSetup'
import type { CharacterCardResponse } from '@/types/character'
import type { WorkshopDraftResponse, WorkshopRpgTemplateKey } from '@/types/workshop'

const router = useRouter()
const modelSetupStore = useModelSetupStore()

const cards = ref<CharacterCardResponse[]>([])
const loading = ref(false)
const initialLoadDone = ref(false)
const keyword = ref('')
const selectedTag = ref('')
const knownTags = ref<string[]>([])

// Unified Create / Edit Dialog
const editorVisible = ref(false)
const editingCard = ref<CharacterCardResponse | null>(null)
const editorInitialMode = ref<'idea' | 'manual' | 'draft'>('idea')
const editorInitialDraft = ref<WorkshopDraftResponse | null>(null)

// Empty-State Hero Stage Quick Creation
const heroIdea = ref('')
const heroTemplateKey = ref<WorkshopRpgTemplateKey>('romance_sim')
const heroGenerating = ref(false)

const heroModeOptions: { key: WorkshopRpgTemplateKey; label: string }[] = [
  { key: 'romance_sim', label: '恋爱' },
  { key: 'trpg_adventure', label: '冒险' },
  { key: 'none', label: '纯剧情' }
]

let searchTimer: ReturnType<typeof setTimeout> | null = null

const hasActiveFilter = computed(() => Boolean(keyword.value.trim() || selectedTag.value.trim()))
const showEmptyHero = computed(
  () => initialLoadDone.value && !loading.value && cards.value.length === 0 && !hasActiveFilter.value
)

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
    ElMessage.error(err instanceof Error ? err.message : '加载剧本库失败')
  } finally {
    loading.value = false
    initialLoadDone.value = true
  }
}

function handleKeywordInput() {
  if (searchTimer) clearTimeout(searchTimer)
  searchTimer = setTimeout(() => {
    fetchCharacters(false)
  }, 240)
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

function openCreateDialog(mode: 'idea' | 'manual' = 'idea') {
  editingCard.value = null
  editorInitialDraft.value = null
  editorInitialMode.value = mode
  editorVisible.value = true
}

function openEditDialog(card: CharacterCardResponse) {
  editingCard.value = card
  editorInitialDraft.value = null
  editorInitialMode.value = 'manual'
  editorVisible.value = true
}

async function handleHeroGenerate() {
  const idea = heroIdea.value.trim()
  if (!idea) {
    ElMessage.warning('先写一句你想体验的故事想法吧')
    return
  }

  heroGenerating.value = true
  try {
    const { executed, result } = await modelSetupStore.runWithModelGuard(
      () =>
        generateWorkshopDraftApi({
          idea,
          rpgTemplateKey: heroTemplateKey.value
        }),
      {
        heading: '先配置一个可用模型',
        subtitle: '粘贴 API Key 并通过校验后，将自动为你生成第一个短剧本。'
      }
    )

    if (!executed || !result) return

    editingCard.value = null
    editorInitialDraft.value = result
    editorInitialMode.value = 'draft'
    editorVisible.value = true
    heroIdea.value = ''
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : 'AI 生成短剧本失败')
  } finally {
    heroGenerating.value = false
  }
}

async function handleEditorSaved() {
  await fetchCharacters(true)
}

async function handleDelete(card: CharacterCardResponse) {
  try {
    await ElMessageBox.confirm(
      `确定删除短剧本「${card.name}」吗？删除后无法恢复。`,
      '删除短剧本',
      {
        confirmButtonText: '确认删除',
        cancelButtonText: '取消',
        type: 'warning'
      }
    )
    await deleteCharacterApi(card.id)
    ElMessage.success(`已删除「${card.name}」`)
    await fetchCharacters(true)
  } catch (err) {
    if (err !== 'cancel' && err !== 'close') {
      ElMessage.error(err instanceof Error ? err.message : '删除失败')
    }
  }
}

async function startChatWithCard(card: CharacterCardResponse) {
  const ready = await modelSetupStore.hasConfiguredModel()
  if (!ready) {
    const configured = await modelSetupStore.openOnboardingModal({
      heading: '先配置一个可用模型',
      subtitle: `配置并校验通过后，将立即为你开启「${card.name}」的短剧本演出。`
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

function getModeLabel(card: CharacterCardResponse): string {
  const schema = card.rpgSchema
  if (!schema || !schema.enabled) return '纯剧情'
  switch (schema.mode) {
    case 'ROMANCE':
      return '恋爱'
    case 'TRPG':
      return '冒险'
    default:
      return '互动 RPG'
  }
}

function formatPlateNumber(idx: number): string {
  return `PLATE ${String(idx + 1).padStart(2, '0')}`
}

function getMagnitudeCount(card: CharacterCardResponse): number {
  const schema = card.rpgSchema
  if (!schema || !schema.enabled) return 1
  const milestoneCount = (schema.triggerRules || []).filter((r) => r.enabled !== false).length
  const statCount = schema.stats?.length ?? 0
  return Math.min(4, Math.max(2, milestoneCount || statCount))
}

onMounted(() => {
  fetchCharacters(true)
})

onBeforeUnmount(() => {
  if (searchTimer) clearTimeout(searchTimer)
})
</script>

<template>
  <div class="max-w-[1320px] mx-auto w-full">
    <!-- COLD-START CELESTIAL CREATION OBSERVATORY -->
    <section
      v-if="showEmptyHero"
      class="min-h-[78vh] flex flex-col items-center justify-center px-4 py-10"
      data-testid="empty-hero-stage"
    >
      <div
        class="atlas-plate max-w-[720px] w-full p-8 sm:p-11 space-y-7 text-center"
        style="border-color: var(--tavern-border); box-shadow: var(--tavern-shadow-sm)"
      >
        <div class="flex flex-col items-center gap-4">
          <div
            class="w-12 h-12 rounded-full border flex items-center justify-center"
            style="
              border-color: var(--tavern-accent-border);
              background: var(--tavern-accent-soft);
            "
            aria-hidden="true"
          >
            <svg viewBox="0 0 28 28" class="w-6 h-6" fill="none" stroke="currentColor" stroke-width="1.35" style="color: var(--tavern-accent)">
              <circle cx="14" cy="14" r="10.5" />
              <path d="M14 2v24M2 14h24" />
              <circle cx="14" cy="14" r="2.6" fill="var(--tavern-ember)" stroke="none" />
            </svg>
          </div>

          <h1
            class="atlas-display text-[32px] sm:text-[42px] font-bold leading-[1.16] tracking-[-0.01em] m-0"
            style="color: var(--tavern-accent)"
          >
            一句话，绘制你的第一张剧本星图
          </h1>

          <p
            class="text-[15px] leading-[1.7] m-0 max-w-[52ch]"
            style="color: var(--tavern-text-secondary)"
          >
            写下你想体验的人物关系或核心悬念，AI 将自动构建角色、8–15 轮本局小目标、配套世界观与剧情里程碑。
          </p>
        </div>

        <!-- Coordinate Creation Box -->
        <div class="space-y-4">
          <div
            class="rounded-[6px] p-2 border transition-colors focus-within:border-[var(--tavern-accent)]"
            style="
              background: var(--tavern-bg-input);
              border-color: var(--tavern-border);
            "
          >
            <input
              v-model="heroIdea"
              type="text"
              maxlength="300"
              placeholder="例如：雨夜古董书店，偶遇失忆的落魄贵族，在黎明前揭开怀表的秘密"
              class="w-full h-12 px-4 bg-transparent border-0 text-[15px] outline-none!"
              style="color: var(--tavern-text-primary)"
              data-testid="hero-idea-input"
              @keyup.enter="handleHeroGenerate"
            />
          </div>

          <div class="flex flex-col sm:flex-row items-center justify-center gap-3">
            <!-- 3 Mode Segments -->
            <div class="apple-segmented" data-testid="hero-mode-pills">
              <button
                v-for="opt in heroModeOptions"
                :key="opt.key"
                type="button"
                class="apple-segmented-btn"
                :class="{ 'is-active': heroTemplateKey === opt.key }"
                :data-testid="`hero-mode-${opt.key}`"
                @click="heroTemplateKey = opt.key"
              >
                {{ opt.label }}
              </button>
            </div>

            <!-- Ember Primary CTA -->
            <el-button
              type="primary"
              size="large"
              :loading="heroGenerating"
              :icon="MagicStick"
              class="px-6!"
              data-testid="hero-generate-btn"
              @click="handleHeroGenerate"
            >
              {{ heroGenerating ? '正在构思剧本...' : '一键生成短剧本' }}
            </el-button>
          </div>
        </div>

        <div class="pt-2 border-t" style="border-color: var(--tavern-border-subtle)">
          <button
            type="button"
            class="inline-flex items-center gap-1.5 text-[13px] bg-transparent border-0 p-1 cursor-pointer transition-colors hover:text-[var(--tavern-accent)]"
            style="color: var(--tavern-text-muted)"
            data-testid="hero-manual-link"
            @click="openCreateDialog('manual')"
          >
            <span>或者，空白手动填写</span>
            <el-icon :size="13"><ArrowRight /></el-icon>
          </button>
        </div>
      </div>
    </section>

    <!-- NON-EMPTY / FILTERED STAR ATLAS SCRIPT GALLERY -->
    <div v-else class="space-y-6">
      <!-- Precision Coordinate Top Bar -->
      <header
        class="pb-5 border-b space-y-4"
        style="border-color: var(--tavern-border)"
      >
        <div class="flex flex-col sm:flex-row sm:items-end justify-between gap-4">
          <div class="flex items-baseline gap-3.5">
            <h1
              class="atlas-display text-[30px] lg:text-[34px] font-bold tracking-[0.01em] leading-none m-0"
              style="color: var(--tavern-accent)"
            >
              我的剧本
            </h1>
            <span
              v-if="initialLoadDone"
              class="atlas-mono text-xs px-2 py-0.5 rounded-[4px] border"
              style="
                color: var(--tavern-text-secondary);
                background: var(--tavern-bg-elevated);
                border-color: var(--tavern-border-subtle);
              "
            >
              {{ String(cards.length).padStart(2, '0') }} PLATES
            </span>
          </div>

          <div class="flex items-center gap-2.5">
            <el-input
              v-model="keyword"
              clearable
              placeholder="搜索剧本、小目标或标签..."
              :prefix-icon="Search"
              class="w-full sm:w-68!"
              data-testid="characters-search-input"
              @input="handleKeywordInput"
              @clear="fetchCharacters(false)"
            />

            <el-button
              type="primary"
              :icon="Plus"
              class="shrink-0"
              data-testid="create-script-btn"
              @click="openCreateDialog('idea')"
            >
              创建短剧本
            </el-button>
          </div>
        </div>

        <!-- Horizontal Tag Filter Strip + Magnitude Legend -->
        <div
          v-if="knownTags.length > 0"
          class="flex items-center justify-between gap-4"
        >
          <div
            class="flex items-center gap-1.5 overflow-x-auto pb-1 no-scrollbar"
            data-testid="characters-tag-filters"
          >
            <button
              type="button"
              class="px-3 py-1 rounded-[4px] text-[12.5px] font-medium border cursor-pointer shrink-0 transition-colors"
              :style="
                !selectedTag
                  ? {
                      background: 'var(--tavern-accent-soft)',
                      borderColor: 'var(--tavern-accent-border)',
                      color: 'var(--tavern-accent)'
                    }
                  : {
                      background: 'transparent',
                      borderColor: 'var(--tavern-border-subtle)',
                      color: 'var(--tavern-text-secondary)'
                    }
              "
              @click="selectTagFilter('')"
            >
              全部
            </button>

            <button
              v-for="tag in knownTags"
              :key="tag"
              type="button"
              class="px-3 py-1 rounded-[4px] text-[12.5px] font-medium border cursor-pointer shrink-0 transition-colors hover:border-[var(--tavern-border)] hover:text-[var(--tavern-text-primary)]"
              :style="
                selectedTag === tag
                  ? {
                      background: 'var(--tavern-accent-soft)',
                      borderColor: 'var(--tavern-accent-border)',
                      color: 'var(--tavern-accent)'
                    }
                  : {
                      background: 'transparent',
                      borderColor: 'var(--tavern-border-subtle)',
                      color: 'var(--tavern-text-secondary)'
                    }
              "
              @click="selectTagFilter(tag)"
            >
              {{ tag }}
            </button>

            <button
              v-if="hasActiveFilter"
              type="button"
              class="ml-1 px-2.5 py-1 text-xs bg-transparent border-0 cursor-pointer shrink-0"
              style="color: var(--tavern-ember)"
              @click="clearFilters"
            >
              重置筛选
            </button>
          </div>

          <div
            class="hidden md:flex items-center gap-2 shrink-0 text-[11px] atlas-mono"
            style="color: var(--tavern-text-muted)"
          >
            <span>星等</span>
            <span class="inline-flex items-center gap-1" aria-hidden="true">
              <span class="atlas-mag-dot w-2 h-2 is-lit" />
              <span class="atlas-mag-dot w-1.5 h-1.5 is-lit" />
              <span class="atlas-mag-dot w-1 h-1" />
            </span>
          </div>
        </div>
      </header>

      <!-- Loading Skeletons -->
      <div v-if="loading && !initialLoadDone" class="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-6">
        <div
          v-for="n in 3"
          :key="n"
          class="atlas-plate overflow-hidden"
        >
          <div class="h-10 border-b" style="background: var(--tavern-bg-sidebar); border-color: var(--tavern-border-subtle)" />
          <div class="aspect-[16/10] w-full" style="background: var(--tavern-bg-hover)" />
          <div class="p-5 space-y-3">
            <div class="h-5 w-1/2 rounded-[4px]" style="background: var(--tavern-bg-hover)" />
            <div class="h-4 w-5/6 rounded-[4px]" style="background: var(--tavern-bg-hover)" />
            <div class="h-4 w-2/3 rounded-[4px]" style="background: var(--tavern-bg-hover)" />
          </div>
        </div>
      </div>

      <!-- Filtered Empty Result -->
      <div
        v-else-if="cards.length === 0 && hasActiveFilter"
        class="atlas-plate py-20 text-center space-y-3"
      >
        <div class="atlas-display text-lg font-bold" style="color: var(--tavern-text-primary)">
          星图范围内没有匹配的短剧本
        </div>
        <p class="text-sm m-0" style="color: var(--tavern-text-muted)">
          换个关键词或清除标签筛选试试。
        </p>
        <div class="pt-2">
          <el-button @click="clearFilters">查看全部剧本</el-button>
        </div>
      </div>

      <!-- Star Atlas Coordinate Plate 3-Column Gallery -->
      <div
        v-else
        class="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-6"
        data-testid="characters-poster-grid"
      >
        <article
          v-for="(card, index) in cards"
          :key="card.id"
          class="group atlas-plate overflow-hidden flex flex-col hover:border-[var(--tavern-border-strong)]"
          :data-testid="`script-card-${card.id}`"
        >
          <!-- Plate Coordinate Header Bar -->
          <div
            class="h-10 px-4 border-b flex items-center justify-between gap-2 shrink-0"
            style="
              background: var(--tavern-bg-sidebar);
              border-color: var(--tavern-border-subtle);
            "
          >
            <div class="flex items-center gap-2.5 min-w-0">
              <span
                class="atlas-mono text-[11px] font-medium tracking-[0.1em]"
                style="color: var(--tavern-accent)"
              >
                {{ formatPlateNumber(index) }}
              </span>
              <span
                class="w-1 h-1 rounded-full shrink-0"
                style="background: var(--tavern-border-strong)"
                aria-hidden="true"
              />
              <span
                class="text-[11.5px] font-medium truncate"
                style="color: var(--tavern-text-secondary)"
              >
                {{ getModeLabel(card) }}
              </span>
            </div>

            <div class="flex items-center gap-1" @click.stop>
              <el-dropdown trigger="click" placement="bottom-end">
                <button
                  type="button"
                  class="w-7 h-7 rounded-[4px] border border-transparent bg-transparent flex items-center justify-center cursor-pointer transition-colors hover:bg-[var(--tavern-bg-hover)] hover:border-[var(--tavern-border-subtle)]"
                  style="color: var(--tavern-text-muted)"
                  aria-label="剧本更多操作"
                  :data-testid="`script-card-menu-${card.id}`"
                >
                  <el-icon :size="14"><MoreFilled /></el-icon>
                </button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item :icon="Edit" @click="openEditDialog(card)">
                      编辑剧本
                    </el-dropdown-item>
                    <el-dropdown-item
                      :icon="Delete"
                      divided
                      @click="handleDelete(card)"
                    >
                      <span style="color: var(--tavern-negative)">删除剧本</span>
                    </el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
            </div>
          </div>

          <!-- Upper 16:10 Celestial Portrait Plate -->
          <div
            class="relative aspect-[16/10] w-full overflow-hidden cursor-pointer shrink-0 border-b"
            style="
              background: var(--tavern-bg-input);
              border-color: var(--tavern-border-subtle);
            "
            @click="startChatWithCard(card)"
          >
            <img
              v-if="card.avatarUrl"
              :src="resolveMediaUrl(card.avatarUrl)"
              :alt="card.name"
              class="w-full h-full object-cover transition-transform duration-500 ease-out group-hover:scale-[1.03]"
            />
            <div
              v-else
              class="relative w-full h-full flex items-center justify-center"
              style="background: var(--tavern-bg-input)"
            >
              <!-- Authored Celestial Orbital Rings Placeholder -->
              <svg
                viewBox="0 0 320 200"
                class="absolute inset-0 w-full h-full"
                fill="none"
                aria-hidden="true"
              >
                <circle cx="160" cy="100" r="66" stroke="var(--tavern-border-subtle)" stroke-dasharray="3 4" />
                <circle cx="160" cy="100" r="42" stroke="var(--tavern-border)" />
                <line x1="60" y1="100" x2="260" y2="100" stroke="var(--tavern-border-subtle)" />
                <line x1="160" y1="24" x2="160" y2="176" stroke="var(--tavern-border-subtle)" />
                <circle cx="202" cy="70" r="2.8" fill="var(--tavern-accent)" />
                <circle cx="112" cy="134" r="2.2" fill="var(--tavern-ember)" />
              </svg>
              <span
                class="atlas-display relative z-10 text-4xl font-bold select-none"
                style="color: var(--tavern-accent)"
              >
                {{ card.name.slice(0, 1).toUpperCase() }}
              </span>
            </div>
          </div>

          <!-- Lower Plate Body -->
          <div class="p-5 flex-1 flex flex-col justify-between gap-4">
            <div class="space-y-3">
              <h2
                class="atlas-display text-[19px] font-bold tracking-[0.01em] m-0 truncate cursor-pointer transition-colors group-hover:text-[var(--tavern-accent)]"
                style="color: var(--tavern-text-primary)"
                @click="startChatWithCard(card)"
              >
                {{ card.name }}
              </h2>

              <!-- Pinned Story Goal inside Full-Border Coordinate Inset -->
              <div
                class="rounded-[6px] px-3 py-2.5 border flex items-start gap-2"
                style="
                  background: var(--tavern-bg-input);
                  border-color: var(--tavern-border-subtle);
                "
              >
                <svg
                  viewBox="0 0 16 16"
                  class="w-3.5 h-3.5 mt-[3px] shrink-0"
                  fill="currentColor"
                  aria-hidden="true"
                  style="color: var(--tavern-accent)"
                >
                  <path d="M8 1l1.7 4.7L14.5 7.5 9.7 9.3 8 14l-1.7-4.7-4.8-1.8 4.8-1.8L8 1z" />
                </svg>
                <p
                  class="text-[12.5px] font-medium leading-[1.5] m-0 line-clamp-2"
                  style="color: var(--tavern-text-primary)"
                >
                  {{ card.storyGoal || '自由展开 5–15 分钟沉浸互动短剧情' }}
                </p>
              </div>

              <!-- 2-Line Description -->
              <p
                class="text-[13px] leading-[1.62] m-0 line-clamp-2"
                style="color: var(--tavern-text-secondary)"
              >
                {{ card.description || card.personality || '点击开始入戏，步入这一场深夜剧场。' }}
              </p>
            </div>

            <!-- Plate Footer: Magnitude Dots + Entry Action -->
            <div
              class="pt-3.5 border-t flex items-center justify-between gap-3"
              style="border-color: var(--tavern-border-subtle)"
            >
              <div class="flex items-center gap-1.5" :title="`${getModeLabel(card)}模式`">
                <span
                  v-for="dot in 4"
                  :key="dot"
                  class="atlas-mag-dot"
                  :class="[
                    dot === 1 ? 'w-2 h-2' : dot === 2 ? 'w-1.5 h-1.5' : 'w-1.5 h-1.5',
                    dot <= getMagnitudeCount(card) ? 'is-lit' : ''
                  ]"
                  aria-hidden="true"
                />
              </div>

              <button
                type="button"
                class="inline-flex items-center gap-1.5 text-[13px] font-semibold bg-transparent border-0 p-0 cursor-pointer transition-colors hover:text-[var(--tavern-accent-bright)]"
                style="color: var(--tavern-accent)"
                :data-testid="`start-script-btn-${card.id}`"
                @click="startChatWithCard(card)"
              >
                <span>开始入戏</span>
                <el-icon :size="13"><ArrowRight /></el-icon>
              </button>
            </div>
          </div>
        </article>
      </div>
    </div>

    <!-- Progressive Unified Create / Edit Modal -->
    <CharacterEditorDialog
      v-model:visible="editorVisible"
      :character="editingCard"
      :initial-mode="editorInitialMode"
      :initial-draft="editorInitialDraft"
      @saved="handleEditorSaved"
    />
  </div>
</template>

<style scoped>
.no-scrollbar::-webkit-scrollbar {
  display: none;
}

.no-scrollbar {
  -ms-overflow-style: none;
  scrollbar-width: none;
}
</style>
