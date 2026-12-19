export interface RecommendedModelOption {
  modelName: string
  label: string
  tag: string
}

export interface ModelProviderPreset {
  providerKey: string
  displayName: string
  description: string
  baseUrl: string
  custom: boolean
  recommendedModels: RecommendedModelOption[]
}

export interface ModelConfigResponse {
  id: number
  userId: number
  providerKey: string
  providerLabel: string
  name: string
  baseUrl: string
  apiKeyMasked: string | null
  hasApiKey: boolean
  modelName: string
  isDefault: boolean
  createdAt: string
  updatedAt: string
}

export interface CreateModelConfigRequest {
  providerKey: string
  name?: string
  baseUrl?: string
  apiKey: string
  modelName: string
  isDefault?: boolean
}

export interface UpdateModelConfigRequest {
  providerKey?: string
  name?: string
  baseUrl?: string
  apiKey?: string
  modelName: string
  isDefault?: boolean
}

export interface ProbeModelConfigRequest {
  providerKey: string
  baseUrl?: string
  apiKey: string
  modelName: string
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
