import type { Persona } from './api'
import type { CharacterCardResponse } from './character'
import type { ModelConfigResponse } from './model'

export type ChatMessageRole = 'SYSTEM' | 'USER' | 'ASSISTANT'
export type ChatMessageStatus = 'COMPLETED' | 'INTERRUPTED' | 'ERROR'

export interface SessionWorldbookBindings {
  mountedWorldbookIds: number[]
  entryOverrides: Record<string, boolean>
}

export interface SessionWorldbookEntry {
  id: number
  worldbookId: number
  title: string
  triggerMode: 'CONSTANT' | 'KEYWORD' | string
  keywords: string[]
  content: string
  priority: number
  defaultEnabled: boolean
  effectiveEnabled: boolean
  overridden: boolean
}

export interface SessionWorldbook {
  id: number
  title: string
  description: string | null
  tags: string[]
  isCharacterDefault: boolean
  entryCount: number
  enabledEntryCount: number
  entries: SessionWorldbookEntry[]
}

export interface MatchedWorldbookEntryInfo {
  entryId: number
  worldbookId: number
  worldbookTitle: string
  entryTitle: string
  triggerMode: 'CONSTANT' | 'KEYWORD' | string
  priority: number
  matchedKeyword: string | null
}

export interface RpgStateSnapshot {
  enabled?: boolean
  mode?: string
  emotion?: string
  stats?: Record<string, number>
  statusTags?: string[]
  items?: string[]
  unlockedRuleIds?: string[]
}

export interface ChatMessageNode {
  id: number
  sessionId: number
  parentId: number | null
  role: ChatMessageRole
  content: string
  status: ChatMessageStatus
  branchLabel: string | null
  summary: string | null
  modelName: string | null
  rpgStateSnapshot: RpgStateSnapshot | null
  rpgStateDelta: Record<string, unknown> | null
  siblingOrder: number
  createdAt: string
}

export interface ChatSessionSummary {
  id: number
  title: string
  characterCardId: number
  characterName: string
  characterAvatarUrl: string | null
  userPersonaId: number | null
  userPersonaName: string | null
  modelConfigId: number | null
  modelConfigName: string | null
  modelName: string | null
  isBuiltinMock: boolean
  currentNodeId: number | null
  lastMessagePreview: string
  lastMessageStatus: ChatMessageStatus
  messageCount: number
  mountedWorldbookCount: number
  createdAt: string
  updatedAt: string
}

export interface ChatContextBudgetInfo {
  maxContextTokens: number
  reservedOutputTokens: number
  keywordScanDepth: number
}

export interface ChatSessionDetail {
  session: ChatSessionSummary
  worldbookBindings: SessionWorldbookBindings
  character: CharacterCardResponse | null
  persona: Persona | null
  model: ModelConfigResponse | null
  mountedWorldbooks: SessionWorldbook[]
  messages: ChatMessageNode[]
  activeRpgState: RpgStateSnapshot | null
  contextBudget: ChatContextBudgetInfo
}

export interface CreateChatSessionPayload {
  characterCardId: number
  userPersonaId?: number | null
  useDefaultPersona?: boolean
  modelConfigId?: number | null
  title?: string
  mountedWorldbookIds?: number[]
}

export interface UpdateChatSessionPayload {
  title?: string
  modelConfigId?: number
  userPersonaId?: number
  clearUserPersona?: boolean
}

export interface UpdateSessionWorldbooksPayload {
  mountedWorldbookIds?: number[]
  entryOverrides?: Record<number, boolean>
}

export interface SendChatMessagePayload {
  content: string
  streamId?: string
  contextTokenBudget?: number
}

export interface ChatStreamStartEvent {
  streamId: string
  sessionId: number
  userNode: ChatMessageNode
  modelName: string | null
  matchedWorldbookEntries: MatchedWorldbookEntryInfo[]
  trimmedHistoryCount: number
  estimatedPromptTokens: number
  effectivePromptBudget: number
}

export interface ChatStreamDoneEvent {
  streamId: string
  sessionId: number
  status: ChatMessageStatus
  userNode: ChatMessageNode
  assistantNode: ChatMessageNode | null
  matchedWorldbookEntries: MatchedWorldbookEntryInfo[]
  trimmedHistoryCount: number
  estimatedPromptTokens: number
  effectivePromptBudget: number
}

export interface StopChatStreamResponse {
  stopped: boolean
  streamId: string | null
  status: string
  assistantNode: ChatMessageNode | null
}
