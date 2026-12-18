import { http, unwrap } from './http'
import type { ApiResponse } from '@/types/api'
import type {
  WorkshopCommitRequest,
  WorkshopCommitResponse,
  WorkshopDraftResponse,
  WorkshopGenerateRequest,
  WorkshopPolishRequest,
  WorkshopPolishResponse
} from '@/types/workshop'

const WORKSHOP_GENERATE_TIMEOUT_MS = 120000
const WORKSHOP_POLISH_TIMEOUT_MS = 90000

export function generateWorkshopDraftApi(
  payload: WorkshopGenerateRequest
): Promise<WorkshopDraftResponse> {
  return unwrap(
    http.post<ApiResponse<WorkshopDraftResponse>>('/workshop/generate', payload, {
      timeout: WORKSHOP_GENERATE_TIMEOUT_MS
    })
  )
}

export function polishWorkshopFieldApi(
  payload: WorkshopPolishRequest
): Promise<WorkshopPolishResponse> {
  return unwrap(
    http.post<ApiResponse<WorkshopPolishResponse>>('/workshop/polish', payload, {
      timeout: WORKSHOP_POLISH_TIMEOUT_MS
    })
  )
}

export function commitWorkshopDraftApi(
  payload: WorkshopCommitRequest
): Promise<WorkshopCommitResponse> {
  return unwrap(http.post<ApiResponse<WorkshopCommitResponse>>('/workshop/commit', payload))
}
