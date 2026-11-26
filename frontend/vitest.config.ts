import { defineConfig } from 'vitest/config';
import { fileURLToPath } from 'node:url';

/**
 * 单元测试用独立 vitest 配置（Umi 内置 Vite 不注入测试运行时）。
 * `@umijs/max` 依赖构建期生成的 .umi 产物，测试环境用 src/test/umijs-max-mock.tsx 替换；
 * 替身里不含任何路由或权限数据，业务模块加载的是真实实现。
 */
export default defineConfig({
  resolve: {
    alias: {
      '@umijs/max': fileURLToPath(new URL('./src/test/umijs-max-mock.tsx', import.meta.url)),
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  esbuild: { jsx: 'automatic' },
  test: {
    environment: 'jsdom',
    globals: true,
    setupFiles: ['./src/test/setup.ts'],
    include: ['src/**/*.test.{ts,tsx}'],
    css: false,
  },
});
