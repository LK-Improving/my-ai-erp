import { createElement, forwardRef } from 'react';

/**
 * `@umijs/max` 在单元测试里的替身：只暴露项目实际用到的运行时 API。
 * 真实实现依赖 Umi 构建期生成的 `.umi` 产物，测试环境没有；这里不复制任何路由或权限数据。
 */

type Params = Record<string, string | undefined>;

const routerState = { current: { pathname: '/', search: '' } };

export const history = {
  location: { pathname: '/', search: '' },
  push: () => undefined,
  replace: () => undefined,
};

export function useNavigate() {
  return (to: string) => {
    routerState.current = { pathname: to, search: '' };
  };
}

export function useLocation() {
  return routerState.current;
}

export function useSearchParams(): [URLSearchParams, (next: URLSearchParams) => void] {
  const params = new URLSearchParams(routerState.current.search);
  return [params, () => undefined];
}

export function useParams(): Params {
  return {};
}

export const Link = forwardRef<HTMLAnchorElement, { to: string; children?: unknown } & Record<string, unknown>>(
  function Link({ to, children, ...rest }, ref) {
    return createElement('a', { ...rest, ref, href: to }, children as never);
  },
);

export function Navigate({ to }: { to: string }) {
  routerState.current = { pathname: to, search: '' };
  return null;
}

export function Outlet() {
  return createElement('div', { 'data-testid': 'outlet' });
}

export function useAccess() {
  return { canUseApp: false, role: 'unknown' };
}

export function useModel<T = unknown>(_namespace: string): T {
  return {} as T;
}

export function useIntl() {
  return { formatMessage: (message: { id: string }) => message.id };
}

export function matchRoutes() {
  return null;
}

export default {};
