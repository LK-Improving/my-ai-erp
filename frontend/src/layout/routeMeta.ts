import type { AppRoute } from '../../config/routes';
import routerConfig from '../../config/routes';

/**
 * 后台壳的导航元数据：菜单、页面标题、受保护路径全部从 config/routes.ts 派生。
 * 这里只读、不写任何 URL 或权限字面量。
 */
export const routeTree: AppRoute[] = routerConfig as AppRoute[];

function flatten(items: AppRoute[], inherited: AppRoute | null = null): AppRoute[] {
  const out: AppRoute[] = [];
  for (const item of items) {
    const merged = { ...(inherited ?? {}), ...item } as AppRoute;
    if (item.routes?.length) {
      out.push(...flatten(item.routes, merged));
      continue;
    }
    out.push(merged);
  }
  return out;
}

/** 所有叶子路由（父级元数据已合并）。 */
export const leafRoutes: AppRoute[] = flatten(routeTree);

/** 唯一可达性来源：由路由数据里的 requiresAuth 决定哪些路径受保护。 */
export const protectedPaths: string[] = leafRoutes
  .filter((route) => route.requiresAuth && route.path)
  .map((route) => route.path as string);

export type MenuItemMeta = {
  key: string;
  path: string;
  name: string;
  icon?: string;
  title: string;
};

/** 侧栏与快捷入口共用的菜单元数据。 */
export const menuItems: MenuItemMeta[] = leafRoutes
  .filter((route) => route.requiresAuth && !route.hideInMenu && route.name && route.path)
  .map((route) => ({
    key: route.path as string,
    path: route.path as string,
    name: route.name as string,
    icon: route.icon,
    title: route.title ?? (route.name as string),
  }));

/** 当前 URL 是否是受保护路由（含其子路径）。 */
export function isProtectedPath(pathname: string): boolean {
  const normalized = pathname.replace(/\/+$/, '') || '/';
  return protectedPaths.some(
    (path) => normalized === path || normalized.startsWith(`${path}/`),
  );
}

/** 由当前 URL 取菜单选中项：最长前缀匹配，兼容后续子路径。 */
export function matchMenuKey(pathname: string): string | undefined {
  const normalized = pathname.replace(/\/+$/, '') || '/';
  const hits = menuItems
    .filter((item) => normalized === item.path || normalized.startsWith(`${item.path}/`))
    .sort((a, b) => b.path.length - a.path.length);
  return hits[0]?.key;
}

/** 由当前 URL 取页面标题，用于顶栏与 document.title。 */
export function matchRouteTitle(pathname: string): string | undefined {
  const key = matchMenuKey(pathname);
  if (key) return menuItems.find((item) => item.key === key)?.title;
  return leafRoutes.filter((route) => route.path === pathname && route.title).map(
    (route) => route.title as string,
  )[0];
}

/** 登录成功后默认落地页，同样来自路由数据。 */
export const defaultProtectedPath: string = protectedPaths[0] ?? '/';
