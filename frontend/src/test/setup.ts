import '@testing-library/jest-dom/vitest';
import { beforeEach, vi } from 'vitest';

/**
 * jsdom 缺少 matchMedia，而 Ant Design 的响应式栅格依赖它。
 * 这里只提供一个最小实现，让组件在测试环境里可渲染；不改变生产行为。
 */
if (typeof window !== 'undefined' && !window.matchMedia) {
  Object.defineProperty(window, 'matchMedia', {
    writable: true,
    value: (query: string) => ({
      matches: false,
      media: query,
      onchange: null,
      addListener: () => undefined,
      removeListener: () => undefined,
      addEventListener: () => undefined,
      removeEventListener: () => undefined,
      dispatchEvent: () => false,
    }),
  });
}

if (typeof window !== 'undefined' && !window.getComputedStyle) {
  // 极少数 Ant Design 分支会直接访问，保持防御性兜底。
  Object.defineProperty(window, 'getComputedStyle', {
    value: () => ({ getPropertyValue: () => '' }),
  });
}

/** 每个用例前重置浏览器存储与 fetch，避免会话或网络断言串场。 */
beforeEach(() => {
  window.localStorage.clear();
  vi.restoreAllMocks();
});
