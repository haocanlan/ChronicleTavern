import axios, { AxiosError } from 'axios'
import type { ApiResponse } from '@/types/api'

export const TOKEN_STORAGE_KEY = 'ct_auth_token'
export const MODEL_NOT_CONFIGURED_CODE = 'MODEL_NOT_CONFIGURED'

export class TavernApiError extends Error {
  readonly status?: number
  readonly errorCode?: string | null

  constructor(message: string, status?: number, errorCode?: string | null) {
    super(message)
    this.name = 'TavernApiError'
    this.status = status
    this.errorCode = errorCode ?? null
  }
}

export function isModelNotConfiguredError(err: unknown): boolean {
  if (!err || typeof err !== 'object') return false
  if ('errorCode' in err && (err as { errorCode?: unknown }).errorCode === MODEL_NOT_CONFIGURED_CODE) {
    return true
  }
  return false
}

export const http = axios.create({
  baseURL: '/api',
  timeout: 15000
})

http.interceptors.request.use((config) => {
  const token = localStorage.getItem(TOKEN_STORAGE_KEY)
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

http.interceptors.response.use(
  (response) => response,
  (error: AxiosError<ApiResponse<unknown>>) => {
    const status = error.response?.status
    const serverMessage = error.response?.data?.message
    const errorCode = error.response?.data?.errorCode ?? null
    if (status === 401 && !error.config?.url?.includes('/auth/login')) {
      localStorage.removeItem(TOKEN_STORAGE_KEY)
      if (window.location.pathname !== '/login') {
        const redirect = encodeURIComponent(window.location.pathname + window.location.search)
        window.location.href = `/login?redirect=${redirect}`
      }
    }
    if (error.code === 'ECONNABORTED' || error.message?.toLowerCase().includes('timeout')) {
      return Promise.reject(
        new TavernApiError(
          '请求超时，大模型生成耗时较长，请稍后重试或切换响应更快的模型',
          status,
          errorCode
        )
      )
    }
    return Promise.reject(
      new TavernApiError(serverMessage || error.message || '请求失败，请稍后重试', status, errorCode)
    )
  }
)

export function unwrap<T>(promise: Promise<{ data: ApiResponse<T> }>): Promise<T> {
  return promise.then((res) => res.data.data)
}

export function resolveMediaUrl(url: string | null | undefined): string {
  if (!url) return ''
  return url
}
