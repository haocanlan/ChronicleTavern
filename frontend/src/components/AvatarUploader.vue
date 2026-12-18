<script setup lang="ts">
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { UploadFilled, Delete, User } from '@element-plus/icons-vue'
import { uploadImageApi } from '@/api/file'
import { resolveMediaUrl } from '@/api/http'

withDefaults(
  defineProps<{
    modelValue: string | null
    label?: string
    fallbackText?: string
    size?: number
  }>(),
  {
    label: '上传头像',
    fallbackText: '',
    size: 88
  }
)

const emit = defineEmits<{
  (e: 'update:modelValue', value: string | null): void
}>()

const fileInputRef = ref<HTMLInputElement | null>(null)
const uploading = ref(false)

function triggerSelect() {
  if (uploading.value) return
  fileInputRef.value?.click()
}

async function handleFileChange(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return

  if (!file.type.startsWith('image/')) {
    ElMessage.warning('请选择 PNG、JPG、WEBP 或 GIF 格式的图片')
    return
  }
  if (file.size > 5 * 1024 * 1024) {
    ElMessage.warning('图片大小不能超过 5MB')
    return
  }

  uploading.value = true
  try {
    const result = await uploadImageApi(file, 'avatars')
    emit('update:modelValue', result.url)
    ElMessage.success('头像上传成功')
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '头像上传失败')
  } finally {
    uploading.value = false
  }
}

function clearAvatar() {
  emit('update:modelValue', null)
}
</script>

<template>
  <div class="flex items-center gap-4">
    <div
      class="relative shrink-0 overflow-hidden rounded-2xl border flex items-center justify-center transition-all"
      :style="{
        width: `${size}px`,
        height: `${size}px`,
        borderColor: 'var(--tavern-border)',
        background: 'var(--tavern-accent-soft)'
      }"
    >
      <img
        v-if="modelValue"
        :src="resolveMediaUrl(modelValue)"
        alt="avatar preview"
        class="w-full h-full object-cover"
      />
      <span
        v-else-if="fallbackText"
        class="text-2xl font-bold select-none"
        style="color: var(--tavern-accent-bright)"
      >
        {{ fallbackText.slice(0, 1).toUpperCase() }}
      </span>
      <el-icon v-else :size="30" style="color: var(--tavern-accent-bright)">
        <User />
      </el-icon>
    </div>

    <div class="flex flex-col gap-2">
      <div class="flex flex-wrap items-center gap-2">
        <el-button
          size="small"
          type="primary"
          :loading="uploading"
          :icon="UploadFilled"
          @click="triggerSelect"
        >
          {{ uploading ? '上传中...' : label }}
        </el-button>
        <el-button
          v-if="modelValue"
          size="small"
          plain
          :icon="Delete"
          @click="clearAvatar"
        >
          移除
        </el-button>
      </div>
      <p class="text-xs m-0" style="color: var(--tavern-text-muted)">
        支持 PNG / JPG / WEBP / GIF，单张不超过 5MB
      </p>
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
