export type WorldbookTriggerMode = 'CONSTANT' | 'KEYWORD'

export interface WorldbookRequest {
  title: string
  description?: string | null
  tags?: string[]
}

export interface WorldbookEntryRequest {
  title: string
  triggerMode: WorldbookTriggerMode
  keywords: string[]
  content: string
  priority: number
  enabled: boolean
}

export interface WorldbookEntryResponse {
  id: number
  worldbookId: number
  title: string
  triggerMode: WorldbookTriggerMode
  keywords: string[]
  content: string
  priority: number
  enabled: boolean
  createdAt: string
  updatedAt: string
}

export interface WorldbookResponse {
  id: number
  userId: number
  title: string
  description: string | null
  tags: string[]
  isPublic: boolean
  cloneCount: number
  sourceId: number | null
  entryCount: number
  enabledEntryCount: number
  constantEntryCount: number
  createdAt: string
  updatedAt: string
}

export interface WorldbookDetailResponse extends WorldbookResponse {
  entries: WorldbookEntryResponse[]
}
