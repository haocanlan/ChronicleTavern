import { http, unwrap } from './http'
import type { ApiResponse } from '@/types/api'
import type {
  CreateModelConfigRequest,
  ModelConfigResponse,
  ModelConnectivityResponse,
  ModelProviderPreset,
  ProbeModelConfigRequest,
  UpdateModelConfigRequest
} from '@/types/model'

export function listModelPresetsApi(): Promise<ModelProviderPreset[]> {
  return unwrap(http.get<ApiResponse<ModelProviderPreset[]>>('/models/presets'))
}

export function listModelsApi(): Promise<ModelConfigResponse[]> {
  return unwrap(http.get<ApiResponse<ModelConfigResponse[]>>('/models'))
}

export function getModelApi(id: number): Promise<ModelConfigResponse> {
  return unwrap(http.get<ApiResponse<ModelConfigResponse>>(`/models/${id}`))
}

export function createModelApi(payload: CreateModelConfigRequest): Promise<ModelConfigResponse> {
  return unwrap(http.post<ApiResponse<ModelConfigResponse>>('/models', payload))
}

export function updateModelApi(
  id: number,
  payload: UpdateModelConfigRequest
): Promise<ModelConfigResponse> {
  return unwrap(http.put<ApiResponse<ModelConfigResponse>>(`/models/${id}`, payload))
}

export function setDefaultModelApi(id: number): Promise<ModelConfigResponse> {
  return unwrap(http.patch<ApiResponse<ModelConfigResponse>>(`/models/${id}/default`))
}

export function deleteModelApi(id: number): Promise<void> {
  return unwrap(http.delete<ApiResponse<void>>(`/models/${id}`))
}

export function testModelConnectivityApi(id: number): Promise<ModelConnectivityResponse> {
  return unwrap(http.post<ApiResponse<ModelConnectivityResponse>>(`/models/${id}/test`))
}

export function probeModelDraftApi(
  payload: ProbeModelConfigRequest
): Promise<ModelConnectivityResponse> {
  return unwrap(http.post<ApiResponse<ModelConnectivityResponse>>('/models/probe', payload))
}
