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
    color: '#e4be74',
    bgSoft: 'rgba(228, 190, 116, 0.14)',
    borderColor: 'rgba(228, 190, 116, 0.36)',
    ambientGlow: 'radial-gradient(ellipse at 50% 0%, rgba(228, 190, 116, 0.20) 0%, transparent 72%)',
    backdropGradient:
      'radial-gradient(circle at 50% 25%, rgba(228, 190, 116, 0.18), var(--tavern-bg-inspector))'
  },
  {
    key: 'happy',
    label: '开心',
    color: '#f0c45d',
    bgSoft: 'rgba(240, 196, 93, 0.16)',
    borderColor: 'rgba(240, 196, 93, 0.44)',
    ambientGlow: 'radial-gradient(ellipse at 50% 0%, rgba(240, 196, 93, 0.26) 0%, transparent 72%)',
    backdropGradient:
      'radial-gradient(circle at 50% 25%, rgba(240, 196, 93, 0.22), var(--tavern-bg-inspector))'
  },
  {
    key: 'shy',
    label: '害羞',
    color: '#e879a9',
    bgSoft: 'rgba(232, 121, 169, 0.16)',
    borderColor: 'rgba(232, 121, 169, 0.44)',
    ambientGlow: 'radial-gradient(ellipse at 50% 0%, rgba(232, 121, 169, 0.26) 0%, transparent 72%)',
    backdropGradient:
      'radial-gradient(circle at 50% 25%, rgba(232, 121, 169, 0.20), var(--tavern-bg-inspector))'
  },
  {
    key: 'angry',
    label: '愤怒',
    color: '#e85d5a',
    bgSoft: 'rgba(232, 93, 90, 0.16)',
    borderColor: 'rgba(232, 93, 90, 0.44)',
    ambientGlow: 'radial-gradient(ellipse at 50% 0%, rgba(232, 93, 90, 0.26) 0%, transparent 72%)',
    backdropGradient:
      'radial-gradient(circle at 50% 25%, rgba(232, 93, 90, 0.22), var(--tavern-bg-inspector))'
  },
  {
    key: 'sad',
    label: '悲伤',
    color: '#6ca8e8',
    bgSoft: 'rgba(108, 168, 232, 0.16)',
    borderColor: 'rgba(108, 168, 232, 0.44)',
    ambientGlow: 'radial-gradient(ellipse at 50% 0%, rgba(108, 168, 232, 0.24) 0%, transparent 72%)',
    backdropGradient:
      'radial-gradient(circle at 50% 25%, rgba(108, 168, 232, 0.20), var(--tavern-bg-inspector))'
  },
  {
    key: 'surprised',
    label: '惊讶',
    color: '#b584e8',
    bgSoft: 'rgba(181, 132, 232, 0.16)',
    borderColor: 'rgba(181, 132, 232, 0.44)',
    ambientGlow: 'radial-gradient(ellipse at 50% 0%, rgba(181, 132, 232, 0.24) 0%, transparent 72%)',
    backdropGradient:
      'radial-gradient(circle at 50% 25%, rgba(181, 132, 232, 0.20), var(--tavern-bg-inspector))'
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
    color: '#48c78e',
    bgSoft: 'rgba(72, 199, 142, 0.14)',
    borderColor: 'rgba(72, 199, 142, 0.40)',
    ambientGlow: 'radial-gradient(ellipse at 50% 0%, rgba(72, 199, 142, 0.22) 0%, transparent 72%)',
    backdropGradient:
      'radial-gradient(circle at 50% 25%, rgba(72, 199, 142, 0.18), var(--tavern-bg-inspector))'
  }
}

export function resolveCharacterPortraitUrl(
  character: CharacterCardResponse | null | undefined,
  fallbackAvatarUrl: string | null | undefined
): string | null {
  return character?.avatarUrl || fallbackAvatarUrl || null
}
