import type { CharacterCardResponse } from '@/types/character'

export interface EmotionVisualMeta {
  key: string
  label: string
  color: string
  bgSoft: string
  borderColor: string
  auraShadow: string
  backdropGradient: string
}

export const STANDARD_EMOTION_LIST: EmotionVisualMeta[] = [
  {
    key: 'neutral',
    label: '平静',
    color: '#f2be66',
    bgSoft: 'rgba(217, 155, 56, 0.16)',
    borderColor: 'rgba(217, 155, 56, 0.42)',
    auraShadow: '0 0 0 1px rgba(217, 155, 56, 0.28), 0 8px 24px rgba(217, 155, 56, 0.16)',
    backdropGradient: 'radial-gradient(circle at 50% 35%, rgba(217, 155, 56, 0.24), rgba(16, 13, 20, 0.92))'
  },
  {
    key: 'happy',
    label: '开心',
    color: '#fbbf24',
    bgSoft: 'rgba(251, 191, 36, 0.2)',
    borderColor: 'rgba(251, 191, 36, 0.6)',
    auraShadow: '0 0 0 1px rgba(251, 191, 36, 0.48), 0 0 28px rgba(251, 191, 36, 0.28)',
    backdropGradient: 'radial-gradient(circle at 50% 30%, rgba(251, 191, 36, 0.34), rgba(20, 15, 22, 0.92))'
  },
  {
    key: 'shy',
    label: '害羞',
    color: '#f472b6',
    bgSoft: 'rgba(244, 114, 182, 0.2)',
    borderColor: 'rgba(244, 114, 182, 0.62)',
    auraShadow: '0 0 0 1px rgba(244, 114, 182, 0.48), 0 0 28px rgba(244, 114, 182, 0.28)',
    backdropGradient: 'radial-gradient(circle at 50% 30%, rgba(244, 114, 182, 0.34), rgba(22, 13, 24, 0.92))'
  },
  {
    key: 'angry',
    label: '愤怒',
    color: '#f87171',
    bgSoft: 'rgba(239, 68, 68, 0.2)',
    borderColor: 'rgba(239, 68, 68, 0.65)',
    auraShadow: '0 0 0 1px rgba(239, 68, 68, 0.52), 0 0 28px rgba(239, 68, 68, 0.3)',
    backdropGradient: 'radial-gradient(circle at 50% 30%, rgba(239, 68, 68, 0.34), rgba(22, 12, 16, 0.94))'
  },
  {
    key: 'sad',
    label: '悲伤',
    color: '#60a5fa',
    bgSoft: 'rgba(96, 165, 250, 0.2)',
    borderColor: 'rgba(96, 165, 250, 0.6)',
    auraShadow: '0 0 0 1px rgba(96, 165, 250, 0.45), 0 0 28px rgba(96, 165, 250, 0.26)',
    backdropGradient: 'radial-gradient(circle at 50% 30%, rgba(96, 165, 250, 0.3), rgba(13, 16, 26, 0.94))'
  },
  {
    key: 'surprised',
    label: '惊讶',
    color: '#c084fc',
    bgSoft: 'rgba(192, 132, 252, 0.2)',
    borderColor: 'rgba(192, 132, 252, 0.62)',
    auraShadow: '0 0 0 1px rgba(192, 132, 252, 0.48), 0 0 28px rgba(192, 132, 252, 0.28)',
    backdropGradient: 'radial-gradient(circle at 50% 30%, rgba(192, 132, 252, 0.32), rgba(18, 13, 28, 0.94))'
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
    color: '#34d399',
    bgSoft: 'rgba(52, 211, 153, 0.18)',
    borderColor: 'rgba(52, 211, 153, 0.55)',
    auraShadow: '0 0 0 1px rgba(52, 211, 153, 0.42), 0 0 24px rgba(52, 211, 153, 0.24)',
    backdropGradient: 'radial-gradient(circle at 50% 30%, rgba(52, 211, 153, 0.28), rgba(13, 20, 22, 0.92))'
  }
}

export function resolveEmotionPortrait(
  character: CharacterCardResponse | null | undefined,
  fallbackAvatarUrl: string | null | undefined,
  rawEmotion: string | null | undefined
): { url: string | null; isEmotionSprite: boolean; matchedKey: string | null } {
  const emotionKey = (rawEmotion || 'neutral').trim().toLowerCase()
  const sprites = character?.emotionSprites || {}

  for (const [k, url] of Object.entries(sprites)) {
    if (k.trim().toLowerCase() === emotionKey && url && url.trim()) {
      return { url: url.trim(), isEmotionSprite: true, matchedKey: k.trim().toLowerCase() }
    }
  }

  return {
    url: character?.avatarUrl || fallbackAvatarUrl || null,
    isEmotionSprite: false,
    matchedKey: null
  }
}
