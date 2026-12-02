import { normalizeList, requestData, requestJson } from '../request/client';

/**
 * 采购域服务：复用共享传输的 Bearer / AbortSignal / 错误收敛，不新造接口。
 * URL、请求体字段与响应形状对齐旧版 frontend/src/pages/PurchasePage.jsx（基线 README §5.2）。
 * `GET /api/Supplier`、`GET /api/Product?pageSize=200`、`GET /api/Department?pageSize=200`
 * 在试点开启时同样属于这组只读路由，调用代码不分支。
 * 仓库没有页面调用方，不要新增 `/api/Warehouse` 请求。
 */

export type PurchaseOrderItem = {
  productId?: string;
  productName?: string;
  quantity?: number;
  unitPrice?: number;
  taxRate?: number;
  remark?: string;
  [key: string]: unknown;
};

export type PurchaseSupplierRef = { supplierName?: string; [key: string]: unknown };

export type PurchaseOrder = {
  id: string;
  orderNo?: string;
  supplier?: PurchaseSupplierRef;
  supplierName?: string;
  totalAmount?: number;
  /** 旧版同时兼容字符串枚举与 0-6 数字枚举，两套映射都保留。 */
  status?: string | number;
  orderDate?: string;
  items?: PurchaseOrderItem[];
  [key: string]: unknown;
};

export type PurchaseSupplier = {
  id: string;
  supplierCode?: string;
  supplierName?: string;
  contactPerson?: string;
  contactPhone?: string;
  level?: string;
  [key: string]: unknown;
};

export type PurchaseProduct = {
  id: string;
  productCode?: string;
  productName?: string;
  costPrice?: number;
  standardPrice?: number;
  [key: string]: unknown;
};

export type PurchaseOverview = {
  orders: PurchaseOrder[];
  suppliers: PurchaseSupplier[];
  products: PurchaseProduct[];
};

export type PurchaseOrderDraftItem = {
  productId?: string;
  quantity?: number;
  unitPrice?: number;
  taxRate?: number;
  remark?: string;
};

export type PurchaseOrderInput = {
  supplierId: string;
  expectedDeliveryDate?: string;
  remark?: string;
  submitForApproval?: boolean;
  items: PurchaseOrderDraftItem[];
};

export type PurchaseOrderAction = 'submit' | 'approve';

export type PurchaseCreateOutcome = {
  order: PurchaseOrder;
  /** 创建响应是否带回可提交的订单标识。 */
  hasId: boolean;
  /** 本次是否真的发出了 POST /api/PurchaseOrder/{id}/submit。 */
  submitted: boolean;
  /** 创建已成功、额外提交审批失败时的错误；此时订单确实已建立。 */
  submitError?: unknown;
};

export type PurchaseAnalysisInput = {
  salesAmount: number;
  orderCount: number;
  inventoryAlerts?: number;
  customerCount?: number;
  recentOrders?: string;
  tenantId?: string;
};

const PURCHASE_ORDER_PATH = '/PurchaseOrder';

/** 并发拉取三个只读资源；任一失败即整体失败，不展示半截数据（对齐旧版 Promise.all）。 */
export async function fetchPurchaseOverview(signal?: AbortSignal): Promise<PurchaseOverview> {
  const [orders, suppliers, products] = await Promise.all([
    requestData<unknown>(PURCHASE_ORDER_PATH + '?pageSize=200', { signal }),
    requestData<unknown>('/Supplier?pageSize=200', { signal }),
    requestData<unknown>('/Product?pageSize=200', { signal }),
  ]);
  return {
    orders: normalizeList<PurchaseOrder>(orders),
    suppliers: normalizeList<PurchaseSupplier>(suppliers),
    products: normalizeList<PurchaseProduct>(products),
  };
}

/** 旧版行为：单价缺省回落到成本价，其次标准价；税率缺省 0。 */
export function buildPurchaseOrderItems(
  items: PurchaseOrderDraftItem[],
  products: PurchaseProduct[],
): Array<Record<string, unknown>> {
  return items
    .filter((item) => item && item.productId)
    .map((item) => {
      const product = products.find((candidate) => candidate.id === item.productId);
      return {
        productId: item.productId,
        quantity: item.quantity,
        unitPrice: item.unitPrice ?? product?.costPrice ?? product?.standardPrice ?? 0,
        taxRate: item.taxRate ?? 0,
        remark: item.remark,
      };
    });
}

export function buildPurchaseOrderPayload(
  input: PurchaseOrderInput,
  products: PurchaseProduct[],
): Record<string, unknown> {
  return {
    supplierId: input.supplierId,
    expectedDeliveryDate: input.expectedDeliveryDate,
    remark: input.remark,
    items: buildPurchaseOrderItems(input.items ?? [], products),
  };
}

/** 从响应体里取订单标识；兼容 id / orderId / purchaseOrderId 三种既有字段。 */
export function readCreatedOrderId(created: unknown): string | null {
  if (!created || typeof created !== 'object') return null;
  const record = created as Record<string, unknown>;
  for (const key of ['id', 'orderId', 'purchaseOrderId']) {
    const value = record[key];
    if (typeof value === 'string' && value.trim()) return value.trim();
    if (typeof value === 'number' && Number.isFinite(value)) return String(value);
  }
  return null;
}

/**
 * 创建采购订单：至多一次 POST /api/PurchaseOrder。
 *
 * 只有创建响应带回订单标识时才追加一次 POST /api/PurchaseOrder/{id}/submit。
 * 两个步骤的结果分开表达：
 * - 创建请求本身失败 → 抛错（创建未发生，按旧行为提示创建失败）；
 * - 创建成功但缺 id → 返回 hasId:false（不提交、不重试）；
 * - 创建成功、提交失败 → 返回 hasId:true、submitted:false，并带上 submitError，
 *   由调用方提示"已创建但未提交"，绝不能报成创建失败，也不能重发创建。
 * 任何分支都不自动重试写请求，也不猜测 id。
 */
export async function createPurchaseOrder(
  input: PurchaseOrderInput,
  products: PurchaseProduct[],
): Promise<PurchaseCreateOutcome> {
  const { data } = await requestJson<PurchaseOrder>(PURCHASE_ORDER_PATH, {
    method: 'POST',
    body: buildPurchaseOrderPayload(input, products),
  });
  const createdId = readCreatedOrderId(data);
  const wantsSubmit = Boolean(input.submitForApproval);

  if (wantsSubmit && createdId) {
    try {
      await requestJson(
        PURCHASE_ORDER_PATH + '/' + encodeURIComponent(createdId) + '/submit',
        { method: 'POST' },
      );
      return { order: data, hasId: true, submitted: true };
    } catch (submitError) {
      return { order: data, hasId: true, submitted: false, submitError };
    }
  }

  return { order: data, hasId: Boolean(createdId), submitted: false };
}

/** 提交审批 / 审批通过：单次 POST，不自动重试。 */
export async function runPurchaseOrderAction(
  orderId: string,
  action: PurchaseOrderAction,
): Promise<void> {
  await requestJson(
    PURCHASE_ORDER_PATH + '/' + encodeURIComponent(orderId) + '/' + action,
    { method: 'POST' },
  );
}

/** 旧版分析调用点：POST /api/chat/analyze-dashboard；旧版按 success && analysis 判定。 */
export async function fetchPurchaseAnalysis(
  input: PurchaseAnalysisInput,
  signal?: AbortSignal,
): Promise<string> {
  const { data } = await requestJson<{ success?: boolean; analysis?: string; message?: string }>(
    '/chat/analyze-dashboard',
    { method: 'POST', body: input, signal },
  );
  const analysis = data?.analysis;
  if (data?.success !== false && typeof analysis === 'string' && analysis.trim()) return analysis;
  return '分析失败，请稍后重试。';
}