import { useCallback, useEffect, useRef, useState } from 'react';
import {
  createChatRequestId,
  fetchChatHistory,
  formatStreamError,
  interpretChatEvent,
  type ChatMessage,
  type ChatStreamBody,
} from '../../services/chat';
import { ApiError } from '../../services/request/errors';
import { streamSse } from '../../services/streaming/sse';

/**
 * 单个聊天入口的会话状态机（全页与侧栏各持一份，互不共享）。
 *
 * 旧版的真实故障（基线 README §5.3 B09）：history 请求发出后，用户已经看到流式回复，
 * 晚到的 history 仍然 setMessages(history)，把本轮的用户气泡和回复一起覆盖掉；
 * 全页的「新对话」不 abort 在途流（B08），旧流的分片还能继续写进新会话。
 *
 * 这里的约束只有一条但很硬：**每次会话切换都同时推进代次号并 abort 在途请求**，
 * 落状态前一律比对「这条请求发出时的 conversationId + generation 是否仍是当前值」。
 * 晚到的历史只补本地回合之前的记录，不替换正在更新的消息。
 */

export type ChatEntryMessage = ChatMessage & {
  /** 本地消息 id：只用于 React key 与测试定位，不发给后端。 */
  id: string;
};

export type ChatStreamStatus = 'idle' | 'thinking' | 'streaming' | 'error';

export type ChatAgentProgress = {
  activeAgent: string;
  message: string;
  phase: string;
};

export type UseChatSessionOptions = {
  /** 会话 id 的持久化键：全页与侧栏各用自己的旧 key。 */
  storageKey: string;
  /** 会话 id 前缀，保持旧版 `conv-` / `sidebar-` 的形态便于排查。 */
  idPrefix: string;
  /** 历史条数上限：全页 50、侧栏 20。 */
  historyLimit: number;
  /** 新鲜会话是否要拉一次历史（全页是，侧栏只在首次打开时）。 */
  loadHistoryOnMount: boolean;
  /** 空历史时展示的开场白，由入口按旧文案提供。 */
  welcome: () => ChatMessage;
  /** 发送前的请求体加工（身份、页面上下文前缀）。 */
  buildBody: (message: string, conversationId: string) => ChatStreamBody;
};

export function createConversationId(prefix: string, now: number = Date.now()): string {
  return prefix + String(now);
}

let localMessageSeq = 0;
function nextMessageId(prefix: string): string {
  localMessageSeq += 1;
  return prefix + '-' + String(localMessageSeq);
}

export function useChatSession(options: UseChatSessionOptions) {
  const {
    storageKey,
    idPrefix,
    historyLimit,
    loadHistoryOnMount,
    welcome,
    buildBody,
  } = options;

  const [conversationId, setConversationId] = useState<string>(() => {
    const stored = readStoredConversationId(storageKey);
    return stored || createConversationId(idPrefix);
  });
  const [messages, setMessages] = useState<ChatEntryMessage[]>([]);
  const [status, setStatus] = useState<ChatStreamStatus>('idle');
  const [agentProgress, setAgentProgress] = useState<ChatAgentProgress | null>(null);

  /** 当前会话 id 的同步镜像：异步回调里不要读 state。 */
  const conversationIdRef = useRef(conversationId);
  /** 请求代次：每次切换会话、新建、删除、取消都 +1；旧的异步回调据此失效。 */
  const generationRef = useRef(0);
  const firstTurnRef = useRef<{ userId: string; text: string; sentText: string; startedAt: number } | null>(null);
  /** 本轮请求的 controller；null 表示没有在途请求。 */
  const streamAbortRef = useRef<AbortController | null>(null);
  const unacknowledgedRef = useRef<ChatStreamBody | null>(null);
  const historyAbortRef = useRef<AbortController | null>(null);

  const messagePrefix = storageKey;

  /** 会话 id 持久化：仍然写旧 key，其他入口/旧版本可以继续读。 */
  useEffect(() => {
    writeStoredConversationId(storageKey, conversationId);
  }, [storageKey, conversationId]);

  /** 让所有在途请求失效：先推进代次，再 abort，顺序不能反。 */
  const invalidateInFlight = useCallback(() => {
    generationRef.current += 1;
    streamAbortRef.current?.abort();
    streamAbortRef.current = null;
    historyAbortRef.current?.abort();
    historyAbortRef.current = null;
    return generationRef.current;
  }, []);

  const welcomeMessages = useCallback((): ChatEntryMessage[] => {
    const first = welcome();
    return [{ ...first, id: nextMessageId(messagePrefix) }];
  }, [messagePrefix, welcome]);

  const loadHistory = useCallback(
    async (targetConversationId: string, generation: number) => {
      if (!targetConversationId) return;
      const controller = new AbortController();
      historyAbortRef.current?.abort();
      historyAbortRef.current = controller;
      const isCurrent = () => !controller.signal.aborted &&
        generation === generationRef.current && targetConversationId === conversationIdRef.current;
      try {
        const { messages: history } = await fetchChatHistory(targetConversationId, historyLimit, controller.signal);
        if (!isCurrent()) return;
        const turn = firstTurnRef.current;
        let limit = history.length;
        if (turn) {
          const overlap = history.findIndex((item) => {
            if (item.role !== 'user' || (item.content !== turn.text && item.content !== turn.sentText)) return false;
            const timestamp = Date.parse(item.timestamp ?? "");
            return !Number.isFinite(timestamp) || timestamp >= turn.startedAt;
          });
          if (overlap >= 0) limit = overlap;
        }
        const older = history.slice(0, limit).map((item) => ({ ...item, id: nextMessageId(messagePrefix) }));
        if (turn) {
          if (!older.length) return;
          setMessages((prev) => {
            const index = prev.findIndex((item) => item.id === turn.userId);
            return index < 0 ? prev : [...older, ...prev.slice(index)];
          });
        } else {
          setMessages(older.length ? older : welcomeMessages());
        }
      } catch (error) {
        if (error instanceof ApiError && error.aborted) return;
        if (!isCurrent() || firstTurnRef.current) return;
        setMessages(welcomeMessages());
      } finally {
        if (historyAbortRef.current === controller) historyAbortRef.current = null;
      }
    },
    [historyLimit, messagePrefix, welcomeMessages],
  );

  /** 首次挂载：按需拉历史（侧栏通过 loadHistoryOnMount=false 推迟到展开时）。 */
  const bootstrappedRef = useRef(false);
  const bootstrap = useCallback(() => {
    if (bootstrappedRef.current) return;
    bootstrappedRef.current = true;
    if (!loadHistoryOnMount) return;
    void loadHistory(conversationIdRef.current, generationRef.current);
  }, [loadHistory, loadHistoryOnMount]);

  useEffect(() => {
    bootstrap();
  }, [bootstrap]);

  /**
   * 切换会话：先失效在途请求（含 abort），再改 id；历史在新代次下重新拉。
   * 旧版全页在 loading 时直接 return，这里不允许——切换必须能发生，只是旧请求被作废。
   */
  const selectConversation = useCallback(
    (nextConversationId: string, opts: { loadHistory?: boolean } = {}) => {
      const shouldLoad = opts.loadHistory !== false;
      if (nextConversationId === conversationIdRef.current) {
        // 同一会话重复点击：不重拉历史，也不打断在途请求。
        return;
      }
      const generation = invalidateInFlight();
      conversationIdRef.current = nextConversationId;
      firstTurnRef.current = null;
      setConversationId(nextConversationId);
      setStatus('idle');
      setAgentProgress(null);
      setMessages(welcomeMessages());
      if (shouldLoad) void loadHistory(nextConversationId, generation);
    },
    [invalidateInFlight, loadHistory, welcomeMessages],
  );

  /**
   * meta 事件带回的会话 id：只在本代次内生效，且迁移到新 id 时不重拉历史
   * （历史就是本轮，重拉会把刚到的回复换掉）。
   */
  const adoptConversationId = useCallback((nextConversationId: string, generation: number) => {
    if (generation !== generationRef.current) return;
    if (!nextConversationId || nextConversationId === conversationIdRef.current) return;
    conversationIdRef.current = nextConversationId;
    setConversationId(nextConversationId);
  }, []);

  /** 中止当前流：用户点取消、关闭面板、切换会话都走这里。 */
  const cancelStream = useCallback(() => {
    const hadStream = streamAbortRef.current !== null;
    invalidateInFlight();
    setStatus('idle');
    setAgentProgress(null);
    return hadStream;
  }, [invalidateInFlight]);

  /**
   * 发送一条消息。
   * 落状态前一律校验 generation —— 晚到的 chunk / meta / done / error 直接丢弃，
   * 既不能污染新会话，也不能把新会话的 loading 清掉。
   */
  const send = useCallback(
    async (rawText: string) => {
      const text = rawText.trim();
      if (!text) return;
      if (streamAbortRef.current) return;

      const generation = generationRef.current;
      const requestConversationId = conversationIdRef.current;
      const controller = new AbortController();
      streamAbortRef.current = controller;

      const draft = buildBody(text, requestConversationId);
      const previous = unacknowledgedRef.current;
      const retry = previous?.conversationId === draft.conversationId && previous.message === draft.message
        && previous.userId === draft.userId && previous.tenantId === draft.tenantId;
      const body = { ...draft, requestId: (retry ? previous.requestId : undefined) ?? createChatRequestId() };
      unacknowledgedRef.current = body;
      const userId = nextMessageId(messagePrefix + '-u');
      firstTurnRef.current ??= { userId, text, sentText: body.message, startedAt: Date.now() };
      setAgentProgress(null);
      setStatus('thinking');
      const assistantId = nextMessageId(messagePrefix + '-a');
      setMessages((prev) => [
        ...prev,
        { id: userId, role: 'user', content: text },
        { id: assistantId, role: 'assistant', content: '' },
      ]);

      let received = false;
      let finished = false;
      const applyToAssistant = (mutate: (content: string) => string) => {
        if (generation !== generationRef.current) return;
        setMessages((prev) => {
          const index = prev.findIndex((item) => item.id === assistantId);
          if (index < 0) return prev;
          const next = prev.slice();
          next[index] = { ...next[index], content: mutate(next[index].content) };
          return next;
        });
      };

      try {
        await streamSse({
          body,
          signal: controller.signal,
          onEvent: (event) => {
            if (generation !== generationRef.current) return;
            const action = interpretChatEvent(event);
            if (action.kind === 'content') {
              received = true;
              setAgentProgress(null);
              setStatus('streaming');
              applyToAssistant((content) => content + action.content);
              return;
            }
            if (action.kind === 'progress') {
              if (!received && generation === generationRef.current) {
                setAgentProgress({
                  activeAgent: action.activeAgent,
                  message: action.message,
                  phase: action.phase,
                });
              }
              return;
            }
            if (action.kind === 'meta') {
              adoptConversationId(action.conversationId, generation);
              if (unacknowledgedRef.current === body) body.conversationId = action.conversationId;
              return;
            }
            if (action.kind === 'error') {
              setAgentProgress(null);
              applyToAssistant((content) =>
                content ? content : formatStreamError(action.message),
              );
              return;
            }
            if (action.kind === 'done') {
              finished = true;
              if (unacknowledgedRef.current === body) unacknowledgedRef.current = null;
            }
          },
        });
        if (generation === generationRef.current) {
          if (!received && !finished) {
            applyToAssistant((content) =>
              content ? content : '抱歉，系统暂时无法响应您的请求，请稍后再试。',
            );
          }
        }
      } catch (error) {
        if (error instanceof ApiError && error.aborted) return;
        if (generation !== generationRef.current) return;
        const detail = error instanceof Error ? error.message : '未知错误';
        applyToAssistant((content) => content || '请求失败: ' + detail);
        setAgentProgress(null);
        setStatus('error');
      } finally {
        if (streamAbortRef.current === controller) streamAbortRef.current = null;
        // 只在「还是本代次」时收尾，避免把新会话的 loading 清掉。
        if (generation === generationRef.current) {
          setStatus((prev) => (prev === 'error' ? 'error' : 'idle'));
          setAgentProgress(null);
        }
      }
    },
    [adoptConversationId, buildBody, messagePrefix],
  );

  /** 卸载（关闭面板/离开页面）时中止在途请求，防止回调落到已卸载的组件上。 */
  useEffect(() => {
    return () => {
      generationRef.current += 1;
      streamAbortRef.current?.abort();
      streamAbortRef.current = null;
      historyAbortRef.current?.abort();
      historyAbortRef.current = null;
    };
  }, []);

  return {
    conversationId,
    messages,
    status,
    agentProgress,
    conversationIdRef,
    generationRef,
    loadHistory,
    selectConversation,
    cancelStream,
    send,
    setMessages,
    /** 供测试与故障排查读取当前代次，不参与渲染。 */
    getGeneration: () => generationRef.current,
  };
}

function readStoredConversationId(storageKey: string): string {
  try {
    if (typeof window === 'undefined' || !window.localStorage) return '';
    const raw = window.localStorage.getItem(storageKey);
    return raw && raw.trim() ? raw : '';
  } catch {
    return '';
  }
}

function writeStoredConversationId(storageKey: string, conversationId: string): void {
  try {
    if (typeof window === 'undefined' || !window.localStorage) return;
    window.localStorage.setItem(storageKey, conversationId);
  } catch {
    // 隐私模式下写不进去不影响本次会话。
  }
}
