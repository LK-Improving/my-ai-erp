import { requestData, requestJson } from '../request/client';
import { ApiError } from '../request/errors';
import { isJavaPilotEnabled } from '../request/pilot';
import { centsToAmount, formatAmount, parseAmountToCents } from '../sales/money';

/**
 * 工作台域服务：只复用共享传输（src/services/request/client.ts）的 Bearer、AbortSignal 与错误收敛，
 * 不新造接口。URL、请求体字段和响应形状对齐旧版 frontend/src/pages/DashboardPage.jsx
 * 与基线 README §5.2 的工作台契约。
 */

/**
 * 分组字段沿用后端响应的原始键名（PascalCase）。旧版 normalizeDashboard 只挑分组、不改字段名，
 * 页面按 `TotalAmount` 之类读取，这里不额外改名，只在 readMetric 里同时兼容 camelCase。
 */
export type DashboardSales = {
  TotalAmount?: number | string;
  TotalOrders?: number;
  TotalCustomers?: number;
  GrowthRate?: number;
  [key: string]: unknown;
};

export type DashboardInventory = {
  TotalProducts?: number;
  TotalValue?: number | string;
  TurnoverRate?: number;
  LowStockProducts?: number;
  [key: string]: unknown;
};

export type DashboardProduction = {
  TotalProductionOrders?: number;
  CompletionRate?: number;
  QualityRate?: number;
  [key: string]: unknown;
};

export type DashboardFinance = {
  TotalRevenue?: number | string;
  NetProfit?: number | string;
  ProfitMargin?: number;
  CashFlow?: number | string;
  TotalReceivable?: number | string;
  TotalPayable?: number | string;
  [key: string]: unknown;
};

export type DashboardOverview = {
  sales: DashboardSales;
  inventory: DashboardInventory;
  production: DashboardProduction;
  finance: DashboardFinance;
  date?: string;
};

/** `POST /api/chat/analyze-dashboard` 的请求体，字段名对齐后端 DashboardAnalysisRequest。 */
export type DashboardAnalysisInput = {
  salesAmount: number;
  orderCount: number;
  inventoryAlerts: number;
  customerCount: number;
  recentOrders: string;
  tenantId: string;
};

/**
 * 分组取值的唯一入口：先按后端实际键名（PascalCase）读，缺失时回落到 camelCase，
 * 两者都没有再回落到 `fallback`。这样既不依赖 JSON 命名策略，也不会把 `undefined` 渲染进界面。
 */
export function readMetric(
  group: Record<string, unknown> | undefined,
  key: string,
  fallback?: number,
): number | typeof fallback {
  if (!group) return fallback;
  const pascal = key.charAt(0).toUpperCase() + key.slice(1);
  const raw = group[pascal] ?? group[key];
  if (raw === undefined || raw === null || raw === '') return fallback;
  const parsed = Number(raw);
  return Number.isFinite(parsed) ? parsed : fallback;
}

/** 旧版工作台可发起的四种分析入口，顺序与旧版标签一致。 */
export const DASHBOARD_ANALYSIS_KINDS = ['今日关注', '销售趋势分析', '库存预警分析', '全面分析'] as const;

export type DashboardAnalysisKind = (typeof DASHBOARD_ANALYSIS_KINDS)[number];

const OVERVIEW_PATH = '/Dashboard/overview';
const REFRESH_ALL_PATH = '/Dashboard/refresh-all';
const ANALYZE_PATH = '/chat/analyze-dashboard';
/** 旧版缺省租户：后端 tenantId 为空时也回落到同一值。 */
export const DEFAULT_ANALYSIS_TENANT = 'demo-tenant';

function pick(record: Record<string, unknown>, names: string[]): Record<string, unknown> {
  for (const name of names) {
    const value = record[name];
    if (value && typeof value === 'object' && !Array.isArray(value)) {
      return value as Record<string, unknown>;
    }
  }
  return {};
}

/**
 * 旧版 normalizeDashboard 的等价实现：后端 `DashboardController.GetOverview` 返回顶层
 * `Date/Sales/Inventory/Production/Finance`（System.Text.Json 默认 PascalCase），
 * 旧版同时兼容 camelCase 与 `{ data }` 包装，这里保持同一口径，避免指标被读成 0。
 */
export function normalizeDashboard(payload: unknown): DashboardOverview {
  const root =
    payload && typeof payload === 'object' ? (payload as Record<string, unknown>) : {};
  const data =
    root.data && typeof root.data === 'object' && !Array.isArray(root.data)
      ? (root.data as Record<string, unknown>)
      : root;

  const date = data.date ?? data.Date;
  return {
    sales: pick(data, ['sales', 'Sales']) as DashboardSales,
    inventory: pick(data, ['inventory', 'Inventory']) as DashboardInventory,
    production: pick(data, ['production', 'Production']) as DashboardProduction,
    finance: pick(data, ['finance', 'Finance']) as DashboardFinance,
    date: typeof date === 'string' ? date : undefined,
  };
}

const SALES_SNAPSHOT_PATH = '/SalesDashboard/latest';

/**
 * Java 试点返回的销售快照是裸对象（无 data 包装），字段为 camelCase，
 * 对齐旧 `Sales` 分组的含义：金额、订单数、客户数与环比增长率。
 * 库存、生产、财务仍无 Java 来源，保持空分组，由页面显示「未获取到数据」。
 */
export function normalizeSalesSnapshot(payload: unknown): DashboardOverview {
  const root =
    payload && typeof payload === 'object' ? (payload as Record<string, unknown>) : {};
  const date = root.statDate;
  return {
    sales: {
      TotalAmount: root.totalOrderAmount,
      TotalOrders: root.totalOrders,
      TotalCustomers: root.totalCustomers,
      GrowthRate: root.growthRate,
    } as DashboardSales,
    inventory: {},
    production: {},
    finance: {},
    date: typeof date === 'string' ? date : undefined,
  };
}

/** 只读指标：不再产生任何写请求。 */
export async function fetchDashboardOverview(signal?: AbortSignal): Promise<DashboardOverview> {
  const payload = await requestData<unknown>(OVERVIEW_PATH, { signal });
  return normalizeDashboard(payload);
}

/**
 * 试点读取：只请求 `GET /api/SalesDashboard/latest`，不触发任何刷新写入。
 * 开关关闭时不调用，调用方继续走旧 overview 路径。
 */
export async function fetchJavaSalesSnapshot(signal?: AbortSignal): Promise<DashboardOverview> {
  const payload = await requestData<unknown>(SALES_SNAPSHOT_PATH, { signal });
  return normalizeSalesSnapshot(payload);
}

/**
 * 显式刷新：旧版唯一的写入口，只在用户点击「刷新数据」或首次读取失败回退时触发，
 * 与 `POST /api/Dashboard/refresh-all` 一致，不带请求体。
 */
export async function refreshAllDashboards(signal?: AbortSignal): Promise<void> {
  await requestJson(REFRESH_ALL_PATH, { method: 'POST', signal });
}

/**
 * 是否允许为「读取失败」补一次聚合刷新。
 * 旧版 DashboardPage.jsx:57-61 的判据只有 `!res.ok`（HTTP 非 2xx），因此：
 * - 取消、网络失败（status 0）、响应体不是合法 JSON 一律不补写；
 * - 401/403 是会话或授权问题，补写只会扩大影响，也不补写；
 * - 其余服务端失败（5xx/超时等）保留旧版行为，最多补一次。
 */
export function shouldRefreshAfterReadError(error: unknown): boolean {
  if (!(error instanceof ApiError)) return false;
  if (error.aborted) return false;
  const status = error.status;
  if (status === 0 || status === 401 || status === 403) return false;
  return status >= 400;
}

/**
 * 读取工作台汇总；`forceRefresh` 对应旧版「刷新数据」按钮，先刷新再重读。
 * 首次读取遇到可补写的服务端失败时，按旧版顺序回退一次：先 refresh-all 再重读。
 *
 * 写请求只可能出现在两处，且都由调用方显式触发：
 * 1. 用户点击「刷新数据」；
 * 2. 首次读取收到非 2xx（且不是 401/403）时补一次刷新。
 * 取消、网络失败、解析失败、401/403 都不会触发写入；显式刷新失败也不会再次 POST。
 */
export async function loadDashboardOverview(options: {
  forceRefresh?: boolean;
  signal?: AbortSignal;
} = {}): Promise<DashboardOverview> {
  const { forceRefresh = false, signal } = options;

  // 试点开关：显式刷新不适用（Java 无刷新入口），读取失败也不回退 refresh-all，保持零写入。
  if (!forceRefresh && isJavaPilotEnabled()) {
    return fetchJavaSalesSnapshot(signal);
  }

  if (forceRefresh) {
    // 显式刷新：refresh-all 失败直接抛出，不再补发第二次写请求。
    await refreshAllDashboards(signal);
    return fetchDashboardOverview(signal);
  }

  try {
    return await fetchDashboardOverview(signal);
  } catch (error) {
    if (!shouldRefreshAfterReadError(error)) throw error;
    await refreshAllDashboards(signal);
    return fetchDashboardOverview(signal);
  }
}

/**
 * 旧版 runAnalysis 的请求体构造：缺失指标按 0 处理，金额用千分位写进 recentOrders，
 * tenantId 缺省回落到 `demo-tenant`。纯函数，便于直接断言线上字段。
 */
export function buildDashboardAnalysisInput(
  overview: DashboardOverview | null,
  tenantId?: string,
): DashboardAnalysisInput {
  const sales = overview?.sales;
  const inventory = overview?.inventory;
  const orders = readMetric(sales, 'totalOrders', 0) || 0;
  const customers = readMetric(sales, 'totalCustomers', 0) || 0;
  const alerts = readMetric(inventory, 'lowStockProducts', 0) || 0;
  const amountCents = sales ? parseAmountToCents(sales.TotalAmount ?? sales.totalAmount) : null;
  // 分析契约 salesAmount 仍是 JSON 数字；页面展示用 formatAmount，不走这里。
  const amount = amountCents === null ? 0 : Number(centsToAmount(amountCents));

  return {
    salesAmount: amount,
    orderCount: orders,
    inventoryAlerts: alerts,
    customerCount: customers,
    recentOrders: `本月订单${orders}单，销售额${formatAmount(amountCents ?? 0n, { prefix: '¥' })}，客户${customers}个`,
    tenantId: tenantId && tenantId.trim() ? tenantId : DEFAULT_ANALYSIS_TENANT,
  };
}

/** 分析结果前置标题，与旧版 prefixMap 文案一致。 */
export const ANALYSIS_PREFIX: Record<DashboardAnalysisKind, string> = {
  今日关注: '📌 **今日关注**\n\n',
  销售趋势分析: '📈 **销售趋势分析**\n\n',
  库存预警分析: '📦 **库存预警分析**\n\n',
  全面分析: '🔍 **全面业务分析**\n\n',
};

/**
 * `POST /api/chat/analyze-dashboard`：鉴权与取消沿用共享传输。
 * 后端返回 `{ success, analysis }`；`success` 为假或缺分析文案时按旧版给固定提示，
 * 不把空字符串渲染成「分析成功」。
 */
export async function requestDashboardAnalysis(
  input: DashboardAnalysisInput,
  signal?: AbortSignal,
): Promise<string> {
  const { data } = await requestJson<{ success?: boolean; analysis?: string }>(ANALYZE_PATH, {
    method: 'POST',
    body: input,
    signal,
  });
  const analysis = data?.analysis;
  if (data?.success === false || typeof analysis !== 'string' || !analysis.trim()) {
    return '分析失败，请稍后重试。';
  }
  return analysis;
}

/** 拼接分析标题与正文；空正文不拼接，避免只留下标题。 */
export function formatAnalysis(kind: DashboardAnalysisKind, analysis: string): string {
  if (!analysis) return analysis;
  return (ANALYSIS_PREFIX[kind] ?? '') + analysis;
}

/** 共享传输把 AbortSignal 取消包装成 ApiError{aborted:true}；取消不能被当成读取失败去触发刷新回退。 */
export function isAbortedError(error: unknown): boolean {
  if (error instanceof ApiError) return error.aborted;
  return error instanceof Error && error.name === 'AbortError';
}