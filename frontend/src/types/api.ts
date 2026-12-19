export interface ApiResponse<T> {
  code: number
  errorCode?: string | null
  message: string
  data: T
}

export interface UserProfile {
  id: number
  username: string
  nickname: string
  avatarUrl: string | null
  createdAt: string
}

export interface AuthPayload {
  token: string
  user: UserProfile
}

export interface RegisterInput {
  username: string
  password: string
  nickname?: string
}

export interface LoginInput {
  username: string
  password: string
}

export interface UpdateProfileInput {
  nickname: string
  avatarUrl: string | null
}

export interface Persona {
  id: number
  userId: number
  name: string
  description: string | null
  avatarUrl: string | null
  isDefault: boolean
  createdAt: string
  updatedAt: string
}

export interface PersonaInput {
  name: string
  description?: string | null
  avatarUrl?: string | null
  isDefault?: boolean
}

export interface FileUploadResult {
  url: string
  originalFilename: string
  size: number
  contentType: string
}
