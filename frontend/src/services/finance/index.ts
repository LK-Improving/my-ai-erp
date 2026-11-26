import { normalizeList, requestData } from '../request/client';

/**
 * 财务域只读契约（与旧版 FinancePage.jsx:29-31 一致）：
 * - GET /api/Invoice?pageSize=200
 * - GET /api/Expense?pageSize=200
 * - GET /api/Payment?pageSize=200
 * 三个请求都带 Bearer；响应按 `{ items }` / `{ data: { items } }` / 裸数组归一化。
 * 旧版没有开票、报销或付款发起入口，这里也不提供。
 */

export const INVOICE_PATH = '/Invoice?pageSize=200';
export const EXPENSE_PATH = '/Expense?pageSize=200';
export const PAYMENT_PATH = '/Payment?pageSize=200';

export type Invoice = {
  id?: number | string;
  invoiceNo?: string | null;
  customer?: { customerName?: string | null } | null;
  totalAmount?: number | string | null;
  type?: string | number | null;
  status?: number | string | null;
  invoiceDate?: string | null;
};

export type Expense = {
  id?: number | string;
  expenseNo?: string | null;
  description?: string | null;
  amount?: number | string | null;
  category?: string | null;
  status?: number | string | null;
  expenseDate?: string | null;
};

export type Payment = {
  id?: number | string;
  paymentNo?: string | null;
  referenceNo?: string | null;
  amount?: number | string | null;
  method?: string | null;
  paymentDate?: string | null;
};

export async function fetchInvoices(signal?: AbortSignal): Promise<Invoice[]> {
  const payload = await requestData<unknown>(INVOICE_PATH, { signal });
  return normalizeList<Invoice>(payload);
}

export async function fetchExpenses(signal?: AbortSignal): Promise<Expense[]> {
  const payload = await requestData<unknown>(EXPENSE_PATH, { signal });
  return normalizeList<Expense>(payload);
}

export async function fetchPayments(signal?: AbortSignal): Promise<Payment[]> {
  const payload = await requestData<unknown>(PAYMENT_PATH, { signal });
  return normalizeList<Payment>(payload);
}

function keyPart(value: unknown): string | null {
  if (value === null || value === undefined) return null;
  const text = String(value).trim();
  return text ? text : null;
}

/** 发票行键：优先 id，缺失时退回自然键 invoiceNo（Invoice 实体必填字段，且有唯一索引）。 */
export function invoiceKey(invoice: Invoice): string | null {
  const id = keyPart(invoice.id);
  if (id) return `inv:${id}`;
  const no = keyPart(invoice.invoiceNo);
  return no ? `inv-no:${no}` : null;
}

/** 费用行键：优先 id，缺失时退回自然键 expenseNo（Expense 实体必填字段）。 */
export function expenseKey(expense: Expense): string | null {
  const id = keyPart(expense.id);
  if (id) return `exp:${id}`;
  const no = keyPart(expense.expenseNo);
  return no ? `exp-no:${no}` : null;
}

/** 付款行键：优先 id，缺失时退回自然键 paymentNo（Payment 实体必填字段）。 */
export function paymentKey(payment: Payment): string | null {
  const id = keyPart(payment.id);
  if (id) return `pay:${id}`;
  const no = keyPart(payment.paymentNo);
  return no ? `pay-no:${no}` : null;
}
