import { SearchOutlined } from '@ant-design/icons';
import { Alert, Button, Input, Table, Tabs, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useCallback, useEffect, useRef, useState } from 'react';
import {
  expenseKey,
  fetchExpenses,
  fetchInvoices,
  fetchPayments,
  invoiceKey,
  paymentKey,
} from '../../services/finance';
import type { Expense, Invoice, Payment } from '../../services/finance';
import { ApiError, toErrorMessage } from '../../services/request/errors';
import {
  MISSING_ROW_KEY,
  cellText,
  expenseStatus,
  formatAmount,
  formatDate,
  invoiceStatus,
} from './view';
import styles from './index.less';

/**
 * 财务管理：迁移旧版 frontend/src/pages/FinancePage.jsx。
 * 保留三个页签（发票管理 / 费用管理 / 付款管理）、
 * `GET /api/Invoice|Expense|Payment?pageSize=200`、加载 / 空态 / 失败提示，
 * 以及页面上实际存在的操作（刷新按钮）。
 *
 * 搜索框按旧行为保留：旧版只维护 `searchText` 状态，从不参与过滤，这里同样只保留输入状态。
 * 旧版没有开票、报销、付款发起等写入口，本页也不提供。
 *
 * 视觉：经营台账的页头—Tab—工具栏—紧凑表格—状态徽标；金额右对齐并等宽，取值口径由 view.ts 决定，未改动。
 */

/** 台账徽标：旧版语义色（已开票/已批准=蓝底、草稿/待审=警示、其余=中性），统一到浅底细线。 */
const STATE_BADGE: Record<string, string> = {
  green: styles.badgeGood,
  orange: styles.badgeWarn,
  blue: styles.badgeNeutral,
};

export default function FinancePage() {
  const [invoices, setInvoices] = useState<Invoice[]>([]);
  const [expenses, setExpenses] = useState<Expense[]>([]);
  const [payments, setPayments] = useState<Payment[]>([]);
  const [loading, setLoading] = useState(false);
  const [loadError, setLoadError] = useState<string | null>(null);
  // 旧版行为：搜索框只保存输入，不筛选数据。
  const [searchText, setSearchText] = useState('');
  const [activeTab, setActiveTab] = useState('invoices');
  const abortRef = useRef<AbortController | null>(null);

  const load = useCallback(async () => {
    abortRef.current?.abort();
    const controller = new AbortController();
    abortRef.current = controller;
    setLoading(true);
    setLoadError(null);
    try {
      const [invoiceList, expenseList, paymentList] = await Promise.all([
        fetchInvoices(controller.signal),
        fetchExpenses(controller.signal),
        fetchPayments(controller.signal),
      ]);
      if (controller.signal.aborted) return;
      // 旧版展示全部返回行；只有完全没有 id 与自然键的异常记录才不渲染，
      // 因为 Ant Design 的 rowKey 不接受 null，也不允许退回不可靠的行索引。
      setInvoices(invoiceList.filter((item) => invoiceKey(item) !== null));
      setExpenses(expenseList.filter((item) => expenseKey(item) !== null));
      setPayments(paymentList.filter((item) => paymentKey(item) !== null));
    } catch (error) {
      if (controller.signal.aborted || (error instanceof ApiError && error.aborted)) return;
      setInvoices([]);
      setExpenses([]);
      setPayments([]);
      setLoadError(toErrorMessage(error, '财务数据加载失败，请稍后重试'));
    } finally {
      if (!controller.signal.aborted) setLoading(false);
    }
  }, []);

  useEffect(() => {
    void load();
    return () => abortRef.current?.abort();
  }, [load]);

  const invoiceColumns: ColumnsType<Invoice> = [
    {
      title: '发票号',
      dataIndex: 'invoiceNo',
      key: 'invoiceNo',
      render: (value: Invoice['invoiceNo']) => <span className={styles.codeCell}>{cellText(value)}</span>,
    },
    { title: '客户', key: 'customerName', render: (_, record) => record.customer?.customerName || '-' },
    {
      title: '金额 (¥)',
      dataIndex: 'totalAmount',
      key: 'totalAmount',
      align: 'right',
      render: (value: Invoice['totalAmount']) => (
        <span data-testid="invoice-amount" className={styles.numeric}>
          {formatAmount(value)}
        </span>
      ),
    },
    {
      title: '类型',
      dataIndex: 'type',
      key: 'type',
      render: (value: Invoice['type']) => <Tag className={styles.badgeNeutral}>{cellText(value)}</Tag>,
    },
    {
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      render: (value: Invoice['status']) => {
        const state = invoiceStatus(value);
        return (
          <Tag color={state.color} className={STATE_BADGE[state.color]}>
            {state.text}
          </Tag>
        );
      },
    },
    {
      title: '日期',
      dataIndex: 'invoiceDate',
      key: 'invoiceDate',
      render: (value: Invoice['invoiceDate']) => <span className={styles.dateCell}>{formatDate(value)}</span>,
    },
  ];

  const expenseColumns: ColumnsType<Expense> = [
    {
      title: '费用编号',
      dataIndex: 'expenseNo',
      key: 'expenseNo',
      render: (value: Expense['expenseNo']) => <span className={styles.codeCell}>{cellText(value)}</span>,
    },
    {
      title: '说明',
      dataIndex: 'description',
      key: 'description',
      ellipsis: true,
      render: (value: Expense['description']) => cellText(value),
    },
    {
      title: '金额 (¥)',
      dataIndex: 'amount',
      key: 'amount',
      align: 'right',
      render: (value: Expense['amount']) => (
        <span data-testid="expense-amount" className={styles.numeric}>
          {formatAmount(value)}
        </span>
      ),
    },
    { title: '类别', dataIndex: 'category', key: 'category', render: (value: Expense['category']) => cellText(value) },
    {
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      render: (value: Expense['status']) => {
        const state = expenseStatus(value);
        return (
          <Tag color={state.color} className={STATE_BADGE[state.color]}>
            {state.text}
          </Tag>
        );
      },
    },
    {
      title: '日期',
      dataIndex: 'expenseDate',
      key: 'expenseDate',
      render: (value: Expense['expenseDate']) => <span className={styles.dateCell}>{formatDate(value)}</span>,
    },
  ];

  const paymentColumns: ColumnsType<Payment> = [
    {
      title: '付款编号',
      dataIndex: 'paymentNo',
      key: 'paymentNo',
      render: (value: Payment['paymentNo']) => <span className={styles.codeCell}>{cellText(value)}</span>,
    },
    {
      title: '参考号',
      dataIndex: 'referenceNo',
      key: 'referenceNo',
      render: (value: Payment['referenceNo']) => <span className={styles.codeCell}>{cellText(value)}</span>,
    },
    {
      title: '金额 (¥)',
      dataIndex: 'amount',
      key: 'amount',
      align: 'right',
      render: (value: Payment['amount']) => (
        <span data-testid="payment-amount" className={styles.numeric}>
          {formatAmount(value)}
        </span>
      ),
    },
    {
      title: '付款方式',
      dataIndex: 'method',
      key: 'method',
      render: (value: Payment['method']) => <Tag className={styles.badgeNeutral}>{cellText(value)}</Tag>,
    },
    {
      title: '日期',
      dataIndex: 'paymentDate',
      key: 'paymentDate',
      render: (value: Payment['paymentDate']) => <span className={styles.dateCell}>{formatDate(value)}</span>,
    },
  ];

  const failureAlert = (what: string) =>
    loadError ? (
      <Alert
        type="error"
        showIcon
        role="alert"
        className={styles.alert}
        message={`${what}加载失败`}
        description={loadError}
        action={
          <Button size="small" onClick={() => void load()}>
            重试读取
          </Button>
        }
      />
    ) : null;

  return (
    <div className={styles.root}>
      <header className={styles.pageHead}>
        <div>
          <h1 className={styles.pageTitle}>财务管理</h1>
          <p className={styles.pageHint}>发票、费用与付款台账，只读；金额按原口径展示。</p>
        </div>
      </header>

      <Tabs
        className={styles.tabs}
        activeKey={activeTab}
        onChange={setActiveTab}
        items={[
          {
            key: 'invoices',
            label: '发票管理',
            children: (
              <>
                <div className={styles.toolbar}>
                  <Input
                    prefix={<SearchOutlined />}
                    placeholder="搜索发票号/客户"
                    aria-label="搜索发票号/客户"
                    value={searchText}
                    onChange={(event) => setSearchText(event.target.value)}
                    className={styles.search}
                    allowClear
                  />
                  <Button onClick={() => void load()} loading={loading}>
                    刷新
                  </Button>
                </div>
                {failureAlert('发票数据')}
                <Table
                  className={styles.table}
                  rowKey={(record) => invoiceKey(record) ?? MISSING_ROW_KEY}
                  columns={invoiceColumns}
                  dataSource={loadError ? [] : invoices}
                  loading={loading}
                  pagination={{ pageSize: 10 }}
                  locale={{ emptyText: loadError ? '暂无数据（请求失败）' : '暂无发票数据' }}
                />
              </>
            ),
          },
          {
            key: 'expenses',
            label: '费用管理',
            children: (
              <>
                {failureAlert('费用数据')}
                <Table
                  className={styles.table}
                  rowKey={(record) => expenseKey(record) ?? MISSING_ROW_KEY}
                  columns={expenseColumns}
                  dataSource={loadError ? [] : expenses}
                  loading={loading}
                  pagination={{ pageSize: 10 }}
                  locale={{ emptyText: loadError ? '暂无数据（请求失败）' : '暂无费用数据' }}
                />
              </>
            ),
          },
          {
            key: 'payments',
            label: '付款管理',
            children: (
              <>
                {failureAlert('付款数据')}
                <Table
                  className={styles.table}
                  rowKey={(record) => paymentKey(record) ?? MISSING_ROW_KEY}
                  columns={paymentColumns}
                  dataSource={loadError ? [] : payments}
                  loading={loading}
                  pagination={{ pageSize: 10 }}
                  locale={{ emptyText: loadError ? '暂无数据（请求失败）' : '暂无付款数据' }}
                />
              </>
            ),
          },
        ]}
      />
    </div>
  );
}
