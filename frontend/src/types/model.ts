export interface SamplingParams {
  temperature: number
  topP: number
  maxTokens: number
  frequencyPenalty: number
  presencePenalty: number
}

export const DEFAULT_SAMPLING_PARAMS: SamplingParams = {
  temperature: 0.7,
  topP: 0.9,
  maxTokens: 2048,
  frequencyPenalty: 0.0,
  presencePenalty: 0.0
}

export interface ModelConfigResponse {
  id: number
  userId: number
  name: string
  baseUrl: string
  apiKeyMasked: string | null
  hasApiKey: boolean
  modelName: string
  samplingParams: SamplingParams
  isBuiltinMock: boolean
  isDefault: boolean
  createdAt: string
  updatedAt: string
}

export interface CreateModelConfigRequest {
  name: string
  baseUrl: string
  apiKey: string
  modelName: string
  samplingParams?: Partial<SamplingParams>
  isDefault?: boolean
}

export interface UpdateModelConfigRequest {
  name: string
  baseUrl: string
  apiKey?: string
  modelName: string
  samplingParams?: Partial<SamplingParams>
  isDefault?: boolean
}

export type ModelConnectivityErrorType =
  | 'NONE'
  | 'DEMO_MOCK'
  | 'AUTH_ERROR'
  | 'UPSTREAM_ERROR'
  | 'TIMEOUT'
  | 'NETWORK_ERROR'
  | 'INVALID_URL'

export interface ModelConnectivityResponse {
  success: boolean
  elapsedMs: number
  httpStatus: number | null
  errorType: ModelConnectivityErrorType | string
  message: string
}

export interface LlmChatMessage {
  role: 'system' | 'user' | 'assistant'
  content: string
}

export interface GatewayStreamRequest {
  modelConfigId?: number | null
  messages: LlmChatMessage[]
  characterName?: string
  rpgSchema?: Record<string, unknown> | null
  rpgState?: Record<string, unknown> | null
}

export interface RpgTurnDelta {
  statChanges?: Record<string, number>
  addTags?: string[]
  removeTags?: string[]
  addItems?: string[]
  removeItems?: string[]
  emotion?: string | null
  triggeredMilestones?: Array<Record<string, unknown>>
}

export interface GatewayRpgStatePayload {
  rpgDelta: RpgTurnDelta | Record<string, unknown> | null
  rawBlock: string | null
}

export interface GatewayWorkshopRequest {
  modelConfigId?: number | null
  prompt: string
  tags?: string[]
  styleHint?: string
}
