import { http, unwrap } from './http'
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
