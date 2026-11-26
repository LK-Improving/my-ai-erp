import { render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { writeSession } from '../../session/storage';
import GlobalAiEntry from './GlobalAiEntry';

const router = vi.hoisted(() => ({ pathname: '/dashboard' }));

vi.mock('@umijs/max', async () => {
  const actual = await vi.importActual<Record<string, unknown>>('@umijs/max');
  return {
    ...actual,
    useLocation: () => ({ pathname: router.pathname, search: '' }),
  };
});

function stubFetch() {
  const calls: Array<{ method: string; url: string }> = [];
  vi.stubGlobal(
    'fetch',
    vi.fn(async (url: string, init: RequestInit = {}) => {
      calls.push({ method: String(init.method ?? 'GET'), url });
      return new Response(JSON.stringify({ messages: [], sessions: [] }), {
        status: 200,
        headers: { 'Content-Type': 'application/json' },
      });
    }),
  );
  return calls;
}

describe('全局 AI 入口的可见范围与鉴权行为', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    router.pathname = '/dashboard';
  });

  describe('未登录', () => {
    beforeEach(() => {
      window.localStorage.clear();
    });

    it('受保护页面上不渲染入口，也不发任何请求', () => {
      const calls = stubFetch();
      const { container } = render(<GlobalAiEntry />);
      expect(container.firstChild).toBeNull();
      expect(calls).toHaveLength(0);
    });
  });

  describe('已登录', () => {
    beforeEach(() => {
      writeSession('synthetic-bearer-token-not-real', { username: 'demo_admin' });
    });

    it('公开页不渲染浮动入口与命令面板', () => {
      for (const pathname of ['/', '/login']) {
        router.pathname = pathname;
        const { container, unmount } = render(<GlobalAiEntry />);
        expect(container.firstChild).toBeNull();
        unmount();
      }
    });

    it('公开页即使打开面板路径也不触发鉴权业务请求', async () => {
      router.pathname = '/login';
      const calls = stubFetch();
      render(<GlobalAiEntry />);
      await waitFor(() => {
        expect(calls).toHaveLength(0);
      });
    });

    it('后台页渲染浮动入口，且 /ai-assistant 上不出现第二个侧栏', async () => {
      router.pathname = '/dashboard';
      stubFetch();
      const first = render(<GlobalAiEntry />);
      expect(screen.getByTestId('ai-sidebar-launcher')).toBeInTheDocument();
      first.unmount();

      router.pathname = '/ai-assistant';
      const second = render(<GlobalAiEntry />);
      expect(screen.queryByTestId('ai-sidebar-launcher')).toBeNull();
      second.unmount();
    });
  });
});
