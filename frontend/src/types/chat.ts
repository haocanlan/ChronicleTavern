import type { Persona } from './api'
import type { CharacterCardResponse } from './character'
import type { ModelConfigResponse } from './model'

export type ChatMessageRole = 'SYSTEM' | 'USER' | 'ASSISTANT'
export type ChatMessageStatus = 'COMPLETED' | 'INTERRUPTED' | 'ERROR'

export interface SessionWorldbookBindings {
  mountedWorldbookIds: number[]
}

export interface SessionWorldbookEntry {
  id: number
  worldbookId: number
  title: string
  triggerMode: 'CONSTANT' | 'KEYWORD' | string
  keywords: string[]
  content: string
  priority: number
  enabled: boolean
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
  unlockedRuleIds?: string[]
  activeRuleIds?: string[]
}

export interface RpgStatChange {
  key: string
  label: string
  before: number
  requestedDelta: number
  actualDelta: number
  after: number
  minValue: number
  maxValue: number
  clamped: boolean
}

export interface RpgUnlockedMilestone {
  ruleId: string
  name: string
  milestoneTitle: string
  triggerMode: 'ONCE' | 'DYNAMIC' | string
  hiddenPersonaInjection: string
}

export interface RpgStateDelta {
  applied: boolean
  degraded: boolean
  degradeReason: string | null
  source: 'LLM' | 'MANUAL' | 'FALLBACK' | 'INTERRUPTED' | string
  reason: string | null
  emotion: string | null
  previousEmotion: string | null
  statChanges: RpgStatChange[]
  newlyUnlockedMilestones: RpgUnlockedMilestone[]
  deactivatedRuleIds: string[]
  endingReached?: boolean
  endingTitle?: string | null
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
  rpgStateDelta: RpgStateDelta | null
  endingReached: boolean
  endingTitle: string | null
  siblingOrder: number
  siblingIndex: number
  siblingCount: number
  siblingIds: number[]
  childCount: number
  createdAt: string
}

export interface ChatTreeNode extends ChatMessageNode {
  depth: number
  onActivePath: boolean
  isCurrent: boolean
}

export interface ChatTreeEdge {
  id: string
  source: number
  target: number
  onActivePath: boolean
}

export interface ChatTreeResponse {
  sessionId: number
  sessionTitle: string
  rootNodeId: number | null
  currentNodeId: number | null
  totalNodes: number
  branchCount: number
  activePathNodeIds: number[]
  nodes: ChatTreeNode[]
  edges: ChatTreeEdge[]
}

export interface DeleteBranchPreview {
  nodeId: number
  parentId: number | null
  canDelete: boolean
  reason: string | null
  totalNodesToDelete: number
  userMessageCount: number
  assistantMessageCount: number
  turnCountToDelete: number
  affectsCurrentNode: boolean
  fallbackNodeId: number | null
}

export interface DeleteBranchResponse {
  deletedNodeId: number
  deletedNodeCount: number
  deletedTurnCount: number
  pointerRolledBack: boolean
  newCurrentNodeId: number | null
  sessionDetail: ChatSessionDetail
}

export interface StoryRecapPayload {
  targetNodeId?: number | null
}

export interface StoryRecapStatChange {
  key: string
  label: string
  initialValue: number
  finalValue: number
  delta: number
  minValue: number
  maxValue: number
}

export interface StoryRecapResponse {
  sessionId: number
  targetNodeId: number | null
  title: string
  endingStatus: 'ACHIEVED' | 'FAILED' | 'IN_PROGRESS' | string
  endingLabel: string
  endingReached: boolean
  endingTitle: string | null
  summary: string
  keyChoices: string[]
  epilogue: string
  turnCount: number
  finalEmotion: string | null
  statChanges: StoryRecapStatChange[]
  unlockedMilestones: string[]
  modelName: string | null
  copyText: string
}

export interface ChatSuggestionsPayload {
  targetNodeId?: number | null
}

export interface ChatSuggestionItem {
  tone: 'advance' | 'gentle' | 'twist' | string
  label: string
  text: string
}

export interface ChatSuggestionsResponse {
  sessionId: number
  anchorNodeId: number | null
  modelName: string | null
  suggestions: ChatSuggestionItem[]
}

export interface ChatSessionSummary {
  id: number
  title: string
  characterCardId: number
  characterName: string
  characterAvatarUrl: string | null
  userPersonaId: number | null
  userPersonaName: string | null
  modelConfigName: string | null
  modelName: string | null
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
  title?: string
  mountedWorldbookIds?: number[]
}

export interface UpdateChatSessionPayload {
  title?: string
  userPersonaId?: number
  clearUserPersona?: boolean
}

export interface UpdateSessionWorldbooksPayload {
  mountedWorldbookIds?: number[]
}

export interface SendChatMessagePayload {
  content: string
  streamId?: string
  contextTokenBudget?: number
  parentNodeId?: number | null
  branchLabel?: string | null
}

export interface RegenerateNodePayload {
  streamId?: string
  contextTokenBudget?: number
  branchLabel?: string | null
}

export interface EditForkNodePayload {
  content: string
  streamId?: string
  contextTokenBudget?: number
  branchLabel?: string | null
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
  activeRuleIds?: string[]
}

export interface ChatStreamStateEvent {
  streamId: string
  sessionId: number
  nodeId: number
  snapshot: RpgStateSnapshot
  delta: RpgStateDelta
  newlyUnlockedMilestones: RpgUnlockedMilestone[]
  activeMilestones: RpgUnlockedMilestone[]
  endingReached?: boolean
  endingTitle?: string | null
}

export interface ChatStreamDoneEvent {
  streamId: string
  sessionId: number
  status: ChatMessageStatus
  userNode: ChatMessageNode
  assistantNode: ChatMessageNode | null
  activeRpgState?: RpgStateSnapshot | null
  rpgStateDelta?: RpgStateDelta | null
  newlyUnlockedMilestones?: RpgUnlockedMilestone[]
  activeMilestones?: RpgUnlockedMilestone[]
  endingReached?: boolean
  endingTitle?: string | null
  matchedWorldbookEntries: MatchedWorldbookEntryInfo[]
  trimmedHistoryCount: number
  estimatedPromptTokens: number
  effectivePromptBudget: number
}

export interface UpdateRpgStatePayload {
  nodeId?: number | null
  stats?: Record<string, number>
  emotion?: string
  reason?: string
}

export interface UpdateRpgStateResponse {
  sessionId: number
  nodeId: number
  snapshot: RpgStateSnapshot
  delta: RpgStateDelta
  newlyUnlockedMilestones: RpgUnlockedMilestone[]
  activeMilestones: RpgUnlockedMilestone[]
  node: ChatMessageNode
  activeRpgState: RpgStateSnapshot
}

export interface StopChatStreamResponse {
  stopped: boolean
  streamId: string | null
  status: string
  assistantNode: ChatMessageNode | null
}
