import { describe, expect, it } from 'vitest';
import {
  buildLoginRedirect,
  resolveAccessRedirect,
  resolveSafeRedirectTarget,
} from './access';
import { defaultProtectedPath } from './layout/routeMeta';

const anonymous = { authenticated: false };
const signedIn = { authenticated: true };

describe('唯一可达性规则（access.ts）', () => {
  it('匿名访问受保护路由时回登录页并记录来源', () => {
    expect(resolveAccessRedirect('/sales', '?tab=1', anonymous)).toBe(buildLoginRedirect('/sales?tab=1'));
    expect(resolveAccessRedirect('/ai-assistant', '', anonymous)).toBe('/login?redirect=%2Fai-assistant');
  });

  it('入口、登录页和未知路径不走业务守卫', () => {
    expect(resolveAccessRedirect('/', '', anonymous)).toBeNull();
    expect(resolveAccessRedirect('/login', '', anonymous)).toBeNull();
    expect(resolveAccessRedirect('/no-such-page', '', anonymous)).toBeNull();
  });

  it('已登录不再拦截；前端守卫不替代后端授权', () => {
    expect(resolveAccessRedirect('/finance', '', signedIn)).toBeNull();
    expect(resolveAccessRedirect('/no-such-page', '', signedIn)).toBeNull();
  });

  it('登录后只接受明确站内受保护路由', () => {
    expect(resolveSafeRedirectTarget('/purchase')).toBe('/purchase');
    expect(resolveSafeRedirectTarget('/sales?tab=1')).toBe('/sales?tab=1');
    expect(resolveSafeRedirectTarget(null)).toBe(defaultProtectedPath);
    expect(resolveSafeRedirectTarget('')).toBe(defaultProtectedPath);
  });

  it('拒绝外部、协议相对、反斜杠、控制字符与登录页回环', () => {
    for (const bad of [
      'https://evil.example',
      'http://evil.example/x',
      '//evil.example',
      '\\\\evil.example',
      '/\\\\evil.example',
      '/login',
      '/login?redirect=/sales',
      '/',
      '/no-such-page',
      '/sales/../login',
      '/sales/unknown',
      'javascript:alert(1)',
      '/sales' + String.fromCharCode(0),
    ]) {
      expect(resolveSafeRedirectTarget(bad)).toBe(defaultProtectedPath);
    }
  });
});
