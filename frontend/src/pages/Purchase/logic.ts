import type { PurchaseOrder, PurchaseProduct, PurchaseSupplier } from '../../services/purchase';

/** 页面的纯逻辑：状态映射、统计口径、搜索过滤和展示文案。不发请求，便于单测。 */

export const purchaseStatusColor: Record<string, string> = {
  Draft: 'default',
  '0': 'default',
  PendingApproval: 'orange',
  '1': 'orange',
  Approved: 'green',
  '2': 'green',
  PartiallyReceived: 'cyan',
  '3': 'cyan',
  FullyReceived: 'purple',
  '4': 'purple',
  Closed: 'green',
  '5': 'green',
  Cancelled: 'red',
  '6': 'red',
};

export const purchaseStatusText: Record<string, string> = {
  Draft: '草稿',
  '0': '草稿',
  PendingApproval: '待审批',
  '1': '待审批',
  Approved: '已审批',
  '2': '已审批',
  PartiallyReceived: '部分收货',
  '3': '部分收货',
  FullyReceived: '全部收货',
  '4': '全部收货',
  Closed: '已关闭',
  '5': '已关闭',
  Cancelled: '已取消',
  '6': '已取消',
};

/** 旧版同时接受字符串枚举与数字枚举，统一折算成同一状态键。 */
export function normalizePurchaseStatus(status: string | number | undefined): string {
  return status === undefined || status === null ? '' : String(status);
}

export function isDraftStatus(status: string | number | undefined): boolean {
  const key = normalizePurchaseStatus(status);
  return key === 'Draft' || key === '0';
}

export function isPendingStatus(status: string | number | undefined): boolean {
  const key = normalizePurchaseStatus(status);
  return key === 'PendingApproval' || key === '1';
}

export type PurchaseTotals = {
  totalAmount: number;
  pending: number;
  approved: number;
  supplierCount: number;
};

/** 统计口径沿用旧版：totalAmount 求和、待审批/已审批两套枚举都计入。 */
export function computePurchaseTotals(
  orders: PurchaseOrder[],
  suppliers: PurchaseSupplier[],
): PurchaseTotals {
  return {
    totalAmount: orders.reduce((sum, order) => sum + Number(order.totalAmount || 0), 0),
    pending: orders.filter((order) => isPendingStatus(order.status)).length,
    approved: orders.filter((order) => normalizePurchaseStatus(order.status) === 'Approved' || normalizePurchaseStatus(order.status) === '2').length,
    supplierCount: suppliers.length,
  };
}

/** 旧版搜索：订单号或供应商名包含关键字（大小写不敏感）。 */
export function filterPurchaseOrders(orders: PurchaseOrder[], searchText: string): PurchaseOrder[] {
  const keyword = searchText.trim().toLowerCase();
  if (!keyword) return orders;
  return orders.filter((order) => {
    const orderNo = String(order.orderNo ?? '').toLowerCase();
    const supplierName = String(order.supplier?.supplierName ?? '').toLowerCase();
    return orderNo.includes(keyword) || supplierName.includes(keyword);
  });
}

export function supplierNameOf(order: PurchaseOrder): string {
  return order.supplier?.supplierName || '-';
}

export function formatDate(value: unknown): string {
  if (!value) return '-';
  const date = new Date(String(value));
  return Number.isNaN(date.getTime()) ? '-' : date.toLocaleDateString();
}

export function supplierSelectOptions(suppliers: PurchaseSupplier[]) {
  return suppliers.map((supplier) => ({ value: supplier.id, label: supplier.supplierName ?? supplier.id }));
}

export function productSelectOptions(products: PurchaseProduct[]) {
  return products.map((product) => ({ value: product.id, label: product.productName ?? product.id }));
}

/** AI 分析上下文：与旧版 PurchasePage 的 recentOrders 拼装方式一致。 */
export function buildPurchaseAnalysisInput(
  orders: PurchaseOrder[],
  totals: PurchaseTotals,
  tenantId: string | undefined,
) {
  return {
    salesAmount: totals.totalAmount,
    orderCount: orders.length,
    inventoryAlerts: 0,
    customerCount: totals.supplierCount,
    recentOrders:
      '采购额¥' + totals.totalAmount + ', 供应商' + totals.supplierCount + '个; ' +
      orders
        .slice(0, 5)
        .map((order) => String(order.orderNo ?? '-') + ': ¥' + (order.totalAmount || 0))
        .join('; '),
    tenantId: tenantId || 'demo-tenant',
  };
}

/** 三个 AI 快捷标签只影响前缀标题，请求体完全一致（旧版行为）。 */
export const purchaseAnalysisPrefix: Record<string, string> = {
  供应商分析: '**供应商性价比分析**\n\n',
  采购趋势: '**采购趋势分析**\n\n',
  全面分析: '**采购全面分析**\n\n',
};

export const SALES_ANALYSIS_PREFIX = '';