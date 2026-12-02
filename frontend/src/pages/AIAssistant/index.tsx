import { CloseOutlined, SendOutlined } from '@ant-design/icons';
import { Button, Drawer, Input, Space } from 'antd';
import PurchaseDrafts from '../../features/tool-approval/PurchaseDrafts';
import SalesDrafts from '../../features/tool-approval/SalesDrafts';
import { useCallback, useEffect, useRef, useState } from 'react';
import {
  buildChatStreamBody,
  createChatConversation,
  deleteChatConversation,
  fetchChatConversations,
  renameChatConversation,
  resolveChatIdentity,
  ASSISTANT_HISTORY_LIMIT,
  ASSISTANT_SESSION_LIMIT,
  type ChatConversation,
  type ChatMessage,
  type ChatSource,
} from '../../services/chat';
import { toErrorMessage } from '../../services/request/errors';
import { readUser } from '../../session/storage';
import ChatMessageList from '../../features/assistant/ChatMessageList';
import ConversationHistorySidebar from '../../features/assistant/ConversationHistorySidebar';
import { useChatSession } from '../../features/assistant/useChatSession';
import styles from './index.less';

/** 全页会话键：与侧栏的 `ai-sidebar-conversation-id` 互不共享（基线 §5.4 B13）。 */
export const ASSISTANT_CONVERSATION_KEY = 'ai-assistant-conversation-id';

const SOURCE: ChatSource = 'assistant';

function welcomeMessage(): ChatMessage {
  return {
    role: 'assistant',
    content:
      '您好！我是AI智能助手，有什么可以帮助您的吗？您可以问我关于销售、库存、采购、生产等方面的问题。',
  };
}

/**
 * AI 助手全页（旧版 AIAssistantPage 的迁移）。
 *
 * 保持：50 条历史、assistant 来源的会话列表、新建/重命名/删除会话的端点与请求体、
 * 流式请求体（全页不注入页面上下文前缀）。
 *
 * 收紧（本任务的核心修复）：
 * - 切换/新建/删除会话都先推进代次再 abort 在途流与在途历史（旧版全页没有 .abort()）；
 * - 晚到的历史不会覆盖已经可见的本轮用户消息和回复（基线 §5.3 B09 的实测故障）；
 * - 旧流的 chunk / meta / done / error 不会写进新会话，也不会清掉新会话的 loading；
 * - 新增停止生成按钮（旧版流式中没有任何取消入口）。
 *
 * 本页不渲染浮动侧栏：AssistantSidebar 在 /ai-assistant 上返回 null，
 * 且全局入口由 app.tsx 的 rootContainer 只挂一次。
 */
export default function AIAssistantPage() {
  const [input, setInput] = useState('');
  const [showDrafts, setShowDrafts] = useState(false);
  const [showPurchaseDrafts, setShowPurchaseDrafts] = useState(false);
  const [sessions, setSessions] = useState<ChatConversation[]>([]);
  const [sessionsLoading, setSessionsLoading] = useState(false);
  const sessionsAbortRef = useRef<AbortController | null>(null);
  const endRef = useRef<HTMLDivElement | null>(null);

  const buildBody = useCallback((message: string, conversationId: string) =>
    buildChatStreamBody(message, conversationId, resolveChatIdentity(readUser())), []);

  const session = useChatSession({
    storageKey: ASSISTANT_CONVERSATION_KEY,
    idPrefix: 'conv-',
    historyLimit: ASSISTANT_HISTORY_LIMIT,
    loadHistoryOnMount: true,
    welcome: welcomeMessage,
    buildBody,
  });
  const { messages, status, agentProgress, send, cancelStream, selectConversation } = session;
  const busy = status === 'thinking' || status === 'streaming';

  const loadSessions = useCallback(async () => {
    sessionsAbortRef.current?.abort();
    const controller = new AbortController();
    sessionsAbortRef.current = controller;
    setSessionsLoading(true);
    try {
      const list = await fetchChatConversations({
        identity: resolveChatIdentity(readUser()),
        source: SOURCE,
        limit: ASSISTANT_SESSION_LIMIT,
        signal: controller.signal,
      });
      if (sessionsAbortRef.current !== controller) return;
      setSessions(list);
    } catch {
      // 旧版同样只 console.error 并保持列表不变，不弹错、不重试。
    } finally {
      if (sessionsAbortRef.current === controller) {
        sessionsAbortRef.current = null;
        setSessionsLoading(false);
      }
    }
  }, []);

  useEffect(() => {
    void loadSessions();
    return () => {
      sessionsAbortRef.current?.abort();
      sessionsAbortRef.current = null;
    };
  }, [loadSessions]);

  useEffect(() => {
    endRef.current?.scrollIntoView?.({ behavior: 'smooth' });
  }, [messages]);

  const handleSend = useCallback(() => {
    const text = input.trim();
    if (!text || busy) return;
    setInput('');
    void send(text).then(() => loadSessions());
  }, [busy, input, loadSessions, send]);

  /** 新建对话：旧版 POST /api/chat/conversations；失败回落本地 id，不回滚用户输入。 */
  const handleNewConversation = useCallback(async () => {
    const identity = resolveChatIdentity(readUser());
    let nextId = 'conv-' + String(Date.now());
    try {
      const created = await createChatConversation({
        identity,
        source: SOURCE,
        title: '新对话',
      });
      if (created) nextId = created;
    } catch (error) {
      if (!(error instanceof Error && error.name === 'ApiError')) {
        // 旧版：创建失败就回落到本地生成的会话 id，不打断用户。
      }
    }
    // 切换即推进代次并 abort 旧流——旧版全页在 loading 时什么都不做，这里必须作废旧请求。
    selectConversation(nextId, { loadHistory: false });
    session.setMessages([
      {
        ...welcomeMessage(),
        content: '新对话已开始，有什么可以帮助您的吗？',
        id: 'welcome-' + String(Date.now()),
      },
    ]);
    setInput('');
    await loadSessions();
  }, [loadSessions, selectConversation, session]);

  const handleSelect = useCallback(
    (id: string) => {
      selectConversation(id, { loadHistory: true });
    },
    [selectConversation],
  );

  const handleRename = useCallback(
    (id: string, title: string) => {
      const identity = resolveChatIdentity(readUser());
      void renameChatConversation(id, title, identity)
        .then(() => loadSessions())
        .catch(() => undefined);
    },
    [loadSessions],
  );

  const handleDelete = useCallback(
    (id: string) => {
      const identity = resolveChatIdentity(readUser());
      void deleteChatConversation(id, identity)
        .then(async () => {
          if (id === session.conversationIdRef.current) {
            const remaining = sessions.filter((item) => item.conversationId !== id);
            if (remaining.length > 0) {
              selectConversation(remaining[0].conversationId, { loadHistory: true });
            } else {
              await handleNewConversation();
            }
          }
          await loadSessions();
        })
        .catch((error) => {
          // 删除失败保持列表不变，与服务端文案一致，不重试。
          void toErrorMessage(error, '删除会话失败');
        });
    },
    [handleNewConversation, loadSessions, selectConversation, session, sessions],
  );

  const handleKeyDown = useCallback(
    (event: React.KeyboardEvent<HTMLTextAreaElement>) => {
      if (event.key === 'Enter' && !event.shiftKey) {
        event.preventDefault();
        handleSend();
      }
    },
    [handleSend],
  );

  return (
    <div className={styles.root} data-testid="ai-assistant-page">
      <ConversationHistorySidebar
        sessions={sessions}
        activeConversationId={session.conversationId}
        loading={sessionsLoading}
        onSelect={handleSelect}
        onCreate={() => void handleNewConversation()}
        onRename={handleRename}
        onDelete={handleDelete}
      />
      <div className={styles.main}>
        <div style={{ padding: '8px 16px' }}>
          <Space size="small">
            <Button size="small" onClick={() => setShowDrafts(true)}>销售草稿</Button>
            <Button size="small" onClick={() => setShowPurchaseDrafts(true)}>采购草稿</Button>
          </Space>
        </div>
        <Drawer title="销售草稿" open={showDrafts} onClose={() => setShowDrafts(false)}>
          {showDrafts && <SalesDrafts />}
        </Drawer>
        <Drawer title="采购草稿" open={showPurchaseDrafts} onClose={() => setShowPurchaseDrafts(false)}>
          {showPurchaseDrafts && <PurchaseDrafts />}
        </Drawer>
        <div className={styles.scroll}>
          <div className={styles.scrollInner}>
            <ChatMessageList
              messages={messages}
              status={status}
              agentProgress={agentProgress}
              variant="page"
            />
            <div ref={endRef} />
          </div>
        </div>
        <div className={styles.composer}>
          <Space.Compact className={styles.composerInner}>
            <Input.TextArea
              size="large"
              placeholder="输入您的问题... (Enter 发送, Shift+Enter 换行)"
              value={input}
              onChange={(event) => setInput(event.target.value)}
              onKeyDown={handleKeyDown}
              disabled={busy}
              autoSize={{ minRows: 1, maxRows: 4 }}
              aria-label="发送消息"
              data-testid="ai-assistant-input"
              className={styles.textarea}
            />
            {busy ? (
              <Button
                danger
                size="large"
                icon={<CloseOutlined />}
                onClick={() => cancelStream()}
                aria-label="停止生成"
                data-testid="ai-assistant-cancel"
                className={styles.sendButton}
              >
                停止
              </Button>
            ) : (
              <Button
                type="primary"
                size="large"
                icon={<SendOutlined />}
                onClick={handleSend}
                aria-label="发送"
                data-testid="ai-assistant-send"
                className={styles.sendButton}
              >
                发送
              </Button>
            )}
          </Space.Compact>
        </div>
      </div>
    </div>
  );
}
