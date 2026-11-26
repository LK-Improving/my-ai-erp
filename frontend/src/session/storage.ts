import type { SessionState, SessionUser } from './types';

/**
 * localStorage 键保持旧版不变（`token` / `user`），这样已登录用户和既有后端契约都不用迁移。
 * 浏览器禁用存储时退化为内存，登录态只在当前标签页内可见。
 */
export const TOKEN_KEY = 'token';
export const USER_KEY = 'user';

const memory = new Map<string, string>();

function storage(): Pick<Storage, 'getItem' | 'setItem' | 'removeItem'> {
  try {
    if (typeof window !== 'undefined' && window.localStorage) return window.localStorage;
  } catch {
    // 隐私模式或跨域限制时退化为内存实现。
  }
  return {
    getItem: (key: string) => memory.get(key) ?? null,
    setItem: (key: string, value: string) => void memory.set(key, value),
    removeItem: (key: string) => void memory.delete(key),
  };
}

/** 安全读取原始 token，空白视为未登录。 */
export function readToken(): string | null {
  const raw = storage().getItem(TOKEN_KEY);
  return raw && raw.trim() ? raw : null;
}

/** 安全读取用户信息；损坏的 JSON 视为没有用户，但不会抛出。 */
export function readUser(): SessionUser {
  const raw = storage().getItem(USER_KEY);
  if (!raw) return {};
  try {
    const parsed = JSON.parse(raw);
    return parsed && typeof parsed === 'object' ? (parsed as SessionUser) : {};
  } catch {
    return {};
  }
}

export function readSession(): SessionState {
  const token = readToken();
  return { authenticated: Boolean(token), token, user: readUser() };
}

export function writeSession(token: string, user: SessionUser | null | undefined): SessionState {
  const s = storage();
  s.setItem(TOKEN_KEY, token);
  const normalizedUser = user ?? {};
  s.setItem(USER_KEY, JSON.stringify(normalizedUser));
  if (typeof window !== 'undefined') window.dispatchEvent(new Event('erp:session-change'));
  return { authenticated: true, token, user: normalizedUser };
}

export function clearSession(): SessionState {
  const s = storage();
  s.removeItem(TOKEN_KEY);
  s.removeItem(USER_KEY);
  if (typeof window !== 'undefined') window.dispatchEvent(new Event('erp:session-change'));
  return { authenticated: false, token: null, user: {} };
}

export function subscribeSession(onChange: () => void): () => void {
  window.addEventListener('erp:session-change', onChange);
  window.addEventListener('storage', onChange);
  return () => {
    window.removeEventListener('erp:session-change', onChange);
    window.removeEventListener('storage', onChange);
  };
}

export function invalidateSession(requestToken: string | null): void {
  if (requestToken && requestToken === readToken()) clearSession();
}

/** 顶栏展示名：优先显示名，其次账号，最后固定占位。 */
export function displayNameOf(user: SessionUser): string {
  const name = user.displayName ?? user.username;
  return typeof name === 'string' && name.trim() ? name.trim() : '用户';
}
