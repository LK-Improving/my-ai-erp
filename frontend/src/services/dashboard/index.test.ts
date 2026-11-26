import { afterEach, describe, expect, it, vi } from 'vitest';
import { writeSession } from '../../session/storage';
import { ApiError } from '../request/errors';
import {
  ANALYSIS_PREFIX,
  buildDashboardAnalysisInput,
  formatAnalysis,
  loadDashboardOverview,
  normalizeDashboard,
  shouldRefreshAfterReadError,
  refreshAllDashboards,
  requestDashboardAnalysis,
} from './index';

function jsonResponse(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

/** 后端 DashboardController.GetOverview 的真实形状：顶层 PascalCase，无 success/data 包装。 */
const OVERVIEW_TRANSPORT = {
  Date: '2026-11-18T00:00:00',
  Sales: { TotalOrders: 12, TotalAmount: 345600.5, GrowthRate: 8.25, TotalCustomers: 37 },
  Inventory: { TotalProducts: 9, TotalValue: 128000, TurnoverRate: 3.4, LowStockProducts: 2 },
  Production: { TotalProductionOrders: 4, CompletionRate: 85.5, QualityRate: 98.1 },
  Finance: {
    TotalRevenue: 500000,
    NetProfit: 82000,
    ProfitMargin: 16.4,
    CashFlow: 31000,
    TotalReceivable: 65000,
    TotalPayable: 24000,
  },
};

type Call = { url: string; method: string; body: string | undefined; auth: string | undefined };

function installFetch(handler: (url: string, init: RequestInit) => Response | Promise<Response>) {
  const calls: Call[] = [];
  const mock = vi.fn(async (url: string, init: RequestInit = {}) => {
    calls.push({
      url,
      method: String(init.method ?? 'GET'),
      body: init.body as string | undefined,
      auth: (init.headers as Record<string, string> | undefined)?.Authorization,
    });
    return handler(url, init);
  });
  vi.stubGlobal('fetch', mock);
  return calls;
}

describe('工作台域服务', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    window.localStorage.clear();
  });

  it('按后端实际形状归一化顶层 PascalCase 字段', () => {
    // 共享传输的 unwrap 会把 { Date, Sales, ... } 整体当作 data 返回；归一化必须兼容这一层。
    // 旧版 normalizeDashboard 只挑分组、不改字段名：后端 PascalCase 字段原样留在分组里，
    // 页面与请求体构造再按 PascalCase 取值（见下方 requestShape 说明）。
    const overview = normalizeDashboard({ ...OVERVIEW_TRANSPORT });
    expect(overview.sales.TotalAmount).toBe(345600.5);
    expect(overview.sales.TotalOrders).toBe(12);
    expect(overview.inventory.LowStockProducts).toBe(2);
    expect(overview.production.CompletionRate).toBe(85.5);
    expect(overview.finance.NetProfit).toBe(82000);
    expect(overview.date).toBe('2026-11-18T00:00:00');
  });

  it('传输层 unwrap 后仍能读到顶层指标（五键响应直接返回自身）', async () => {
    const calls = installFetch(() => jsonResponse(OVERVIEW_TRANSPORT));
    const overview = await loadDashboardOverview();
    expect(overview.sales.TotalOrders).toBe(12);
    expect(calls).toHaveLength(1);
  });

  it('兼容 camelCase 与 { success, data } 包装，缺失段回落为空对象', () => {
    // 传输层已剥掉 { success, data }；这里再传一次嵌套 data 也应能读到分组。
    const wrapped = normalizeDashboard({
      success: true,
      data: { sales: { totalAmount: 1 }, Inventory: { TotalValue: 2 } },
    });
    expect(wrapped.sales).toEqual({ totalAmount: 1 });
    expect(wrapped.inventory).toEqual({ TotalValue: 2 });
    expect(wrapped.production).toEqual({});
    expect(normalizeDashboard(undefined)).toEqual({
      sales: {},
      inventory: {},
      production: {},
      finance: {},
      date: undefined,
    });
  });

  it('只读读取只发一次 GET，并带 Bearer', async () => {
    writeSession('synthetic-bearer-token-not-real', { username: 'demo_admin' });
    const calls = installFetch(() => jsonResponse(OVERVIEW_TRANSPORT));

    const overview = await loadDashboardOverview();
    expect(overview.sales.TotalOrders).toBe(12);
    expect(calls).toHaveLength(1);
    expect(calls[0].url).toBe('/api/Dashboard/overview');
    expect(calls[0].method).toBe('GET');
    expect(calls[0].auth).toBe('Bearer synthetic-bearer-token-not-real');
  });

  it('读取失败时按旧版回退：先 POST refresh-all 再重读一次', async () => {
    let overviewHits = 0;
    const calls = installFetch((url) => {
      if (url === '/api/Dashboard/overview') {
        overviewHits += 1;
        return overviewHits === 1 ? jsonResponse({ message: '汇总未就绪' }, 503) : jsonResponse(OVERVIEW_TRANSPORT);
      }
      return jsonResponse({ success: true });
    });

    const overview = await loadDashboardOverview();
    expect(overview.sales.TotalAmount).toBe(345600.5);
    expect(calls.map((call) => call.method + ' ' + call.url)).toEqual([
      'GET /api/Dashboard/overview',
      'POST /api/Dashboard/refresh-all',
      'GET /api/Dashboard/overview',
    ]);
  });

  it('回退后仍失败则抛出，且只重试一次（不无限刷新）', async () => {
    const calls = installFetch(() => jsonResponse({ message: '汇总未就绪' }, 503));

    await expect(loadDashboardOverview()).rejects.toMatchObject({ status: 503 });
    // 回退最多一次：首次读取 + 一次 refresh-all + 一次重读，不会无限刷新
    expect(calls[0]).toEqual({ method: 'GET', url: '/api/Dashboard/overview', body: undefined, auth: undefined });
    expect(calls.filter((call) => call.method === 'POST').length).toBeLessThanOrEqual(1);
    expect(calls.length).toBeLessThanOrEqual(3);
  });

  it('显式刷新先 POST refresh-all 再 GET overview，且不带请求体', async () => {
    const calls = installFetch(() => jsonResponse(OVERVIEW_TRANSPORT));
    await loadDashboardOverview({ forceRefresh: true });
    expect(calls.map((call) => call.method + ' ' + call.url)).toEqual([
      'POST /api/Dashboard/refresh-all',
      'GET /api/Dashboard/overview',
    ]);
    expect(calls[0].body).toBeUndefined();
  });

  it('refresh-all 独立调用只发一次 POST', async () => {
    const calls = installFetch(() => jsonResponse({}));
    await refreshAllDashboards();
    expect(calls).toHaveLength(1);
    expect(calls[0].url).toBe('/api/Dashboard/refresh-all');
    expect(calls[0].method).toBe('POST');
  });

  it('取消信号透传，取消不触发 refresh-all 回退', async () => {
    const controller = new AbortController();
    let seenSignal: AbortSignal | undefined;
    installFetch((_url, init) => {
      seenSignal = init.signal ?? undefined;
      throw new DOMException('aborted', 'AbortError');
    });

    await expect(loadDashboardOverview({ signal: controller.signal })).rejects.toMatchObject({
      aborted: true,
    });
    expect(seenSignal).toBe(controller.signal);
    expect((globalThis.fetch as unknown as { mock: { calls: unknown[] } }).mock.calls).toHaveLength(1);
  });

  it('分析请求体字段名与后端 DashboardAnalysisRequest 一致', () => {
    const input = buildDashboardAnalysisInput(
      normalizeDashboard(OVERVIEW_TRANSPORT),
      'tenant-synth',
    );
    expect(input).toEqual({
      salesAmount: 345600.5,
      orderCount: 12,
      inventoryAlerts: 2,
      customerCount: 37,
      recentOrders: '本月订单12单，销售额¥345,600.50，客户37个',
      tenantId: 'tenant-synth',
    });
  });

  it('无数据时分析请求体按 0 且 tenantId 回落到 demo-tenant', () => {
    const input = buildDashboardAnalysisInput(null);
    expect(input.salesAmount).toBe(0);
    expect(input.orderCount).toBe(0);
    expect(input.inventoryAlerts).toBe(0);
    expect(input.customerCount).toBe(0);
    expect(input.tenantId).toBe('demo-tenant');
  });

  it('分析接口读取 { success, analysis } 并带 JSON Content-Type', async () => {
    writeSession('synthetic-bearer-token-not-real', { tenantId: 'tenant-synth' });
    const calls: Array<Record<string, unknown>> = [];
    vi.stubGlobal(
      'fetch',
      vi.fn(async (url: string, init: RequestInit = {}) => {
        calls.push({ url, headers: init.headers, body: init.body, method: init.method });
        return jsonResponse({ success: true, analysis: '- 关键指标平稳' });
      }),
    );

    const analysis = await requestDashboardAnalysis(buildDashboardAnalysisInput(null));
    expect(analysis).toBe('- 关键指标平稳');
    expect(calls[0].url).toBe('/api/chat/analyze-dashboard');
    expect(calls[0].method).toBe('POST');
    expect((calls[0].headers as Record<string, string>)['Content-Type']).toBe('application/json');
    expect((calls[0].headers as Record<string, string>).Authorization).toBe(
      'Bearer synthetic-bearer-token-not-real',
    );
    expect(JSON.parse(String(calls[0].body))).toMatchObject({ orderCount: 0, tenantId: 'demo-tenant' });
  });

  it('success 为假或缺少 analysis 时给出固定失败文案', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => jsonResponse({ success: false, analysis: '   ' })));
    await expect(requestDashboardAnalysis(buildDashboardAnalysisInput(null))).resolves.toBe(
      '分析失败，请稍后重试。',
    );

    vi.stubGlobal('fetch', vi.fn(async () => jsonResponse({ success: true })));
    await expect(requestDashboardAnalysis(buildDashboardAnalysisInput(null))).resolves.toBe(
      '分析失败，请稍后重试。',
    );
  });

  it('分析标题沿用旧版文案，空正文不拼接标题', () => {
    expect(formatAnalysis('全面分析', '- 建议')).toBe(ANALYSIS_PREFIX['全面分析'] + '- 建议');
    expect(formatAnalysis('今日关注', '')).toBe('');
    expect(Object.keys(ANALYSIS_PREFIX)).toHaveLength(4);
  });
});
describe('读取失败时的写入边界（对齐旧版 DashboardPage.jsx:57-61）', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    window.localStorage.clear();
  });

  /** 统计非 GET 请求次数：写边界断言只看它。 */
  function postCount(calls: Call[]): number {
    return calls.filter((call) => call.method !== 'GET').length;
  }

  it('只有非 2xx 的服务端失败才允许补一次 refresh-all', async () => {
    const calls = installFetch(() => jsonResponse({ message: '汇总未就绪' }, 503));
    await expect(loadDashboardOverview()).rejects.toMatchObject({ status: 503 });
    expect(postCount(calls)).toBe(1);
    expect(calls.filter((call) => call.method === 'POST')).toHaveLength(1);
  });

  it('401 不触发写入（会话失效只清理会话）', async () => {
    writeSession('synthetic-bearer-token-not-real', { username: 'demo_admin' });
    const calls = installFetch(() => jsonResponse({ message: '未授权' }, 401));
    await expect(loadDashboardOverview()).rejects.toMatchObject({ unauthorized: true });
    expect(postCount(calls)).toBe(0);
    expect(window.localStorage.getItem('token')).toBeNull();
  });

  it('403 不触发写入', async () => {
    const calls = installFetch(() => jsonResponse({ message: '无权访问' }, 403));
    await expect(loadDashboardOverview()).rejects.toMatchObject({ status: 403 });
    expect(postCount(calls)).toBe(0);
  });

  it('取消（AbortSignal）不触发写入', async () => {
    const controller = new AbortController();
    const calls = installFetch(() => {
      throw new DOMException('aborted', 'AbortError');
    });
    await expect(loadDashboardOverview({ signal: controller.signal })).rejects.toMatchObject({
      aborted: true,
    });
    expect(postCount(calls)).toBe(0);
  });

  it('网络失败（status 0）不触发写入', async () => {
    const calls = installFetch(() => {
      throw new TypeError('fetch failed');
    });
    await expect(loadDashboardOverview()).rejects.toMatchObject({ status: 0 });
    expect(postCount(calls)).toBe(0);
  });

  it('2xx 但不是合法 JSON 时不触发写入', async () => {
    const calls = installFetch(
      () =>
        new Response('<html>not json</html>', {
          status: 200,
          headers: { 'Content-Type': 'text/html' },
        }),
    );
    await expect(loadDashboardOverview()).rejects.toMatchObject({ status: 200 });
    expect(postCount(calls)).toBe(0);
  });

  it('显式刷新失败不重复 POST', async () => {
    const calls = installFetch((url) =>
      url.endsWith('refresh-all')
        ? jsonResponse({ message: '刷新服务不可用' }, 500)
        : jsonResponse(OVERVIEW_TRANSPORT),
    );
    await expect(loadDashboardOverview({ forceRefresh: true })).rejects.toMatchObject({ status: 500 });
    expect(postCount(calls)).toBe(1);
    expect(calls.map((call) => call.method + ' ' + call.url)).toEqual([
      'POST /api/Dashboard/refresh-all',
    ]);
  });

  it('显式刷新成功但重读失败时也不再补写', async () => {
    const calls = installFetch((url) =>
      url.endsWith('refresh-all') ? jsonResponse({ success: true }) : jsonResponse({ message: '汇总未就绪' }, 503),
    );
    await expect(loadDashboardOverview({ forceRefresh: true })).rejects.toMatchObject({ status: 503 });
    expect(postCount(calls)).toBe(1);
  });

  it('shouldRefreshAfterReadError 判定表：只对服务端 HTTP 失败放行', () => {
    expect(shouldRefreshAfterReadError(new ApiError('汇总未就绪', { status: 500 }))).toBe(true);
    expect(shouldRefreshAfterReadError(new ApiError('服务暂不可用', { status: 503 }))).toBe(true);
    expect(shouldRefreshAfterReadError(new ApiError('参数错误', { status: 400 }))).toBe(true);
    expect(shouldRefreshAfterReadError(new ApiError('登录已失效', { status: 401, unauthorized: true }))).toBe(false);
    expect(shouldRefreshAfterReadError(new ApiError('无权访问', { status: 403 }))).toBe(false);
    expect(shouldRefreshAfterReadError(new ApiError('请求已取消', { aborted: true }))).toBe(false);
    expect(shouldRefreshAfterReadError(new ApiError('无法连接服务', { status: 0 }))).toBe(false);
    // 非 ApiError（例如解析层的普通异常）一律不补写
    expect(shouldRefreshAfterReadError(new Error('boom'))).toBe(false);
    expect(shouldRefreshAfterReadError(undefined)).toBe(false);
  });
});