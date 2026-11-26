import { describe, expect, it } from 'vitest';
import routerConfig from '../../config/routes';
import { defaultProtectedPath, isProtectedPath, leafRoutes, matchMenuKey, matchRouteTitle, menuItems, protectedPaths } from './routeMeta';

const LEGACY_PROTECTED = ['/dashboard', '/sales', '/inventory', '/purchase', '/production', '/hr', '/finance', '/ai-assistant'];

describe('单一来源的路由与导航元数据', () => {
  it('保留旧版八个受保护 URL 与顺序', () => {
    expect(protectedPaths).toEqual(LEGACY_PROTECTED);
  });

  it('保留 / 与 /login，且后台壳只挂一次', () => {
    const paths = (routerConfig as Array<{ path?: string; component?: string }>).map((r) => r.path);
    expect(paths).toContain('/');
    expect(paths).toContain('/login');
    const shells = (routerConfig as Array<{ component?: string }>).filter((r) => r.component === '@/layout/index.tsx');
    expect(shells).toHaveLength(1);
  });

  it('公开页不套后台壳', () => {
    const publicRoutes = (routerConfig as Array<{ path?: string; component?: string; routes?: unknown[] }>).filter(
      (r) => !r.routes && (r.path === '/' || r.path === '/login'),
    );
    expect(publicRoutes.map((route) => route.path)).toEqual(['/', '/login']);
    for (const route of publicRoutes) {
      expect(route.component).not.toBe('@/layout/index.tsx');
      expect(route.routes).toBeUndefined();
    }
  });

  it('根路径与未知路径使用同一会话跳转入口', () => {
    const wildcard = (routerConfig as Array<{ path?: string; component?: string }>).find((r) => r.path === '*');
    expect(wildcard?.component).toBe('@/pages/NotFound/index.tsx');
    expect(routerConfig.find((r) => r.path === '/' && !r.routes)?.component).toBe(wildcard?.component);
  });

  it('侧栏菜单与访问要求同源派生', () => {
    expect(menuItems.map((item) => item.path)).toEqual(LEGACY_PROTECTED);
    expect(menuItems.every((item) => item.name && item.title)).toBe(true);
    expect(leafRoutes.filter((route) => route.requiresAuth).map((route) => route.path)).toEqual(LEGACY_PROTECTED);
  });

  it('受保护判定来自 requiresAuth，公开页与未知路径不受保护', () => {
    expect(isProtectedPath('/sales')).toBe(true);
    expect(isProtectedPath('/sales/orders/1')).toBe(true);
    expect(isProtectedPath('/')).toBe(false);
    expect(isProtectedPath('/login')).toBe(false);
    expect(isProtectedPath('/no-such-page')).toBe(false);
  });

  it('子路径解析到同一菜单项与标题，默认落地页来自路由数据', () => {
    expect(matchMenuKey('/sales/orders/1')).toBe('/sales');
    expect(matchRouteTitle('/sales/orders/1')).toBe('销售管理');
    expect(matchMenuKey('/unknown')).toBeUndefined();
    expect(defaultProtectedPath).toBe(LEGACY_PROTECTED[0]);
  });
});
