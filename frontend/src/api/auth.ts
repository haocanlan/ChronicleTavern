import { http, unwrap } from './http'
import type { ApiResponse, AuthPayload, LoginInput, RegisterInput, UserProfile } from '@/types/api'

export function registerApi(payload: RegisterInput): Promise<AuthPayload> {
  return unwrap(http.post<ApiResponse<AuthPayload>>('/auth/register', payload))
}

export function loginApi(payload: LoginInput): Promise<AuthPayload> {
  return unwrap(http.post<ApiResponse<AuthPayload>>('/auth/login', payload))
}

export function fetchMeApi(): Promise<UserProfile> {
  return unwrap(http.get<ApiResponse<UserProfile>>('/auth/me'))
}
