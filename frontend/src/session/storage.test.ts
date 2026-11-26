import { describe, expect, it } from 'vitest';
import {
  TOKEN_KEY,
  USER_KEY,
  clearSession,
  displayNameOf,
  invalidateSession,
  subscribeSession,
  readSession,
  readToken,
  readUser,
  writeSession,
} from './storage';

describe('会话存储', () => {
  it('沿用 token 与 user 两个键，登录契约不变', () => {
    writeSession('jwt-token', { username: 'admin', displayName: '管理员', role: 'admin' });
    expect(window.localStorage.getItem(TOKEN_KEY)).toBe('jwt-token');
    expect(JSON.parse(window.localStorage.getItem(USER_KEY) ?? '{}')).toMatchObject({ username: 'admin' });
    expect(TOKEN_KEY).toBe('token');
    expect(USER_KEY).toBe('user');
  });

  it('读取会话时把空白 token 视为未登录', () => {
    window.localStorage.setItem(TOKEN_KEY, '   ');
    expect(readToken()).toBeNull();
    expect(readSession().authenticated).toBe(false);
  });

  it('损坏的用户 JSON 不抛错', () => {
    window.localStorage.setItem(USER_KEY, '{not-json');
    expect(readUser()).toEqual({});
  });

  it('退出登录清空两个键', () => {
    writeSession('t', { username: 'u' });
    const state = clearSession();
    expect(state.authenticated).toBe(false);
    expect(window.localStorage.getItem(TOKEN_KEY)).toBeNull();
    expect(window.localStorage.getItem(USER_KEY)).toBeNull();
  });

  it('过期请求不能清掉后来建立的会话', () => {
    let notifications = 0;
    const unsubscribe = subscribeSession(() => { notifications++; });
    try {
      writeSession('current', { username: 'user' });
      invalidateSession('old-request');
      expect(readToken()).toBe('current');
      expect(notifications).toBe(1);
      invalidateSession('current');
      expect(readToken()).toBeNull();
      expect(notifications).toBe(2);
    } finally {
      unsubscribe();
    }
  });

  it('顶栏展示名回退顺序为显示名、账号、占位', () => {
    expect(displayNameOf({ displayName: '林舟', username: 'linzhou' })).toBe('林舟');
    expect(displayNameOf({ username: 'linzhou' })).toBe('linzhou');
    expect(displayNameOf({})).toBe('用户');
  });
});
