import { defaultProtectedPath, protectedPaths } from './layout/routeMeta';
import type { SessionState } from './session/types';

/**
 * 唯一的界面可达性规则。
 *
 * - 保护范围来自 config/routes.ts 的 requiresAuth（同源数据），不靠路径白名单盲判；
 * - 前端只决定界面可见与跳转目标，真实读写权限始终由 .NET API 判定。
 */

export type SessionLike = { authenticated: boolean };

/** Umi access 插件入口：session 变化时派生状态并决定是否重建守卫。 */
export default function access(initialState: { session?: SessionState }) {
  const authenticated = Boolean(initialState?.session?.authenticated);
  return {
    canUseApp: authenticated,
    role: initialState?.session?.user?.role ?? 'unknown',
  };
}

/** 登录页地址：带上来源，登录后可直接回到该站内地址。 */
export function buildLoginRedirect(target: string): string {
  return `/login?redirect=${encodeURIComponent(target)}`;
}

/**
 * 访问守卫：匿名访问受保护路由时返回应跳转的登录地址。
 * `/`、`/login` 与未知路径不匹配受保护路径；入口跳转由路由组件负责。
 */
export function resolveAccessRedirect(
  pathname: string,
  search: string,
  session: SessionLike,
): string | null {
  if (session.authenticated) return null;
  if (!protectedPaths.includes(pathname.replace(/\/+$/, ''))) return null;
  return buildLoginRedirect(pathname + search);
}

/**
 * 登录后目标校验：只接受明确的站内受保护路由。
 * 拒绝外部地址、协议相对地址（`//host`）、反斜杠、控制字符与 `/login` 自身。
 */
export function resolveSafeRedirectTarget(
  redirect: string | null | undefined,
): string {
  if (typeof redirect !== 'string' || !redirect) return defaultProtectedPath;
  if (!redirect.startsWith('/')) return defaultProtectedPath;
  if (redirect.startsWith('//') || redirect.includes('\\')) {
    return defaultProtectedPath;
  }
  if (/[\u0000-\u001f\u007f]/.test(redirect)) return defaultProtectedPath;
  const pathname = redirect.split(/[?#]/)[0];
  if (!protectedPaths.includes(pathname.replace(/\/+$/, ''))) return defaultProtectedPath;
  return redirect;
}
