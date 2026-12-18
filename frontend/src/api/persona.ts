import { http, unwrap } from './http'
import type { ApiResponse, Persona, PersonaInput } from '@/types/api'

export function listPersonasApi(): Promise<Persona[]> {
  return unwrap(http.get<ApiResponse<Persona[]>>('/personas'))
}

export function createPersonaApi(payload: PersonaInput): Promise<Persona> {
  return unwrap(http.post<ApiResponse<Persona>>('/personas', payload))
}

export function updatePersonaApi(id: number, payload: PersonaInput): Promise<Persona> {
  return unwrap(http.put<ApiResponse<Persona>>(`/personas/${id}`, payload))
}

export function setDefaultPersonaApi(id: number): Promise<Persona> {
  return unwrap(http.patch<ApiResponse<Persona>>(`/personas/${id}/default`))
}

export function deletePersonaApi(id: number): Promise<void> {
  return unwrap(http.delete<ApiResponse<void>>(`/personas/${id}`))
}
