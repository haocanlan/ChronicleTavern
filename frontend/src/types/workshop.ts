import type { CharacterCardResponse, RpgSchemaConfig } from './character'
import type { WorldbookDetailResponse, WorldbookTriggerMode } from './worldbook'

export type WorkshopRpgTemplateKey = 'romance_sim' | 'trpg_adventure' | 'none'

export interface WorkshopGenerateRequest {
  idea: string
  tags?: string[]
  personalityKeywords?: string[]
  rpgTemplateKey?: WorkshopRpgTemplateKey
  styleHint?: string | null
}

export interface WorkshopCharacterDraft {
  name: string
  description: string | null
  personality: string | null
  scenario: string | null
  storyGoal: string | null
  firstMessage: string | null
  avatarUrl: string | null
  tags: string[]
  rpgSchema: RpgSchemaConfig
}

export interface WorkshopWorldbookEntryDraft {
  title: string
  triggerMode: WorldbookTriggerMode
  keywords: string[]
  content: string
  priority: number
  enabled: boolean
}

export interface WorkshopWorldbookDraft {
  title: string
  description: string | null
  tags: string[]
  entries: WorkshopWorldbookEntryDraft[]
}

export interface WorkshopDraftResponse {
  characterCard: WorkshopCharacterDraft
  worldbook: WorkshopWorldbookDraft
  usedModelConfigId: number
  usedModelName: string
  repaired: boolean
}

export interface WorkshopCommitRequest {
  characterCard: WorkshopCharacterDraft
  worldbook?: WorkshopWorldbookDraft | null
  createWorldbook: boolean
}

export interface WorkshopCommitResponse {
  characterCard: CharacterCardResponse
  worldbook: WorldbookDetailResponse | null
}
