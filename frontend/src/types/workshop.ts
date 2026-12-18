import type { CharacterCardResponse, RpgSchemaConfig } from './character'
import type { WorldbookDetailResponse, WorldbookTriggerMode } from './worldbook'

export type WorkshopRpgTemplateKey = 'romance_sim' | 'trpg_adventure' | 'custom' | 'none'

export interface WorkshopGenerateRequest {
  modelConfigId?: number | null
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
  firstMessage: string | null
  exampleDialogue: string | null
  systemPrompt: string | null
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
  isBuiltinMock: boolean
  repaired: boolean
}

export interface WorkshopPolishContext {
  idea?: string | null
  tags?: string[]
  personalityKeywords?: string[]
  styleHint?: string | null
  characterName?: string | null
  characterDescription?: string | null
  characterPersonality?: string | null
  characterScenario?: string | null
  worldbookTitle?: string | null
  entryTitle?: string | null
  entryKeywords?: string[]
}

export interface WorkshopPolishRequest {
  modelConfigId?: number | null
  fieldPath: string
  fieldLabel?: string | null
  currentValue: string
  instruction?: string | null
  context?: WorkshopPolishContext | null
}

export interface WorkshopPolishResponse {
  fieldPath: string
  originalValue: string
  polishedValue: string
  usedModelConfigId: number
  usedModelName: string
  isBuiltinMock: boolean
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
