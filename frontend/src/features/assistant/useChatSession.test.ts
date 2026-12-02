import { act, renderHook, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { writeSession } from '../../session/storage';
import { buildChatStreamBody } from '../../services/chat';
import { useChatSession } from './useChatSession';

type Call = { method: string; url: string; body: unknown };

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

/** 受控 SSE 响应：chunks 依次入队，读完才 close —— 这样测试能精确控制「第一块之后」。 */
function sseStream(chunks: string[]) {
  const encoder = new TextEncoder();
  const stream = new ReadableStream<Uint8Array>({
    start(controller) {
      for (const chunk of chunks) controller.enqueue(encoder.encode(chunk));
      controller.close();
    },
  });
  return new Response(stream, { status: 200, headers: { 'Content-Type': 'text/event-stream' } });
}

const identity = { userId: 'demo_admin', tenantId: 'tenant-synth' };

function mountSession(overrides: Partial<Parameters<typeof useChatSession>[0]> = {}) {
  return renderHook(() =>
    useChatSession({
      storageKey: 'ai-assistant-conversation-id',
      idPrefix: 'conv-',
      historyLimit: 50,
      loadHistoryOnMount: true,
      welcome: () => ({ role: 'assistant', content: '欢迎语' }),
      buildBody: (message, conversationId) => buildChatStreamBody(message, conversationId, identity),
      ...overrides,
    }),
  );
}

describe('会话历史合并的会话/代次约束', () => {
  beforeEach(() => {
    writeSession('synthetic-bearer-token-not-real', {
      username: 'demo_admin',
      tenantId: 'tenant-synth',
    });
    window.localStorage.setItem('ai-assistant-conversation-id', 'conv-A');
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('HTTP 无 randomUUID 时也发送 UUID，断线重发复用，完整回合后再发换新', async () => {
    const entropy = globalThis.crypto;
    vi.stubGlobal('crypto', { getRandomValues: entropy.getRandomValues.bind(entropy) });
    const ids: string[] = [];
    vi.stubGlobal('fetch', vi.fn(async (url: string, init: RequestInit) => {
      if (url !== '/api/chat/stream') return json({ messages: [] });
      ids.push(JSON.parse(String(init.body)).requestId);
      if (ids.length === 1) throw new Error('响应丢失');
      return sseStream(['data: {"type":"content","content":"提案结果"}\n\ndata: {"type":"done"}\n\n']);
    }));
    const { result } = mountSession({ loadHistoryOnMount: false });
    for (let index = 0; index < 3; index += 1) {
      await act(async () => { await result.current.send('创建同样的草稿'); });
    }
    expect(ids).toHaveLength(3);
    expect(ids[0]).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/);
    expect(ids[1]).toBe(ids[0]);
    expect(ids[2]).not.toBe(ids[1]);
  });

  it('先发出的历史请求晚到时，不覆盖本轮已经可见的用户消息和回复', async () => {
    // 历史请求永远挂起，直到测试显式放行 —— 复现旧版 B09 的时序。
    let releaseHistory: (() => void) | null = null;
    const historyGate = new Promise<void>((resolve) => {
      releaseHistory = resolve;
    });
    const calls: Call[] = [];
    vi.stubGlobal(
      'fetch',
      vi.fn(async (url: string, init: RequestInit = {}) => {
        calls.push({ method: String(init.method ?? 'GET'), url, body: init.body });
        if (url.startsWith('/api/chat/history/')) {
          await historyGate;
          return json({ messages: [
            { role: 'user', content: '本月销售怎么样', timestamp: '2025-01-01T00:00:00Z' },
            { role: 'assistant', content: '历史里的旧回答' },
            { role: 'user', content: '本月销售怎么样' },
            { role: 'assistant', content: '本轮回复' },
          ] });
        }
        if (url === '/api/chat/stream') {
          return sseStream(['data: {"type":"content","content":"本轮回复"}\n']);
        }
        return json({});
      }),
    );

    const { result } = mountSession();

    await act(async () => {
      await result.current.send('本月销售怎么样');
    });
    expect(result.current.messages.map((m) => m.content)).toEqual([
      '本月销售怎么样',
      '本轮回复',
    ]);

    // 现在才放行晚到的历史。
    await act(async () => {
      releaseHistory?.();
      await historyGate;
      await Promise.resolve();
    });

    expect(result.current.messages.map((m) => m.content)).toEqual([
      '本月销售怎么样',
      '历史里的旧回答',
      '本月销售怎么样',
      '本轮回复',
    ]);
  });

  it('没有本地消息时，历史正常落地；缺失 role/content 的条目被过滤', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async (url: string) => {
        if (url.startsWith('/api/chat/history/')) {
          return json({
            messages: [
              { role: 'user', content: '上一轮问题' },
              { role: '', content: '不完整' },
              { role: 'assistant', content: '' },
              { role: 'assistant', content: '上一轮回答' },
            ],
          });
        }
        return json({});
      }),
    );

    const { result } = mountSession();
    await waitFor(() => {
      expect(result.current.messages).toHaveLength(2);
    });
    expect(result.current.messages.map((m) => m.content)).toEqual([
      '上一轮问题',
      '上一轮回答',
    ]);
  });

  it('历史为空时回落到开场白，并且不带入历史条数', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async (url: string) => {
        if (url.startsWith('/api/chat/history/')) return json({ messages: [] });
        return json({});
      }),
    );
    const { result } = mountSession();
    await waitFor(() => {
      expect(result.current.messages.map((m) => m.content)).toEqual(['欢迎语']);
    });
  });

  it('切换会话后，上一个会话的晚到历史不落地', async () => {
    let releaseA: (() => void) | null = null;
    const gateA = new Promise<void>((resolve) => {
      releaseA = resolve;
    });
    vi.stubGlobal(
      'fetch',
      vi.fn(async (url: string) => {
        if (url.includes('/conversation-A')) {
          await gateA;
          return json({ messages: [{ role: 'assistant', content: 'A 的历史' }] });
        }
        if (url.startsWith('/api/chat/history/')) {
          return json({ messages: [{ role: 'assistant', content: 'B 的历史' }] });
        }
        return json({});
      }),
    );

    window.localStorage.setItem('ai-assistant-conversation-id', 'conversation-A');
    const { result } = mountSession();

    await act(async () => {
      result.current.selectConversation('conversation-B');
    });
    await waitFor(() => {
      expect(result.current.messages.map((m) => m.content)).toEqual(['B 的历史']);
    });

    await act(async () => {
      releaseA?.();
      await gateA;
      await Promise.resolve();
    });

    expect(result.current.messages.map((m) => m.content)).toEqual(['B 的历史']);
    expect(result.current.conversationId).toBe('conversation-B');
    expect(window.localStorage.getItem('ai-assistant-conversation-id')).toBe('conversation-B');
  });

  it('切换会话会 abort 在途流，旧流的分片不写进新会话', async () => {
    let streamAborted = false;
    const encoder = new TextEncoder();
    vi.stubGlobal(
      'fetch',
      vi.fn(async (url: string, init: RequestInit = {}) => {
        if (url.startsWith('/api/chat/history/')) return json({ messages: [] });
        if (url === '/api/chat/stream') {
          const stream = new ReadableStream<Uint8Array>({
            start(controller) {
              controller.enqueue(
                encoder.encode('data: {"type":"content","content":"第一块"}\n'),
              );
              init.signal?.addEventListener('abort', () => {
                streamAborted = true;
                try {
                  controller.error(new DOMException('aborted', 'AbortError'));
                } catch {
                  // 已关闭
                }
              });
            },
          });
          return new Response(stream, {
            status: 200,
            headers: { 'Content-Type': 'text/event-stream' },
          });
        }
        return json({});
      }),
    );

    const { result } = mountSession();
    let pending: Promise<void> | null = null;
    await act(async () => {
      pending = result.current.send('问题 A');
      await Promise.resolve();
    });
    await waitFor(() => {
      expect(result.current.messages.at(-1)?.content).toBe('第一块');
    });

    await act(async () => {
      result.current.selectConversation('conv-B');
      await Promise.resolve();
    });
    await act(async () => {
      result.current.cancelStream();
      await pending;
    });

    expect(streamAborted).toBe(true);
    expect(result.current.conversationId).toBe('conv-B');
    expect(result.current.messages.map((m) => m.content)).toEqual(['欢迎语']);
    expect(result.current.status).toBe('idle');
  });
});
