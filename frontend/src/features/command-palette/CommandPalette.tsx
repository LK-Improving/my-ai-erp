import {
  AccountBookOutlined,
  DashboardOutlined,
  DatabaseOutlined,
  RobotOutlined,
  SearchOutlined,
  ShoppingOutlined,
  TeamOutlined,
  ThunderboltOutlined,
  ToolOutlined,
  UserOutlined,
} from '@ant-design/icons';
import { useNavigate } from '@umijs/max';
import { Input, List, Modal, Space, Spin, Typography } from 'antd';
import type { ReactNode } from 'react';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import AssistantIcon from '../../components/AssistantIcon';
import { menuItems } from '../../layout/routeMeta';
import {
  createChatRequestId,
  resolveChatIdentity,
  resolvePaletteUserId,
  sendPaletteMessage,
} from '../../services/chat';
import { ApiError, toErrorMessage } from '../../services/request/errors';
import { readUser } from '../../session/storage';
import styles from './CommandPalette.less';

const { Text } = Typography;

/**
 * Ctrl/Cmd+K 命令面板（旧版 CommandPalette 的迁移）。
 *
 * 菜单项**不再手写 URL 表**：直接复用 layout/routeMeta 的 menuItems，
 * 它由 config/routes.ts 派生，与侧栏、快捷入口、标题同源。
 *
 * AI 执行走非流式 `POST /api/chat/send`（旧版同一端点），
 * 只认 `{ success, message }`；其余情况按旧版提示「无法解析该命令」。
 * 在途请求在关闭面板或再次执行时 abort，晚到的回执不会写进新的输入。
 */

const ICONS: Record<string, ReactNode> = {
  DashboardOutlined: <DashboardOutlined />,
  ShoppingOutlined: <ShoppingOutlined />,
  DatabaseOutlined: <DatabaseOutlined />,
  TeamOutlined: <TeamOutlined />,
  ToolOutlined: <ToolOutlined />,
  UserOutlined: <UserOutlined />,
  AccountBookOutlined: <AccountBookOutlined />,
  RobotOutlined: <AssistantIcon />,
};

/** 旧版用于补足关键词的检索词，路径与名称仍然来自路由数据。 */
const KEYWORD_HINTS: Record<string, string[]> = {
  '/dashboard': ['仪表盘', 'dashboard', '首页'],
  '/sales': ['销售', '订单', 'sales'],
  '/inventory': ['库存', '仓库', 'inventory', '补货'],
  '/purchase': ['采购', '供应商', 'purchase'],
  '/production': ['生产', '工单', 'production'],
  '/hr': ['人力', '员工', 'hr', '考勤'],
  '/finance': ['财务', '发票', 'finance'],
  '/ai-assistant': ['ai', '助手', 'assistant'],
};

type PaletteAction = {
  key: string;
  path: string;
  label: string;
  icon: ReactNode;
  keywords: string[];
};

function buildActions(): PaletteAction[] {
  return menuItems.map((item) => ({
    key: item.key,
    path: item.path,
    label: item.name,
    icon: item.icon ? ICONS[item.icon] ?? <RobotOutlined /> : <RobotOutlined />,
    keywords: [item.name, item.path, ...(KEYWORD_HINTS[item.path] ?? [])],
  }));
}

export default function CommandPalette() {
  const navigate = useNavigate();
  const [open, setOpen] = useState(false);
  const [query, setQuery] = useState('');
  const [loading, setLoading] = useState(false);
  const [aiResult, setAiResult] = useState('');
  const [selectedIndex, setSelectedIndex] = useState(0);
  const inputRef = useRef<HTMLInputElement | null>(null);
  const abortRef = useRef<AbortController | null>(null);
  const unacknowledgedRef = useRef<Parameters<typeof sendPaletteMessage>[0] | null>(null);
  const actions = useMemo(buildActions, []);

  // Ctrl/Cmd+K 开关；Escape 关闭。旧版用 ctrlKey||metaKey + key==='k'。
  useEffect(() => {
    const onKeyDown = (event: KeyboardEvent) => {
      if ((event.ctrlKey || event.metaKey) && String(event.key).toLowerCase() === 'k') {
        event.preventDefault();
        setOpen((prev) => !prev);
        return;
      }
      if (event.key === 'Escape') setOpen(false);
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, []);

  // 打开时清空状态并聚焦；关闭时中止在途 AI 请求。
  useEffect(() => {
    if (open) {
      setQuery('');
      setAiResult('');
      setSelectedIndex(0);
      const timer = setTimeout(() => inputRef.current?.focus(), 100);
      return () => clearTimeout(timer);
    }
    abortRef.current?.abort();
    abortRef.current = null;
    return undefined;
  }, [open]);

  const filteredActions = useMemo(() => {
    const keyword = query.trim();
    if (!keyword) return actions;
    const lower = keyword.toLowerCase();
    return actions.filter(
      (action) =>
        action.label.includes(keyword) ||
        action.keywords.some((item) => item.toLowerCase().includes(lower)),
    );
  }, [actions, query]);

  const executeCommand = useCallback(async (text: string) => {
    const message = text.trim();
    if (!message) return;
    abortRef.current?.abort();
    const controller = new AbortController();
    abortRef.current = controller;
    setLoading(true);
    setAiResult('');
    try {
      const user = readUser();
      const identity = resolveChatIdentity(user);
      // 旧版命令面板取 user.id，另两个入口取 user.username。
      const userId = resolvePaletteUserId(user);
      const previous = unacknowledgedRef.current;
      const retry = previous?.message === message && previous.userId === userId && previous.tenantId === identity.tenantId;
      const input = { message, userId, tenantId: identity.tenantId,
        requestId: (retry ? previous.requestId : undefined) ?? createChatRequestId() };
      unacknowledgedRef.current = input;
      const result = await sendPaletteMessage(input, controller.signal);
      if (abortRef.current !== controller) return;
      if (result.ok) unacknowledgedRef.current = null;
      setAiResult(result.ok ? result.message : '无法解析该命令，请尝试更具体的描述。');
    } catch (error) {
      if (abortRef.current !== controller) return;
      if (error instanceof ApiError && error.aborted) return;
      setAiResult('请求失败: ' + toErrorMessage(error, '未知错误'));
    } finally {
      if (abortRef.current === controller) {
        abortRef.current = null;
        setLoading(false);
      }
    }
  }, []);

  const go = useCallback(
    (path: string) => {
      setOpen(false);
      navigate(path);
    },
    [navigate],
  );

  const onInputKeyDown = useCallback(
    (event: React.KeyboardEvent<HTMLInputElement>) => {
      const total = filteredActions.length + (query.trim() ? 1 : 0);
      if (event.key === 'ArrowDown') {
        event.preventDefault();
        setSelectedIndex((prev) => Math.min(prev + 1, Math.max(total - 1, 0)));
        return;
      }
      if (event.key === 'ArrowUp') {
        event.preventDefault();
        setSelectedIndex((prev) => Math.max(prev - 1, 0));
        return;
      }
      if (event.key === 'Enter') {
        event.preventDefault();
        if (selectedIndex < filteredActions.length) {
          go(filteredActions[selectedIndex].path);
          return;
        }
        if (query.trim()) void executeCommand(query);
      }
    },
    [executeCommand, filteredActions, go, query, selectedIndex],
  );

  return (
    <Modal
      open={open}
      onCancel={() => setOpen(false)}
      footer={null}
      closable={false}
      width={600}
      className={styles.modal}
      styles={{ body: { padding: 0 } }}
      data-testid="command-palette"
    >
      <div className={styles.searchArea}>
        <Input
          ref={inputRef as never}
          prefix={<SearchOutlined className={styles.searchIcon} />}
          suffix={loading ? <Spin size="small" /> : <ThunderboltOutlined className={styles.boltIcon} />}
          placeholder="输入命令或自然语言，如「查上月销售趋势」「库存预警」..."
          value={query}
          onChange={(event) => {
            setQuery(event.target.value);
            setSelectedIndex(0);
            setAiResult('');
          }}
          onKeyDown={onInputKeyDown}
          size="large"
          allowClear
          className={styles.input}
          data-testid="command-palette-input"
        />
        <div className={styles.hint}>
          <Text type="secondary" className={styles.hintText}>
            Ctrl+K 打开/关闭 | Enter 执行 | ↑↓ 选择
          </Text>
        </div>
      </div>

      {aiResult ? (
        <div className={styles.aiResult} data-testid="command-palette-ai-result">
          <Space className={styles.aiResultHead}>
            <AssistantIcon className={styles.boltIcon} />
            <Text strong className={styles.aiResultTitle}>AI 回复</Text>
          </Space>
          <div className={styles.aiResultBody}>{aiResult}</div>
        </div>
      ) : null}

      <List
        size="small"
        className={styles.list}
        locale={{ emptyText: '没有匹配的页面' }}
        dataSource={filteredActions}
        renderItem={(item, index) => (
          <List.Item
            onClick={() => go(item.path)}
            onMouseEnter={() => setSelectedIndex(index)}
            className={index === selectedIndex ? styles.itemActive : styles.item}
            data-testid={'command-palette-item-' + item.key}
          >
            <Space>
              <span className={styles.itemIcon}>{item.icon}</span>
              <Text>{item.label}</Text>
            </Space>
            <Text type="secondary" className={styles.itemPath}>
              {item.path}
            </Text>
          </List.Item>
        )}
      />

      {query.trim() ? (
        <div
          onClick={() => void executeCommand(query)}
          onMouseEnter={() => setSelectedIndex(filteredActions.length)}
          className={
            selectedIndex === filteredActions.length ? styles.aiRowActive : styles.aiRow
          }
          data-testid="command-palette-ai-row"
        >
          <ThunderboltOutlined className={styles.boltIcon} />
          <Text>
            AI 执行：<Text strong>{'"' + query + '"'}</Text>
          </Text>
        </div>
      ) : null}
    </Modal>
  );
}
