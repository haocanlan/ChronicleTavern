import { http, unwrap } from './http'
import type { ApiResponse } from '@/types/api'
import type {
  GenerateWorldbookEntriesResponse,
  WorldbookDetailResponse,
  WorldbookEntryRequest,
  WorldbookEntryResponse,
  WorldbookRequest,
  WorldbookResponse,
  WorldbookTriggerMode
} from '@/types/worldbook'

export interface ListWorldbooksQuery {
  keyword?: string
  tag?: string
}

export interface ListWorldbookEntriesQuery {
  triggerMode?: WorldbookTriggerMode
  enabled?: boolean
  keyword?: string
}

export function listWorldbooksApi(query?: ListWorldbooksQuery): Promise<WorldbookResponse[]> {
  const params: Record<string, string> = {}
  if (query?.keyword?.trim()) {
    params.keyword = query.keyword.trim()
  }
  if (query?.tag?.trim()) {
    params.tag = query.tag.trim()
  }
  return unwrap(http.get<ApiResponse<WorldbookResponse[]>>('/worldbooks', { params }))
}

export function getWorldbookApi(id: number): Promise<WorldbookDetailResponse> {
  return unwrap(http.get<ApiResponse<WorldbookDetailResponse>>(`/worldbooks/${id}`))
}

export function createWorldbookApi(payload: WorldbookRequest): Promise<WorldbookDetailResponse> {
  return unwrap(http.post<ApiResponse<WorldbookDetailResponse>>('/worldbooks', payload))
}

export function updateWorldbookApi(id: number, payload: WorldbookRequest): Promise<WorldbookDetailResponse> {
  return unwrap(http.put<ApiResponse<WorldbookDetailResponse>>(`/worldbooks/${id}`, payload))
}

export function deleteWorldbookApi(id: number): Promise<void> {
  return unwrap(http.delete<ApiResponse<void>>(`/worldbooks/${id}`))
}

export function listWorldbookEntriesApi(
  worldbookId: number,
  query?: ListWorldbookEntriesQuery
): Promise<WorldbookEntryResponse[]> {
  const params: Record<string, string | boolean> = {}
  if (query?.triggerMode) {
    params.triggerMode = query.triggerMode
  }
  if (typeof query?.enabled === 'boolean') {
    params.enabled = query.enabled
  }
  if (query?.keyword?.trim()) {
    params.keyword = query.keyword.trim()
  }
  return unwrap(
    http.get<ApiResponse<WorldbookEntryResponse[]>>(`/worldbooks/${worldbookId}/entries`, { params })
  )
}

export function createWorldbookEntryApi(
  worldbookId: number,
  payload: WorldbookEntryRequest
): Promise<WorldbookEntryResponse> {
  return unwrap(
    http.post<ApiResponse<WorldbookEntryResponse>>(`/worldbooks/${worldbookId}/entries`, payload)
  )
}

export function generateWorldbookEntriesApi(
  worldbookId: number,
  prompt: string
): Promise<GenerateWorldbookEntriesResponse> {
  return unwrap(
    http.post<ApiResponse<GenerateWorldbookEntriesResponse>>(
      `/worldbooks/${worldbookId}/entries/generate`,
      { prompt }
    )
  )
}

export function updateWorldbookEntryApi(
  worldbookId: number,
  entryId: number,
  payload: WorldbookEntryRequest
): Promise<WorldbookEntryResponse> {
  return unwrap(
    http.put<ApiResponse<WorldbookEntryResponse>>(
      `/worldbooks/${worldbookId}/entries/${entryId}`,
      payload
    )
  )
}

export function toggleWorldbookEntryEnabledApi(
  worldbookId: number,
  entryId: number,
  enabled: boolean
): Promise<WorldbookEntryResponse> {
  return unwrap(
    http.patch<ApiResponse<WorldbookEntryResponse>>(
      `/worldbooks/${worldbookId}/entries/${entryId}/enabled`,
      { enabled }
    )
  )
}

export function deleteWorldbookEntryApi(worldbookId: number, entryId: number): Promise<void> {
  return unwrap(http.delete<ApiResponse<void>>(`/worldbooks/${worldbookId}/entries/${entryId}`))
}
