import type { SalesCustomer, SalesOrder, SalesProduct } from '../../services/sales';
import { centsToAmount, formatAmount, parseAmountToCents, sumAmounts } from '../../services/sales/money';

/** 页面的纯逻辑：状态映射、统计口径、搜索过滤和展示文案。不发请求，便于单测。 */

export const salesStatusColor: Record<string, string> = {
  Draft: 'default',
  PendingApproval: 'orange',
  Approved: 'green',
  Processing: 'blue',
  Shipped: 'cyan',
  Delivered: 'purple',
  Completed: 'green',
  Rejected: 'red',
  Cancelled: 'red',
};

export const salesStatusText: Record<string, string> = {
  Draft: '草稿',
  PendingApproval: '待审批',
  Approved: '已审批',
  Processing: '履约中',
  Shipped: '已发货',
  Delivered: '已送达',
  Completed: '已完成',
  Rejected: '已驳回',
  Cancelled: '已取消',
};

export type SalesTotals = {
  /** 净额合计，单位为分；没有任何可解析金额时为 null，不把空值当成 0。 */
  totalAmount: bigint | null;
  pending: number;
  approved: number;
  customerCount: number;
};

/** 统计口径：netAmount 用十进制求和，PendingApproval / Approved 计数、客户去重仍是件数。 */
export function computeSalesTotals(orders: SalesOrder[]): SalesTotals {
  return {
    totalAmount: sumAmounts(orders.map((order) => order.netAmount)),
    pending: orders.filter((order) => order.status === 'PendingApproval').length,
    approved: orders.filter((order) => order.status === 'Approved').length,
    customerCount: new Set(orders.map((order) => order.customerId)).size,
  };
}

/** 旧版搜索：订单号或客户名包含关键字（大小写不敏感）。 */
export function filterSalesOrders(orders: SalesOrder[], searchText: string): SalesOrder[] {
  const keyword = searchText.trim().toLowerCase();
  if (!keyword) return orders;
  return orders.filter((order) => {
    const orderNumber = String(order.orderNumber ?? '').toLowerCase();
    const customerName = String(order.customerName ?? '').toLowerCase();
    return orderNumber.includes(keyword) || customerName.includes(keyword);
  });
}

/** 金额展示：两位小数与千分位。无法解析时为 '-'，不经过 Number。 */
export function formatMoney(value: unknown): string {
  return formatAmount(parseAmountToCents(value), { prefix: '¥' });
}

/** Statistic 需要未加千分位的定点字符串，由组件自己拆整数位与小数位。空合计按 0.00 显示。 */
export function salesTotalDecimal(total: bigint | null): string {
  return centsToAmount(total ?? 0n);
}

export function salesTotalTitle(total: bigint | null): string {
  return formatAmount(total ?? 0n, { prefix: '¥' });
}

/**
 * 分析接口 salesAmount 仍是 JSON 数字（DashboardAnalysisRequest）。
 * 这里只在契约边界把「分」转回定点小数，页面展示不使用这个结果。
 */
function contractAmount(cents: bigint | null): number {
  if (cents === null) return 0;
  return Number(centsToAmount(cents));
}

export function formatDate(value: unknown): string {
  if (!value) return '-';
  const date = new Date(String(value));
  return Number.isNaN(date.getTime()) ? '-' : date.toLocaleDateString();
}

/** 操作按钮可见性完全沿用旧版规则，不改审批授权口径。 */
export function visibleSalesActions(status: string | undefined): {
  submit: boolean;
  approve: boolean;
  fulfill: boolean;
} {
  return {
    submit: status === 'Draft',
    approve: status === 'PendingApproval',
    fulfill: ['Draft', 'PendingApproval', 'Approved'].includes(String(status)),
  };
}

export function customerSelectOptions(customers: SalesCustomer[]) {
  return customers.map((customer) => ({ value: customer.id, label: customer.customerName ?? customer.id }));
}

export function productSelectOptions(products: SalesProduct[]) {
  return products.map((product) => ({
    value: product.id,
    label: (product.productName ?? product.id) + ' (' + (product.productCode ?? '-') + ')',
  }));
}

/** AI 分析上下文：与旧版 SalesPage 的 recentOrders 拼装方式一致。 */
export function buildSalesAnalysisInput(
  orders: SalesOrder[],
  totals: SalesTotals,
  tenantId: string | undefined,
) {
  return {
    salesAmount: contractAmount(totals.totalAmount),
    orderCount: orders.length,
    inventoryAlerts: 0,
    customerCount: totals.customerCount,
    recentOrders: orders
      .slice(0, 8)
      .map(
        (order) =>
          String(order.orderNumber ?? '-') +
          ': ' +
          String(order.customerName || '-') +
          ' ' +
          formatAmount(parseAmountToCents(order.netAmount) ?? 0n),
      )
      .join('; '),
    tenantId: tenantId || 'demo-tenant',
  };
}
