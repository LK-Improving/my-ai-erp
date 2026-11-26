import routes from './routes';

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
  /** 本地开发默认连接 Docker WebAPI；可显式指定本机 .NET 等其他上游。 */
  proxy: {
    '/api': {
      target: process.env.API_PROXY_TARGET || 'http://127.0.0.1:5000',
      changeOrigin: true,
    },
  },
};
