import { invalidateSession, readToken } from '../../session/storage';
import { ApiError } from './errors';

export type JsonRequestOptions = {
  method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE';
  /** 请求体按 JSON 序列化，并自动补齐 Content-Type。 */
  body?: unknown;
  headers?: Record<string, string>;
  /** 取消信号：离开页面或重复提交时中止在途请求。 */
  signal?: AbortSignal;
  /** 是否附带 `Authorization: Bearer`，默认附带。 */
  auth?: boolean;
  /** 会话失效时是否清空本地会话，默认是。 */
  clearSessionOnUnauthorized?: boolean;
};

export type JsonResponse<T> = {
  data: T;
  status: number;
  headers: Headers;
};

const API_PREFIX = '/api';

/** 解析 /api 路径；已带前缀或绝对地址时按原样使用。 */
export function resolveApiUrl(path: string): string {
  if (/^https?:\/\//i.test(path)) return path;
  if (path.startsWith(`${API_PREFIX}/`) || path === API_PREFIX) return path;
  return `${API_PREFIX}${path.startsWith('/') ? '' : '/'}${path}`;
}

export function createAuthHeaders(options: { auth?: boolean; json?: boolean } = {}): Record<string, string> {
  const headers: Record<string, string> = {};
  if (options.json) headers['Content-Type'] = 'application/json';
  if (options.auth !== false) {
    const token = readToken();
    if (token) headers.Authorization = `Bearer ${token}`;
  }
  return headers;
}

function isAbort(error: unknown): boolean {
  return (
    (typeof DOMException !== 'undefined' && error instanceof DOMException && error.name === 'AbortError') ||
    (error instanceof Error && error.name === 'AbortError')
  );
}

/**
 * 统一 JSON 请求：附带 Bearer，透传 AbortSignal，401 时清理会话并抛出可判定的错误。
 * 约定后端响应体为 `{ success, message, data }`；没有该包装时原样返回解析结果。
 */
export async function requestJson<T = unknown>(
  path: string,
  options: JsonRequestOptions = {},
): Promise<JsonResponse<T>> {
  const { method = 'GET', body, headers, signal, auth = true, clearSessionOnUnauthorized = true } = options;
  const hasBody = body !== undefined;
  const requestToken = auth ? readToken() : null;
  let response: Response;
  try {
    response = await fetch(resolveApiUrl(path), {
      method,
      headers: {
        ...createAuthHeaders({ auth, json: hasBody }),
        ...(headers ?? {}),
      },
      body: hasBody ? JSON.stringify(body) : undefined,
      signal,
    });
  } catch (error) {
    if (isAbort(error)) {
      throw new ApiError('请求已取消', { aborted: true });
    }
    throw new ApiError('无法连接服务，请检查网络或稍后重试', { status: 0 });
  }

  const text = await response.text();
  let parsed: unknown = null;
  if (text) {
    try {
      parsed = JSON.parse(text);
    } catch {
      if (response.ok) {
        throw new ApiError('响应不是有效 JSON (HTTP ' + response.status + ')', { status: response.status });
      }
    }
  }

  if (response.status === 401) {
    if (clearSessionOnUnauthorized) invalidateSession(requestToken);
    throw new ApiError(readMessage(parsed) ?? '登录已失效，请重新登录', {
      status: 401,
      unauthorized: true,
      body: parsed,
    });
  }

  if (!response.ok) {
    throw new ApiError(readMessage(parsed) ?? `HTTP ${response.status}`, {
      status: response.status,
      body: parsed,
    });
  }

  return { data: unwrap<T>(parsed), status: response.status, headers: response.headers };
}

/** 便捷包装：只取 data。 */
export async function requestData<T = unknown>(path: string, options?: JsonRequestOptions): Promise<T> {
  const result = await requestJson<T>(path, options);
  return result.data;
}

function readMessage(payload: unknown): string | null {
  if (!payload || typeof payload !== 'object') return null;
  const record = payload as Record<string, unknown>;
  const message = record.message ?? record.error ?? record.title;
  return typeof message === 'string' && message.trim() ? message : null;
}

/** 兼容 `{ success, data }` 包装与裸响应。 */
function unwrap<T>(payload: unknown): T {
  if (payload && typeof payload === 'object' && 'data' in (payload as Record<string, unknown>)) {
    const record = payload as Record<string, unknown>;
    if ('success' in record || 'message' in record || Object.keys(record).length <= 3) {
      return record.data as T;
    }
  }
  return payload as T;
}

/** 列表响应归一化：兼容数组、`{ items }`、`{ data: { items } }` 等既有形状。 */
export function normalizeList<T>(payload: unknown): T[] {
  if (Array.isArray(payload)) return payload as T[];
  if (payload && typeof payload === 'object') {
    const record = payload as Record<string, unknown>;
    if (Array.isArray(record.items)) return record.items as T[];
    const nested = record.data as Record<string, unknown> | undefined;
    if (nested && Array.isArray(nested.items)) return nested.items as T[];
    if (Array.isArray(nested)) return nested as T[];
  }
  return [];
}
