import { http, TOKEN_STORAGE_KEY, unwrap } from './http'
import type { ApiResponse } from '@/types/api'
import type {
  ChatMessageNode,
  ChatSessionDetail,
  ChatSessionSummary,
  ChatStreamDoneEvent,
  ChatStreamStartEvent,
  ChatStreamStateEvent,
  CreateChatSessionPayload,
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

export async function streamChatMessageApi(
  sessionId: number,
  payload: SendChatMessagePayload,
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

  const response = await fetch(`/api/chat/sessions/${sessionId}/messages/stream`, {
    method: 'POST',
    headers,
    body: JSON.stringify(payload),
    signal
  })

  if (!response.ok) {
    let message = `请求失败（HTTP ${response.status}）`
    try {
      const errBody = (await response.json()) as Partial<ApiResponse<unknown>>
      if (errBody?.message) {
        message = errBody.message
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
    throw new Error(message)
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
