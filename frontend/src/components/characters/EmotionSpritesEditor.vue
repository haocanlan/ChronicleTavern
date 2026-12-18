<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Delete, Picture, Plus, UploadFilled } from '@element-plus/icons-vue'
import { uploadImageApi } from '@/api/file'
import { resolveMediaUrl } from '@/api/http'

const props = defineProps<{
  modelValue: Record<string, string>
}>()

const emit = defineEmits<{
  (e: 'update:modelValue', value: Record<string, string>): void
}>()

interface EmotionSlot {
  key: string
  label: string
  hint: string
  isStandard: boolean
}

const STANDARD_EMOTIONS: EmotionSlot[] = [
  { key: 'neutral', label: '平静 / 默认', hint: 'neutral', isStandard: true },
  { key: 'happy', label: '开心', hint: 'happy', isStandard: true },
  { key: 'shy', label: '害羞', hint: 'shy', isStandard: true },
  { key: 'angry', label: '愤怒', hint: 'angry', isStandard: true },
  { key: 'sad', label: '悲伤', hint: 'sad', isStandard: true },
  { key: 'surprised', label: '惊讶', hint: 'surprised', isStandard: true }
]

const standardKeySet = new Set(STANDARD_EMOTIONS.map((item) => item.key))
const customSlotKeys = ref<string[]>([])
const newEmotionKey = ref('')
const activeUploadKey = ref<string | null>(null)
const uploadingKey = ref<string | null>(null)
const fileInputRef = ref<HTMLInputElement | null>(null)

const allSlots = computed<EmotionSlot[]>(() => {
  const existingCustomKeys = Object.keys(props.modelValue || {})
    .map((k) => k.trim().toLowerCase())
    .filter((k) => k && !standardKeySet.has(k))

  const mergedCustom = Array.from(new Set([...existingCustomKeys, ...customSlotKeys.value]))

  return [
    ...STANDARD_EMOTIONS,
    ...mergedCustom.map((key) => ({
      key,
      label: `自定义 · ${key}`,
      hint: key,
      isStandard: false
    }))
  ]
})

const configuredCount = computed(() => {
  return Object.values(props.modelValue || {}).filter((url) => Boolean(url && url.trim())).length
})

function addCustomEmotion() {
  const normalized = newEmotionKey.value.trim().toLowerCase()
  if (!normalized) {
    ElMessage.warning('请输入自定义情绪标识，例如 smug、proud、tired')
    return
  }
  if (!/^[a-z0-9_-]{1,32}$/i.test(normalized)) {
    ElMessage.warning('情绪标识仅支持字母、数字、下划线或连字符（1-32 位）')
    return
  }
  if (standardKeySet.has(normalized) || customSlotKeys.value.includes(normalized) || props.modelValue?.[normalized]) {
    ElMessage.info(`情绪槽位「${normalized}」已存在`)
    newEmotionKey.value = ''
    return
  }
  customSlotKeys.value = [...customSlotKeys.value, normalized]
  newEmotionKey.value = ''
  ElMessage.success(`已添加自定义情绪槽位「${normalized}」`)
}

function triggerUpload(emotionKey: string) {
  if (uploadingKey.value) return
  activeUploadKey.value = emotionKey
  fileInputRef.value?.click()
}

async function handleFileChange(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  const targetKey = activeUploadKey.value
  activeUploadKey.value = null

  if (!file || !targetKey) return

  if (!file.type.startsWith('image/')) {
    ElMessage.warning('请选择 PNG、JPG、WEBP 或 GIF 格式的图片')
    return
  }
  if (file.size > 5 * 1024 * 1024) {
    ElMessage.warning('差分立绘图片大小不能超过 5MB')
    return
  }

  uploadingKey.value = targetKey
  try {
    const result = await uploadImageApi(file, 'sprites')
    const next = { ...(props.modelValue || {}), [targetKey]: result.url }
    emit('update:modelValue', next)
    ElMessage.success(`已上传「${targetKey}」情绪立绘`)
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '立绘上传失败')
  } finally {
    uploadingKey.value = null
  }
}

function clearSprite(slot: EmotionSlot) {
  const next = { ...(props.modelValue || {}) }
  delete next[slot.key]
  emit('update:modelValue', next)
  if (!slot.isStandard) {
    customSlotKeys.value = customSlotKeys.value.filter((k) => k !== slot.key)
  }
}
</script>

<template>
  <div class="space-y-5">
    <div
      class="rounded-xl p-4 flex flex-col sm:flex-row sm:items-center justify-between gap-3 border"
      style="background: var(--tavern-surface); border-color: var(--tavern-border-subtle)"
    >
      <div>
        <div class="text-sm font-semibold" style="color: var(--tavern-text-primary)">
          情绪差分立绘映射（已配置 {{ configuredCount }} 张）
        </div>
        <p class="text-xs m-0 mt-1" style="color: var(--tavern-text-secondary)">
          对话中模型返回对应情绪标签时，工作台将自动切换角色展示立绘；未配置时自动回退为主头像。
        </p>
      </div>

      <div class="flex items-center gap-2 shrink-0">
        <el-input
          v-model="newEmotionKey"
          size="small"
          placeholder="自定义情绪 key（如 smug）"
          style="width: 190px"
          @keyup.enter="addCustomEmotion"
        />
        <el-button size="small" type="primary" plain :icon="Plus" @click="addCustomEmotion">
          添加自定义情绪
        </el-button>
      </div>
    </div>

    <div class="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-4">
      <div
        v-for="slot in allSlots"
        :key="slot.key"
        class="rounded-xl p-3.5 border flex flex-col gap-3 transition-all"
        style="background: var(--tavern-surface); border-color: var(--tavern-border-subtle)"
      >
        <div class="flex items-center justify-between gap-2">
          <div class="min-w-0">
            <div class="text-sm font-semibold truncate" style="color: var(--tavern-text-primary)">
              {{ slot.label }}
            </div>
            <div class="text-[11px] font-mono" style="color: var(--tavern-text-muted)">
              key: {{ slot.hint }}
            </div>
          </div>

          <span
            v-if="modelValue?.[slot.key]"
            class="px-2 py-0.5 rounded-full text-[11px] font-semibold tavern-badge-gold shrink-0"
          >
            已配置
          </span>
        </div>

        <div
          class="relative h-36 rounded-xl overflow-hidden border flex items-center justify-center"
          style="border-color: var(--tavern-border); background: var(--tavern-accent-soft)"
        >
          <img
            v-if="modelValue?.[slot.key]"
            :src="resolveMediaUrl(modelValue[slot.key])"
            :alt="slot.label"
            class="w-full h-full object-contain"
          />
          <div v-else class="flex flex-col items-center gap-1.5 text-xs" style="color: var(--tavern-text-muted)">
            <el-icon :size="24"><Picture /></el-icon>
            <span>暂无立绘</span>
          </div>
        </div>

        <div class="flex items-center justify-between gap-2">
          <el-button
            size="small"
            type="primary"
            plain
            class="flex-1"
            :loading="uploadingKey === slot.key"
            :icon="UploadFilled"
            @click="triggerUpload(slot.key)"
          >
            {{ modelValue?.[slot.key] ? '替换立绘' : '上传立绘' }}
          </el-button>
          <el-button
            v-if="modelValue?.[slot.key] || !slot.isStandard"
            size="small"
            type="danger"
            plain
            :icon="Delete"
            @click="clearSprite(slot)"
          >
            {{ modelValue?.[slot.key] ? '删除' : '移除' }}
          </el-button>
        </div>
      </div>
    </div>

    <input
      ref="fileInputRef"
      type="file"
      accept="image/png,image/jpeg,image/webp,image/gif"
      class="hidden"
      @change="handleFileChange"
    />
  </div>
</template>
