import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import FinancePage from './index';

/**
 * 财务页行为：三个页签、三个只读请求、加载/空态/失败，旧版刷新。
 * 搜索框保持旧行为：只维护输入状态，不筛选行、不发额外请求。
 * 金额沿用旧版 `(v || 0).toLocaleString()`，日期缺省显示 '-'。全部为合成夹具。
 */
const INVOICES = [
  { id: 'i1', invoiceNo: 'INV-SYN-001', customer: { customerName: '合成客户甲' }, totalAmount: 12345.6, type: 'Sales', status: 1, invoiceDate: '2026-11-18T00:00:00Z' },
  { id: 'i2', invoiceNo: 'INV-SYN-002', customer: null, totalAmount: null, type: null, status: 0, invoiceDate: null },
];
const EXPENSES = [
  { id: 'x1', expenseNo: 'EXP-SYN-001', description: '合成差旅费', amount: 880, category: '差旅', status: 2, expenseDate: '2026-11-17T00:00:00Z' },
  { id: 'x2', expenseNo: 'EXP-SYN-002', description: '合成办公费', amount: null, category: '办公', status: 1, expenseDate: null },
];
const PAYMENTS = [
  { id: 'p1', paymentNo: 'PAY-SYN-001', referenceNo: 'REF-SYN-01', amount: 5000, method: 'Bank', paymentDate: '2026-11-16T00:00:00Z' },
];

function jsonResponse(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
}

function routeFetch(handler: (url: string) => Response) {
  return vi.fn(async (url: string) => handler(url));
}

const defaultRoutes = (url: string) => {
  if (url.startsWith('/api/Invoice')) return jsonResponse({ success: true, data: { items: INVOICES } });
  if (url.startsWith('/api/Expense')) return jsonResponse({ success: true, data: { items: EXPENSES } });
  if (url.startsWith('/api/Payment')) return jsonResponse({ success: true, data: { items: PAYMENTS } });
  return jsonResponse({}, 500);
};

const activeRows = () => document.querySelectorAll('.ant-tabs-tabpane-active .ant-table-tbody tr.ant-table-row').length;

describe('财务管理页', () => {
  beforeEach(() => {
    window.localStorage.setItem('token', 'synthetic-bearer-token');
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('默认展示发票管理，金额与状态按旧版口径渲染', async () => {
    const fetchMock = routeFetch(defaultRoutes);
    vi.stubGlobal('fetch', fetchMock);

    render(<FinancePage />);

    expect(await screen.findByText('INV-SYN-001')).toBeInTheDocument();
    expect(screen.getByText('合成客户甲')).toBeInTheDocument();
    // 旧版 (v || 0).toLocaleString()：12345.6 -> 千分位，null -> 0
    const amounts = screen.getAllByTestId('invoice-amount').map((node) => node.textContent);
    expect(amounts).toEqual([(12345.6).toLocaleString(), '0']);
    expect(fetchMock).toHaveBeenCalledTimes(3);
  });

  it('费用页签展示编号、说明、金额与状态', async () => {
    vi.stubGlobal('fetch', routeFetch(defaultRoutes));

    render(<FinancePage />);
    await screen.findByText('INV-SYN-001');
    fireEvent.click(screen.getByRole('tab', { name: '费用管理' }));

    expect(await screen.findByText('EXP-SYN-001')).toBeInTheDocument();
    expect(screen.getByText('合成差旅费')).toBeInTheDocument();
    expect(screen.getAllByTestId('expense-amount').map((node) => node.textContent)).toEqual(['880', '0']);
  });

  it('付款页签展示编号、参考号、金额与付款方式', async () => {
    vi.stubGlobal('fetch', routeFetch(defaultRoutes));

    render(<FinancePage />);
    await screen.findByText('INV-SYN-001');
    fireEvent.click(screen.getByRole('tab', { name: '付款管理' }));

    expect(await screen.findByText('PAY-SYN-001')).toBeInTheDocument();
    expect(screen.getByText('REF-SYN-01')).toBeInTheDocument();
    expect(screen.getByTestId('payment-amount')).toHaveTextContent('5,000');
    expect(screen.getByText('Bank')).toBeInTheDocument();
  });

  it('空列表显示空态而不是失败', async () => {
    vi.stubGlobal('fetch', routeFetch(() => jsonResponse({ success: true, data: { items: [] } })));

    render(<FinancePage />);

    expect(await screen.findByText('暂无发票数据')).toBeInTheDocument();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('失败时三张表都清空并提示可读原因，不重试', async () => {
    const fetchMock = routeFetch(() => jsonResponse({ message: '财务服务暂不可用' }, 500));
    vi.stubGlobal('fetch', fetchMock);

    render(<FinancePage />);

    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent('发票数据加载失败');
    expect(alert).toHaveTextContent('财务服务暂不可用');
    expect(screen.getByText('暂无数据（请求失败）')).toBeInTheDocument();
    expect(fetchMock).toHaveBeenCalledTimes(3);

    fireEvent.click(screen.getByRole('tab', { name: '付款管理' }));
    expect((await screen.findAllByText('暂无数据（请求失败）')).length).toBeGreaterThan(0);
  });

  // 回归：旧版搜索框只有输入状态，不参与筛选。
  it('搜索框保持旧行为：可输入但不筛选行、不额外发请求', async () => {
    const fetchMock = routeFetch(defaultRoutes);
    vi.stubGlobal('fetch', fetchMock);

    render(<FinancePage />);
    await screen.findByText('INV-SYN-001');
    expect(activeRows()).toBe(2);

    fireEvent.change(screen.getByLabelText('搜索发票号/客户'), { target: { value: '合成客户甲' } });

    await waitFor(() => expect(screen.getByLabelText('搜索发票号/客户')).toHaveValue('合成客户甲'));
    expect(activeRows()).toBe(2);
    expect(screen.getByText('INV-SYN-002')).toBeInTheDocument();
    expect(fetchMock).toHaveBeenCalledTimes(3);
  });

  it('刷新按钮重新发起三个只读请求', async () => {
    const fetchMock = routeFetch(defaultRoutes);
    vi.stubGlobal('fetch', fetchMock);

    render(<FinancePage />);
    await screen.findByText('INV-SYN-001');
    fireEvent.click(screen.getByRole('button', { name: /^刷\s*新$/ }));

    await waitFor(() => expect(fetchMock).toHaveBeenCalledTimes(6));
  });
});
