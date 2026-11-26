import { afterEach, describe, expect, it, vi } from 'vitest';
import { login, logout } from './index';

describe('登录契约', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('POST /api/auth/login 后写入 token 与 user', async () => {
    const fetchMock = vi.fn(async () =>
      new Response(
        JSON.stringify({
          success: true,
          data: { token: 'jwt-1', user: { username: 'admin', displayName: '管理员', role: 'admin' } },
        }),
        { status: 200, headers: { 'Content-Type': 'application/json' } },
      ),
    );
    vi.stubGlobal('fetch', fetchMock);

    const result = await login({ username: 'admin', password: 'admin123' });

    expect(result.token).toBe('jwt-1');
    expect(window.localStorage.getItem('token')).toBe('jwt-1');
    expect(JSON.parse(window.localStorage.getItem('user') ?? '{}')).toMatchObject({ username: 'admin' });
    const [url, init] = fetchMock.mock.calls[0] as unknown as [string, RequestInit];
    expect(url).toBe('/api/auth/login');
    expect(init.body).toBe(JSON.stringify({ username: 'admin', password: 'admin123' }));
    expect((init.headers as Record<string, string>).Authorization).toBeUndefined();
  });

  it('失败时不写入会话并给出服务端信息', async () => {
    vi.stubGlobal('fetch', vi.fn(async () =>
      new Response(JSON.stringify({ success: false, message: '用户名或密码错误' }), {
        status: 200,
        headers: { 'Content-Type': 'application/json' },
      })));
    await expect(login({ username: 'x', password: 'y' })).rejects.toThrow('用户名或密码错误');
    expect(window.localStorage.getItem('token')).toBeNull();
  });

  it('退出登录只清理本地会话', () => {
    window.localStorage.setItem('token', 't');
    window.localStorage.setItem('user', '{}');
    logout();
    expect(window.localStorage.getItem('token')).toBeNull();
    expect(window.localStorage.getItem('user')).toBeNull();
  });
});
