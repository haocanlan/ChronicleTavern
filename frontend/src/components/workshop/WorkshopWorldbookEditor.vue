<script setup lang="ts">
import { ref } from 'vue'
import { Delete, Key, MagicStick, Plus, Star } from '@element-plus/icons-vue'
import type { WorkshopWorldbookDraft, WorkshopWorldbookEntryDraft } from '@/types/workshop'

const props = defineProps<{
  worldbook: WorkshopWorldbookDraft
  createWorldbook: boolean
}>()

const emit = defineEmits<{
  (e: 'update:createWorldbook', value: boolean): void
  (e: 'polish', payload: { fieldPath: string; fieldLabel: string; entryIndex?: number }): void
}>()

const newWbTag = ref('')
const keywordInputs = ref<Record<number, string>>({})

function addWbTag() {
  const val = newWbTag.value.trim()
  if (!val) return
  if (!props.worldbook.tags.includes(val)) {
    props.worldbook.tags.push(val)
  }
  newWbTag.value = ''
}

function removeWbTag(idx: number) {
  props.worldbook.tags.splice(idx, 1)
}

function addEntry() {
  const nextPriority = Math.max(10, 100 - props.worldbook.entries.length * 10)
  props.worldbook.entries.push({
    title: `新增设定词条 #${props.worldbook.entries.length + 1}`,
    triggerMode: 'KEYWORD',
    keywords: ['关键线索'],
    content: '',
    priority: nextPriority,
    enabled: true
  })
}

function removeEntry(index: number) {
  props.worldbook.entries.splice(index, 1)
  delete keywordInputs.value[index]
}

function addEntryKeywords(entry: WorkshopWorldbookEntryDraft, index: number) {
  const raw = keywordInputs.value[index] || ''
  const parts = raw
    .split(/[,，、;\n]/)
    .map((s) => s.trim())
    .filter(Boolean)
  for (const part of parts) {
    if (!entry.keywords.includes(part)) {
      entry.keywords.push(part)
    }
  }
  keywordInputs.value[index] = ''
}

function removeEntryKeyword(entry: WorkshopWorldbookEntryDraft, kwIdx: number) {
  entry.keywords.splice(kwIdx, 1)
}
</script>

<template>
  <div class="space-y-5">
    <!-- Enable Worldbook Creation Switch -->
    <div
      class="rounded-xl p-4 border flex flex-col sm:flex-row sm:items-center justify-between gap-3"
      style="background: var(--tavern-surface); border-color: var(--tavern-border-subtle)"
    >
      <div>
        <div class="flex items-center gap-3">
          <span class="text-sm font-semibold" style="color: var(--tavern-text-primary)">
            一键入库时同步创建并绑定默认世界书
          </span>
          <el-switch
            :model-value="createWorldbook"
            @change="(val: string | number | boolean) => emit('update:createWorldbook', Boolean(val))"
          />
        </div>
        <p class="text-xs m-0 mt-1" style="color: var(--tavern-text-secondary)">
          开启后将在单事务中创建配套世界书及下方全部词条，并自动设为该角色的默认世界书。
        </p>
      </div>

      <span
        class="px-2.5 py-1 rounded-full text-xs font-semibold shrink-0 self-start sm:self-center"
        :class="createWorldbook ? 'tavern-badge-gold' : ''"
        :style="
          !createWorldbook
            ? {
                background: 'rgba(255,255,255,0.05)',
                color: 'var(--tavern-text-muted)',
                border: '1px solid var(--tavern-border-subtle)'
              }
            : undefined
        "
      >
        {{ createWorldbook ? `共 ${worldbook.entries.length} 条词条待入库` : '仅入库角色卡' }}
      </span>
    </div>

    <template v-if="createWorldbook">
      <!-- Worldbook Metadata -->
      <section
        class="rounded-xl p-4 border space-y-4"
        style="background: var(--tavern-surface); border-color: var(--tavern-border-subtle)"
      >
        <div class="grid grid-cols-1 md:grid-cols-2 gap-4">
          <div>
            <div class="flex items-center justify-between mb-1.5">
              <span class="text-xs font-semibold" style="color: var(--tavern-text-secondary)">
                世界书标题 <span class="text-amber-400">*</span>
              </span>
              <el-button
                link
                size="small"
                type="primary"
                :icon="MagicStick"
                @click="emit('polish', { fieldPath: 'worldbook.title', fieldLabel: '世界书标题' })"
              >
                AI 润色
              </el-button>
            </div>
            <el-input
              v-model="worldbook.title"
              maxlength="128"
              show-word-limit
              placeholder="例如：琥珀酒馆·星图编年世界观"
            />
          </div>

          <div>
            <div class="text-xs font-semibold mb-1.5" style="color: var(--tavern-text-secondary)">
              世界书标签
            </div>
            <div class="flex items-center gap-2">
              <el-input
                v-model="newWbTag"
                placeholder="输入标签后回车添加"
                @keyup.enter="addWbTag"
              />
              <el-button plain :icon="Plus" @click="addWbTag">添加</el-button>
            </div>
            <div v-if="worldbook.tags.length > 0" class="flex flex-wrap gap-1.5 mt-2">
              <el-tag
                v-for="(tag, idx) in worldbook.tags"
                :key="tag"
                closable
                disable-transitions
                effect="dark"
                @close="removeWbTag(idx)"
              >
                {{ tag }}
              </el-tag>
            </div>
          </div>
        </div>

        <div>
          <div class="flex items-center justify-between mb-1.5">
            <span class="text-xs font-semibold" style="color: var(--tavern-text-secondary)">
              世界观简介
            </span>
            <el-button
              link
              size="small"
              type="primary"
              :icon="MagicStick"
              @click="emit('polish', { fieldPath: 'worldbook.description', fieldLabel: '世界观简介' })"
            >
              AI 润色/重写
            </el-button>
          </div>
          <el-input
            v-model="worldbook.description"
            type="textarea"
            :rows="2"
            placeholder="简述该世界书覆盖的地理、阵营与核心法则..."
          />
        </div>
      </section>

      <!-- Worldbook Entries Header -->
      <div class="flex items-center justify-between gap-3">
        <div>
          <h4 class="text-sm font-bold m-0" style="color: var(--tavern-text-primary)">
            结构化世界书词条 ({{ worldbook.entries.length }})
          </h4>
          <p class="text-xs m-0 mt-0.5" style="color: var(--tavern-text-muted)">
            支持自由增删编辑词条，或点击单条词条旁的「AI 润色词条」进行定向扩写与优化。
          </p>
        </div>
        <el-button size="small" type="primary" plain :icon="Plus" @click="addEntry">
          新增词条
        </el-button>
      </div>

      <!-- Empty Entries -->
      <div
        v-if="worldbook.entries.length === 0"
        class="rounded-xl p-8 border text-center text-xs"
        style="background: var(--tavern-surface); border-color: var(--tavern-border-subtle); color: var(--tavern-text-muted)"
      >
        当前尚无词条，点击右上角「新增词条」添加常驻总纲或关键词动态设定。
      </div>

      <!-- Entries List -->
      <div v-else class="space-y-4">
        <article
          v-for="(entry, idx) in worldbook.entries"
          :key="idx"
          class="rounded-xl p-4 border space-y-3.5"
          style="background: var(--tavern-surface); border-color: var(--tavern-border)"
        >
          <!-- Entry Top Row -->
          <div class="flex flex-wrap items-center justify-between gap-3">
            <div class="flex items-center gap-2.5 flex-1 min-w-[220px]">
              <el-switch v-model="entry.enabled" size="small" />
              <span
                class="px-2 py-0.5 rounded-full text-[11px] font-semibold inline-flex items-center gap-1 shrink-0"
                :class="entry.triggerMode === 'CONSTANT' ? 'tavern-badge-gold' : 'tavern-badge-keyword'"
              >
                <el-icon :size="11">
                  <Star v-if="entry.triggerMode === 'CONSTANT'" />
                  <Key v-else />
                </el-icon>
                {{ entry.triggerMode === 'CONSTANT' ? '常驻' : '关键词' }}
              </span>
              <el-input
                v-model="entry.title"
                size="small"
                maxlength="128"
                placeholder="词条标题"
              />
            </div>

            <div class="flex items-center gap-2">
              <el-select v-model="entry.triggerMode" size="small" style="width: 145px">
                <el-option label="常驻生效 (CONSTANT)" value="CONSTANT" />
                <el-option label="关键词触发 (KEYWORD)" value="KEYWORD" />
              </el-select>

              <el-input-number
                v-model="entry.priority"
                size="small"
                :min="0"
                :max="9999"
                :step="10"
                controls-position="right"
                style="width: 96px"
                title="注入优先级"
              />

              <el-button
                size="small"
                type="danger"
                plain
                :icon="Delete"
                aria-label="删除词条"
                @click="removeEntry(idx)"
              />
            </div>
          </div>

          <!-- Entry Keywords when KEYWORD mode -->
          <div v-if="entry.triggerMode === 'KEYWORD'" class="space-y-2">
            <div class="flex items-center gap-2">
              <el-input
                v-model="keywordInputs[idx]"
                size="small"
                placeholder="添加触发关键词（支持逗号分隔后回车）"
                @keyup.enter="addEntryKeywords(entry, idx)"
              />
              <el-button size="small" plain :icon="Plus" @click="addEntryKeywords(entry, idx)">
                添加关键词
              </el-button>
            </div>
            <div class="flex flex-wrap gap-1.5">
              <el-tag
                v-for="(kw, kwIdx) in entry.keywords"
                :key="kw"
                size="small"
                closable
                disable-transitions
                effect="dark"
                @close="removeEntryKeyword(entry, kwIdx)"
              >
                {{ kw }}
              </el-tag>
              <span
                v-if="entry.keywords.length === 0"
                class="text-xs text-amber-400"
              >
                提示：关键词触发模式至少需要配置 1 个关键词
              </span>
            </div>
          </div>

          <!-- Entry Content + AI Polish -->
          <div>
            <div class="flex items-center justify-between mb-1.5">
              <span class="text-xs font-semibold" style="color: var(--tavern-text-secondary)">
                词条正文内容 <span class="text-amber-400">*</span>
              </span>
              <el-button
                size="small"
                type="primary"
                plain
                :icon="MagicStick"
                :data-testid="`polish-entry-${idx}`"
                @click="
                  emit('polish', {
                    fieldPath: `worldbookEntry.content`,
                    fieldLabel: `世界书词条 · ${entry.title || `#${idx + 1}`}`,
                    entryIndex: idx
                  })
                "
              >
                AI 润色词条
              </el-button>
            </div>
            <el-input
              v-model="entry.content"
              type="textarea"
              :rows="3"
              placeholder="填写该词条要注入给模型的世界观设定或隐藏背景..."
            />
          </div>
        </article>
      </div>
    </template>
  </div>
</template>
