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
