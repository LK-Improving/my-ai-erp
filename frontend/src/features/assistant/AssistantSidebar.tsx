import {
  ClearOutlined,
  ClockCircleOutlined,
  CloseOutlined,
  MessageOutlined,
  SendOutlined,
} from '@ant-design/icons';
import { useLocation } from '@umijs/max';
import { Badge, Button, Input, Tag, Tooltip, Typography } from 'antd';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import AssistantIcon from '../../components/AssistantIcon';
import { fetchPendingApprovals } from '../../services/approval';
import {
  buildChatStreamBody,
  buildSidebarMessage,
  resolveChatIdentity,
  SIDEBAR_HISTORY_LIMIT,
  type ChatMessage,
} from '../../services/chat';
import { ApiError } from '../../services/request/errors';
import { readToken, readUser } from '../../session/storage';
import ApprovalPanel from '../tool-approval/ApprovalPanel';
import ChatMessageList from './ChatMessageList';
import { useChatSession } from './useChatSession';
import styles from './AssistantSidebar.less';

const { Text } = Typography;

/** 侧栏会话键：旧版就是 `ai-sidebar-conversation-id`，与全页的键互不共享。 */
export const SIDEBAR_CONVERSATION_KEY = 'ai-sidebar-conversation-id';

/** 旧版页面上下文映射（frontend/src/components/AISidebar.jsx:21-32），文案保持原样。 */
const PAGE_CONTEXT: Record<string, string> = {
  '/': '首页',
  '/dashboard': 'Dashboard 数据看板',
  '/sales': '销售管理页面',
  '/inventory': '库存管理页面',
  '/ai-assistant': 'AI智能助手',
  '/login': '登录页面',
};

export function resolvePageContext(pathname: string): string {
  return PAGE_CONTEXT[pathname] || '当前页面: ' + pathname;
}

const QUICK_PROMPTS = [
  '本月销售情况怎么样',
  '销售部有多少员工',
  '库存预警有哪些',
  '采购流程怎么操作',
  '有哪些待审批',
];

function welcomeMessage(pageContext: string): ChatMessage {
  return {
    role: 'assistant',
    content: '您好！我是 AI 助手。您当前在**' + pageContext + '**，有什么可以帮您的？',
  };
}

/**
 * AI 浮动侧栏（旧版 AISidebar 的迁移）。
 *
 * 与旧版一致的部分：仅 /ai-assistant 之外出现、页面上下文前缀、20 条历史、
 * 待审批数每 15 秒轮询、审批面板入口、新对话重置。
 *
 * 收紧的部分（任务要求）：
 * - 关闭面板/切换会话/新建对话都 abort 在途流；旧流的分片不会再写进新会话；
 * - 新增取消按钮（旧版流式中没有任何取消入口，基线 §5.3 B06）；
 * - 身份用会话里的 user 显式计算，不在组件里散落 JSON.parse；
 * - 未登录时不发任何鉴权请求。
 */
export default function AssistantSidebar() {
  const location = useLocation();
  const pageContext = useMemo(() => resolvePageContext(location.pathname), [location.pathname]);
  const [open, setOpen] = useState(false);
  const [input, setInput] = useState('');
  const [showApproval, setShowApproval] = useState(false);
  const [pendingCount, setPendingCount] = useState(0);
  const historyLoadedRef = useRef(false);
  const endRef = useRef<HTMLDivElement | null>(null);

  const buildBody = useCallback((message: string, conversationId: string) => {
    const identity = resolveChatIdentity(readUser());
    return buildChatStreamBody(
      buildSidebarMessage(pageContext, message),
      conversationId,
      identity,
    );
  }, [pageContext]);

  const session = useChatSession({
    storageKey: SIDEBAR_CONVERSATION_KEY,
    idPrefix: 'sidebar-',
    historyLimit: SIDEBAR_HISTORY_LIMIT,
    // 侧栏只在第一次展开时拉历史（旧版 historyLoadedRef 语义）。
    loadHistoryOnMount: false,
    welcome: () => welcomeMessage(pageContext),
    buildBody,
  });
  const { messages, status, agentProgress, send, cancelStream, selectConversation } = session;
  const busy = status === 'thinking' || status === 'streaming';

  /** 展开时补拉历史：只做一次，后续由切换/发送自行管理。 */
  useEffect(() => {
    if (!open || historyLoadedRef.current) return;
    historyLoadedRef.current = true;
    void session.loadHistory(session.conversationIdRef.current, session.generationRef.current);
  }, [open, session]);

  /** 待审批数轮询：只在面板展开且有 token 时进行，旧版同样跟随 open。 */
  useEffect(() => {
    if (!open) return;
    if (!readToken()) return;
    let cancelled = false;
    const controller = new AbortController();
    const tick = async () => {
      try {
        const result = await fetchPendingApprovals(controller.signal);
        if (!cancelled) setPendingCount(result.count);
      } catch (error) {
        // 未授权/取消到这里就停：不重试、不弹错，旧版同样静默。
        if (error instanceof ApiError && error.unauthorized) return;
        if (error instanceof ApiError && error.aborted) return;
      }
    };
    void tick();
    const timer = setInterval(() => {
      void tick();
    }, 15000);
    return () => {
      cancelled = true;
      controller.abort();
      clearInterval(timer);
    };
  }, [open]);

  useEffect(() => {
    endRef.current?.scrollIntoView?.({ behavior: 'smooth' });
  }, [messages]);

  const previousPageContext = useRef(pageContext);
  const { setMessages } = session;
  useEffect(() => {
    const previous = previousPageContext.current;
    previousPageContext.current = pageContext;
    if (previous === pageContext) return;
    const previousWelcome = welcomeMessage(previous).content;
    setMessages((messages) =>
      messages.length === 1 && messages[0]?.content === previousWelcome
        ? [{ ...messages[0], content: welcomeMessage(pageContext).content }]
        : messages,
    );
  }, [pageContext, setMessages]);

  const handleSend = useCallback(
    (preset?: string) => {
      const text = (preset ?? input).trim();
      if (!text || busy) return;
      setInput('');
      void send(text);
    },
    [busy, input, send],
  );

  /** 新对话：旧版只改 id 不落库；这里同样在本地生成，并 abort 旧流。 */
  const handleNewChat = useCallback(() => {
    const nextId = 'sidebar-' + String(Date.now());
    selectConversation(nextId, { loadHistory: false });
    historyLoadedRef.current = true;
    session.setMessages([
      {
        ...welcomeMessage(pageContext),
        content: '您好！新对话已开始。您当前在**' + pageContext + '**，有什么可以帮您的？',
        id: 'sidebar-welcome-' + String(Date.now()),
      },
    ]);
    setInput('');
  }, [pageContext, selectConversation, session]);

  /** 关闭面板 = 流式中关闭，必须中止在途请求（任务要求）。 */
  const handleClose = useCallback(() => {
    cancelStream();
    setOpen(false);
  }, [cancelStream]);

  if (location.pathname === '/ai-assistant') return null;

  return (
    <>
      {!open ? (
        <Tooltip title="AI 助手" placement="left">
          <Badge dot={messages.length > 0} offset={[-4, 4]}>
            <Button
              type="primary"
              aria-label="打开 AI 助手"
              data-testid="ai-sidebar-launcher"
              onClick={() => setOpen(true)}
              className={styles.launcher}
            >
              <AssistantIcon className={styles.launcherIcon} size={26} />
            </Button>
          </Badge>
        </Tooltip>
      ) : null}

      {open ? (
        <div className={styles.panel} data-testid="ai-sidebar-panel">
          <div className={styles.header}>
            <div className={styles.headerTitle}>
              <AssistantIcon className={styles.headerIcon} />
              <Text strong className={styles.headerText}>AI 助手</Text>
              <Text className={styles.headerContext} title={pageContext}>
                · {pageContext}
              </Text>
            </div>
            <div className={styles.headerActions}>
              <Tooltip title="审批面板">
                <Badge count={pendingCount} size="small" offset={[-2, 2]}>
                  <Button
                    type="text"
                    size="small"
                    aria-label="审批面板"
                    data-testid="ai-sidebar-approval-entry"
                    icon={<ClockCircleOutlined />}
                    className={styles.headerButton}
                    onClick={() => setShowApproval(true)}
                  />
                </Badge>
              </Tooltip>
              <Tooltip title="新对话">
                <Button
                  type="text"
                  size="small"
                  aria-label="新对话"
                  icon={<ClearOutlined />}
                  className={styles.headerButton}
                  onClick={handleNewChat}
                />
              </Tooltip>
              <Tooltip title="关闭">
                <Button
                  type="text"
                  size="small"
                  aria-label="关闭 AI 助手"
                  data-testid="ai-sidebar-close"
                  icon={<CloseOutlined />}
                  className={styles.headerButton}
                  onClick={handleClose}
                />
              </Tooltip>
            </div>
          </div>

          <div className={styles.body}>
            {messages.length === 0 ? (
              <div className={styles.empty}>
                <MessageOutlined className={styles.emptyIcon} />
                <div className={styles.emptyText}>向 AI 提问，获取实时帮助</div>
                <div className={styles.prompts}>
                  {QUICK_PROMPTS.map((prompt) => (
                    <Tag
                      key={prompt}
                      color="blue"
                      className={styles.promptTag}
                      onClick={() => handleSend(prompt)}
                    >
                      {prompt}
                    </Tag>
                  ))}
                </div>
              </div>
            ) : null}
            <ChatMessageList
              messages={messages}
              status={status}
              agentProgress={agentProgress}
              variant="sidebar"
            />
            <div ref={endRef} />
          </div>

          <div className={styles.composer}>
            <div className={styles.composerRow}>
              <Input.TextArea
                value={input}
                onChange={(event) => setInput(event.target.value)}
                onPressEnter={(event) => {
                  if (!event.shiftKey) {
                    event.preventDefault();
                    handleSend();
                  }
                }}
                placeholder="输入问题... (Enter 发送)"
                autoSize={{ minRows: 1, maxRows: 3 }}
                disabled={busy}
                aria-label="侧栏输入框"
                data-testid="ai-sidebar-input"
                className={styles.textarea}
              />
              {busy ? (
                <Button
                  danger
                  icon={<CloseOutlined />}
                  aria-label="停止生成"
                  data-testid="ai-sidebar-cancel"
                  onClick={() => cancelStream()}
                  className={styles.sendButton}
                >
                  停止
                </Button>
              ) : (
                <Button
                  type="primary"
                  icon={<SendOutlined />}
                  aria-label="发送"
                  data-testid="ai-sidebar-send"
                  onClick={() => handleSend()}
                  className={styles.sendButton}
                />
              )}
            </div>
            <div className={styles.composerHint}>Enter 发送 · Shift+Enter 换行</div>
          </div>
        </div>
      ) : null}

      <ApprovalPanel
        visible={showApproval}
        onClose={() => setShowApproval(false)}
        onDecided={() => {
          if (!readToken()) return;
          void fetchPendingApprovals()
            .then((result) => setPendingCount(result.count))
            .catch(() => undefined);
        }}
      />
    </>
  );
}
