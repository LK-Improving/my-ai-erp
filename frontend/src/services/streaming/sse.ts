/**
 * SSE 传输层：与 JSON 请求独立，专门承载 `POST /api/chat/stream`。
 * 沿用后端现有事件语义（meta / content / done / error 及 agent_progress、approval 等扩展），
 * 用 Bearer 鉴权和 AbortSignal 取消，不自动重试——写请求重复提交必须由调用方显式决定。
 */
import { resolveApiUrl, createAuthHeaders } from '../request/client';
import { ApiError } from '../request/errors';
import { invalidateSession, readToken } from '../../session/storage';

export type SseEventName =
  | 'meta'
  | 'content'
  | 'done'
  | 'error'
  | 'agent_progress'
  | 'approval'
  | 'tool'
  | 'clarify';

export type SseEvent = {
  /** 事件类型，未知类型按字符串保留，便于后续扩展而不丢数据。 */
  type: SseEventName | (string & {});
  /** content 事件的增量文本。 */
  content?: string;
  /** meta 事件返回的会话 id。 */
  conversationId?: string;
  /** error 事件的可读信息。 */
  message?: string;
  /** error 事件的错误码。 */
  code?: string;
  /** 原始事件负载，未在此声明的字段仍可读取。 */
  raw: Record<string, unknown>;
};

export type SseStreamOptions = {
  /** 请求路径，默认 `/api/chat/stream`。 */
  path?: string;
  /** 请求体，按 JSON 序列化。 */
  body: unknown;
  headers?: Record<string, string>;
  signal?: AbortSignal;
  /** 每个事件回调；抛错不会中断后续事件。 */
  onEvent: (event: SseEvent) => void;
  /** 连接建立后触发（读到首个分块前）。 */
  onOpen?: () => void;
};

const DEFAULT_STREAM_PATH = '/api/chat/stream';

function isAbort(error: unknown): boolean {
  return (
    (typeof DOMException !== 'undefined' && error instanceof DOMException && error.name === 'AbortError') ||
    (error instanceof Error && error.name === 'AbortError')
  );
}

/** 把一行 `data: {...}` 解析成事件；不是 data 行或解析失败时返回 null。 */
export function parseSseLine(line: string): SseEvent | null {
  const trimmed = line.trim();
  if (!trimmed || trimmed.startsWith(':')) return null;
  if (!trimmed.startsWith('data:')) return null;
  const payload = trimmed.slice('data:'.length).trim();
  if (!payload || payload === '[DONE]') return null;
  let parsed: unknown;
  try {
    parsed = JSON.parse(payload);
  } catch {
    return null;
  }
  if (!parsed || typeof parsed !== 'object') return null;
  const record = parsed as Record<string, unknown>;
  const type = typeof record.type === 'string' ? record.type : 'content';
  return {
    type,
    content: typeof record.content === 'string' ? record.content : undefined,
    conversationId:
      typeof record.conversationId === 'string' ? record.conversationId : undefined,
    message: typeof record.message === 'string' ? record.message : undefined,
    code: typeof record.code === 'string' ? record.code : undefined,
    raw: record,
  };
}

/** 增量切分正文，保证跨分块被截断的行留到下次拼接。 */
export function createSseBuffer() {
  let buffer = '';
  return {
    push(chunk: string): SseEvent[] {
      buffer += chunk;
      const parts = buffer.split(/\r?\n/);
      buffer = parts.pop() ?? '';
      const events: SseEvent[] = [];
      for (const line of parts) {
        const event = parseSseLine(line);
        if (event) events.push(event);
      }
      return events;
    },
    flush(): SseEvent[] {
      const rest = buffer;
      buffer = '';
      const event = parseSseLine(rest);
      return event ? [event] : [];
    },
  };
}

/**
 * 发起一次 SSE 读取。返回 Promise 在流正常结束时 resolve，被取消时抛出 `aborted` 的 ApiError。
 * 不自动重试：调用方若要重试，必须由用户重新触发。
 */
export async function streamSse(options: SseStreamOptions): Promise<void> {
  const { path = DEFAULT_STREAM_PATH, body, headers, signal, onEvent, onOpen } = options;
  const requestToken = readToken();
  let response: Response;
  try {
    response = await fetch(resolveApiUrl(path), {
      method: 'POST',
      headers: { ...createAuthHeaders({ json: true }), Accept: 'text/event-stream', ...(headers ?? {}) },
      body: JSON.stringify(body),
      signal,
    });
  } catch (error) {
    if (isAbort(error)) throw new ApiError('请求已取消', { aborted: true });
    throw new ApiError('无法连接服务，请检查网络或稍后重试', { status: 0 });
  }

  if (response.status === 401) {
    invalidateSession(requestToken);
    throw new ApiError('登录已失效，请重新登录', { status: 401, unauthorized: true });
  }
  if (!response.ok) {
    throw new ApiError(`流式请求失败 (HTTP ${response.status})`, { status: response.status });
  }
  if (!response.body) {
    throw new ApiError('当前环境不支持流式响应');
  }

  onOpen?.();

  const reader = response.body.getReader();
  const decoder = new TextDecoder();
  const buffer = createSseBuffer();
  try {
    for (;;) {
      const { done, value } = await reader.read();
      if (done) break;
      const events = buffer.push(decoder.decode(value, { stream: true }));
      for (const event of events) onEvent(event);
    }
    for (const event of buffer.flush()) onEvent(event);
  } catch (error) {
    if (isAbort(error)) throw new ApiError('请求已取消', { aborted: true });
    throw new ApiError('流式响应中断，请重试', { status: 0 });
  } finally {
    reader.releaseLock();
  }
}
