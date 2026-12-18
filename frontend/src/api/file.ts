import { http, unwrap } from './http'
import type { ApiResponse, FileUploadResult } from '@/types/api'

export function uploadImageApi(file: File, category: 'avatars' | 'sprites' | 'cards' = 'avatars'): Promise<FileUploadResult> {
  const formData = new FormData()
  formData.append('file', file)
  formData.append('category', category)
  return unwrap(
    http.post<ApiResponse<FileUploadResult>>('/files/upload', formData, {
      headers: { 'Content-Type': 'multipart/form-data' }
    })
  )
}
