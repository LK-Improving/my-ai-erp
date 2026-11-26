import type { BillOfMaterial, ProductionOrder } from '../../services/production';

/** 生产订单状态：旧版 `status === 3 || 'Completed'` 绿色，`0 || 'Draft'` 橙色，其余蓝色。 */
export type TagColor = 'green' | 'orange' | 'blue';

export function orderStatusColor(status: ProductionOrder['status']): TagColor {
  if (status === 3 || status === 'Completed') return 'green';
  if (status === 0 || status === 'Draft') return 'orange';
  return 'blue';
}

/** 旧版直接渲染原始状态值，缺失时显示 '-'（`s ?? '-'`）。 */
export function orderStatusText(status: ProductionOrder['status']): string {
  return status === null || status === undefined || status === '' ? '-' : String(status);
}

/** 旧版 `bom.isActive ? '启用' : '停用'`，绿色 / 橙色。 */
export function bomState(isActive: BillOfMaterial['isActive']): { text: string; color: TagColor } {
  const active = Boolean(isActive);
  return { text: active ? '启用' : '停用', color: active ? 'green' : 'orange' };
}

/** 旧版 `new Date(d).toLocaleDateString()`，空值与非法日期显示 '-'。 */
export function formatDate(value: string | null | undefined): string {
  if (!value) return '-';
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? '-' : date.toLocaleDateString();
}

/** 旧版 `r.product?.productName || '-'`。 */
export function productNameOf(order: ProductionOrder): string {
  return order.product?.productName || '-';
}

/** 旧版 ``${v}`` 式的直出，空值显示 '-'。 */
export function cellText(value: unknown): string {
  return value === null || value === undefined || value === '' ? '-' : String(value);
}
/**
 * 行标识缺失时的占位键：Ant Design 的 rowKey 必须是 Key，不接受 null。
 * 该占位只表示「DTO 没有可用标识」，由标记函数在加载时过滤掉这类记录，
 * 因此不会随机体下标或渲染顺序变化。
 */
export const MISSING_ROW_KEY = 'missing-identity';
