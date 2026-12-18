import { http, unwrap } from './http'
import type { ApiResponse, UpdateProfileInput, UserProfile } from '@/types/api'

export function getMyProfileApi(): Promise<UserProfile> {
  return unwrap(http.get<ApiResponse<UserProfile>>('/users/me'))
}

export function updateMyProfileApi(payload: UpdateProfileInput): Promise<UserProfile> {
  return unwrap(http.put<ApiResponse<UserProfile>>('/users/me', payload))
}
