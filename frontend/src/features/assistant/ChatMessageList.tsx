import { ThunderboltOutlined, UserOutlined } from '@ant-design/icons';
import { Tag } from 'antd';
import AnalysisMarkdown from '../../components/AnalysisMarkdown';
import AssistantIcon from '../../components/AssistantIcon';
import type { ChatAgentProgress, ChatEntryMessage, ChatStreamStatus } from './useChatSession';
import styles from './ChatMessageList.less';

/**
 * 全页与侧栏共用的消息渲染。两个入口的气泡样式不同，但「什么时候显示占位文案」必须一致：
 * - 有回复内容就渲染 Markdown（AnalysisMarkdown 里已禁用 raw HTML）；
 * - 没有内容但收到 agent_progress 就显示进度；
 * - 都没有、且是最后一条助手消息、且流还在跑，才显示「正在思考…」。
 */

export type ChatMessageListProps = {
  messages: ChatEntryMessage[];
  status: ChatStreamStatus;
  agentProgress: ChatAgentProgress | null;
  /** 气泡 + agent row 的容器类名，由各入口传自己的样式。 */
  variant: 'page' | 'sidebar';
};

export function AgentProgressRow({ progress }: { progress: ChatAgentProgress }) {
  return (
    <div className={styles.progress} data-testid="chat-agent-progress">
      <ThunderboltOutlined />
      <span>
        {progress.activeAgent
          ? progress.activeAgent + ' 正在处理...'
          : progress.message || '正在分析...'}
      </span>
      {progress.phase ? (
        <Tag color="blue">
          {progress.phase}
        </Tag>
      ) : null}
    </div>
  );
}

function isLive(status: ChatStreamStatus): boolean {
  return status === 'thinking' || status === 'streaming';
}

export default function ChatMessageList({
  messages,
  status,
  agentProgress,
  variant,
}: ChatMessageListProps) {
  const live = isLive(status);
  return (
    <div className={variant === 'sidebar' ? styles.messages + ' ' + styles.sidebar : styles.messages} data-testid="chat-messages">
      {agentProgress ? <AgentProgressRow progress={agentProgress} /> : null}
      {messages.map((message, index) => {
        const isUser = message.role === 'user';
        const isLast = index === messages.length - 1;
        const showThinking = !isUser && isLast && !message.content && live;
        const showCursor = !isUser && isLast && live && Boolean(message.content);
        return (
          <div
            key={message.id}
            className={isUser ? styles.row + ' ' + styles.userRow : styles.row}
          >
            <div
              className={showCursor ? styles.bubble + ' ' + styles.streaming : styles.bubble}
              data-role={isUser ? 'user' : 'assistant'}
            >
              {variant === 'page' ? (
                <div className={styles.meta}>
                  {isUser ? <UserOutlined /> : <AssistantIcon />}
                  {' '}
                  {isUser ? '您' : 'AI助手'}
                </div>
              ) : null}
              {isUser ? (
                <span>{message.content}</span>
              ) : message.content ? (
                <AnalysisMarkdown
                  content={message.content}
                  testId={'chat-markdown-' + message.id}
                />
              ) : agentProgress ? (
                <span className={styles.bubbleFeedback}>
                  <ThunderboltOutlined />{' '}
                  {agentProgress.activeAgent || '正在处理'}...
                </span>
              ) : showThinking ? (
                <span className={styles.bubbleFeedback}>正在思考...</span>
              ) : null}
            </div>
          </div>
        );
      })}
    </div>
  );
}
