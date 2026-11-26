import {
  CheckOutlined,
  CloseOutlined,
  DeleteOutlined,
  EditOutlined,
  MessageOutlined,
  PlusOutlined,
} from '@ant-design/icons';
import { Button, Empty, Input, List, Popconfirm, Spin, Typography } from 'antd';
import { useState } from 'react';
import type { ChatConversation } from '../../services/chat';
import styles from './ConversationHistorySidebar.less';

const { Text } = Typography;

/** 旧版相对时间文案（frontend/src/components/ConversationHistorySidebar.jsx:14-27）。 */
export function formatRelativeTime(isoString: string | undefined): string {
  if (!isoString) return '';
  const date = new Date(isoString);
  if (Number.isNaN(date.getTime())) return '';
  const diffMs = Date.now() - date.getTime();
  const diffMin = Math.floor(diffMs / 60000);
  if (diffMin < 1) return '刚刚';
  if (diffMin < 60) return diffMin + ' 分钟前';
  const diffHour = Math.floor(diffMin / 60);
  if (diffHour < 24) return diffHour + ' 小时前';
  const diffDay = Math.floor(diffHour / 24);
  if (diffDay < 7) return diffDay + ' 天前';
  return date.toLocaleDateString();
}

export type ConversationHistorySidebarProps = {
  sessions: ChatConversation[];
  activeConversationId: string;
  loading: boolean;
  onSelect: (id: string) => void;
  onCreate: () => void;
  onRename: (id: string, title: string) => void;
  onDelete: (id: string) => void;
};

export default function ConversationHistorySidebar({
  sessions,
  activeConversationId,
  loading,
  onSelect,
  onCreate,
  onRename,
  onDelete,
}: ConversationHistorySidebarProps) {
  const [editingId, setEditingId] = useState<string | null>(null);
  const [editingTitle, setEditingTitle] = useState('');

  return (
    <div className={styles.root} data-testid="conversation-history">
      <div className={styles.header}>
        <Button type="primary" icon={<PlusOutlined />} block onClick={onCreate} data-testid="conversation-create">
          新对话
        </Button>
      </div>
      <div className={styles.body}>
        {loading ? (
          <div className={styles.loading}>
            <Spin size="small" />
          </div>
        ) : sessions.length === 0 ? (
          <Empty
            image={Empty.PRESENTED_IMAGE_SIMPLE}
            description="暂无历史会话"
            className={styles.empty}
          />
        ) : (
          <List
            dataSource={sessions}
            renderItem={(session) => {
              const isActive = session.conversationId === activeConversationId;
              const isEditing = editingId === session.conversationId;
              return (
                <List.Item
                  data-testid={'conversation-item-' + session.conversationId}
                  className={isActive ? styles.itemActive : styles.item}
                  onClick={() => {
                    if (!isEditing) onSelect(session.conversationId);
                  }}
                  actions={
                    isEditing
                      ? []
                      : [
                          <Button
                            key="edit"
                            type="text"
                            size="small"
                            icon={<EditOutlined />}
                            aria-label="重命名会话"
                            onClick={(event) => {
                              event.stopPropagation();
                              setEditingId(session.conversationId);
                              setEditingTitle(session.title ?? '');
                            }}
                          />,
                          <Popconfirm
                            key="delete"
                            title="确定删除此会话？"
                            description="删除后消息记录不可恢复"
                            okText="删除"
                            cancelText="取消"
                            onConfirm={() => onDelete(session.conversationId)}
                            onCancel={(event) => event?.stopPropagation()}
                          >
                            <Button
                              type="text"
                              size="small"
                              danger
                              icon={<DeleteOutlined />}
                              aria-label="删除会话"
                              onClick={(event) => event.stopPropagation()}
                            />
                          </Popconfirm>,
                        ]
                  }
                >
                  <List.Item.Meta
                    avatar={
                      <MessageOutlined
                        className={isActive ? styles.avatarActive : styles.avatar}
                      />
                    }
                    title={
                      isEditing ? (
                        <div
                          className={styles.editRow}
                          onClick={(event) => event.stopPropagation()}
                        >
                          <Input
                            size="small"
                            value={editingTitle}
                            maxLength={50}
                            autoFocus
                            data-testid="conversation-title-input"
                            onChange={(event) => setEditingTitle(event.target.value)}
                            onKeyDown={(event) => {
                              if (event.key === 'Enter') {
                                const title = editingTitle.trim();
                                if (title) onRename(session.conversationId, title);
                                setEditingId(null);
                                setEditingTitle('');
                              }
                              if (event.key === 'Escape') {
                                setEditingId(null);
                                setEditingTitle('');
                              }
                            }}
                          />
                          <Button
                            type="text"
                            size="small"
                            icon={<CheckOutlined />}
                            aria-label="确认重命名"
                            onClick={(event) => {
                              event.stopPropagation();
                              const title = editingTitle.trim();
                              if (title) onRename(session.conversationId, title);
                              setEditingId(null);
                              setEditingTitle('');
                            }}
                          />
                          <Button
                            type="text"
                            size="small"
                            icon={<CloseOutlined />}
                            aria-label="取消重命名"
                            onClick={(event) => {
                              event.stopPropagation();
                              setEditingId(null);
                              setEditingTitle('');
                            }}
                          />
                        </div>
                      ) : (
                        <Text
                          className={isActive ? styles.titleActive : styles.title}
                        >
                          {session.title || '新对话'}
                        </Text>
                      )
                    }
                    description={
                      isEditing ? null : (
                        <Text type="secondary" className={styles.time}>
                          {formatRelativeTime(session.updatedAt)}
                        </Text>
                      )
                    }
                  />
                </List.Item>
              );
            }}
          />
        )}
      </div>
    </div>
  );
}
