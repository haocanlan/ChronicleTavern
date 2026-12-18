import { http, TOKEN_STORAGE_KEY, unwrap } from './http'
import type { ApiResponse } from '@/types/api'
import type {
  CharacterAvatarPreset,
  CharacterCardRequest,
  CharacterCardResponse,
  RpgTemplatePreset
} from '@/types/character'

export interface ListCharactersQuery {
  keyword?: string
  tag?: string
}

export function listCharactersApi(query?: ListCharactersQuery): Promise<CharacterCardResponse[]> {
  const params: Record<string, string> = {}
  if (query?.keyword?.trim()) {
    params.keyword = query.keyword.trim()
  }
  if (query?.tag?.trim()) {
    params.tag = query.tag.trim()
  }
  return unwrap(http.get<ApiResponse<CharacterCardResponse[]>>('/characters', { params }))
}

export function getCharacterApi(id: number): Promise<CharacterCardResponse> {
  return unwrap(http.get<ApiResponse<CharacterCardResponse>>(`/characters/${id}`))
}

export function createCharacterApi(payload: CharacterCardRequest): Promise<CharacterCardResponse> {
  return unwrap(http.post<ApiResponse<CharacterCardResponse>>('/characters', payload))
}

export function updateCharacterApi(id: number, payload: CharacterCardRequest): Promise<CharacterCardResponse> {
  return unwrap(http.put<ApiResponse<CharacterCardResponse>>(`/characters/${id}`, payload))
}

export function deleteCharacterApi(id: number): Promise<void> {
  return unwrap(http.delete<ApiResponse<void>>(`/characters/${id}`))
}

export function getRpgTemplatesApi(): Promise<RpgTemplatePreset[]> {
  return unwrap(http.get<ApiResponse<RpgTemplatePreset[]>>('/characters/rpg-templates'))
}

export function getAvatarPresetsApi(): Promise<CharacterAvatarPreset[]> {
  return unwrap(http.get<ApiResponse<CharacterAvatarPreset[]>>('/characters/presets'))
}

export function importCharacterFileApi(file: File): Promise<CharacterCardResponse> {
  const formData = new FormData()
  formData.append('file', file)
  return unwrap(
    http.post<ApiResponse<CharacterCardResponse>>('/characters/import/file', formData, {
      headers: { 'Content-Type': 'multipart/form-data' }
    })
  )
}

export function importCharacterJsonApi(payload: unknown): Promise<CharacterCardResponse> {
  return unwrap(http.post<ApiResponse<CharacterCardResponse>>('/characters/import/json', payload))
}

async function parseBlobErrorMessage(blob: Blob, status: number): Promise<string> {
  try {
    const raw = (await blob.text()).trim()
    if (raw) {
      try {
        const parsed = JSON.parse(raw) as { message?: string; error?: string }
        if (parsed.message) {
          return parsed.message
        }
        if (parsed.error) {
          return parsed.error
        }
      } catch {
        return raw.slice(0, 200)
      }
    }
  } catch {
    // Ignore text decoding errors and fall back to status text
  }
  return `导出失败（HTTP ${status}）`
}

function extractFilenameFromHeader(disposition: string | null, fallbackName: string): string {
  if (disposition) {
    const utf8Match = disposition.match(/filename\*\s*=\s*UTF-8''([^;]+)/i)
    if (utf8Match?.[1]) {
      try {
        return decodeURIComponent(utf8Match[1].trim().replace(/^["']|["']$/g, ''))
      } catch {
        // Fall through to ascii filename
      }
    }
    const asciiMatch = disposition.match(/filename\s*=\s*"([^"]+)"|filename\s*=\s*([^;\s]+)/i)
    const rawName = asciiMatch?.[1] || asciiMatch?.[2]
    if (rawName) {
      return rawName.trim()
    }
  }
  return fallbackName
}

function triggerBlobDownload(blob: Blob, filename: string): void {
  const objectUrl = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = objectUrl
  link.download = filename
  link.style.display = 'none'
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
  setTimeout(() => URL.revokeObjectURL(objectUrl), 1000)
}

async function downloadAuthenticatedFile(
  endpoint: string,
  fallbackFilename: string
): Promise<void> {
  const token = localStorage.getItem(TOKEN_STORAGE_KEY)
  const headers: Record<string, string> = {}
  if (token) {
    headers.Authorization = `Bearer ${token}`
  }

  const response = await fetch(`/api${endpoint}`, {
    method: 'GET',
    headers
  })

  if (response.status === 401) {
    localStorage.removeItem(TOKEN_STORAGE_KEY)
    if (window.location.pathname !== '/login') {
      const redirect = encodeURIComponent(window.location.pathname + window.location.search)
      window.location.href = `/login?redirect=${redirect}`
    }
    throw new Error('登录状态已失效，请重新登录')
  }

  const blob = await response.blob()
  if (!response.ok) {
    const message = await parseBlobErrorMessage(blob, response.status)
    throw new Error(message)
  }

  const filename = extractFilenameFromHeader(
    response.headers.get('content-disposition'),
    fallbackFilename
  )
  triggerBlobDownload(blob, filename)
}

function sanitizeFallbackBase(name: string | undefined, id: number): string {
  const cleaned = (name || '')
    .trim()
    .replace(/[\\/:*?"<>|]+/g, '_')
    .slice(0, 64)
  return cleaned || `character-${id}`
}

export function exportCharacterJsonApi(id: number, characterName?: string): Promise<void> {
  const fallback = `${sanitizeFallbackBase(characterName, id)}.json`
  return downloadAuthenticatedFile(`/characters/${id}/export/json`, fallback)
}

export function exportCharacterPngApi(id: number, characterName?: string): Promise<void> {
  const fallback = `${sanitizeFallbackBase(characterName, id)}.png`
  return downloadAuthenticatedFile(`/characters/${id}/export/png`, fallback)
}
