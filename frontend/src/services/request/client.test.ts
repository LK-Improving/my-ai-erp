import { afterEach, describe, expect, it, vi } from 'vitest';
import { writeSession } from '../../session/storage';
import { ApiError } from './errors';
import { createAuthHeaders, normalizeList, requestData, requestJson, resolveApiUrl } from './client';

function jsonResponse(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

describe('JSON 请求传输', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('/api 前缀只补一次，绝对地址保持原样', () => {
    expect(resolveApiUrl('/auth/login')).toBe('/api/auth/login');
    expect(resolveApiUrl('auth/login')).toBe('/api/auth/login');
    expect(resolveApiUrl('/api/sales')).toBe('/api/sales');
    expect(resolveApiUrl('https://example.test/api/x')).toBe('https://example.test/api/x');
  });

  it('自动附带 Bearer 与 Content-Type', async () => {
    writeSession('abc123', { username: 'admin' });
    const fetchMock = vi.fn(async () => jsonResponse({ success: true, data: { ok: 1 } }));
    vi.stubGlobal('fetch', fetchMock);

    const result = await requestData<{ ok: number }>('/sales', { method: 'POST', body: { a: 1 } });

    expect(result).toEqual({ ok: 1 });
    const [url, init] = fetchMock.mock.calls[0] as unknown as [string, RequestInit];
    expect(url).toBe('/api/sales');
    expect(init.method).toBe('POST');
    expect(init.body).toBe(JSON.stringify({ a: 1 }));
    expect((init.headers as Record<string, string>).Authorization).toBe('Bearer abc123');
    expect((init.headers as Record<string, string>)['Content-Type']).toBe('application/json');
  });

  it('auth: false 时不带鉴权头（登录接口）', () => {
    writeSession('abc123', {});
    expect(createAuthHeaders({ auth: false })).not.toHaveProperty('Authorization');
  });

  it('透传 AbortSignal 并把取消包装成可判定错误', async () => {
    const controller = new AbortController();
    const abortError = new DOMException('aborted', 'AbortError');
    const fetchMock = vi.fn(async (_u: string, init: RequestInit) => {
      expect(init.signal).toBe(controller.signal);
      throw abortError;
    });
    vi.stubGlobal('fetch', fetchMock);

    await expect(requestJson('/slow', { signal: controller.signal })).rejects.toMatchObject({
      aborted: true,
    });
  });

  it('401 清理会话并标记 unauthorized', async () => {
    writeSession('abc123', { username: 'admin' });
    vi.stubGlobal('fetch', vi.fn(async () => jsonResponse({ message: '未授权' }, 401)));

    const error = await requestJson('/sales').catch((e: unknown) => e);
    expect(error).toBeInstanceOf(ApiError);
    expect((error as ApiError).unauthorized).toBe(true);
    expect(window.localStorage.getItem('token')).toBeNull();
  });

  it('非 2xx 使用服务端 message', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => jsonResponse({ message: '库存不足' }, 400)));
    await expect(requestJson('/inventory')).rejects.toMatchObject({ status: 400, message: '库存不足' });
  });

  it('网络失败给出可读文案，不做自动重试', async () => {
    const fetchMock = vi.fn(async () => {
      throw new TypeError('fetch failed');
    });
    vi.stubGlobal('fetch', fetchMock);
    await expect(requestJson('/sales')).rejects.toMatchObject({ status: 0 });
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it('列表归一化兼容既有响应形状', () => {
    expect(normalizeList([1, 2])).toEqual([1, 2]);
    expect(normalizeList({ items: ['a'] })).toEqual(['a']);
    expect(normalizeList({ data: { items: ['b'] } })).toEqual(['b']);
    expect(normalizeList(null)).toEqual([]);
  });
});
