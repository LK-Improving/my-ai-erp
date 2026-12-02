import { Alert, Button, Card, Empty, Popconfirm, Space, Tag, Typography } from 'antd';
import { useEffect, useRef, useState } from 'react';
import { actOnPurchaseDraft, fetchPurchaseDrafts, type PurchaseDraft } from '../../services/approval';
import { ApiError, toErrorMessage } from '../../services/request/errors';

const status = { proposed: '待本人确认', pending: '待另一位授权人审批', executed: '已创建采购草稿', rejected: '已拒绝', expired: '已过期' };

export default function PurchaseDrafts() {
  const [rows, setRows] = useState<PurchaseDraft[]>([]);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string>();
  const [version, setVersion] = useState(0);
  const deciding = useRef(false);

  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setError(undefined);
    fetchPurchaseDrafts(controller.signal).then((data) => {
      if (!controller.signal.aborted) setRows(data);
    }).catch((ex) => {
      if (!controller.signal.aborted) {
        setRows([]);
        setError(ex instanceof ApiError && ex.status === 404 ? '采购草稿试点未启用' : toErrorMessage(ex, '无法读取采购草稿提案'));
      }
    }).finally(() => {
      if (!controller.signal.aborted) setLoading(false);
    });
    return () => controller.abort();
  }, [version]);

  async function act(item: PurchaseDraft, action: 'confirm' | 'approve' | 'reject') {
    if (deciding.current) return;
    deciding.current = true;
    setBusy(true);
    setError(undefined);
    try {
      const updated = await actOnPurchaseDraft(item.id, action);
      setRows((previous) => previous.map((row) => row.id === updated.id ? updated : row));
    } catch (ex) {
      setError(toErrorMessage(ex, '操作未确认，请刷新核对状态后再试'));
    } finally {
      deciding.current = false;
      setBusy(false);
    }
  }

  return <Space direction="vertical" style={{ width: '100%' }}>
    <Button size="small" loading={loading} disabled={busy} onClick={() => setVersion((value) => value + 1)}>刷新采购草稿</Button>
    {error && <Alert type="error" showIcon message={error} />}
    {!loading && !error && !rows.length && <Empty description="暂无采购草稿提案" />}
    {rows.map((item) => <Card size="small" key={item.id} title={item.payload.supplierName} extra={<Tag>{status[item.status]}</Tag>}>
      <Typography.Paragraph>申请人：{item.requester}；供应商编号：{item.payload.supplierId}</Typography.Paragraph>
      <ul>{item.payload.items.map((line, index) => <li key={`${line.productId}-${index}`}>
        {line.productName}（{line.productId}）：{line.quantity}（单位：{line.unit?.trim() || '未维护'}）× {line.unitPrice}
      </li>)}</ul>
      {item.orderNumber && <Typography.Paragraph>执行回执：采购订单 {item.orderNumber} 已创建，状态为草稿。</Typography.Paragraph>}
      <Space wrap>
        {item.canConfirm && <Popconfirm title="确认以上供应商、商品、数量和单价并送审？" onConfirm={() => act(item, 'confirm')}>
          <Button disabled={busy || loading} type="primary">确认并送审</Button>
        </Popconfirm>}
        {item.canDecide && <>
          <Popconfirm title="批准后立即创建采购订单草稿，不提交订单。" onConfirm={() => act(item, 'approve')}>
            <Button disabled={busy || loading} type="primary">批准并创建草稿</Button>
          </Popconfirm>
          <Popconfirm title="拒绝此提案？不会创建采购订单。" onConfirm={() => act(item, 'reject')}>
            <Button disabled={busy || loading} danger>拒绝</Button>
          </Popconfirm>
        </>}
      </Space>
    </Card>)}
  </Space>;
}
