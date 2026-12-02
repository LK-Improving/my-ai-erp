import { requestJson } from '../request/client';

/**
 * 工具审批服务：`/api/approval/*` 三个端点与旧版一致
 * （基线 README §5.2；旧实现 frontend/src/components/ApprovalPanel.jsx）。
 *
 * 三条硬约束，别在这里加便利：
 * 1. 这里没有任何「自动批准」「失败重试」「批量通过」的入口——写请求只在明确人工动作后发一次；
 * 2. 审批决定（批准/拒绝）与工具执行回执是两件事，状态分开表达，不用流文本推断「已执行」；
 * 3. 前端不接管 ERP 自身审批流程，只消费 /api/approval 的未决项。
 */

/** 后端 ApprovalWorkflowService 的状态码：0 待审批 / 1 已批准 / 2 已拒绝 / 3 已过期。 */
export const APPROVAL_STATUS_LABELS: Record<number, string> = {
  0: '待审批',
  1: '已批准',
  2: '已拒绝',
  3: '已过期',
};

export const APPROVAL_STATUS_COLORS: Record<number, string> = {
  0: 'orange',
  1: 'green',
  2: 'red',
  3: 'gray',
};

export type ApprovalStatus = 0 | 1 | 2 | 3 | number;

export type ApprovalItem = {
  id: string;
  toolName?: string;
  status?: ApprovalStatus;
  requestedBy?: string;
  parameters?: unknown;
  createdAt?: string;
  [key: string]: unknown;
};

export type PendingApprovals = {
  count: number;
  items: ApprovalItem[];
};

/** 旧版缺省审批人：`user.username || user.userName || 'admin'`。 */
export function approvalActorOf(user: { username?: unknown; userName?: unknown } | null | undefined): string {
  const username = typeof user?.username === 'string' ? user.username : '';
  if (username) return username;
  const userName = typeof user?.userName === 'string' ? user.userName : '';
  return userName || 'admin';
}

/**
 * `GET /api/approval/pending`，响应 `{ success, data: { count, items } }`。
 * 兼容旧版读到的三种形状：`{count, items}`、裸数组、`{items}`。
 */
export async function fetchPendingApprovals(signal?: AbortSignal): Promise<PendingApprovals> {
  const { data } = await requestJson<
    { count?: number; items?: ApprovalItem[] } | ApprovalItem[] | null
  >('/approval/pending', { signal });
  if (Array.isArray(data)) return { count: data.length, items: data };
  const items = Array.isArray(data?.items) ? data.items : [];
  const count = typeof data?.count === 'number' ? data.count : items.length;
  return { count, items };
}

/**
 * 审批结论：只在人工点击后调用一次。
 * `decision` 是人工动作的结果，`execution` 是服务端回执，两者绝不互相推断。
 */
export type ApprovalDecision = 'approved' | 'rejected';

export type ApprovalExecution =
  | { state: 'none' }
  | { state: 'reported'; result: string }
  | { state: 'unknown' };

export type ApprovalOutcome = {
  decision: ApprovalDecision;
  execution: ApprovalExecution;
};

function readExecutionResult(payload: unknown): ApprovalExecution {
  if (!payload || typeof payload !== 'object') return { state: 'none' };
  const record = payload as Record<string, unknown>;
  if (!('executionResult' in record)) return { state: 'none' };
  const raw = record.executionResult;
  if (raw === null || raw === undefined || raw === '') return { state: 'none' };
  const text = typeof raw === 'string' ? raw : safeStringify(raw);
  return text ? { state: 'reported', result: text } : { state: 'unknown' };
}

function safeStringify(value: unknown): string {
  try {
    return JSON.stringify(value) ?? '';
  } catch {
    return String(value);
  }
}

/**
 * `POST /api/approval/{id}/approve`，请求体 `{ approver, comment }`。
 * 返回审批结论 + 执行回执；没有 executionResult 时回执是 `none`，不是「执行成功」。
 */
export async function approveTool(
  approvalId: string,
  input: { approver: string; comment?: string },
  signal?: AbortSignal,
): Promise<ApprovalOutcome> {
  const { data } = await requestJson<Record<string, unknown>>(
    '/approval/' + encodeURIComponent(approvalId) + '/approve',
    {
      method: 'POST',
      body: { approver: input.approver, comment: input.comment?.trim() || '批准' },
      signal,
    },
  );
  return { decision: 'approved', execution: readExecutionResult(data) };
}

/** `POST /api/approval/{id}/reject`，请求体 `{ approver, comment }`；拒绝不执行工具。 */
export async function rejectTool(
  approvalId: string,
  input: { approver: string; comment?: string },
  signal?: AbortSignal,
): Promise<ApprovalOutcome> {
  await requestJson('/approval/' + encodeURIComponent(approvalId) + '/reject', {
    method: 'POST',
    body: { approver: input.approver, comment: input.comment?.trim() || '拒绝' },
    signal,
  });
  return { decision: 'rejected', execution: { state: 'none' } };
}

export type SalesDraft = {
  id: string;
  requester: string;
  payload: { customerId: string; customerName: string; items: { productId: string; productName: string; unit?: string | null; quantity: number; unitPrice: string }[] };
  status: 'proposed' | 'pending' | 'executed' | 'rejected' | 'expired';
  orderId?: string;
  orderNumber?: string;
  canConfirm: boolean;
  canDecide: boolean;
};

export async function fetchSalesDrafts(signal?: AbortSignal): Promise<SalesDraft[]> {
  return (await requestJson<SalesDraft[]>('/approval/sales-drafts', { signal })).data ?? [];
}

export async function actOnSalesDraft(id: string, action: 'confirm' | 'approve' | 'reject'): Promise<SalesDraft> {
  return (await requestJson<SalesDraft>('/approval/sales-drafts/' + encodeURIComponent(id) + '/' + action, { method: 'POST' })).data;
}

export type PurchaseDraft = {
  id: string;
  requester: string;
  payload: { supplierId: string; supplierName: string; items: { productId: string; productName: string; unit?: string | null; quantity: number; unitPrice: string }[] };
  status: 'proposed' | 'pending' | 'executed' | 'rejected' | 'expired';
  orderId?: string;
  orderNumber?: string;
  canConfirm: boolean;
  canDecide: boolean;
};

export async function fetchPurchaseDrafts(signal?: AbortSignal): Promise<PurchaseDraft[]> {
  return (await requestJson<PurchaseDraft[]>('/approval/purchase-drafts', { signal })).data ?? [];
}

export async function actOnPurchaseDraft(id: string, action: 'confirm' | 'approve' | 'reject'): Promise<PurchaseDraft> {
  return (await requestJson<PurchaseDraft>('/approval/purchase-drafts/' + encodeURIComponent(id) + '/' + action, { method: 'POST' })).data;
}

export function isPendingApproval(item: ApprovalItem): boolean {
  return item.status === 0;
}

/** 参数展示：字符串原样，对象转 JSON；旧版也是这样一行，不做折叠或脱敏猜测。 */
export function formatApprovalParameters(parameters: unknown): string {
  if (parameters === null || parameters === undefined) return '';
  if (typeof parameters === 'string') return parameters;
  return safeStringify(parameters);
}
