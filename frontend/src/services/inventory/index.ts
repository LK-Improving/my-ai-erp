import { normalizeList, requestData, requestJson } from '../request/client';

/**
 * 库存域服务：只复用共享传输（src/services/request/client.ts）的 Bearer、AbortSignal 与错误收敛，
 * 不新造接口。URL 与读取形状对齐旧版 frontend/src/pages/InventoryPage.jsx
 * 与基线 README §5.2 的库存契约：`GET /api/Product?pageSize=200`、
 * `GET /api/InventoryTransaction?pageSize=200`、`POST /api/chat/analyze-dashboard`。
 * `GET /api/Supplier`、`GET /api/Product?pageSize=200`、`GET /api/Department?pageSize=200`
 * 在试点开启时同样属于这组只读路由，调用代码不分支。
 * 仓库没有页面调用方，不要新增 `/api/Warehouse` 请求。
 */

/** 旧版产品字段口径：安全库存与成本价都来自产品主数据，不是独立预警接口。 */
export type InventoryProduct = {
  id: string;
  productName?: string;
  safetyStockLevel?: number;
  costPrice?: number;
  [key: string]: unknown;
};

export type InventoryTransaction = {
  id: string;
  productId?: string;
  transactionDate?: string;
  type?: number | string;
  quantity?: number;
  product?: { productName?: string; [key: string]: unknown } | null;
  warehouse?: { warehouseName?: string; [key: string]: unknown } | null;
  [key: string]: unknown;
};

/** 汇总后的库存行：仓库固定为「汇总」，数量由流水累加得到。 */
export type InventoryRow = {
  key: string;
  product: string;
  warehouse: string;
  quantity: number;
  safetyStock: number;
  value: number;
};

/** 出入库记录行：数量取绝对值，类型按旧版字典翻译。 */
export type InventoryTransactionRow = {
  key: string;
  date: string;
  product: string;
  type: string;
  quantity: number;
  warehouse: string;
};

export type InventorySnapshot = {
  rows: InventoryRow[];
  transactions: InventoryTransactionRow[];
};

/** 旧版 TXN_TYPE_LABELS：0 入库 / 1 出库 / 2 调整 / 3 调拨。 */
export const TXN_TYPE_LABELS: Record<string, string> = {
  '0': '入库',
  '1': '出库',
  '2': '调整',
  '3': '调拨',
};

/** 汇总口径：按 productId 累加流水数量，负数与小数按旧版规则截断为非负整数。 */
export function buildInventoryRows(products: InventoryProduct[], transactions: InventoryTransaction[]): InventoryRow[] {
  const qtyByProduct: Record<string, number> = {};
  for (const txn of transactions) {
    const id = String(txn.productId ?? '');
    if (!id) continue;
    qtyByProduct[id] = (qtyByProduct[id] || 0) + Number(txn.quantity ?? 0);
  }

  return products.map((product) => {
    const quantity = Math.max(0, Math.round(qtyByProduct[product.id] || 0));
    const safetyStock = Number(product.safetyStockLevel ?? 0) || 0;
    const unitCost = Number(product.costPrice ?? 0) || 0;
    return {
      key: String(product.id),
      product: String(product.productName ?? ''),
      warehouse: '汇总',
      quantity,
      safetyStock,
      value: Math.round(quantity * unitCost),
    };
  });
}

/** 出入库记录口径：日期原样透传，类型未知时保留原值，数量取绝对值。 */
export function buildTransactionRows(transactions: InventoryTransaction[]): InventoryTransactionRow[] {
  return transactions.map((txn) => {
    const rawType = txn.type;
    const label = TXN_TYPE_LABELS[String(rawType ?? '')];
    return {
      key: String(txn.id),
      date: String(txn.transactionDate ?? ''),
      product: String(txn.product?.productName ?? '-'),
      type: label ?? String(rawType ?? '-'),
      quantity: Math.abs(Number(txn.quantity ?? 0)),
      warehouse: String(txn.warehouse?.warehouseName ?? '-'),
    };
  });
}

/**
 * 并发拉取产品与库存流水，任一失败整体失败——与旧版 Promise.all 语义一致：
 * 不展示半截库存，也不静默吞掉失败。
 */
export async function fetchInventorySnapshot(signal?: AbortSignal): Promise<InventorySnapshot> {
  const [products, transactions] = await Promise.all([
    requestData<unknown>('/Product?pageSize=200', { signal }),
    requestData<unknown>('/InventoryTransaction?pageSize=200', { signal }),
  ]);
  const productList = normalizeList<InventoryProduct>(products);
  const transactionList = normalizeList<InventoryTransaction>(transactions);
  return {
    rows: buildInventoryRows(productList, transactionList),
    transactions: buildTransactionRows(transactionList),
  };
}

/**
 * 低库存口径（旧版）：库存数量严格小于产品主数据的安全库存水平。
 * 该阈值是产品字段上的合成口径，前端据此提示，不代表服务端预警结论。
 */
export function lowStockRows(rows: InventoryRow[]): Array<InventoryRow & { gap: number }> {
  return rows
    .filter((row) => row.quantity < row.safetyStock)
    .map((row) => ({ ...row, gap: row.safetyStock - row.quantity }));
}

/** 旧版筛选口径：产品名或仓库名包含搜索词，大小写不敏感（处理缺失值不抛错）。 */
export function filterInventoryRows(rows: InventoryRow[], searchText: string): InventoryRow[] {
  const keyword = (searchText ?? '').trim().toLowerCase();
  if (!keyword) return rows;
  return rows.filter((row) => {
    const product = String(row.product ?? '').toLowerCase();
    const warehouse = String(row.warehouse ?? '').toLowerCase();
    return product.includes(keyword) || warehouse.includes(keyword);
  });
}

/** 库存总额：各行库存价值之和，旧版用于 AI 分析的 recentOrders 摘要。 */
export function inventoryTotalValue(rows: InventoryRow[]): number {
  return rows.reduce((sum, row) => sum + (Number(row.value) || 0), 0);
}

export type InventoryAnalysisInput = {
  salesAmount: number;
  orderCount: number;
  inventoryAlerts: number;
  customerCount: number;
  recentOrders: string;
  tenantId: string;
};

/** 旧版 inventory runAnalysis 的请求体：销售侧字段固定 0，明细写成「产品:数量/安全库存」。 */
export function buildInventoryAnalysisInput(
  rows: InventoryRow[],
  tenantId?: string,
): InventoryAnalysisInput {
  const lowStockCount = rows.filter((row) => row.quantity < row.safetyStock).length;
  const totalValue = inventoryTotalValue(rows);
  return {
    salesAmount: 0,
    orderCount: 0,
    inventoryAlerts: lowStockCount,
    customerCount: 0,
    recentOrders:
      `库存总价值¥${totalValue}, 产品${rows.length}个, 低库存${lowStockCount}个; ` +
      rows.map((row) => `${row.product}:${row.quantity}/${row.safetyStock}`).join('; '),
    tenantId: tenantId && tenantId.trim() ? tenantId : 'demo-tenant',
  };
}

/** 库存页三种分析入口，顺序与旧版标签一致。 */
export const INVENTORY_ANALYSIS_KINDS = ['补货建议', '库存优化', '全面分析'] as const;

export type InventoryAnalysisKind = (typeof INVENTORY_ANALYSIS_KINDS)[number];

/** 分析结果前置标题，与旧版 prefixMap 文案一致。 */
export const INVENTORY_ANALYSIS_PREFIX: Record<InventoryAnalysisKind, string> = {
  补货建议: '📦 **补货建议**\n\n',
  库存优化: '📊 **库存优化分析**\n\n',
  全面分析: '🔍 **库存全面分析**\n\n',
};

/**
 * `POST /api/chat/analyze-dashboard`（旧版库存页的同一分析接口）：
 * 鉴权与取消沿用共享传输，返回体按 `{ success, analysis }` 读取。
 */
export async function requestInventoryAnalysis(
  input: InventoryAnalysisInput,
  signal?: AbortSignal,
): Promise<string> {
  const { data } = await requestJson<{ success?: boolean; analysis?: string }>(
    '/chat/analyze-dashboard',
    { method: 'POST', body: input, signal },
  );
  const analysis = data?.analysis;
  if (data?.success === false || typeof analysis !== 'string' || !analysis.trim()) {
    return '分析失败，请稍后重试。';
  }
  return analysis;
}

/** 拼接分析标题与正文；空正文不拼接，避免只留下标题。 */
export function formatInventoryAnalysis(kind: InventoryAnalysisKind, analysis: string): string {
  if (!analysis) return analysis;
  return (INVENTORY_ANALYSIS_PREFIX[kind] ?? '') + analysis;
}
