import type { Expense, Invoice, Payment } from '../../services/finance';

/** 发票状态：旧版 `1 || 'Issued'` 绿色，`0 || 'Draft'` 橙色，其余蓝色。 */
export function invoiceStatus(status: Invoice['status']): { text: string; color: 'green' | 'orange' | 'blue' } {
  if (status === 1 || status === 'Issued') return { text: statusText(status), color: 'green' };
  if (status === 0 || status === 'Draft') return { text: statusText(status), color: 'orange' };
  return { text: statusText(status), color: 'blue' };
}

/** 费用状态：旧版 `2 || 'Approved'` 绿色，`1 || 'Pending'` 橙色，其余蓝色。 */
export function expenseStatus(status: Expense['status']): { text: string; color: 'green' | 'orange' | 'blue' } {
  if (status === 2 || status === 'Approved') return { text: statusText(status), color: 'green' };
  if (status === 1 || status === 'Pending') return { text: statusText(status), color: 'orange' };
  return { text: statusText(status), color: 'blue' };
}

/** 旧版 `(v || 0).toLocaleString()`：空值按 0 显示，非数字原样字符串化。 */
export function formatAmount(value: Invoice['totalAmount'] | Expense['amount'] | Payment['amount']): string {
  if (value === null || value === undefined || value === '') return '0';
  const num = typeof value === 'number' ? value : Number(value);
  return Number.isFinite(num) ? num.toLocaleString() : String(value);
}

export function formatDate(value: string | null | undefined): string {
  if (!value) return '-';
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? '-' : date.toLocaleDateString();
}

export function cellText(value: unknown): string {
  return value === null || value === undefined || value === '' ? '-' : String(value);
}

function statusText(status: unknown): string {
  return status === null || status === undefined || status === '' ? '-' : String(status);
}
/**
 * 行标识缺失时的占位键：Ant Design 的 rowKey 必须是 Key，不接受 null。
 * 该占位只表示「DTO 没有可用标识」，由标记函数在加载时过滤掉这类记录，
 * 因此不会随机体下标或渲染顺序变化。
 */
export const MISSING_ROW_KEY = 'missing-identity';
