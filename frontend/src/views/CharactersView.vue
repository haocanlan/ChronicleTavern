<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Delete, Edit, MagicStick, MoreFilled, Plus, Search } from '@element-plus/icons-vue'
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

onMounted(() => {
  fetchCharacters(true)
})

onBeforeUnmount(() => {
  if (searchTimer) clearTimeout(searchTimer)
})
</script>

<template>
  <div class="max-w-[1320px] mx-auto w-full">
    <!-- COLD-START EMPTY HERO STAGE -->
    <section
      v-if="showEmptyHero"
      class="min-h-[76vh] flex flex-col items-center justify-center text-center px-4 py-10"
      data-testid="empty-hero-stage"
    >
      <div class="max-w-[660px] w-full space-y-7">
        <div class="space-y-3">
          <div
            class="inline-flex items-center gap-2 text-[11px] font-semibold tracking-[0.14em] uppercase"
            style="color: var(--tavern-accent)"
          >
            <span class="w-1.5 h-1.5 rounded-full" style="background: var(--tavern-accent)" />
            <span>5–15 分钟互动短剧本</span>
          </div>

          <h1
            class="text-[30px] sm:text-[42px] font-bold tracking-[-0.03em] leading-[1.14] m-0"
            style="color: var(--tavern-text-primary)"
          >
            一句话，创建你的第一个短剧本
          </h1>

          <p
            class="text-[15px] leading-relaxed m-0 max-w-[520px] mx-auto"
            style="color: var(--tavern-text-secondary)"
          >
            写下你想体验的人物关系或核心悬念，AI 将自动构建角色、本局小目标、配套世界观与剧情里程碑。
          </p>
        </div>

        <!-- Spotlight-style Input + Mode Pills + Primary CTA -->
        <div class="space-y-4">
          <div
            class="rounded-2xl p-2 border transition-colors focus-within:border-[var(--tavern-accent)]"
            style="
              background: var(--tavern-bg-elevated);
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
            <!-- 3 Mode Capsules -->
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

            <!-- Warm Gold Primary CTA -->
            <el-button
              type="primary"
              size="large"
              round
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

        <div>
          <button
            type="button"
            class="text-[13px] bg-transparent border-0 p-1 cursor-pointer transition-opacity hover:opacity-80"
            style="color: var(--tavern-text-muted)"
            data-testid="hero-manual-link"
            @click="openCreateDialog('manual')"
          >
            或者，空白手动填写 →
          </button>
        </div>
      </div>
    </section>

    <!-- NON-EMPTY / FILTERED GALLERY VIEW -->
    <div v-else class="space-y-6">
      <!-- Minimal Top Utility Row (No Nested Glass Header Box) -->
      <header class="space-y-4">
        <div class="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
          <div class="flex items-baseline gap-2.5">
            <h1
              class="text-[28px] lg:text-[32px] font-bold tracking-[-0.025em] leading-none m-0"
              style="color: var(--tavern-text-primary)"
            >
              我的剧本
            </h1>
            <span
              v-if="initialLoadDone"
              class="text-sm font-medium tabular-nums"
              style="color: var(--tavern-text-muted)"
            >
              {{ cards.length }}
            </span>
          </div>

          <div class="flex items-center gap-2.5">
            <el-input
              v-model="keyword"
              clearable
              placeholder="搜索剧本、小目标或标签..."
              :prefix-icon="Search"
              class="w-full sm:w-64! script-search-capsule"
              data-testid="characters-search-input"
              @input="handleKeywordInput"
              @clear="fetchCharacters(false)"
            />

            <el-button
              type="primary"
              round
              :icon="Plus"
              class="shrink-0"
              data-testid="create-script-btn"
              @click="openCreateDialog('idea')"
            >
              创建短剧本
            </el-button>
          </div>
        </div>

        <!-- Horizontal Minimal Tag Filter Row -->
        <div
          v-if="knownTags.length > 0"
          class="flex items-center gap-1.5 overflow-x-auto pb-1 no-scrollbar"
          data-testid="characters-tag-filters"
        >
          <button
            type="button"
            class="px-3.5 py-1.5 rounded-full text-[13px] font-medium border-0 cursor-pointer shrink-0 transition-colors"
            :style="
              !selectedTag
                ? {
                    background: 'var(--tavern-text-primary)',
                    color: 'var(--tavern-bg-base)'
                  }
                : {
                    background: 'transparent',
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
            class="px-3.5 py-1.5 rounded-full text-[13px] font-medium border-0 cursor-pointer shrink-0 transition-colors hover:text-[var(--tavern-text-primary)]"
            :style="
              selectedTag === tag
                ? {
                    background: 'var(--tavern-text-primary)',
                    color: 'var(--tavern-bg-base)'
                  }
                : {
                    background: 'transparent',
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
            style="color: var(--tavern-accent)"
            @click="clearFilters"
          >
            重置
          </button>
        </div>
      </header>

      <!-- Loading Skeletons -->
      <div v-if="loading && !initialLoadDone" class="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-6">
        <div
          v-for="n in 3"
          :key="n"
          class="rounded-2xl overflow-hidden border"
          style="background: var(--tavern-bg-elevated); border-color: var(--tavern-border-subtle)"
        >
          <div class="aspect-[16/10] w-full" style="background: var(--tavern-bg-hover)" />
          <div class="p-5 space-y-3">
            <div class="h-5 w-1/2 rounded" style="background: var(--tavern-bg-hover)" />
            <div class="h-4 w-5/6 rounded" style="background: var(--tavern-bg-hover)" />
            <div class="h-4 w-2/3 rounded" style="background: var(--tavern-bg-hover)" />
          </div>
        </div>
      </div>

      <!-- Filtered Empty Result -->
      <div
        v-else-if="cards.length === 0 && hasActiveFilter"
        class="py-20 text-center space-y-3"
      >
        <div class="text-base font-semibold" style="color: var(--tavern-text-primary)">
          没有找到匹配的短剧本
        </div>
        <p class="text-sm m-0" style="color: var(--tavern-text-muted)">
          换个关键词或清除标签筛选试试。
        </p>
        <div class="pt-1">
          <el-button round @click="clearFilters">查看全部剧本</el-button>
        </div>
      </div>

      <!-- Apple TV+ Poster-Style 3-Column Script Gallery -->
      <div
        v-else
        class="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-6"
        data-testid="characters-poster-grid"
      >
        <article
          v-for="card in cards"
          :key="card.id"
          class="group rounded-2xl overflow-hidden border flex flex-col transition-colors duration-200 hover:border-[var(--tavern-border)]"
          style="
            background: var(--tavern-bg-elevated);
            border-color: var(--tavern-border-subtle);
          "
          :data-testid="`script-card-${card.id}`"
        >
          <!-- Upper 16:10 Poster Cover -->
          <div
            class="relative aspect-[16/10] w-full overflow-hidden cursor-pointer shrink-0"
            style="background: var(--tavern-bg-hover)"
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
              class="w-full h-full flex items-center justify-center"
              style="
                background: radial-gradient(
                  circle at 50% 35%,
                  var(--tavern-accent-soft),
                  var(--tavern-bg-sidebar)
                );
              "
            >
              <span
                class="text-5xl font-bold tracking-tight select-none opacity-80"
                style="color: var(--tavern-accent)"
              >
                {{ card.name.slice(0, 1).toUpperCase() }}
              </span>
            </div>

            <!-- Subtle Vignette Gradient -->
            <div
              class="absolute inset-0 pointer-events-none"
              style="
                background: linear-gradient(
                  to top,
                  rgba(0, 0, 0, 0.56) 0%,
                  rgba(0, 0, 0, 0.06) 48%,
                  rgba(0, 0, 0, 0.24) 100%
                );
              "
            />

            <!-- Top-Left: Single Frosted Mode Pill -->
            <span
              class="absolute top-3 left-3 px-2.5 py-1 rounded-full text-[11px] font-medium tracking-wide"
              style="
                background: rgba(18, 18, 20, 0.62);
                backdrop-filter: blur(16px) saturate(160%);
                -webkit-backdrop-filter: blur(16px) saturate(160%);
                color: #f5f5f7;
                border: 1px solid rgba(255, 255, 255, 0.14);
              "
            >
              {{ getModeLabel(card) }}
            </span>

            <!-- Top-Right: Hover-Reveal Overflow Menu (Edit / Delete) -->
            <div
              class="absolute top-3 right-3 opacity-0 group-hover:opacity-100 focus-within:opacity-100 transition-opacity duration-200"
              @click.stop
            >
              <el-dropdown trigger="click" placement="bottom-end">
                <button
                  type="button"
                  class="w-8 h-8 rounded-full border-0 flex items-center justify-center cursor-pointer transition-colors"
                  style="
                    background: rgba(18, 18, 20, 0.68);
                    backdrop-filter: blur(16px) saturate(160%);
                    -webkit-backdrop-filter: blur(16px) saturate(160%);
                    color: #f5f5f7;
                    border: 1px solid rgba(255, 255, 255, 0.16);
                  "
                  aria-label="剧本更多操作"
                  :data-testid="`script-card-menu-${card.id}`"
                >
                  <el-icon :size="15"><MoreFilled /></el-icon>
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

          <!-- Lower Minimal Card Body -->
          <div class="p-5 flex-1 flex flex-col justify-between gap-4">
            <div class="space-y-2.5">
              <h2
                class="text-[17px] font-semibold tracking-[-0.015em] m-0 truncate"
                style="color: var(--tavern-text-primary)"
              >
                {{ card.name }}
              </h2>

              <!-- Pinned Story Goal Led by Warm Gold Dot -->
              <div class="flex items-start gap-2">
                <span
                  class="w-1.5 h-1.5 rounded-full mt-[6px] shrink-0"
                  style="background: var(--tavern-accent)"
                />
                <p
                  class="text-[13px] font-medium leading-[1.45] m-0 line-clamp-2"
                  style="color: var(--tavern-text-primary)"
                >
                  {{ card.storyGoal || '自由展开 5–15 分钟沉浸互动短剧情' }}
                </p>
              </div>

              <!-- Muted 2-Line Description -->
              <p
                class="text-[13px] leading-relaxed m-0 line-clamp-2"
                style="color: var(--tavern-text-secondary)"
              >
                {{ card.description || card.personality || '点击开始入戏，步入这一场午夜剧场。' }}
              </p>
            </div>

            <!-- Single Clean Entry Action -->
            <div class="pt-1 flex items-center justify-between">
              <button
                type="button"
                class="inline-flex items-center gap-1 text-[13.5px] font-semibold bg-transparent border-0 p-0 cursor-pointer transition-opacity hover:opacity-80"
                style="color: var(--tavern-accent)"
                :data-testid="`start-script-btn-${card.id}`"
                @click="startChatWithCard(card)"
              >
                <span>开始入戏</span>
                <span aria-hidden="true">→</span>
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
.script-search-capsule :deep(.el-input__wrapper) {
  border-radius: 9999px !important;
}

.no-scrollbar::-webkit-scrollbar {
  display: none;
}

.no-scrollbar {
  -ms-overflow-style: none;
  scrollbar-width: none;
}
</style>
