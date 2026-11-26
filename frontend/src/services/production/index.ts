import { normalizeList, requestData } from '../request/client';

/**
 * 生产域只读契约（与旧版 ProductionPage.jsx:28-29 一致）：
 * - GET /api/ProductionOrder?pageSize=200
 * - GET /api/Bom?pageSize=200
 * 两个请求都带 Bearer，响应按 `{ items }` / `{ data: { items } }` / 裸数组归一化。
 * 旧版没有创建、提交或审批入口，这里也不提供；本域不新增写能力。
 */

export const PRODUCTION_ORDER_PATH = '/ProductionOrder?pageSize=200';
export const BOM_PATH = '/Bom?pageSize=200';

/** 旧版读取的字段：orderNo、product.productName、plannedQuantity、status、startDate。 */
export type ProductionOrder = {
  id?: number | string;
  orderNo?: string | null;
  productId?: number | string | null;
  product?: { productName?: string | null } | null;
  plannedQuantity?: number | string | null;
  status?: number | string | null;
  startDate?: string | null;
  endDate?: string | null;
};

/** 旧版读取的字段：bomCode、bomName、version、isActive。 */
export type BillOfMaterial = {
  id?: number | string;
  bomCode?: string | null;
  bomName?: string | null;
  version?: string | number | null;
  isActive?: boolean | number | string | null;
  productId?: number | string | null;
};

export async function fetchProductionOrders(signal?: AbortSignal): Promise<ProductionOrder[]> {
  const payload = await requestData<unknown>(PRODUCTION_ORDER_PATH, { signal });
  return normalizeList<ProductionOrder>(payload);
}

export async function fetchBillsOfMaterial(signal?: AbortSignal): Promise<BillOfMaterial[]> {
  const payload = await requestData<unknown>(BOM_PATH, { signal });
  return normalizeList<BillOfMaterial>(payload);
}

/** 空值（null/undefined/空白）统一视为「没有该键」，避免把空串当稳定键。 */
function keyPart(value: unknown): string | null {
  if (value === null || value === undefined) return null;
  const text = String(value).trim();
  return text ? text : null;
}

/**
 * 生产订单行键：优先 DTO 主键 id（Guid），缺失时退回该域真实自然键 orderNo。
 * ProductionOrder.OrderNo 是实体必填字段并在 ErpDbContext 建有索引，可作唯一兜底。
 * 两者都缺失时返回 null，由调用方决定展示策略；不使用行索引。
 */
export function productionOrderKey(order: ProductionOrder): string | null {
  const id = keyPart(order.id);
  if (id) return `po:${id}`;
  const orderNo = keyPart(order.orderNo);
  return orderNo ? `po-no:${orderNo}` : null;
}

/** BOM 行键：优先 id，缺失时退回自然键 bomCode（Bom 实体必填字段）。 */
export function bomKey(bom: BillOfMaterial): string | null {
  const id = keyPart(bom.id);
  if (id) return `bom:${id}`;
  const code = keyPart(bom.bomCode);
  return code ? `bom-code:${code}` : null;
}
