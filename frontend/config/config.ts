import routes from './routes';

function resolveJavaProxyTarget(): string {
  return process.env.JAVA_PROXY_TARGET || process.env.API_PROXY_TARGET || 'http://127.0.0.1:8080';
}

/**
 * AiNativeERP 前端构建配置。
 * Umi 独占 dev / build / 路由，并使用 Umi 内置的 Vite 构建器：
 * 本文件不产生独立的 vite.config，也没有手写 HTML/JS 入口。
 */
export default {
  /** 包管理与锁文件统一走 pnpm。 */
  npmClient: 'pnpm',
  hash: true,
  /** History 路由（browser），不是哈希路由；静态托管侧只需把未知路径回退到 index.html。 */
  history: { type: 'browser' },
  /** 唯一的路由表：侧栏、导航元数据与访问要求都从同一份数据派生。 */
  routes,
  /** Umi 内置 Vite 构建器（dev 与 build 同一条链路）。 */
  vite: {},
  polyfill: { imports: [] },
  antd: {},
  model: {},
  initialState: {},
  access: {},
  locale: false,
  /**
   * 本地开发统一通过同源 `/api` 转发到 Java 后端
   * （默认 `http://127.0.0.1:8080`，可用 `JAVA_PROXY_TARGET` 或 `API_PROXY_TARGET` 覆盖）。
   */
  proxy: {
    '/api': {
      target: resolveJavaProxyTarget(),
      changeOrigin: true,
      router() {
        return resolveJavaProxyTarget();
      },
      configure(proxy: { on: (event: string, handler: (...args: unknown[]) => void) => void }) {
        proxy.on('proxyRes', (proxyRes: unknown, req: unknown) => {
          const request = req as { url?: string };
          const path = (request.url || '').split('?')[0];
          if (path !== '/api/chat/stream') return;
          const upstream = proxyRes as { headers: Record<string, string | string[] | undefined> };
          upstream.headers['cache-control'] = 'no-cache, no-transform';
          upstream.headers['x-accel-buffering'] = 'no';
          delete upstream.headers['content-length'];
        });
      },
    },
  },
};
