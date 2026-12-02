import { afterEach, describe, expect, it, vi } from 'vitest';
import { writeSession } from '../../session/storage';
import { createSseBuffer, parseSseLine, streamSse } from './sse';

function sseResponse(chunks: string[]) {
  const encoder = new TextEncoder();
  const stream = new ReadableStream<Uint8Array>({
    start(controller) {
      for (const chunk of chunks) controller.enqueue(encoder.encode(chunk));
      controller.close();
    },
  });
  return new Response(stream, { status: 200, headers: { 'Content-Type': 'text/event-stream' } });
}

describe('SSE 传输', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('解析 data 行，忽略心跳与非法 JSON', () => {
    expect(parseSseLine('data: {"type":"content","content":"你好"}')).toMatchObject({
      type: 'content',
      content: '你好',
    });
    expect(parseSseLine(': keep-alive')).toBeNull();
    expect(parseSseLine('data: not-json')).toBeNull();
    expect(parseSseLine('')).toBeNull();
  });

  it('跨分块保留被截断的行', () => {
    const buffer = createSseBuffer();
    expect(buffer.push('data: {"type":"cont')).toEqual([]);
    const events = buffer.push('ent","content":"A"}\n');
    expect(events).toHaveLength(1);
    expect(events[0].content).toBe('A');
  });

  it('兼容 meta/content/done/error 事件与未知类型', async () => {
    writeSession('token-1', { username: 'admin' });
    const chunks = [
      'data: {"type":"meta","conversationId":"c-1"}\n',
      'data: {"type":"content","content":"查询"}\n',
      'data: {"type":"content","content":"结果"}\n',
      'data: {"type":"approval","approvalId":"APR-1103"}\n',
      'data: {"type":"done"}\n',
    ];
    const fetchMock = vi.fn(async () => sseResponse(chunks));
    vi.stubGlobal('fetch', fetchMock);

    const seen: string[] = [];
    let conversationId = '';
    await streamSse({
      body: { message: '查在途订单', conversationId: 'c-1' },
      onEvent: (event) => {
        seen.push(event.type);
        if (event.type === 'meta') conversationId = event.conversationId ?? '';
      },
    });

    expect(seen).toEqual(['meta', 'content', 'content', 'approval', 'done']);
    expect(conversationId).toBe('c-1');
    const [, init] = fetchMock.mock.calls[0] as unknown as [string, RequestInit];
    expect((init.headers as Record<string, string>).Authorization).toBe('Bearer token-1');
    expect((init.headers as Record<string, string>).Accept).toBe('text/event-stream');
    expect(init.method).toBe('POST');
  });

  it('先到的 content 先回调，不等整段结束', async () => {
    writeSession('token-1', { username: 'admin' });
    let controller: ReadableStreamDefaultController<Uint8Array> | undefined;
    const stream = new ReadableStream<Uint8Array>({
      start(streamController) {
        controller = streamController;
      },
    });
    vi.stubGlobal(
      'fetch',
      vi.fn(async () => new Response(stream, { status: 200, headers: { 'Content-Type': 'text/event-stream' } })),
    );
    const seen: string[] = [];
    const pending = streamSse({
      body: { message: 'hi' },
      onEvent: (event) => {
        if (event.content) seen.push(event.content);
      },
    });
    const encoder = new TextEncoder();
    controller?.enqueue(encoder.encode('data: {"type":"content","content":"甲"}\n\n'));
    await vi.waitFor(() => expect(seen).toEqual(['甲']));
    controller?.enqueue(encoder.encode('data: {"type":"content","content":"乙"}\n\n'));
    controller?.close();
    await pending;
    expect(seen).toEqual(['甲', '乙']);
  });

  it('error 事件带出可读信息', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => sseResponse(['data: {"type":"error","message":"模型超时"}\n'])));
    const events: Array<{ type: string; message?: string }> = [];
    await streamSse({ body: {}, onEvent: (event) => events.push(event) });
    expect(events[0]).toMatchObject({ type: 'error', message: '模型超时' });
  });

  it('401 与网络失败抛出可判定错误，且不自动重试', async () => {
    writeSession('sse-token', { username: 'user' });
    const unauthorized = vi.fn(async () => new Response('', { status: 401 }));
    vi.stubGlobal('fetch', unauthorized);
    await expect(streamSse({ body: {}, onEvent: () => undefined })).rejects.toMatchObject({
      status: 401,
      unauthorized: true,
    });
    expect(unauthorized).toHaveBeenCalledTimes(1);
    expect(window.localStorage.getItem('token')).toBeNull();

    const failed = vi.fn(async () => {
      throw new TypeError('network');
    });
    vi.stubGlobal('fetch', failed);
    await expect(streamSse({ body: {}, onEvent: () => undefined })).rejects.toMatchObject({ status: 0 });
    expect(failed).toHaveBeenCalledTimes(1);
  });

  it('AbortSignal 取消时标记 aborted', async () => {
    const controller = new AbortController();
    vi.stubGlobal('fetch', vi.fn(async () => {
      throw new DOMException('aborted', 'AbortError');
    }));
    await expect(
      streamSse({ body: {}, signal: controller.signal, onEvent: () => undefined }),
    ).rejects.toMatchObject({ aborted: true });
  });
});
