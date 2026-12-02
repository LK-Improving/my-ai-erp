import {
  CheckOutlined,
  CloseOutlined,
  ClockCircleOutlined,
  ReloadOutlined,
} from '@ant-design/icons';
import { Alert, Button, Card, Empty, Input, List, Space, Tag, Typography, message } from 'antd';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  approvalActorOf,
  approveTool,
  fetchPendingApprovals,
  formatApprovalParameters,
  rejectTool,
  APPROVAL_STATUS_COLORS,
  APPROVAL_STATUS_LABELS,
  type ApprovalExecution,
  type ApprovalItem,
} from '../../services/approval';
import { ApiError, toErrorMessage } from '../../services/request/errors';
import { readUser } from '../../session/storage';
import styles from './ApprovalPanel.less';
import PurchaseDrafts from './PurchaseDrafts';
import SalesDrafts from './SalesDrafts';

const { Text, Paragraph } = Typography;

/**
 * 工具审批面板（旧版 ApprovalPanel 的迁移）。
 *
 * 与旧版一致：`GET /api/approval/pending` → `{ count, items }`；
 * `POST /api/approval/{id}/approve|reject`，请求体 `{ approver, comment }`；
 * 状态码 0/1/2/3 = 待审批/已批准/已拒绝/已过期；参数原样展示。
 *
 * 收紧的地方（任务要求）：
 * - 批准/拒绝只在**明确点击**后各发一次，没有自动批准、没有失败重试、没有批量操作；
 * - 「审批结论」与「执行回执」分开显示：旧版把 executionResult 混成一条 message.info，
 *   这里批准成功后固定显示「已批准，等待执行回执」，再把回执原文单独挂出来；
 * - 401（未授权）与业务拒绝/服务错误分别提示，不把后者说成「未授权」；
 * - 每个待办项的按钮在请求期间禁用，避免连点写成两次。
 */

export type ApprovalPanelProps = {
  visible: boolean;
  onClose: () => void;
  /** 审批完成后通知外部刷新未决数，不触发任何写操作。 */
  onDecided?: () => void;
};

type ExecutionReceipt = { decision: 'approved' | 'rejected'; execution: ApprovalExecution };

export default function ApprovalPanel({ visible, onClose, onDecided }: ApprovalPanelProps) {
  const [tab, setTab] = useState<'pending' | 'sales' | 'purchase'>('pending');
  const [items, setItems] = useState<ApprovalItem[]>([]);
  const [loading, setLoading] = useState(false);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [comments, setComments] = useState<Record<string, string>>({});
  const [busyIds, setBusyIds] = useState<Record<string, boolean>>({});
  const [receipts, setReceipts] = useState<Record<string, ExecutionReceipt>>({});
  const abortRef = useRef<AbortController | null>(null);
  const decidingRef = useRef(new Set<string>());
  const actor = useMemo(() => approvalActorOf(readUser()), []);

  const fetchPending = useCallback(async () => {
    abortRef.current?.abort();
    const controller = new AbortController();
    abortRef.current = controller;
    setLoading(true);
    setLoadError(null);
    try {
      const result = await fetchPendingApprovals(controller.signal);
      setItems(result.items);
    } catch (error) {
      if (error instanceof ApiError && error.aborted) return;
      if (error instanceof ApiError && error.unauthorized) {
        // 401 已由共享传输层清理会话；这里只如实说明，不重试。
        setItems([]);
        setLoadError('登录已失效，请重新登录后再处理审批。');
        return;
      }
      setItems([]);
      setLoadError(toErrorMessage(error, '获取审批列表失败'));
    } finally {
      if (abortRef.current === controller) abortRef.current = null;
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    if (visible) void fetchPending();
    return () => {
      abortRef.current?.abort();
      abortRef.current = null;
    };
  }, [visible, fetchPending]);

  const decide = useCallback(
    async (item: ApprovalItem, decision: 'approve' | 'reject') => {
      if (decidingRef.current.has(item.id) || receipts[item.id]) return;
      decidingRef.current.add(item.id);
      setBusyIds((prev) => ({ ...prev, [item.id]: true }));
      const comment = comments[item.id] ?? '';
      try {
        if (decision === 'approve') {
          const outcome = await approveTool(item.id, { approver: actor, comment });
          setReceipts((prev) => ({
            ...prev,
            [item.id]: { decision: 'approved', execution: outcome.execution },
          }));
          message.success('已批准');
        } else {
          await rejectTool(item.id, { approver: actor, comment });
          // 拒绝不执行工具：不产生执行回执，只记录人工结论。
          setReceipts((prev) => ({
            ...prev,
            [item.id]: { decision: 'rejected', execution: { state: 'none' } },
          }));
          message.success('已拒绝');
        }
        onDecided?.();
        // 只在人工动作成功后刷新列表，不做任何自动重放。
        await fetchPending();
      } catch (error) {
        if (error instanceof ApiError && error.aborted) return;
        if (error instanceof ApiError && error.unauthorized) {
          message.error('登录已失效，请重新登录后再处理审批。');
          return;
        }
        // 业务拒绝/服务错误：原样展示服务端文案，不重试、不改写状态。
        message.error(toErrorMessage(error, decision === 'approve' ? '批准失败' : '拒绝失败'));
      } finally {
        decidingRef.current.delete(item.id);
        setBusyIds((prev) => {
          const next = { ...prev };
          delete next[item.id];
          return next;
        });
      }
    },
    [actor, comments, fetchPending, onDecided, receipts],
  );

  if (!visible) return null;

  return (
    <div className={styles.panel} data-testid="approval-panel">
      <div className={styles.header}>
        <Space size={8}>
          <ClockCircleOutlined className={styles.headerIcon} />
          <Text strong className={styles.headerTitle}>审批</Text>
          <Tag className={styles.headerCount} data-testid="approval-pending-count">
            {items.length} 待审批
          </Tag>
        </Space>
        <Space>
          <Button
            icon={<ReloadOutlined />}
            size="small"
            onClick={() => void fetchPending()}
            loading={loading}
            data-testid="approval-refresh"
          >
            刷新
          </Button>
          <Button size="small" onClick={onClose} data-testid="approval-close">
            关闭
          </Button>
        </Space>
      </div>

      <div className={styles.body}>
        <Space style={{ marginBottom: 12 }} wrap>
          <Button type={tab === 'pending' ? 'primary' : 'default'} onClick={() => setTab('pending')}>工具待办</Button>
          <Button type={tab === 'sales' ? 'primary' : 'default'} onClick={() => setTab('sales')}>销售草稿</Button>
          <Button type={tab === 'purchase' ? 'primary' : 'default'} onClick={() => setTab('purchase')}>采购草稿</Button>
        </Space>
        {tab === 'sales' ? <SalesDrafts /> : tab === 'purchase' ? <PurchaseDrafts /> : <>
        {loadError ? (
          <Alert
            type="error"
            showIcon
            className={styles.alert}
            message={loadError}
            data-testid="approval-load-error"
          />
        ) : null}
        {Object.entries(receipts).map(([id, receipt]) => (
          <div key={id} className={styles.receipt} data-testid={'approval-receipt-' + id}>
            <div className={styles.receiptHeader}>
              <Text className={styles.receiptTitle}>审批结论</Text>
              <Tag
                color={receipt.decision === 'approved' ? 'blue' : 'red'}
                className={styles.receiptTag}
              >
                {receipt.decision === 'approved' ? '已批准' : '已拒绝'}
              </Tag>
            </div>
            <Paragraph className={styles.receiptBody}>
              {receipt.decision === 'approved'
                ? '审批结论：已批准。'
                : '审批结论：已拒绝，工具不会被执行。'}
            </Paragraph>
            {receipt.decision === 'approved' && receipt.execution.state === 'reported' ? (
              <Paragraph className={styles.receiptBody}>
                工具执行回执：{receipt.execution.result}
              </Paragraph>
            ) : receipt.decision === 'approved' && receipt.execution.state === 'none' ? (
              <Paragraph className={styles.receiptBody}>
                工具执行回执：服务端未返回。本面板不会把它当作「已执行」。
              </Paragraph>
            ) : null}
          </div>
        ))}
        {items.filter((item) => !receipts[item.id]).length === 0 ? (
          <Empty
            description={loadError ? '审批列表暂不可用' : '暂无待审批项'}
            className={styles.empty}
          />
        ) : (
          <List
            dataSource={items.filter((item) => !receipts[item.id])}
            renderItem={(item) => {
              const busy = Boolean(busyIds[item.id]);
              const status = typeof item.status === 'number' ? item.status : 0;
              const parameters = formatApprovalParameters(item.parameters);
              return (
                <Card
                  size="small"
                  className={styles.card}
                  data-testid={'approval-item-' + item.id}
                  title={
                    <Space>
                      <Tag color={APPROVAL_STATUS_COLORS[status]} data-testid={'approval-status-' + item.id}>
                        {APPROVAL_STATUS_LABELS[status] ?? '未知状态'}
                      </Tag>
                      <Text strong>{item.toolName || '未命名工具'}</Text>
                    </Space>
                  }
                  extra={
                    item.createdAt ? (
                      <Text type="secondary" className={styles.time}>
                        {new Date(item.createdAt).toLocaleString()}
                      </Text>
                    ) : null
                  }
                >
                  <Paragraph ellipsis={{ rows: 2 }} className={styles.requestedBy}>
                    <Text type="secondary">请求人: </Text>
                    {item.requestedBy || '-'}
                  </Paragraph>
                  {parameters ? (
                    <Paragraph ellipsis={{ rows: 2 }} className={styles.parameters}>
                      参数: {parameters}
                    </Paragraph>
                  ) : null}
                  <Input.TextArea
                    placeholder="审批意见（可选）"
                    size="small"
                    rows={2}
                    value={comments[item.id] ?? ''}
                    disabled={busy}
                    onChange={(event) =>
                      setComments((prev) => ({ ...prev, [item.id]: event.target.value }))
                    }
                    className={styles.comment}
                    data-testid={'approval-comment-' + item.id}
                  />
                  <Space className={styles.actions}>
                    <Button
                      danger
                      icon={<CloseOutlined />}
                      disabled={busy}
                      onClick={() => void decide(item, 'reject')}
                      data-testid={'approval-reject-' + item.id}
                    >
                      拒绝
                    </Button>
                    <Button
                      type="primary"
                      icon={<CheckOutlined />}
                      disabled={busy}
                      onClick={() => void decide(item, 'approve')}
                      data-testid={'approval-approve-' + item.id}
                    >
                      批准并执行
                    </Button>
                  </Space>

                </Card>
              );
            }}
          />
        )}
        </>}
      </div>
    </div>
  );
}
