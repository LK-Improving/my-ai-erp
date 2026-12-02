import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { menuItems } from '../../layout/routeMeta';
import { writeSession } from '../../session/storage';
import CommandPalette from './CommandPalette';

type Call = { method: string; url: string; body: unknown; headers: Record<string, string> };

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

function stubFetch(handler: (url: string) => Response) {
  const calls: Call[] = [];
  vi.stubGlobal(
    'fetch',
    vi.fn(async (url: string, init: RequestInit = {}) => {
      calls.push({
        method: String(init.method ?? 'GET'),
        url,
        body: init.body,
        headers: { ...((init.headers ?? {}) as Record<string, string>) },
      });
      return handler(url);
    }),
  );
  return calls;
}

async function openPalette() {
  await userEvent.keyboard('{Control>}k{/Control}');
}

describe('命令面板', () => {
  beforeEach(() => {
    writeSession('synthetic-bearer-token-not-real', {
      id: 'user-synth-1',
      username: 'demo_admin',
      tenantId: 'tenant-synth',
    });
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('Ctrl+K 打开，菜单项来自 config/routes.ts 派生数据而不是手写 URL 表', async () => {
    const calls = stubFetch(() => json({}));
    render(<CommandPalette />);
    await openPalette();

    await waitFor(() => {
      expect(screen.getByTestId('command-palette-input')).toBeInTheDocument();
    });
    for (const item of menuItems) {
      expect(screen.getByTestId('command-palette-item-' + item.key)).toBeInTheDocument();
    }
    // 打开面板本身不发起任何请求。
    expect(calls).toHaveLength(0);
  });

  it('AI 执行走非流式 /api/chat/send，并带 Bearer 与旧版 userId 口径', async () => {
    const calls = stubFetch((url) => {
      if (url === '/api/chat/send') return json({ success: true, message: '库存预警 2 项' });
      return json({});
    });
    render(<CommandPalette />);
    await openPalette();

    const input = await screen.findByTestId('command-palette-input');
    await userEvent.type(input, '库存预警');
    await userEvent.click(screen.getByTestId('command-palette-ai-row'));

    await waitFor(() => {
      expect(screen.getByTestId('command-palette-ai-result')).toHaveTextContent('库存预警 2 项');
    });
    const sends = calls.filter((call) => call.url === '/api/chat/send');
    expect(sends).toHaveLength(1);
    expect(sends[0].method).toBe('POST');
    expect(sends[0].headers.Authorization).toBe('Bearer synthetic-bearer-token-not-real');
    // 命令面板旧版取 user.id，不是 username。
    expect(JSON.parse(String(sends[0].body))).toEqual({
      message: '库存预警',
      userId: 'user-synth-1',
      tenantId: 'tenant-synth',
      requestId: expect.stringMatching(/^[0-9a-f-]{36}$/i),
    });
  });

  it('响应丢失后原样重发使用同一 requestId，收到结果后恢复生成新 ID', async () => {
    let attempts = 0;
    const calls = stubFetch(() => {
      attempts += 1;
      if (attempts === 1) throw new Error('响应丢失');
      return json({ success: true, message: '提案已生成' });
    });
    render(<CommandPalette />);
    await openPalette();
    await userEvent.type(await screen.findByTestId('command-palette-input'), '生成销售草稿');
    const run = () => userEvent.click(screen.getByTestId('command-palette-ai-row'));
    await run();
    await screen.findByText(/请求失败/);
    await run();
    await screen.findByText('提案已生成');
    await run();
    await waitFor(() => expect(calls).toHaveLength(3));
    const ids = calls.map((call) => JSON.parse(String(call.body)).requestId);
    expect(ids[0]).toBeTruthy();
    expect(ids[1]).toBe(ids[0]);
    expect(ids[2]).not.toBe(ids[1]);
  });

  it('success=false 时按旧版提示无法解析，不伪造回复', async () => {
    stubFetch(() => json({ success: false, message: '内部细节不该显示' }));
    render(<CommandPalette />);
    await openPalette();
    const input = await screen.findByTestId('command-palette-input');
    await userEvent.type(input, '随便说点什么');
    await userEvent.click(screen.getByTestId('command-palette-ai-row'));

    await waitFor(() => {
      expect(screen.getByTestId('command-palette-ai-result')).toHaveTextContent(
        '无法解析该命令，请尝试更具体的描述。',
      );
    });
  });

  it('401 时提示失败且不重试', async () => {
    const calls = stubFetch(() => json({ message: '未授权' }, 401));
    render(<CommandPalette />);
    await openPalette();
    const input = await screen.findByTestId('command-palette-input');
    await userEvent.type(input, '查订单');
    await userEvent.click(screen.getByTestId('command-palette-ai-row'));

    await waitFor(() => {
      expect(screen.getByTestId('command-palette-ai-result')).toHaveTextContent('请求失败');
    });
    expect(calls.filter((call) => call.url === '/api/chat/send')).toHaveLength(1);
  });
});
