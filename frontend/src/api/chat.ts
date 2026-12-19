import { http, TavernApiError, TOKEN_STORAGE_KEY, unwrap } from './http'
import type { ApiResponse } from '@/types/api'
import type {
  ChatMessageNode,
  ChatSessionDetail,
  ChatSessionSummary,
  ChatStreamDoneEvent,
  ChatStreamStartEvent,
  ChatStreamStateEvent,
  ChatTreeResponse,
  CreateChatSessionPayload,
  DeleteBranchPreview,
  DeleteBranchResponse,
  EditForkNodePayload,
  ExportMarkdownPayload,
  ExportMarkdownResponse,
  RegenerateNodePayload,
  SendChatMessagePayload,
  StopChatStreamResponse,
  UpdateChatSessionPayload,
  UpdateRpgStatePayload,
  UpdateRpgStateResponse,
  UpdateSessionWorldbooksPayload
} from '@/types/chat'

export function listChatSessionsApi(): Promise<ChatSessionSummary[]> {
  return unwrap(http.get<ApiResponse<ChatSessionSummary[]>>('/chat/sessions'))
}

export function createChatSessionApi(payload: CreateChatSessionPayload): Promise<ChatSessionDetail> {
  return unwrap(http.post<ApiResponse<ChatSessionDetail>>('/chat/sessions', payload))
}

export function getChatSessionApi(sessionId: number): Promise<ChatSessionDetail> {
  return unwrap(http.get<ApiResponse<ChatSessionDetail>>(`/chat/sessions/${sessionId}`))
}

export function updateChatSessionApi(
  sessionId: number,
  payload: UpdateChatSessionPayload
): Promise<ChatSessionDetail> {
  return unwrap(http.patch<ApiResponse<ChatSessionDetail>>(`/chat/sessions/${sessionId}`, payload))
}

export function deleteChatSessionApi(sessionId: number): Promise<void> {
  return unwrap(http.delete<ApiResponse<void>>(`/chat/sessions/${sessionId}`))
}

export function updateSessionWorldbooksApi(
  sessionId: number,
  payload: UpdateSessionWorldbooksPayload
): Promise<ChatSessionDetail> {
  return unwrap(
    http.put<ApiResponse<ChatSessionDetail>>(`/chat/sessions/${sessionId}/worldbooks`, payload)
  )
}

export function toggleSessionWorldbookEntryApi(
  sessionId: number,
  entryId: number,
  enabled: boolean
): Promise<ChatSessionDetail> {
  return unwrap(
    http.patch<ApiResponse<ChatSessionDetail>>(
      `/chat/sessions/${sessionId}/worldbooks/entries/${entryId}`,
      { enabled }
    )
  )
}

export function stopChatStreamApi(
  sessionId: number,
  streamId?: string | null
): Promise<StopChatStreamResponse> {
  return unwrap(
    http.post<ApiResponse<StopChatStreamResponse>>(
      `/chat/sessions/${sessionId}/stop`,
      streamId ? { streamId } : {}
    )
  )
}

export function updateSessionRpgStateApi(
  sessionId: number,
  payload: UpdateRpgStatePayload
): Promise<UpdateRpgStateResponse> {
  return unwrap(
    http.patch<ApiResponse<UpdateRpgStateResponse>>(
      `/chat/sessions/${sessionId}/rpg-state`,
      payload
    )
  )
}

export function getChatTreeApi(sessionId: number): Promise<ChatTreeResponse> {
  return unwrap(http.get<ApiResponse<ChatTreeResponse>>(`/chat/sessions/${sessionId}/tree`))
}

export function checkoutChatNodeApi(
  sessionId: number,
  nodeId: number,
  followToLeaf = false
): Promise<ChatSessionDetail> {
  return unwrap(
    http.post<ApiResponse<ChatSessionDetail>>(
      `/chat/sessions/${sessionId}/nodes/${nodeId}/checkout`,
      { followToLeaf }
    )
  )
}

export function updateChatNodeLabelApi(
  sessionId: number,
  nodeId: number,
  branchLabel: string | null
): Promise<ChatMessageNode> {
  return unwrap(
    http.patch<ApiResponse<ChatMessageNode>>(`/chat/sessions/${sessionId}/nodes/${nodeId}`, {
      branchLabel: branchLabel ?? ''
    })
  )
}

export function previewDeleteBranchApi(
  sessionId: number,
  nodeId: number
): Promise<DeleteBranchPreview> {
  return unwrap(
    http.get<ApiResponse<DeleteBranchPreview>>(
      `/chat/sessions/${sessionId}/nodes/${nodeId}/delete-preview`
    )
  )
}

export function deleteBranchApi(
  sessionId: number,
  nodeId: number
): Promise<DeleteBranchResponse> {
  return unwrap(
    http.delete<ApiResponse<DeleteBranchResponse>>(`/chat/sessions/${sessionId}/nodes/${nodeId}`)
  )
}

export function editForkAssistantNodeApi(
  sessionId: number,
  nodeId: number,
  payload: EditForkNodePayload
): Promise<ChatSessionDetail> {
  return unwrap(
    http.post<ApiResponse<ChatSessionDetail>>(
      `/chat/sessions/${sessionId}/nodes/${nodeId}/edit-fork`,
      payload
    )
  )
}

export function previewExportMarkdownApi(
  sessionId: number,
  payload: ExportMarkdownPayload
): Promise<ExportMarkdownResponse> {
  return unwrap(
    http.post<ApiResponse<ExportMarkdownResponse>>(
      `/chat/sessions/${sessionId}/export/markdown/preview`,
      payload
    )
  )
}

function parseFilenameFromContentDisposition(header: string | null, fallback: string): string {
  if (!header) return fallback
  const utf8Match = header.match(/filename\*=UTF-8''([^;]+)/i)
  if (utf8Match?.[1]) {
    try {
      return decodeURIComponent(utf8Match[1].trim())
    } catch {
      return fallback
    }
  }
  const basicMatch = header.match(/filename="([^"]+)"/i)
  if (basicMatch?.[1]) {
    return basicMatch[1].trim()
  }
  return fallback
}

export async function downloadExportMarkdownApi(
  sessionId: number,
  payload: ExportMarkdownPayload,
  fallbackFilename = 'chronicle-story.md'
): Promise<string> {
  const token = localStorage.getItem(TOKEN_STORAGE_KEY)
  const headers: Record<string, string> = {
    'Content-Type': 'application/json',
    Accept: 'text/markdown'
  }
  if (token) {
    headers.Authorization = `Bearer ${token}`
  }

  const response = await fetch(`/api/chat/sessions/${sessionId}/export/markdown`, {
    method: 'POST',
    headers,
    body: JSON.stringify(payload)
  })

  if (!response.ok) {
    let message = `导出 Markdown 战报失败（HTTP ${response.status}）`
    let errorCode: string | null = null
    try {
      const errBody = (await response.json()) as Partial<ApiResponse<unknown>>
      if (errBody?.message) {
        message = errBody.message
      }
      if (errBody?.errorCode) {
        errorCode = errBody.errorCode
      }
    } catch {
      // ignore non-JSON body
    }
    throw new TavernApiError(message, response.status, errorCode)
  }

  const blob = await response.blob()
  const filename = parseFilenameFromContentDisposition(
    response.headers.get('content-disposition'),
    fallbackFilename
  )
  const url = URL.createObjectURL(blob)
  const anchor = document.createElement('a')
  anchor.href = url
  anchor.download = filename
  document.body.appendChild(anchor)
  anchor.click()
  anchor.remove()
  setTimeout(() => URL.revokeObjectURL(url), 1000)
  return filename
}

export interface StreamChatMessageCallbacks {
  onStart?: (payload: ChatStreamStartEvent) => void
  onToken?: (content: string) => void
  onState?: (payload: ChatStreamStateEvent) => void
  onDone?: (payload: ChatStreamDoneEvent) => void
  onError?: (message: string, assistantNode?: ChatMessageNode | null) => void
}

function tryParseJson<T>(raw: string): T | null {
  try {
    return JSON.parse(raw) as T
  } catch {
    return null
  }
}

async function consumeChatSseStream(
  url: string,
  payload: unknown,
  callbacks: StreamChatMessageCallbacks,
  signal?: AbortSignal
): Promise<void> {
  const token = localStorage.getItem(TOKEN_STORAGE_KEY)
  const headers: Record<string, string> = {
    'Content-Type': 'application/json',
    Accept: 'text/event-stream'
  }
  if (token) {
    headers.Authorization = `Bearer ${token}`
  }

  const response = await fetch(url, {
    method: 'POST',
    headers,
    body: JSON.stringify(payload ?? {}),
    signal
  })

  if (!response.ok) {
    let message = `请求失败（HTTP ${response.status}）`
    let errorCode: string | null = null
    try {
      const errBody = (await response.json()) as Partial<ApiResponse<unknown>>
      if (errBody?.message) {
        message = errBody.message
      }
      if (errBody?.errorCode) {
        errorCode = errBody.errorCode
      }
    } catch {
      // ignore non-JSON body
    }
    if (response.status === 401) {
      localStorage.removeItem(TOKEN_STORAGE_KEY)
      if (window.location.pathname !== '/login') {
        const redirect = encodeURIComponent(window.location.pathname + window.location.search)
        window.location.href = `/login?redirect=${redirect}`
      }
    }
    throw new TavernApiError(message, response.status, errorCode)
  }

  if (!response.body) {
    throw new Error('浏览器未返回可读的 SSE 流响应')
  }

  const reader = response.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''
  let terminated = false

  const processBlock = (rawBlock: string) => {
    const lines = rawBlock.split(/\r?\n/)
    let eventName = 'message'
    const dataLines: string[] = []
    for (const line of lines) {
      if (!line || line.startsWith(':')) continue
      if (line.startsWith('event:')) {
        eventName = line.slice(6).trim().toLowerCase()
      } else if (line.startsWith('data:')) {
        const val = line.slice(5)
        dataLines.push(val.startsWith(' ') ? val.slice(1) : val)
      }
    }
    if (dataLines.length === 0) return

    const joined = dataLines.join('\n').trim()
    if (!joined) return

    if (eventName === 'start') {
      const parsed = tryParseJson<ChatStreamStartEvent>(joined)
      if (parsed) {
        callbacks.onStart?.(parsed)
      }
      return
    }

    if (eventName === 'token') {
      const parsed = tryParseJson<{ content?: string }>(joined)
      if (parsed && typeof parsed.content === 'string') {
        callbacks.onToken?.(parsed.content)
      } else {
        callbacks.onToken?.(joined)
      }
      return
    }

    if (eventName === 'state') {
      const parsed = tryParseJson<ChatStreamStateEvent>(joined)
      if (parsed) {
        callbacks.onState?.(parsed)
      }
      return
    }

    if (eventName === 'done') {
      if (!terminated) {
        terminated = true
        const parsed = tryParseJson<ChatStreamDoneEvent>(joined)
        if (parsed) {
          callbacks.onDone?.(parsed)
        }
      }
      return
    }

    if (eventName === 'error') {
      if (!terminated) {
        terminated = true
        const parsed = tryParseJson<{ message?: string; assistantNode?: ChatMessageNode | null }>(joined)
        callbacks.onError?.(parsed?.message || joined || '模型流式生成失败', parsed?.assistantNode ?? null)
      }
    }
  }

  while (true) {
    const { done, value } = await reader.read()
    if (done) break
    buffer += decoder.decode(value, { stream: true })
    const parts = buffer.split(/\r?\n\r?\n/)
    buffer = parts.pop() ?? ''
    for (const part of parts) {
      if (part.trim()) {
        processBlock(part)
      }
    }
  }

  buffer += decoder.decode()
  if (buffer.trim()) {
    processBlock(buffer)
  }
}

export function streamChatMessageApi(
  sessionId: number,
  payload: SendChatMessagePayload,
  callbacks: StreamChatMessageCallbacks,
  signal?: AbortSignal
): Promise<void> {
  return consumeChatSseStream(
    `/api/chat/sessions/${sessionId}/messages/stream`,
    payload,
    callbacks,
    signal
  )
}

export function streamForkFromNodeApi(
  sessionId: number,
  nodeId: number,
  payload: SendChatMessagePayload,
  callbacks: StreamChatMessageCallbacks,
  signal?: AbortSignal
): Promise<void> {
  return consumeChatSseStream(
    `/api/chat/sessions/${sessionId}/nodes/${nodeId}/fork/stream`,
    payload,
    callbacks,
    signal
  )
}

export function streamRegenerateNodeApi(
  sessionId: number,
  nodeId: number,
  payload: RegenerateNodePayload,
  callbacks: StreamChatMessageCallbacks,
  signal?: AbortSignal
): Promise<void> {
  return consumeChatSseStream(
    `/api/chat/sessions/${sessionId}/nodes/${nodeId}/regenerate/stream`,
    payload,
    callbacks,
    signal
  )
}

export function streamEditForkUserNodeApi(
  sessionId: number,
  nodeId: number,
  payload: EditForkNodePayload,
  callbacks: StreamChatMessageCallbacks,
  signal?: AbortSignal
): Promise<void> {
  return consumeChatSseStream(
    `/api/chat/sessions/${sessionId}/nodes/${nodeId}/edit-fork/stream`,
    payload,
    callbacks,
    signal
  )
}
