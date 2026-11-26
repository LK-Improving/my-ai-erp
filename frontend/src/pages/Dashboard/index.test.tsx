import { StrictMode } from 'react';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { readToken, writeSession } from '../../session/storage';
import DashboardPage from './index';

function okJson(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

/** 与后端 DashboardController.GetOverview 一致的顶层 PascalCase 响应。 */
const OVERVIEW = {
  Date: '2026-11-18T00:00:00',
  Sales: { TotalOrders: 12, TotalAmount: 345600.5, GrowthRate: -4.25, TotalCustomers: 37 },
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

type Call = { method: string; url: string; body: string | undefined };

/**
 * Ant Statistic 把整数位与小数位拆成两个 span，纯文本查询命中不到，
 * 这里按内容拼接断言，避免为了可测性改动页面结构。
 */
function statisticText(screenText: string): string {
  return screenText.replace(/\s+/g, '');
}

function expectAmount(value: string) {
  const nodes = Array.from(document.querySelectorAll('.ant-statistic-content-value'));
  const texts = nodes.map((node) => statisticText(node.textContent ?? ''));
  expect(texts).toContain(statisticText(value));
}

function installFetch(handler: (url: string, init: RequestInit) => Response | Promise<Response>) {
  const calls: Call[] = [];
  vi.stubGlobal(
    'fetch',
    vi.fn(async (url: string, init: RequestInit = {}) => {
      calls.push({ method: String(init.method ?? 'GET'), url, body: init.body as string | undefined });
      return handler(url, init);
    }),
  );
  return calls;
}

describe('仪表盘页面', () => {
  beforeEach(() => {
    writeSession('synthetic-bearer-token-not-real', {
      username: 'demo_admin',
      displayName: '合成演示用户',
      tenantId: 'tenant-synth',
    });
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    window.localStorage.clear();
  });

  it('首次进入只发一个只读 overview 请求，并渲染八项指标与三个概览', async () => {
    const calls = installFetch(() => okJson(OVERVIEW));
    render(<DashboardPage />);

    await waitFor(() => expectAmount('345,600.50'));
    expect(calls).toEqual([{ method: 'GET', url: '/api/Dashboard/overview', body: undefined }]);

    // 「库存预警」既是指标标题也是分析标签文案，按 Statistic 标题断言避免歧义。
    const metricTitles = Array.from(document.querySelectorAll('.ant-statistic-title')).map(
      (node) => node.textContent,
    );
    // 四项主指标同一行，其余四项真实指标降为次级，仍全部保留。
    expect(metricTitles).toEqual([
      '本月销售额',
      '订单数量',
      '库存预警',
      '净利润',
      '活跃客户',
      '生产订单',
      '库存总价值',
      '完工率',
    ]);
    expect(screen.getByRole('button', { name: '库存预警' })).toBeInTheDocument();
    for (const title of ['库存概览', '生产概览', '财务概览']) {
      expect(screen.getByText(title)).toBeInTheDocument();
    }
    // 增长率按旧版 < 0 时显示红色与降幅；文案里带图标，按测试标识取文本
    const growth = screen.getByTestId('dashboard-growth');
    expect(growth).toHaveTextContent('4.3%');
    expect(growth.style.color).toBe('rgb(207, 19, 34)');
    expect(screen.getByText('数据日期')).toBeInTheDocument();
    expect(screen.getByText('2026-11-18')).toBeInTheDocument();
    // 挂载阶段没有任何写请求
    expect(calls.some((call) => call.method === 'POST')).toBe(false);
  });

  it('首次读取尚未返回时不展示默认零，返回后展示真实指标', async () => {
    let resolveOverview: (response: Response) => void = () => undefined;
    installFetch(
      () =>
        new Promise<Response>((resolve) => {
          resolveOverview = resolve;
        }),
    );
    render(<DashboardPage />);

    expect(await screen.findByText('正在读取经营指标')).toBeInTheDocument();
    expect(screen.getByText('正在读取其他经营指标')).toBeInTheDocument();
    expect(document.querySelector('.ant-statistic-content-value')).toBeNull();

    resolveOverview(okJson(OVERVIEW));
    await waitFor(() => expectAmount('345,600.50'));
    expect(screen.queryByText('正在读取经营指标')).not.toBeInTheDocument();
    const metricTitles = Array.from(document.querySelectorAll('.ant-statistic-title')).map(
      (node) => node.textContent,
    );
    expect(metricTitles).toEqual([
      '本月销售额',
      '订单数量',
      '库存预警',
      '净利润',
      '活跃客户',
      '生产订单',
      '库存总价值',
      '完工率',
    ]);
  });

  it('刷新尚未返回时隐藏旧指标，返回后展示最新指标', async () => {
    let resolveRefresh: (response: Response) => void = () => undefined;
    let overviewHits = 0;
    installFetch((url) => {
      if (url.endsWith('refresh-all')) {
        return new Promise<Response>((resolve) => {
          resolveRefresh = resolve;
        });
      }
      overviewHits += 1;
      return okJson(overviewHits === 1 ? OVERVIEW : { ...OVERVIEW, Sales: { ...OVERVIEW.Sales, TotalAmount: 222000 } });
    });
    render(<DashboardPage />);
    await waitFor(() => expectAmount('345,600.50'));

    await userEvent.click(screen.getByRole('button', { name: /刷新数据/ }));
    expect(await screen.findByText('正在读取经营指标')).toBeInTheDocument();
    expect(document.querySelector('.ant-statistic-content-value')).toBeNull();

    resolveRefresh(okJson({ success: true }));
    await waitFor(() => expectAmount('222,000.00'));
    expect(screen.queryByText('正在读取经营指标')).not.toBeInTheDocument();
  });

  it('「刷新数据」才发 refresh-all，且顺序为 POST 后 GET', async () => {
    const calls = installFetch((url) =>
      url.endsWith('refresh-all') ? okJson({ success: true }) : okJson(OVERVIEW),
    );
    render(<DashboardPage />);
    await waitFor(() => expectAmount('345,600.50'));

    await userEvent.click(screen.getByRole('button', { name: /刷新数据/ }));

    await waitFor(() =>
      expect(calls.map((call) => call.method + ' ' + call.url)).toEqual([
        'GET /api/Dashboard/overview',
        'POST /api/Dashboard/refresh-all',
        'GET /api/Dashboard/overview',
      ]),
    );
    expect(calls[1].body).toBeUndefined();
  });

  it('首次读取失败时按旧版回退刷新一次并展示数据', async () => {
    let hits = 0;
    const calls = installFetch((url) => {
      if (url.endsWith('overview')) {
        hits += 1;
        return hits === 1 ? okJson({ message: '汇总未就绪' }, 503) : okJson(OVERVIEW);
      }
      return okJson({ success: true });
    });
    render(<DashboardPage />);

    await waitFor(() => expectAmount('345,600.50'));
    expect(calls.map((call) => call.method + ' ' + call.url)).toEqual([
      'GET /api/Dashboard/overview',
      'POST /api/Dashboard/refresh-all',
      'GET /api/Dashboard/overview',
    ]);
  });

  it('读取彻底失败时提示且不渲染假指标，气泡只提示一次', async () => {
    const calls = installFetch(() => okJson({ message: '汇总服务不可用' }, 500));
    render(<DashboardPage />);

    await waitFor(() => expect(screen.getByText('加载仪表盘数据失败：汇总服务不可用')).toBeInTheDocument());
    // 失败回退最多一次 refresh-all，且不会反复重试
    expect(calls.length).toBeLessThanOrEqual(3);
    expect(calls.filter((call) => call.method === 'POST').length).toBeLessThanOrEqual(1);
    expect(calls[0]).toEqual({ method: 'GET', url: '/api/Dashboard/overview', body: undefined });
    const alert = screen.getByRole('alert');
    expect(alert).toHaveTextContent('仪表盘数据暂时无法加载');
    expect(within(alert).getByRole('button', { name: '重试读取' })).toBeInTheDocument();
    expect(document.querySelector('.ant-statistic-content-value')).toBeNull();
    expect(screen.getByRole('button', { name: /AI 智能分析/ })).toBeDisabled();
  });

  it('点击分析标签按旧版请求体发起一次分析并渲染结果', async () => {
    const calls = installFetch((url) =>
      url.endsWith('analyze-dashboard')
        ? okJson({ success: true, analysis: '1) 关注库存\n2) 跟进大客户' })
        : okJson(OVERVIEW),
    );
    render(<DashboardPage />);
    await waitFor(() => expectAmount('345,600.50'));

    await userEvent.click(screen.getByRole('button', { name: '销售趋势' }));

    await waitFor(() => expect(screen.getByTestId('dashboard-analysis-markdown')).toBeInTheDocument());
    const analysisCalls = calls.filter((call) => call.url.endsWith('analyze-dashboard'));
    expect(analysisCalls).toHaveLength(1);
    expect(analysisCalls[0].method).toBe('POST');
    expect(JSON.parse(String(analysisCalls[0].body))).toEqual({
      salesAmount: 345600.5,
      orderCount: 12,
      inventoryAlerts: 2,
      customerCount: 37,
      recentOrders: '本月订单12单，销售额¥345,600.50，客户37个',
      tenantId: 'tenant-synth',
    });
    expect(screen.getByText('销售趋势分析')).toBeInTheDocument();
    const panel = screen.getByTestId('dashboard-analysis-markdown');
    expect(within(panel).getByText('关注库存')).toBeInTheDocument();
  });

  it('AI 智能分析按钮走全面分析，成功文案前缀一致', async () => {
    installFetch((url) =>
      url.endsWith('analyze-dashboard')
        ? okJson({ success: true, analysis: '- 全面结论' })
        : okJson(OVERVIEW),
    );
    render(<DashboardPage />);
    await waitFor(() => expectAmount('345,600.50'));

    await userEvent.click(screen.getByRole('button', { name: /AI 智能分析/ }));
    await waitFor(() => expect(screen.getByText('全面业务分析')).toBeInTheDocument());
  });

  it('分析失败展示可读文案，不崩溃', async () => {
    installFetch((url) =>
      url.endsWith('analyze-dashboard') ? okJson({ success: false }) : okJson(OVERVIEW),
    );
    render(<DashboardPage />);
    await waitFor(() => expectAmount('345,600.50'));

    await userEvent.click(screen.getByRole('button', { name: '今日关注' }));
    await waitFor(() => expect(screen.getByText('分析失败，请稍后重试。')).toBeInTheDocument());
  });

  it('分析接口报错时展示请求失败文案', async () => {
    installFetch((url) =>
      url.endsWith('analyze-dashboard')
        ? okJson({ message: '分析服务超时' }, 504)
        : okJson(OVERVIEW),
    );
    render(<DashboardPage />);
    await waitFor(() => expectAmount('345,600.50'));

    await userEvent.click(screen.getByRole('button', { name: '库存预警' }));
    await waitFor(() => expect(screen.getByText('请求失败: 分析服务超时')).toBeInTheDocument());
  });

  it.each([null, {}, { Date: '2026-11-18T00:00:00' }])('空响应或缺少分组时显示未获取到数据，不发分析请求：%s', async (payload) => {
    const calls = installFetch(() => okJson(payload));
    render(<DashboardPage />);
    await waitFor(() => expect(screen.getAllByText('未获取到数据').length).toBeGreaterThan(8));
    expect(screen.queryByText('undefined')).not.toBeInTheDocument();
    expect(screen.queryByText('NaN')).not.toBeInTheDocument();
    expect(screen.getByText('产品总数: 未获取到数据')).toBeInTheDocument();
    expect(document.querySelectorAll('.ant-statistic-content-value')).toHaveLength(8);
    expect(Array.from(document.querySelectorAll('.ant-statistic-content-value')).every((node) => node.textContent === '未获取到数据')).toBe(true);
    for (const name of [/^今日关注$/, /^销售趋势$/, /^库存预警$/, /^全面分析$/, /AI 智能分析/]) {
      const button = screen.getByRole('button', { name });
      expect(button).toBeDisabled();
      await userEvent.click(button);
    }
    expect(calls.map((call) => call.method + ' ' + call.url)).toEqual(['GET /api/Dashboard/overview']);
  });

  it('各项缺失、空值和无效数值不被当成零，已有字段照常显示', async () => {
    const calls = installFetch(() => okJson({
      Date: '2026-11-18',
      Sales: { TotalAmount: null, TotalOrders: 12, TotalCustomers: '   ' },
      Inventory: { LowStockProducts: {}, TotalValue: '' },
      Production: { TotalProductionOrders: 4, CompletionRate: null, QualityRate: [] },
      Finance: { NetProfit: 82000, TotalRevenue: false },
    }));
    render(<DashboardPage />);
    await waitFor(() => expect(screen.getByText('产品总数: 未获取到数据')).toBeInTheDocument());
    const summary = screen.getByRole('region', { name: '本期经营摘要' });
    const salesValue = within(summary).getByRole('heading', { name: '本月销售额' }).parentElement;
    const ordersValue = within(summary).getByRole('heading', { name: '订单数量' }).parentElement;
    expect(salesValue).toHaveTextContent('未获取到数据');
    expect(ordersValue).toHaveTextContent('12单');
    expect(screen.getByText('库存总价值: 未获取到数据')).toBeInTheDocument();
    expect(screen.getByText('完工率: 未获取到数据')).toBeInTheDocument();
    expect(screen.getByText('本月收入: 未获取到数据')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /AI 智能分析/ })).toBeDisabled();
    expect(calls).toHaveLength(1);
  });

  it('真实零值正常显示且可用于 AI 分析请求', async () => {
    const zero = {
      Date: '2026-11-18',
      Sales: { TotalAmount: 0, TotalOrders: 0, TotalCustomers: 0 },
      Inventory: { LowStockProducts: 0, TotalValue: 0 },
      Production: { TotalProductionOrders: 0, CompletionRate: 0, QualityRate: 0 },
      Finance: { NetProfit: 0, TotalRevenue: 0, ProfitMargin: 0, CashFlow: 0, TotalReceivable: 0, TotalPayable: 0 },
    };
    const calls = installFetch((url) => url.endsWith('analyze-dashboard') ? okJson({ success: true, analysis: '零值分析' }) : okJson(zero));
    render(<DashboardPage />);
    await waitFor(() => expectAmount('0.00'));
    expect(screen.getByText('库存总价值: ¥0.00')).toBeInTheDocument();
    expect(screen.getByText('完工率: 0%')).toBeInTheDocument();
    const button = screen.getByRole('button', { name: /AI 智能分析/ });
    expect(button).toBeEnabled();
    await userEvent.click(button);
    await screen.findByText('零值分析');
    const analysis = calls.find((call) => call.url.endsWith('analyze-dashboard'));
    expect(JSON.parse(String(analysis?.body))).toMatchObject({ salesAmount: 0, orderCount: 0, inventoryAlerts: 0, customerCount: 0 });
  });

  it.each(['totalAmount', 'totalOrders', 'totalCustomers', 'lowStockProducts'])('缺少分析必要字段 %s 时禁止所有分析', async (missing) => {
    const sales = { totalAmount: 123, totalOrders: 2, totalCustomers: 3 } as Record<string, number | null>;
    const inventory = { lowStockProducts: 1 } as Record<string, number | null>;
    if (missing in sales) sales[missing] = null;
    else inventory[missing] = null;
    const calls = installFetch(() => okJson({ sales, inventory }));
    render(<DashboardPage />);
    await waitFor(() => expect(screen.getAllByText('未获取到数据').length).toBeGreaterThan(0));
    for (const name of [/^今日关注$/, /^销售趋势$/, /^库存预警$/, /^全面分析$/, /AI 智能分析/]) {
      expect(screen.getByRole('button', { name })).toBeDisabled();
    }
    expect(calls).toHaveLength(1);
  });

  it('刷新失败隐藏旧数据与旧 AI 结果，仅读取重试后恢复', async () => {
    const calls = installFetch((url) => {
      if (url.endsWith('refresh-all')) return okJson({ message: '刷新失败' }, 500);
      if (url.endsWith('analyze-dashboard')) return okJson({ success: true, analysis: '旧分析内容' });
      return okJson(OVERVIEW);
    });
    render(<DashboardPage />);
    await waitFor(() => expectAmount('345,600.50'));
    await userEvent.click(screen.getByRole('button', { name: /AI 智能分析/ }));
    await screen.findByText('旧分析内容');
    await userEvent.click(screen.getByRole('button', { name: /刷新数据/ }));
    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent('仪表盘数据暂时无法加载');
    expect(screen.queryByText('旧分析内容')).not.toBeInTheDocument();
    expect(screen.queryByText('2026-11-18')).not.toBeInTheDocument();
    expect(document.querySelector('.ant-statistic-content-value')).toBeNull();
    expect(screen.queryByText('库存概览')).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: /AI 智能分析/ })).toBeDisabled();
    await userEvent.click(within(alert).getByRole('button', { name: '重试读取' }));
    await waitFor(() => expectAmount('345,600.50'));
    expect(screen.getByRole('button', { name: /AI 智能分析/ })).toBeEnabled();
    expect(calls.map((call) => call.method + ' ' + call.url)).toEqual([
      'GET /api/Dashboard/overview', 'POST /api/chat/analyze-dashboard',
      'POST /api/Dashboard/refresh-all', 'GET /api/Dashboard/overview',
    ]);
  });

  it('已有数据时刷新后遇到 403，隐藏业务数据和受保护分析', async () => {
    let reads = 0;
    installFetch((url) => {
      if (url.endsWith('refresh-all')) return okJson({ success: true });
      reads += 1;
      return reads === 1 ? okJson(OVERVIEW) : okJson({ message: '无权访问' }, 403);
    });
    render(<DashboardPage />);
    await waitFor(() => expectAmount('345,600.50'));
    await userEvent.click(screen.getByRole('button', { name: /刷新数据/ }));
    expect(await screen.findByRole('alert')).toHaveTextContent('无权访问仪表盘数据');
    expect(document.querySelector('.ant-statistic-content-value')).toBeNull();
    expect(screen.queryByText('2026-11-18')).not.toBeInTheDocument();
    expect(screen.queryByText('库存概览')).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /AI 智能分析/ })).not.toBeInTheDocument();
  });

  it('卸载后到达的响应不再写入状态', async () => {
    let resolveOverview: (response: Response) => void = () => undefined;
    vi.stubGlobal(
      'fetch',
      vi.fn(
        () =>
          new Promise<Response>((resolve) => {
            resolveOverview = resolve;
          }),
      ),
    );
    const errorSpy = vi.spyOn(console, 'error').mockImplementation(() => undefined);
    const { unmount } = render(<DashboardPage />);
    unmount();
    resolveOverview(okJson(OVERVIEW));
    await new Promise((resolve) => setTimeout(resolve, 20));
    expect(errorSpy).not.toHaveBeenCalled();
    errorSpy.mockRestore();
  });
});
describe('仪表盘写请求边界', () => {
  beforeEach(() => {
    writeSession('synthetic-bearer-token-not-real', { username: 'demo_admin', tenantId: 'tenant-synth' });
  });
  afterEach(() => {
    vi.unstubAllGlobals();
    window.localStorage.clear();
  });

  const posts = (calls: Call[]) => calls.filter((call) => call.method === 'POST');

  /** message 容器跨用例复用，可能残留上一条错误提示；断言取最新一条。 */
  const expectLatestError = async (pattern: RegExp) => {
    await waitFor(() => {
      const notices = Array.from(document.querySelectorAll('.ant-message-notice-content'));
      expect(notices.length).toBeGreaterThan(0);
      expect(notices[notices.length - 1].textContent ?? '').toMatch(pattern);
    });
  };

  it('overview 返回 401：只提示失败，不发 refresh-all', async () => {
    const calls = installFetch(() => okJson({ message: '未授权' }, 401));
    render(<DashboardPage />);
    await expectLatestError(/加载仪表盘数据失败/);
    expect(posts(calls)).toHaveLength(0);
  });

  it('overview 返回 403：不发 refresh-all', async () => {
    const calls = installFetch(() => okJson({ message: '无权访问' }, 403));
    render(<DashboardPage />);
    await expectLatestError(/加载仪表盘数据失败/);
    expect(posts(calls)).toHaveLength(0);
  });

  it('网络失败：不发 refresh-all', async () => {
    const calls = installFetch(() => {
      throw new TypeError('fetch failed');
    });
    render(<DashboardPage />);
    await expectLatestError(/加载仪表盘数据失败/);
    expect(posts(calls)).toHaveLength(0);
  });

  it('overview 返回 200 但响应体损坏：不发 refresh-all 且不渲染假数据', async () => {
    const calls = installFetch(() => new Response('{oops', { status: 200, headers: { 'Content-Type': 'application/json' } }));
    render(<DashboardPage />);
    await expectLatestError(/加载仪表盘数据失败/);
    expect(posts(calls)).toHaveLength(0);
    expect(document.querySelector('.ant-statistic-content-value')).toBeNull();
    expect(screen.getByRole('alert')).toHaveTextContent('仪表盘数据暂时无法加载');
  });

  it('overview 返回 5xx：补一次 refresh-all 后成功展示', async () => {
    let hits = 0;
    const calls = installFetch((url) => {
      if (url.endsWith('overview')) {
        hits += 1;
        return hits === 1 ? okJson({ message: '汇总未就绪' }, 503) : okJson(OVERVIEW);
      }
      return okJson({ success: true });
    });
    render(<DashboardPage />);
    await waitFor(() => expectAmount('345,600.50'));
    expect(posts(calls)).toHaveLength(1);
  });

  it('显式刷新失败只发一次 POST，不重复补写', async () => {
    const calls = installFetch((url) =>
      url.endsWith('refresh-all') ? okJson({ message: '刷新失败' }, 500) : okJson(OVERVIEW),
    );
    render(<DashboardPage />);
    await waitFor(() => expectAmount('345,600.50'));
    await userEvent.click(screen.getByRole('button', { name: /刷新数据/ }));
    await expectLatestError(/加载仪表盘数据失败/);
    expect(posts(calls)).toHaveLength(1);
  });
});

const SALES_SNAPSHOT = {
  id: 'a2b88ec1-3333-4444-8888-aaaaaaaaaaaa',
  statDate: '2026-06-03T00:00:00',
  totalOrders: 42,
  totalOrderAmount: 12500.25,
  shippedOrders: 20,
  completedOrders: 10,
  totalCustomers: 25,
  newCustomers: 2,
  topProducts: '[]',
  salesTrend: '[]',
  growthRate: -2.5,
  createdAt: '2026-06-03T06:00:00',
  createdBy: null,
  updatedAt: null,
  updatedBy: null,
  isDeleted: false,
};

describe('工作台 Java 试点开关', () => {
  beforeEach(() => {
    writeSession('synthetic-bearer-token-not-real', {
      username: 'demo_admin',
      displayName: '合成演示用户',
      tenantId: 'tenant-synth',
    });
    window.localStorage.removeItem('erp.javaPilot');
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    window.localStorage.clear();
  });

  it('开关关闭时只发 GET /api/Dashboard/overview', async () => {
    const calls = installFetch(() => okJson(OVERVIEW));
    render(<DashboardPage />);
    await waitFor(() => expectAmount('345,600.50'));
    expect(calls.map((call) => call.method + ' ' + call.url)).toEqual(['GET /api/Dashboard/overview']);
    expect(calls.some((call) => call.url.includes('SalesDashboard') || call.url.includes('refresh-all'))).toBe(false);
  });

  it('开关开启时只读销售快照，刷新按钮也不发 refresh-all', async () => {
    window.localStorage.setItem('erp.javaPilot', 'on');
    const calls = installFetch(() => okJson(SALES_SNAPSHOT));
    render(<DashboardPage />);
    await waitFor(() => expectAmount('12,500.25'));
    expect(screen.getByText('2026-06-03')).toBeInTheDocument();
    expect(screen.getByText('产品总数: 未获取到数据')).toBeInTheDocument();
    expect(screen.getByText('试点只读取销售快照，不会刷新写入')).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: /刷新数据/ }));
    await waitFor(() => expect(calls).toHaveLength(2));
    expect(calls.map((call) => call.method + ' ' + call.url)).toEqual([
      'GET /api/SalesDashboard/latest',
      'GET /api/SalesDashboard/latest',
    ]);
  });

  it('开关开启后读取失败也不补写 refresh-all，重试仍是同一只读 GET', async () => {
    window.localStorage.setItem('erp.javaPilot', 'on');
    const calls = installFetch(() => okJson({ title: '服务器内部错误', detail: '示例故障' }, 503));
    render(<DashboardPage />);
    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent('仪表盘数据暂时无法加载');
    expect(calls.map((call) => call.method + ' ' + call.url)).toEqual(['GET /api/SalesDashboard/latest']);

    await userEvent.click(within(alert).getByRole('button', { name: '重试读取' }));
    await waitFor(() => expect(calls).toHaveLength(2));
    expect(calls.every((call) => call.method === 'GET' && call.url === '/api/SalesDashboard/latest')).toBe(true);
  });

  it('Java 返回 403 时显示无权限，且不提供重试', async () => {
    window.localStorage.setItem('erp.javaPilot', 'on');
    const calls = installFetch(() =>
      okJson({ status: 403, title: '无权访问', detail: '无权读取全局销售快照' }, 403),
    );
    render(<DashboardPage />);
    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent('无权访问仪表盘数据');
    expect(alert).toHaveTextContent('无权限');
    expect(within(alert).queryByRole('button', { name: '重试读取' })).not.toBeInTheDocument();
    expect(document.querySelector('.ant-statistic-content-value')).toBeNull();
    expect(calls).toEqual([{ method: 'GET', url: '/api/SalesDashboard/latest', body: undefined }]);
    expect(readToken()).toBe('synthetic-bearer-token-not-real');
  });

  it('Java 返回 404 时显示无数据，不渲染零值，也不刷新', async () => {
    window.localStorage.setItem('erp.javaPilot', 'on');
    const calls = installFetch(() =>
      okJson({ status: 404, title: '资源不存在', detail: '暂无销售看板数据' }, 404),
    );
    render(<DashboardPage />);
    expect(await screen.findByRole('status')).toHaveTextContent('暂无销售看板数据');
    expect(screen.getByText('无数据')).toBeInTheDocument();
    expect(screen.queryByText('仪表盘数据暂时无法加载')).not.toBeInTheDocument();
    expect(document.querySelector('.ant-statistic-content-value')).toBeNull();
    expect(calls).toEqual([{ method: 'GET', url: '/api/SalesDashboard/latest', body: undefined }]);
  });

  it('先返回慢响应再返回 200，加载结束且数值可见', async () => {
    window.localStorage.setItem('erp.javaPilot', 'on');
    const resolvers: Array<(response: Response) => void> = [];
    installFetch(
      () =>
        new Promise<Response>((resolve) => {
          resolvers.push(resolve);
        }),
    );
    render(
      <StrictMode>
        <DashboardPage />
      </StrictMode>,
    );

    expect(await screen.findByText('正在读取经营指标')).toBeInTheDocument();
    await waitFor(() => expect(resolvers.length).toBeGreaterThanOrEqual(2));

    resolvers[0](okJson({ ...SALES_SNAPSHOT, totalOrderAmount: 8, totalOrders: 8 }));
    resolvers[resolvers.length - 1](okJson(SALES_SNAPSHOT));

    await waitFor(() => expectAmount('12,500.25'));
    expect(screen.queryByText('正在读取经营指标')).not.toBeInTheDocument();
    expect(screen.queryByText('正在读取其他经营指标')).not.toBeInTheDocument();
    expect(screen.getByText('42')).toBeInTheDocument();
  });

  it('Java 返回 401 时清理会话，且不补写', async () => {
    window.localStorage.setItem('erp.javaPilot', 'on');
    const calls = installFetch(() => new Response('', { status: 401 }));
    render(<DashboardPage />);
    await waitFor(() => expect(readToken()).toBeNull());
    expect(calls.map((call) => call.method + ' ' + call.url)).toEqual(['GET /api/SalesDashboard/latest']);
  });
});