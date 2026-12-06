import { normalizeList, requestData, requestJson } from '../request/client';
import { isJavaPilotEnabled } from '../request/pilot';

/**
 * 销售域服务：只复用共享传输（src/services/request/client.ts）的 Bearer、AbortSignal 与错误收敛，
 * 不新造接口。URL、请求体字段和响应形状对齐旧版 frontend/src/pages/SalesPage.jsx
 * （基线 README §5.2 的销售契约）。
 */

export type SalesOrderItem = {
  productId?: string;
  productName?: string;
  quantity?: number;
  unitPrice?: number | string | null;
  discount?: number | string | null;
  lineTotal?: number | string | null;
  notes?: string;
  [key: string]: unknown;
};

export type SalesOrder = {
  id: string;
  orderNumber?: string;
  customerId?: string;
  customerName?: string;
  netAmount?: number | string | null;
  grossMargin?: number | string | null;
  status?: string;
  orderDate?: string;
  items?: SalesOrderItem[];
  [key: string]: unknown;
};

export type SalesCustomer = {
  id: string;
  customerCode?: string;
  customerName?: string;
  contactPerson?: string;
  contactPhone?: string;
  level?: string;
  status?: string;
  [key: string]: unknown;
};

export type SalesProduct = {
  id: string;
  productCode?: string;
  productName?: string;
  category?: string;
  unit?: string;
  standardPrice?: number | string | null;
  [key: string]: unknown;
};

export type SalesOverview = {
  orders: SalesOrder[];
  customers: SalesCustomer[];
  products: SalesProduct[];
  /** 订单列表是否来自 Java 试点，供页面标注数据来源，不参与业务计算。 */
  ordersFromJavaPilot?: boolean;
};

export type SalesOrderDraftItem = {
  productId?: string;
  quantity?: number;
  unitPrice?: number;
  discount?: number;
  notes?: string;
};

export type SalesOrderInput = {
  customerId: string;
  deliveryDate?: string;
  salesPerson?: string;
  notes?: string;
  submitForApproval?: boolean;
  items: SalesOrderDraftItem[];
};

export type SalesOrderAction = 'submit' | 'approve' | 'cancel' | 'confirm-fulfillment';

export type SalesAnalysisInput = {
  salesAmount: number;
  orderCount: number;
  inventoryAlerts?: number;
  customerCount?: number;
  recentOrders?: string;
  tenantId?: string;
};

const SALES_ORDER_PATH = '/SalesOrder';

/**
 * 并发拉取三个只读资源，任何一个失败即整体失败——
 * 与旧版 Promise.all 语义一致：不展示半截数据，也不静默吞掉失败。
 */
export type SalesOrderFulfillmentStep = {
  stepName?: string;
  status?: string;
  completedAt?: string | null;
  remark?: string;
};

export type SalesOrderFulfillment = {
  orderId: string;
  orderNumber?: string;
  fulfillmentStage?: string;
  isCompleted?: boolean;
  steps: SalesOrderFulfillmentStep[];
};

/**
 * 履约详情：旧接口与 Java 试点接口都返回 `{ success, message, data }` 包装，
 * 两条路径共用同一解包口径，页面不需要分支。
 */
export async function fetchSalesOrderFulfillment(
  orderId: string,
  signal?: AbortSignal,
): Promise<SalesOrderFulfillment> {
  const { data } = await requestJson<SalesOrderFulfillment>(
    SALES_ORDER_PATH + '/' + encodeURIComponent(orderId) + '/fulfillment',
    { signal },
  );
  return data;
}

export async function fetchSalesOverview(signal?: AbortSignal): Promise<SalesOverview> {
  // 订单列表与 Java 试点共用 GET /api/SalesOrder：路由与字段一致，差别只在由哪个服务应答。
  const pilot = isJavaPilotEnabled();
  const [orders, customers, products] = await Promise.all([
    requestData<unknown>(SALES_ORDER_PATH, { signal }),
    requestData<unknown>('/Customer?pageSize=200', { signal }),
    requestData<unknown>('/Product', { signal }),
  ]);
  // 订单、客户、产品仍请求原来的路径；试点开启时，这些 GET 都属于 Java 试点路由集，由网关选择应答方。
  // 客户和产品的 URL、query、normalizeList 保持不变。
  return {
    orders: normalizeList<SalesOrder>(orders),
    customers: normalizeList<SalesCustomer>(customers),
    products: normalizeList<SalesProduct>(products),
    ordersFromJavaPilot: pilot,
  };
}

/** 旧版行为：单价缺省回落到产品标准价，折扣缺省 0；没有产品的明细行被丢弃。 */
export function buildSalesOrderItems(
  items: SalesOrderDraftItem[],
  products: SalesProduct[],
): Array<Record<string, unknown>> {
  return items
    .filter((item) => item && item.productId)
    .map((item) => {
      const product = products.find((candidate) => candidate.id === item.productId);
      return {
        productId: item.productId,
        quantity: item.quantity,
        unitPrice: item.unitPrice ?? product?.standardPrice ?? 0,
        discount: item.discount ?? 0,
        notes: item.notes,
      };
    });
}

export function buildSalesOrderPayload(
  input: SalesOrderInput,
  products: SalesProduct[],
): Record<string, unknown> {
  return {
    customerId: input.customerId,
    deliveryDate: input.deliveryDate,
    salesPerson: input.salesPerson,
    notes: input.notes,
    submitForApproval: input.submitForApproval ?? false,
    items: buildSalesOrderItems(input.items ?? [], products),
  };
}

/**
 * 创建销售订单：单次 `POST /api/SalesOrder`。
 * 旧版把 submitForApproval 放进创建请求体，创建接口本身完成提交，因此这里不追加提交请求。
 */
export async function createSalesOrder(
  input: SalesOrderInput,
  products: SalesProduct[],
): Promise<SalesOrder> {
  const { data } = await requestJson<SalesOrder>(SALES_ORDER_PATH, {
    method: 'POST',
    body: buildSalesOrderPayload(input, products),
  });
  return data;
}

/** 提交审批 / 审批通过 / 启动履约：同一路径族，仅端点后缀不同。 */
export async function runSalesOrderAction(
  orderId: string,
  action: SalesOrderAction,
): Promise<void> {
  await requestJson(
    SALES_ORDER_PATH + '/' + encodeURIComponent(orderId) + '/' + action,
    { method: 'POST' },
  );
}

/** 旧版分析调用点：`POST /api/chat/analyze-dashboard`，响应体 `{ success, analysis }`。 */
export async function fetchSalesAnalysis(
  input: SalesAnalysisInput,
  signal?: AbortSignal,
): Promise<string> {
  const { data } = await requestJson<{ success?: boolean; analysis?: string; message?: string }>(
    '/chat/analyze-dashboard',
    { method: 'POST', body: input, signal },
  );
  const analysis = data?.analysis ?? data?.message;
  if (typeof analysis === 'string' && analysis.trim()) return analysis;
  return 'AI 未返回分析内容。';
}
