import type { CharacterCardResponse } from '@/types/character'

export interface EmotionVisualMeta {
  key: string
  label: string
  color: string
  bgSoft: string
  borderColor: string
  ambientGlow: string
  backdropGradient: string
}

export const STANDARD_EMOTION_LIST: EmotionVisualMeta[] = [
  {
    key: 'neutral',
    label: '平静',
    color: '#e5b869',
    bgSoft: 'rgba(229, 184, 105, 0.14)',
    borderColor: 'rgba(229, 184, 105, 0.34)',
    ambientGlow: 'radial-gradient(ellipse at 50% 0%, rgba(229, 184, 105, 0.22) 0%, transparent 72%)',
    backdropGradient: 'radial-gradient(circle at 50% 25%, rgba(229, 184, 105, 0.18), rgba(14, 14, 16, 0.94))'
  },
  {
    key: 'happy',
    label: '开心',
    color: '#f5c451',
    bgSoft: 'rgba(245, 196, 81, 0.16)',
    borderColor: 'rgba(245, 196, 81, 0.44)',
    ambientGlow: 'radial-gradient(ellipse at 50% 0%, rgba(245, 196, 81, 0.28) 0%, transparent 72%)',
    backdropGradient: 'radial-gradient(circle at 50% 25%, rgba(245, 196, 81, 0.24), rgba(16, 15, 18, 0.94))'
  },
  {
    key: 'shy',
    label: '害羞',
    color: '#f472b6',
    bgSoft: 'rgba(244, 114, 182, 0.16)',
    borderColor: 'rgba(244, 114, 182, 0.44)',
    ambientGlow: 'radial-gradient(ellipse at 50% 0%, rgba(244, 114, 182, 0.28) 0%, transparent 72%)',
    backdropGradient: 'radial-gradient(circle at 50% 25%, rgba(244, 114, 182, 0.24), rgba(18, 14, 18, 0.94))'
  },
  {
    key: 'angry',
    label: '愤怒',
    color: '#ff453a',
    bgSoft: 'rgba(255, 69, 58, 0.16)',
    borderColor: 'rgba(255, 69, 58, 0.44)',
    ambientGlow: 'radial-gradient(ellipse at 50% 0%, rgba(255, 69, 58, 0.28) 0%, transparent 72%)',
    backdropGradient: 'radial-gradient(circle at 50% 25%, rgba(255, 69, 58, 0.24), rgba(18, 13, 14, 0.94))'
  },
  {
    key: 'sad',
    label: '悲伤',
    color: '#64a8ff',
    bgSoft: 'rgba(100, 168, 255, 0.16)',
    borderColor: 'rgba(100, 168, 255, 0.44)',
    ambientGlow: 'radial-gradient(ellipse at 50% 0%, rgba(100, 168, 255, 0.26) 0%, transparent 72%)',
    backdropGradient: 'radial-gradient(circle at 50% 25%, rgba(100, 168, 255, 0.22), rgba(13, 15, 20, 0.94))'
  },
  {
    key: 'surprised',
    label: '惊讶',
    color: '#bf7af0',
    bgSoft: 'rgba(191, 122, 240, 0.16)',
    borderColor: 'rgba(191, 122, 240, 0.44)',
    ambientGlow: 'radial-gradient(ellipse at 50% 0%, rgba(191, 122, 240, 0.26) 0%, transparent 72%)',
    backdropGradient: 'radial-gradient(circle at 50% 25%, rgba(191, 122, 240, 0.22), rgba(16, 14, 20, 0.94))'
  }
]

const EMOTION_MAP = new Map<string, EmotionVisualMeta>(
  STANDARD_EMOTION_LIST.map((item) => [item.key, item])
)

export function getEmotionMeta(rawEmotion: string | null | undefined): EmotionVisualMeta {
  const key = (rawEmotion || 'neutral').trim().toLowerCase()
  const known = EMOTION_MAP.get(key)
  if (known) {
    return known
  }
  return {
    key: key || 'neutral',
    label: key || '平静',
    color: '#30d158',
    bgSoft: 'rgba(48, 209, 88, 0.14)',
    borderColor: 'rgba(48, 209, 88, 0.4)',
    ambientGlow: 'radial-gradient(ellipse at 50% 0%, rgba(48, 209, 88, 0.22) 0%, transparent 72%)',
    backdropGradient: 'radial-gradient(circle at 50% 25%, rgba(48, 209, 88, 0.18), rgba(13, 17, 16, 0.94))'
  }
}

export function resolveCharacterPortraitUrl(
  character: CharacterCardResponse | null | undefined,
  fallbackAvatarUrl: string | null | undefined
): string | null {
  return character?.avatarUrl || fallbackAvatarUrl || null
}
