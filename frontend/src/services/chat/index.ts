import { requestJson } from '../request/client';
import type { SseEvent } from '../streaming/sse';

/**
 * 聊天域服务：路径、请求体字段、响应读取方式与旧版逐条对应
 * （基线 README §5.2 / §5.3；旧实现 frontend/src/pages/AIAssistantPage.jsx、
 * components/AISidebar.jsx、CommandPalette.jsx）。
 *
 * 这里只做「把旧契约搬到共享传输层」这一件事：
 * - Bearer 与 401 清理交给 src/services/request/client.ts，不另写头；
 * - 取消一律走 AbortSignal，由调用方持有 controller；
 * - 不自动重试任何请求：发送、建会话、改名、删除都是显式用户动作。
 */

/** 旧版会话来源标记：全页是 assistant；侧栏旧版不传 source，走后端默认。 */
export type ChatSource = 'assistant';

export type ChatRole = 'user' | 'assistant' | 'system' | string;

export type ChatMessage = {
  role: ChatRole;
  content: string;
  timestamp?: string;
};

export type ChatHistoryItem = {
  role?: string;
  content?: string;
  [key: string]: unknown;
};

export type ChatConversation = {
  conversationId: string;
  title?: string;
  updatedAt?: string;
  source?: string;
  [key: string]: unknown;
};

export type ChatIdentity = {
  userId: string;
  tenantId: string;
};

/** 旧版缺省身份：`user.username || 'demo-user'`、`user.tenantId || 'demo-tenant'`。 */
export const DEMO_USER_ID = 'demo-user';
export const DEMO_TENANT_ID = 'demo-tenant';

/** 三个入口各自的历史条数上限，与旧版调用点一致，不要合并成一张常量表。 */
export const ASSISTANT_HISTORY_LIMIT = 50;
export const ASSISTANT_SESSION_LIMIT = 50;
export const SIDEBAR_HISTORY_LIMIT = 20;

export type ChatSessionUser = {
  id?: string;
  username?: string;
  tenantId?: string;
};

/** 身份归一化：只读会话里的 user，不发起请求。 */
export function resolveChatIdentity(user: ChatSessionUser | null | undefined): ChatIdentity {
  const username = typeof user?.username === 'string' ? user.username : '';
  const tenantId = typeof user?.tenantId === 'string' ? user.tenantId : '';
  return {
    userId: username || DEMO_USER_ID,
    tenantId: tenantId || DEMO_TENANT_ID,
  };
}

/**
 * 命令面板的 userId 口径与另两个入口**不同**：旧版 CommandPalette 取 `user.id`，
 * 不是 `user.username`。保留差异，避免把三处身份悄悄统一成一种。
 */
export function resolvePaletteUserId(user: ChatSessionUser | null | undefined): string {
  const id = typeof user?.id === 'string' ? user.id : '';
  return id || DEMO_USER_ID;
}

/** 旧版全页与侧栏的流请求体字段：message / conversationId / userId / tenantId。 */
export type ChatStreamBody = {
  message: string;
  conversationId: string;
  userId: string;
  tenantId: string;
  requestId?: string;
};

export function buildChatStreamBody(
  message: string,
  conversationId: string,
  identity: ChatIdentity,
): ChatStreamBody {
  return {
    message,
    conversationId,
    userId: identity.userId,
    tenantId: identity.tenantId,
  };
}

export type ChatHistoryResult = {
  messages: ChatMessage[];
  /** 原始 messages 数组长度；用于区分「后端没有历史」和「后端有历史但全都不可用」。 */
  rawCount: number;
};

/**
 * `GET /api/chat/history/{id}?maxMessages=n`，响应 `{ messages: [{role, content}] }`。
 *
 * 旧版把「缺少 role 或 content」的条目直接过滤掉；这里保持同一过滤口径，
 * 只额外把原始条数交回调用方，便于调用方判断空历史（而不是静默当成功）。
 */
export async function fetchChatHistory(
  conversationId: string,
  maxMessages: number,
  signal?: AbortSignal,
): Promise<ChatHistoryResult> {
  const { data } = await requestJson<{ messages?: ChatHistoryItem[] }>(
    '/chat/history/' + encodeURIComponent(conversationId) + '?maxMessages=' + String(maxMessages),
    { signal },
  );
  const raw = Array.isArray(data?.messages) ? data.messages : [];
  const messages: ChatMessage[] = [];
  for (const item of raw) {
    if (!item || typeof item !== 'object') continue;
    if (typeof item.role !== 'string' || !item.role) continue;
    if (typeof item.content !== 'string' || !item.content) continue;
    messages.push({
      role: item.role,
      content: item.content,
      ...(typeof item.timestamp === 'string' ? { timestamp: item.timestamp } : {}),
    });
  }
  return { messages, rawCount: raw.length };
}

/** `GET /api/chat/conversations?userId&tenantId&source&limit`，响应 `{ sessions: [...] }`。 */
export async function fetchChatConversations(options: {
  identity: ChatIdentity;
  source: ChatSource;
  limit: number;
  signal?: AbortSignal;
}): Promise<ChatConversation[]> {
  const params = new URLSearchParams({
    userId: options.identity.userId,
    tenantId: options.identity.tenantId,
    source: options.source,
    limit: String(options.limit),
  });
  const { data } = await requestJson<{ sessions?: ChatConversation[] }>(
    '/chat/conversations?' + params.toString(),
    { signal: options.signal },
  );
  const sessions = Array.isArray(data?.sessions) ? data.sessions : [];
  return sessions.filter(
    (session): session is ChatConversation =>
      Boolean(session) && typeof session.conversationId === 'string' && session.conversationId !== '',
  );
}

/**
 * `POST /api/chat/conversations`，响应 `{ session: { conversationId } }`。
 * 旧版在建会话失败时回落到本地生成的 id，而不是报错——回落由调用方决定，这里如实返回 null。
 */
export async function createChatConversation(options: {
  identity: ChatIdentity;
  source: ChatSource;
  title: string;
  signal?: AbortSignal;
}): Promise<string | null> {
  const { data } = await requestJson<{ session?: { conversationId?: string } }>(
    '/chat/conversations',
    {
      method: 'POST',
      body: {
        userId: options.identity.userId,
        tenantId: options.identity.tenantId,
        source: options.source,
        title: options.title,
      },
      signal: options.signal,
    },
  );
  const conversationId = data?.session?.conversationId;
  return typeof conversationId === 'string' && conversationId ? conversationId : null;
}

/** `PUT /api/chat/conversations/{id}`，请求体 `{ title, userId }`；响应内容旧版不读。 */
export async function renameChatConversation(
  conversationId: string,
  title: string,
  identity: ChatIdentity,
  signal?: AbortSignal,
): Promise<void> {
  await requestJson('/chat/conversations/' + encodeURIComponent(conversationId), {
    method: 'PUT',
    body: { title, userId: identity.userId },
    signal,
  });
}

/** `DELETE /api/chat/conversations/{id}?userId`；响应内容旧版不读。 */
export async function deleteChatConversation(
  conversationId: string,
  identity: ChatIdentity,
  signal?: AbortSignal,
): Promise<void> {
  const params = new URLSearchParams({ userId: identity.userId });
  await requestJson(
    '/chat/conversations/' + encodeURIComponent(conversationId) + '?' + params.toString(),
    { method: 'DELETE', signal },
  );
}

export function createChatRequestId(): string | undefined {
  const crypto = globalThis.crypto;
  if (crypto?.randomUUID) return crypto.randomUUID();
  if (!crypto?.getRandomValues) return undefined;
  const bytes = crypto.getRandomValues(new Uint8Array(16));
  bytes[6] = (bytes[6] & 0x0f) | 0x40;
  bytes[8] = (bytes[8] & 0x3f) | 0x80;
  const hex = Array.from(bytes, (byte) => byte.toString(16).padStart(2, '0')).join('');
  return [hex.slice(0, 8), hex.slice(8, 12), hex.slice(12, 16), hex.slice(16, 20), hex.slice(20)].join('-');
}

export type PaletteChatResult = {
  ok: boolean;
  message: string;
};

/**
 * 命令面板 `POST /api/chat/send`：非流式、一次性 JSON。
 * 旧版只认 `success && message`，其余一律提示「无法解析该命令」；这里把判定结果交回调用方。
 */
export async function sendPaletteMessage(
  input: { message: string; userId: string; tenantId: string; requestId?: string },
  signal?: AbortSignal,
): Promise<PaletteChatResult> {
  const { data } = await requestJson<{ success?: boolean; message?: string }>('/chat/send', {
    method: 'POST',
    body: { message: input.message, userId: input.userId, tenantId: input.tenantId,
      requestId: input.requestId ?? createChatRequestId() },
    signal,
  });
  const message = typeof data?.message === 'string' ? data.message : '';
  if (data?.success === true && message) return { ok: true, message };
  return { ok: false, message: '' };
}

/** 侧栏请求体在原文前注入页面上下文前缀——这是旧版行为，不是提示词美化。 */
export function buildSidebarMessage(pageContext: string, text: string): string {
  return '[当前页面上下文: ' + pageContext + ']\n' + text;
}

/**
 * 把一条 SSE 事件翻译成调用方要做的动作。
 *
 * 只做「旧版认得的几类事件」的类型收窄，不合成、不改写服务端事件：
 * content / agent_progress / meta / done / error 之外一律 `ignore`。
 * 真正的会话隔离（这条事件属不属于当前会话、当前代次）由调用方按自己的 key 判定，
 * 不能在这一层猜——同一个事件可能来自上一代请求。
 */
export type ChatStreamAction =
  | { kind: 'content'; content: string }
  | { kind: 'progress'; activeAgent: string; message: string; phase: string }
  | { kind: 'meta'; conversationId: string }
  | { kind: 'done' }
  | { kind: 'error'; message: string }
  | { kind: 'ignore' };

export function interpretChatEvent(event: SseEvent): ChatStreamAction {
  const raw = event.raw ?? {};
  switch (event.type) {
    case 'content': {
      const content = typeof event.content === 'string' ? event.content : '';
      return content ? { kind: 'content', content } : { kind: 'ignore' };
    }
    case 'agent_progress': {
      const activeAgent = typeof raw.activeAgent === 'string' ? raw.activeAgent : '';
      const message = typeof raw.message === 'string' ? raw.message : '';
      const phase = typeof raw.phase === 'string' ? raw.phase : '';
      return { kind: 'progress', activeAgent, message, phase };
    }
    case 'meta': {
      const conversationId = typeof event.conversationId === 'string' ? event.conversationId : '';
      return conversationId ? { kind: 'meta', conversationId } : { kind: 'ignore' };
    }
    case 'done':
      return { kind: 'done' };
    case 'error':
      return { kind: 'error', message: event.message || '未知错误' };
    default:
      return { kind: 'ignore' };
  }
}

/** 旧版错误气泡文案：`错误: {message}`。 */
export function formatStreamError(message: string): string {
  return '错误: ' + (message || '未知错误');
}
