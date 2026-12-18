import { http, TOKEN_STORAGE_KEY, unwrap } from './http'
import type { ApiResponse } from '@/types/api'
import type {
  CreateModelConfigRequest,
  GatewayRpgStatePayload,
  GatewayStreamRequest,
  GatewayWorkshopRequest,
  ModelConfigResponse,
  ModelConnectivityResponse,
  UpdateModelConfigRequest
} from '@/types/model'

export function listModelsApi(): Promise<ModelConfigResponse[]> {
  return unwrap(http.get<ApiResponse<ModelConfigResponse[]>>('/models'))
}

export function getModelApi(id: number): Promise<ModelConfigResponse> {
  return unwrap(http.get<ApiResponse<ModelConfigResponse>>(`/models/${id}`))
}

export function createModelApi(payload: CreateModelConfigRequest): Promise<ModelConfigResponse> {
  return unwrap(http.post<ApiResponse<ModelConfigResponse>>('/models', payload))
}

export function updateModelApi(
  id: number,
  payload: UpdateModelConfigRequest
): Promise<ModelConfigResponse> {
  return unwrap(http.put<ApiResponse<ModelConfigResponse>>(`/models/${id}`, payload))
}

export function setDefaultModelApi(id: number): Promise<ModelConfigResponse> {
  return unwrap(http.patch<ApiResponse<ModelConfigResponse>>(`/models/${id}/default`))
}

export function deleteModelApi(id: number): Promise<void> {
  return unwrap(http.delete<ApiResponse<void>>(`/models/${id}`))
}

export function testModelConnectivityApi(id: number): Promise<ModelConnectivityResponse> {
  return unwrap(http.post<ApiResponse<ModelConnectivityResponse>>(`/models/${id}/test`))
}

export function generateGatewayWorkshopDraftApi(
  payload: GatewayWorkshopRequest
): Promise<Record<string, unknown>> {
  return unwrap(http.post<ApiResponse<Record<string, unknown>>>('/gateway/workshop/draft', payload))
}

export interface StreamGatewayChatCallbacks {
  onChunk?: (text: string) => void
  onRpgState?: (payload: GatewayRpgStatePayload) => void
  onDone?: () => void
  onError?: (message: string) => void
}

function tryParseJson(raw: string): unknown {
  try {
    return JSON.parse(raw)
  } catch {
    return null
  }
}

function dispatchSseFrame(
  eventName: string,
  dataRaw: string,
  callbacks: StreamGatewayChatCallbacks,
  alreadyTerminated: boolean
): boolean {
  const normalizedEvent = eventName.trim().toLowerCase() || 'message'
  const trimmedData = dataRaw.trim()

  if (normalizedEvent === 'done' || trimmedData === '[DONE]') {
    if (!alreadyTerminated) {
      callbacks.onDone?.()
    }
    return true
  }

  const parsed = trimmedData ? tryParseJson(trimmedData) : null

  if (normalizedEvent === 'error') {
    let msg = trimmedData || '流式网关返回未知错误'
    if (parsed && typeof parsed === 'object') {
      const obj = parsed as Record<string, unknown>
      if (typeof obj.message === 'string' && obj.message) {
        msg = obj.message
      } else if (typeof obj.content === 'string' && obj.content) {
        msg = obj.content
      }
    }
    callbacks.onError?.(msg)
    return true
  }

  if (normalizedEvent === 'rpg_state') {
    if (parsed && typeof parsed === 'object') {
      const obj = parsed as Record<string, unknown>
      const rpgDelta =
        (obj.rpgDelta as GatewayRpgStatePayload['rpgDelta']) ??
        (obj.statChanges || obj.emotion || obj.addTags || obj.triggeredMilestones
          ? (obj as GatewayRpgStatePayload['rpgDelta'])
          : null)
      const rawBlock = typeof obj.rawBlock === 'string' ? obj.rawBlock : trimmedData
      callbacks.onRpgState?.({ rpgDelta, rawBlock })
    } else if (trimmedData) {
      callbacks.onRpgState?.({ rpgDelta: null, rawBlock: trimmedData })
    }
    return false
  }

  // Default / 'chunk' / 'message'
  if (parsed && typeof parsed === 'object') {
    const obj = parsed as Record<string, unknown>
    if (obj.type === 'DONE') {
      if (!alreadyTerminated) {
        callbacks.onDone?.()
      }
      return true
    }
    if (obj.type === 'ERROR') {
      const msg =
        (typeof obj.content === 'string' && obj.content) ||
        (typeof obj.message === 'string' && obj.message) ||
        '流式生成失败'
      callbacks.onError?.(msg)
      return true
    }
    if (obj.type === 'RPG_STATE') {
      callbacks.onRpgState?.({
        rpgDelta: (obj.rpgDelta as GatewayRpgStatePayload['rpgDelta']) ?? null,
        rawBlock: typeof obj.rawBlock === 'string' ? obj.rawBlock : null
      })
      return false
    }
    if (typeof obj.content === 'string') {
      callbacks.onChunk?.(obj.content)
      return false
    }
    if (typeof obj.delta === 'string') {
      callbacks.onChunk?.(obj.delta)
      return false
    }
  } else if (typeof parsed === 'string') {
    callbacks.onChunk?.(parsed)
    return false
  } else if (dataRaw) {
    callbacks.onChunk?.(dataRaw)
  }

  return false
}

export async function streamGatewayChatApi(
  payload: GatewayStreamRequest,
  callbacks: StreamGatewayChatCallbacks,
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

  const response = await fetch('/api/gateway/chat/stream', {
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
      // ignore non-JSON error body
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
    throw new Error('浏览器未返回可读的 SSE 响应流')
  }

  const reader = response.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''
  let doneNotified = false

  const processBlock = (rawBlock: string) => {
    const lines = rawBlock.split(/\r?\n/)
    let eventName = 'message'
    const dataLines: string[] = []
    for (const line of lines) {
      if (!line || line.startsWith(':')) continue
      if (line.startsWith('event:')) {
        eventName = line.slice(6).trim()
      } else if (line.startsWith('data:')) {
        // SSE spec strips a single optional leading space after "data:"
        const val = line.slice(5)
        dataLines.push(val.startsWith(' ') ? val.slice(1) : val)
      }
    }
    if (dataLines.length === 0 && eventName === 'message') return
    const finished = dispatchSseFrame(eventName, dataLines.join('\n'), callbacks, doneNotified)
    if (finished) {
      doneNotified = true
    }
  }

  while (true) {
    const { done, value } = await reader.read()
    if (done) break
    buffer += decoder.decode(value, { stream: true })

    // Split on double newline (\n\n or \r\n\r\n)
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

  if (!doneNotified) {
    callbacks.onDone?.()
  }
}
