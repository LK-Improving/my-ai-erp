import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  EXPENSE_PATH,
  INVOICE_PATH,
  PAYMENT_PATH,
  expenseKey,
  fetchExpenses,
  fetchInvoices,
  fetchPayments,
  invoiceKey,
  paymentKey,
} from './index';

/**
 * 财务域请求契约：路径、pageSize 与 Bearer 与旧版 FinancePage.jsx:29-31 一致。全部为合成响应。
 */
describe('财务域只读契约', () => {
  beforeEach(() => {
    window.localStorage.setItem('token', 'synthetic-bearer-token');
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('按旧版路径读取发票、费用与付款，并全部携带 Bearer', async () => {
    const fetchMock = vi.fn(async (url: string) => {
      const map: Record<string, unknown> = {
        '/api/Invoice?pageSize=200': { success: true, data: { items: [{ id: 'i1', invoiceNo: 'INV-SYN-1', totalAmount: 1200 }] } },
        '/api/Expense?pageSize=200': { success: true, data: { items: [{ id: 'x1', expenseNo: 'EXP-SYN-1', amount: 88 }] } },
        '/api/Payment?pageSize=200': { success: true, data: { items: [{ id: 'p1', paymentNo: 'PAY-SYN-1' }] } },
      };
      return new Response(JSON.stringify(map[url]), { status: 200, headers: { 'Content-Type': 'application/json' } });
    });
    vi.stubGlobal('fetch', fetchMock);

    const [invoices, expenses, payments] = await Promise.all([
      fetchInvoices(),
      fetchExpenses(),
      fetchPayments(),
    ]);

    expect(INVOICE_PATH).toBe('/Invoice?pageSize=200');
    expect(EXPENSE_PATH).toBe('/Expense?pageSize=200');
    expect(PAYMENT_PATH).toBe('/Payment?pageSize=200');
    const calls = fetchMock.mock.calls as unknown as Array<[string, RequestInit]>;
    expect(calls.map(([url]) => url).sort()).toEqual([
      '/api/Expense?pageSize=200',
      '/api/Invoice?pageSize=200',
      '/api/Payment?pageSize=200',
    ]);
    for (const [, init] of calls) {
      expect((init.headers as Record<string, string>).Authorization).toBe('Bearer synthetic-bearer-token');
    }
    expect(invoices[0]).toMatchObject({ invoiceNo: 'INV-SYN-1' });
    expect(expenses[0]).toMatchObject({ amount: 88 });
    expect(payments[0]).toMatchObject({ paymentNo: 'PAY-SYN-1' });
  });

  it('缺少 data 包装时原样返回数组', async () => {
    vi.stubGlobal('fetch', vi.fn(async () =>
      new Response(JSON.stringify([{ id: 'i9' }]), { status: 200, headers: { 'Content-Type': 'application/json' } })));
    await expect(fetchInvoices()).resolves.toEqual([{ id: 'i9' }]);
  });

  it('网络失败转换为可读错误（status 0）', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => {
      throw new TypeError('Failed to fetch');
    }));
    await expect(fetchPayments()).rejects.toMatchObject({ status: 0 });
  });
});

describe('财务域行键（替代不可靠的行索引）', () => {
  it('优先使用 DTO 主键 id', () => {
    expect(invoiceKey({ id: 'i1', invoiceNo: 'INV-1' })).toBe('inv:i1');
    expect(expenseKey({ id: 'x1', expenseNo: 'EXP-1' })).toBe('exp:x1');
    expect(paymentKey({ id: 'p1', paymentNo: 'PAY-1' })).toBe('pay:p1');
  });

  it('缺少 id 时退回自然键 invoiceNo / expenseNo / paymentNo', () => {
    expect(invoiceKey({ invoiceNo: 'INV-SYN-009' })).toBe('inv-no:INV-SYN-009');
    expect(expenseKey({ expenseNo: 'EXP-SYN-009' })).toBe('exp-no:EXP-SYN-009');
    expect(paymentKey({ paymentNo: 'PAY-SYN-009' })).toBe('pay-no:PAY-SYN-009');
  });

  it('没有可用标识时返回 null，不编造索引键', () => {
    expect(invoiceKey({})).toBeNull();
    expect(expenseKey({ id: '', expenseNo: null })).toBeNull();
    expect(paymentKey({ paymentNo: '  ' })).toBeNull();
  });
});
