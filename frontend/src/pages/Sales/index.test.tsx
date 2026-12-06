import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { readToken, writeSession } from '../../session/storage';
import SalesPage from './index';

type Call = { url: string; init: RequestInit };

const orders = [
  {
    id: 'so-1',
    orderNumber: 'SO-SYN-0001',
    customerId: 'c-1',
    customerName: '合成客户甲',
    netAmount: 1200,
    grossMargin: 300,
    status: 'Draft',
    orderDate: '2026-11-18T00:00:00Z',
    items: [{ productId: 'p-1', productName: '合成产品甲', quantity: 2, unitPrice: 600, lineTotal: 1200 }],
  },
  {
    id: 'so-2',
    orderNumber: 'SO-SYN-0002',
    customerId: 'c-2',
    customerName: '合成客户乙',
    netAmount: 800,
    grossMargin: 100,
    status: 'PendingApproval',
    orderDate: '2026-11-17T00:00:00Z',
    items: [],
  },
];

const customers = [{ id: 'c-1', customerCode: 'CUS-SYN-1', customerName: '合成客户甲', level: 'A', status: 'Active' }];
const products = [{ id: 'p-1', productCode: 'SYN-001', productName: '合成产品甲', standardPrice: 128.5 }];

function jsonResponse(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

function installRoutes(overrides: Record<string, () => Response | Promise<Response>> = {}) {
  const calls: Call[] = [];
  const routes: Record<string, () => Response | Promise<Response>> = {
    '/api/SalesOrder': () => jsonResponse({ data: orders }),
    '/api/Customer?pageSize=200': () => jsonResponse({ data: { items: customers } }),
    '/api/Product': () => jsonResponse({ data: { items: products } }),
    ...overrides,
  };
  const fetchMock = vi.fn(async (url: string, init: RequestInit = {}) => {
    const call = { url, init };
    calls.push(call);
    const method = String(init.method || 'GET');
    const key = method === 'GET' ? url : method + ' ' + url;
    const handler = overrides[key] || (method === 'GET' ? routes[url] : undefined);
    if (!handler) return jsonResponse({ message: '未建模的请求 ' + key }, 500);
    return handler();
  });
  vi.stubGlobal('fetch', fetchMock);
  return { calls, fetchMock };
}

async function waitForEnabledButton(name: RegExp, index = 0): Promise<HTMLElement> {
  const deadline = Date.now() + 4000;
  for (;;) {
    const candidates = screen.getAllByRole('button', { name });
    const target = candidates[index];
    if (target && !target.hasAttribute('disabled')) return target;
    if (Date.now() > deadline) throw new Error('按钮未在 4s 内可用: ' + name);
    await new Promise((resolve) => setTimeout(resolve, 50));
  }
}

async function waitForRow(text: string): Promise<void> {
  await waitFor(() => expect(screen.getByText(text)).toBeInTheDocument(), { timeout: 4000 });
}
describe('销售管理页', () => {
  beforeEach(() => {
    writeSession('synthetic-bearer-token-not-real', {
      username: 'demo_admin',
      displayName: '合成演示用户',
      tenantId: 'tenant-synth',
    });
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    window.localStorage.removeItem('erp.javaPilot');
  });

  it('首屏按旧版三个只读契约加载并展示统计、订单、客户与产品', async () => {
    const { calls } = installRoutes();
    render(<SalesPage />);

    await waitFor(() => expect(screen.getByText('SO-SYN-0001')).toBeInTheDocument());
    expect(calls.filter((call) => String(call.init.method || 'GET') === 'GET')).toHaveLength(3);
    for (const call of calls) {
      expect((call.init.headers as Record<string, string>).Authorization).toBe(
        'Bearer synthetic-bearer-token-not-real',
      );
    }
    // 统计口径：合计 2000，待审批 1，已审批 0（用 role=status 定位统计卡，避免与表格状态 Tag 混淆）
    const stats = screen.getAllByText('待审批', { selector: '.ant-statistic-title' });
    expect(stats).toHaveLength(1);
    const pendingCard = stats[0].closest('.ant-statistic') as HTMLElement;
    expect(within(pendingCard).getByText('1')).toBeInTheDocument();
    const amountCard = screen
      .getAllByText('销售额', { selector: '.ant-statistic-title' })[0]
      .closest('.ant-statistic') as HTMLElement;
    expect(within(amountCard).getByText('2,000')).toBeInTheDocument();
    expect(within(amountCard).getByText('.00')).toBeInTheDocument();
    expect(amountCard.closest('[data-sales-total]')).toHaveAttribute('data-sales-total', '2000.00');

    fireEvent.click(screen.getByRole('tab', { name: '客户管理' }));
    await waitFor(() => expect(screen.getByText('CUS-SYN-1')).toBeInTheDocument());
    fireEvent.click(screen.getByRole('tab', { name: '产品目录' }));
    await waitFor(() => expect(screen.getByText('SYN-001')).toBeInTheDocument());
  }, 15000);

  it('超大定点金额合计显示 10,000,000,000,000,099.54，不再失真', async () => {
    installRoutes({
      '/api/SalesOrder': () =>
        jsonResponse({
          data: [
            {
              ...orders[0],
              id: 'so-big-1',
              orderNumber: 'SO-SYN-BIG-1',
              netAmount: '9999999999999999.99',
              grossMargin: '1.00',
              items: [
                {
                  productId: 'p-1',
                  productName: '合成产品甲',
                  quantity: 1,
                  unitPrice: '9999999999999999.99',
                  lineTotal: '9999999999999999.99',
                },
              ],
            },
            {
              ...orders[1],
              id: 'so-big-2',
              orderNumber: 'SO-SYN-BIG-2',
              netAmount: '99.55',
              grossMargin: '0.55',
            },
          ],
        }),
    });
    render(<SalesPage />);
    await waitFor(() => expect(screen.getByText('SO-SYN-BIG-1')).toBeInTheDocument());

    const amountCard = screen
      .getAllByText('销售额', { selector: '.ant-statistic-title' })[0]
      .closest('.ant-statistic') as HTMLElement;
    expect(within(amountCard).getByText('10,000,000,000,000,099')).toBeInTheDocument();
    expect(within(amountCard).getByText('.54')).toBeInTheDocument();
    expect(amountCard.closest('[data-sales-total]')).toHaveAttribute(
      'data-sales-total',
      '10000000000000099.54',
    );
    expect(screen.getByText('¥9,999,999,999,999,999.99')).toBeInTheDocument();
    expect(screen.getByText('¥99.55')).toBeInTheDocument();
  });

  it('搜索按订单号/客户过滤，清空后恢复', async () => {
    installRoutes();
    render(<SalesPage />);
    await waitFor(() => expect(screen.getByText('SO-SYN-0001')).toBeInTheDocument());

    const search = screen.getByPlaceholderText('搜索订单号/客户');
    fireEvent.change(search, { target: { value: '客户乙' } });
    await waitFor(() => expect(screen.queryByText('SO-SYN-0001')).not.toBeInTheDocument());
    expect(screen.getByText('SO-SYN-0002')).toBeInTheDocument();

    fireEvent.change(search, { target: { value: '' } });
    await waitFor(() => expect(screen.getByText('SO-SYN-0001')).toBeInTheDocument());
  });

  it('展开订单行显示明细（产品/数量/单价/金额）', async () => {
    installRoutes();
    render(<SalesPage />);
    await waitFor(() => expect(screen.getByText('SO-SYN-0001')).toBeInTheDocument());

    const expandButton = document.querySelector('.ant-table-row-expand-icon') as HTMLElement;
    fireEvent.click(expandButton);

    await waitFor(() => expect(screen.getByText('合成产品甲')).toBeInTheDocument());
    expect(screen.getByText('¥600.00')).toBeInTheDocument();
  });

  it('草稿行可提交、待审批行可审批、可启动履约，各单次 POST', async () => {
    const { calls } = installRoutes({
      'POST /api/SalesOrder/so-1/submit': () => jsonResponse({ success: true }),
      'POST /api/SalesOrder/so-2/approve': () => jsonResponse({ success: true }),
      'POST /api/SalesOrder/so-1/confirm-fulfillment': () => jsonResponse({ success: true }),
    });
    render(<SalesPage />);
    await waitForRow('SO-SYN-0001');

    fireEvent.click(await waitForEnabledButton(/提\s*交/, 0));
    await waitFor(() =>
      expect(calls.some((call) => call.url === '/api/SalesOrder/so-1/submit')).toBe(true),
      { timeout: 4000 },
    );

    await waitForRow('SO-SYN-0001');
    fireEvent.click(await waitForEnabledButton(/审\s*批/, 0));
    await waitFor(() =>
      expect(calls.some((call) => call.url === '/api/SalesOrder/so-2/approve')).toBe(true),
      { timeout: 4000 },
    );

    await waitForRow('SO-SYN-0001');
    fireEvent.click(await waitForEnabledButton(/履\s*约/, 0));
    await waitFor(() =>
      expect(calls.some((call) => call.url === '/api/SalesOrder/so-1/confirm-fulfillment')).toBe(true),
      { timeout: 4000 },
    );

    const writes = calls.filter((call) => String(call.init.method) === 'POST');
    expect(writes).toHaveLength(3);
  }, 20000);

  it('仅管理员可取消草稿、待审批和已审批订单', async () => {
    writeSession('token', { role: 'admin' });
    installRoutes({
      '/api/SalesOrder': () => jsonResponse({ data: ['Draft', 'PendingApproval', 'Approved', 'Cancelled', 'Processing', 'Rejected'].map((status, index) => ({
        id: `order-${index}`, orderNumber: `ORDER-${index}`, status,
      })) }),
    });
    const { unmount } = render(<SalesPage />);
    await waitForRow('ORDER-5');
    for (let index = 0; index < 6; index++) {
      const row = screen.getByText(`ORDER-${index}`).closest('tr') as HTMLElement;
      expect(Boolean(within(row).queryByRole('button', { name: '取消订单' }))).toBe(index < 3);
    }
    unmount();
    writeSession('token', { role: 'sales' });
    render(<SalesPage />);
    await waitForRow('ORDER-0');
    expect(screen.queryByRole('button', { name: '取消订单' })).not.toBeInTheDocument();
  }, 15000);

  it('确认取消后发送请求并刷新，放弃确认不发送请求', async () => {
    writeSession('token', { role: 'admin' });
    let cancelled = false;
    const { calls } = installRoutes({
      '/api/SalesOrder': () => jsonResponse({ data: [{ ...orders[0], status: cancelled ? 'Cancelled' : 'Draft' }] }),
      'POST /api/SalesOrder/so-1/cancel': () => { cancelled = true; return jsonResponse({ success: true }); },
    });
    render(<SalesPage />);
    await waitForRow('SO-SYN-0001');
    fireEvent.click(screen.getByRole('button', { name: '取消订单' }));
    expect(await screen.findByText('取消后订单将无法继续处理。缺货时生成或复用的生产草稿不会自动取消，请人工核对。')).toBeInTheDocument();
    fireEvent.click(await screen.findByRole('button', { name: /返\s*回/ }));
    expect(calls.filter((call) => call.init.method === 'POST')).toHaveLength(0);
    fireEvent.click(screen.getByRole('button', { name: '取消订单' }));
    fireEvent.click(await screen.findByRole('button', { name: '确认取消' }));
    await waitFor(() => expect(screen.getByText('已取消')).toBeInTheDocument());
    expect(screen.queryByRole('button', { name: '取消订单' })).not.toBeInTheDocument();
    expect(calls.filter((call) => call.url === '/api/SalesOrder/so-1/cancel')).toHaveLength(1);
    expect(calls.filter((call) => call.url === '/api/SalesOrder' && call.init.method !== 'POST')).toHaveLength(2);
  }, 40000);

  it('取消已展开订单后更新履约详情，收起再展开不显示旧缓存', async () => {
    writeSession('token', { role: 'admin' });
    let cancelled = false;
    const { calls } = installRoutes({
      '/api/SalesOrder': () => jsonResponse({ data: [{ ...orders[0], status: cancelled ? 'Cancelled' : 'Approved' }] }),
      '/api/SalesOrder/so-1/fulfillment': () => jsonResponse({ data: { orderId: 'so-1', fulfillmentStage: cancelled ? '取消后履约' : '取消前履约', steps: [] } }),
      'POST /api/SalesOrder/so-1/cancel': () => { cancelled = true; return jsonResponse({ success: true }); },
    });
    render(<SalesPage />);
    await waitForRow('SO-SYN-0001');
    const expand = () => document.querySelector('.ant-table-row-expand-icon') as HTMLElement;
    fireEvent.click(expand());
    await screen.findByText(/取消前履约/);
    fireEvent.click(screen.getByRole('button', { name: '取消订单' }));
    fireEvent.click(await screen.findByRole('button', { name: '确认取消' }));
    await screen.findByText(/取消后履约/);
    expect(screen.queryByText(/取消前履约/)).not.toBeInTheDocument();
    fireEvent.click(expand());
    fireEvent.click(expand());
    expect(screen.getByText(/取消后履约/)).toBeInTheDocument();
    expect(calls.filter((call) => call.url === '/api/SalesOrder/so-1/fulfillment')).toHaveLength(2);
  }, 15000);

  it('收起后取消订单时忽略迟到的旧履约响应', async () => {
    writeSession('token', { role: 'admin' });
    let cancelled = false;
    let resolveOld!: (response: Response) => void;
    const oldResponse = new Promise<Response>((resolve) => { resolveOld = resolve; });
    const { calls } = installRoutes({
      '/api/SalesOrder': () => jsonResponse({ data: [{ ...orders[0], status: cancelled ? 'Cancelled' : 'Approved' }] }),
      '/api/SalesOrder/so-1/fulfillment': () => cancelled
        ? jsonResponse({ data: { orderId: 'so-1', fulfillmentStage: '取消后履约', steps: [] } })
        : oldResponse,
      'POST /api/SalesOrder/so-1/cancel': () => { cancelled = true; return jsonResponse({ success: true }); },
    });
    render(<SalesPage />);
    await waitForRow('SO-SYN-0001');
    const expand = () => document.querySelector('.ant-table-row-expand-icon') as HTMLElement;
    fireEvent.click(expand());
    fireEvent.click(expand());
    fireEvent.click(screen.getByRole('button', { name: '取消订单' }));
    fireEvent.click(await screen.findByRole('button', { name: '确认取消' }));
    await waitFor(() => expect(calls.filter((call) => call.url === '/api/SalesOrder/so-1/fulfillment')).toHaveLength(2));
    await screen.findByText('已取消');
    await act(async () => {
      resolveOld(jsonResponse({ data: { orderId: 'so-1', fulfillmentStage: '取消前履约', steps: [] } }));
      await oldResponse;
    });
    fireEvent.click(expand());
    await screen.findByText(/取消后履约/);
    expect(screen.queryByText(/取消前履约/)).not.toBeInTheDocument();
  }, 15000);

  it('取消被后端拒绝时展示人工核对提示且不刷新或重试', async () => {
    writeSession('token', { role: 'admin' });
    const { calls } = installRoutes({
      'POST /api/SalesOrder/so-1/cancel': () => jsonResponse({ message: '历史预留请人工核对' }, 409),
    });
    render(<SalesPage />);
    await waitForRow('SO-SYN-0001');
    const row = screen.getByText('SO-SYN-0001').closest('tr') as HTMLElement;
    fireEvent.click(within(row).getByRole('button', { name: '取消订单' }));
    fireEvent.click(await screen.findByRole('button', { name: '确认取消' }));
    await waitFor(() => expect(screen.getByText(/取消订单失败: 历史预留请人工核对/)).toBeInTheDocument());
    expect(calls.filter((call) => call.url === '/api/SalesOrder/so-1/cancel')).toHaveLength(1);
    expect(calls.filter((call) => call.url === '/api/SalesOrder')).toHaveLength(1);
  }, 15000);

  it('审批失败给出服务端文案且不重试（保留原审批授权判断）', async () => {
    const { calls } = installRoutes({
      'POST /api/SalesOrder/so-2/approve': () => jsonResponse({ message: '当前用户无审批权限' }, 403),
    });
    render(<SalesPage />);
    await waitForRow('SO-SYN-0002');

    fireEvent.click(await waitForEnabledButton(/审\s*批/, 0));

    await waitFor(() => expect(screen.getByText(/审批通过失败: 当前用户无审批权限/)).toBeInTheDocument(), {
      timeout: 4000,
    });
    expect(calls.filter((call) => call.url === '/api/SalesOrder/so-2/approve')).toHaveLength(1);
  }, 20000);

  it('创建订单只发一次 POST，请求体带 Bearer 且字段与旧版一致', async () => {
    const { calls } = installRoutes({
      'POST /api/SalesOrder': () => jsonResponse({ success: true, data: { id: 'so-new' } }),
    });
    render(<SalesPage />);
    await waitForRow('SO-SYN-0001');

    fireEvent.click(screen.getByRole('button', { name: /新建订单/ }));
    const dialog = await screen.findByRole('dialog');

    // 客户下拉
    fireEvent.mouseDown(dialog.querySelector('#customerId') as HTMLElement);
    const option = await waitFor(() => {
      const found = Array.from(document.querySelectorAll('.ant-select-item-option')).find(
        (node) => node.textContent === '合成客户甲',
      );
      if (!found) throw new Error('客户选项未出现');
      return found as HTMLElement;
    });
    fireEvent.click(option);

    // 产品下拉
    fireEvent.mouseDown(dialog.querySelector('#items_0_productId') as HTMLElement);
    const productOption = await waitFor(() => {
      const found = Array.from(document.querySelectorAll('.ant-select-item-option')).find(
        (node) => (node.textContent || '').indexOf('合成产品甲') === 0,
      );
      if (!found) throw new Error('产品选项未出现');
      return found as HTMLElement;
    });
    fireEvent.click(productOption);

    fireEvent.change(dialog.querySelector('#items_0_quantity') as HTMLElement, { target: { value: '3' } });

    fireEvent.click(within(dialog).getByRole('button', { name: /^(OK|确\s*定)$/ }));

    await waitFor(() => expect(calls.some((call) => call.url === '/api/SalesOrder' && call.init.method === 'POST')).toBe(true));
    await waitFor(() => expect(screen.getByText('销售订单已创建')).toBeInTheDocument());

    const creates = calls.filter((call) => call.url === '/api/SalesOrder' && call.init.method === 'POST');
    expect(creates).toHaveLength(1);
    expect(calls.some((call) => call.url.indexOf('/submit') >= 0)).toBe(false);
    const body = JSON.parse(String(creates[0].init.body));
    expect(body).toMatchObject({
      customerId: 'c-1',
      salesPerson: '合成演示用户',
      submitForApproval: true,
    });
    expect(body.items).toHaveLength(1);
    expect(body.items[0]).toMatchObject({ productId: 'p-1', quantity: 3, discount: 0 });
    expect((creates[0].init.headers as Record<string, string>).Authorization).toBe(
      'Bearer synthetic-bearer-token-not-real',
    );
  }, 20000);

  it('加载失败提示错误且不展示订单表', async () => {
    installRoutes({ '/api/Customer?pageSize=200': () => jsonResponse({ message: '客户服务不可用' }, 503) });
    render(<SalesPage />);
    await waitFor(() => expect(screen.getByText(/加载销售数据失败: 客户服务不可用/)).toBeInTheDocument());
    expect(screen.queryByText('SO-SYN-0001')).not.toBeInTheDocument();
  });

  it('AI 分析命中旧版 analyze-dashboard 契约并渲染结果', async () => {
    const { calls } = installRoutes({
      'POST /api/chat/analyze-dashboard': () => jsonResponse({ success: true, analysis: '合成销售分析结果' }),
    });
    render(<SalesPage />);
    await waitFor(() => expect(screen.getByText('SO-SYN-0001')).toBeInTheDocument());

    fireEvent.click(screen.getByText('销售趋势'));

    await waitFor(() => expect(screen.getByText('合成销售分析结果')).toBeInTheDocument());
    const analysisCalls = calls.filter((call) => call.url === '/api/chat/analyze-dashboard');
    expect(analysisCalls).toHaveLength(1);
    expect(JSON.parse(String(analysisCalls[0].init.body))).toMatchObject({
      salesAmount: 2000,
      orderCount: 2,
      inventoryAlerts: 0,
      customerCount: 2,
      tenantId: 'tenant-synth',
    });
  });

  it('AI 分析失败展示失败文案', async () => {
    installRoutes({
      'POST /api/chat/analyze-dashboard': () => jsonResponse({ message: '模型不可用' }, 502),
    });
    render(<SalesPage />);
    await waitFor(() => expect(screen.getByText('SO-SYN-0001')).toBeInTheDocument());
    fireEvent.click(screen.getByText('全面分析'));
    await waitFor(() => expect(screen.getByText(/请求失败: 模型不可用/)).toBeInTheDocument());
  });

  it('未知订单状态保持中性，不显示为正常状态', async () => {
    installRoutes({
      '/api/SalesOrder': () =>
        jsonResponse({
          data: [{ ...orders[0], id: 'so-unknown', orderNumber: 'SO-SYN-UNKNOWN', status: 'Mystery' }],
        }),
    });
    render(<SalesPage />);
    await waitFor(() => expect(document.body.textContent).toContain('SO-SYN-UNKNOWN'));
    const status = Array.from(document.querySelectorAll('.ant-tag')).find((node) => node.textContent === 'Mystery');
    expect(status?.className).toContain('ant-tag-default');
    expect(status?.className).not.toContain('ant-tag-green');
  });
});

const FULFILLMENT = {
  success: true,
  message: null,
  data: {
    orderId: 'so-1',
    orderNumber: 'SO-SYN-0001',
    fulfillmentStage: '部分履约',
    isCompleted: false,
    steps: [{ stepName: '确认订单', status: 'Completed', completedAt: null, remark: '' }],
  },
};

function pilotOn() {
  window.localStorage.setItem('erp.javaPilot', 'on');
}

function getUrls(calls: Call[]): string[] {
  return calls.map((call) => String(call.init.method || 'GET') + ' ' + call.url);
}

describe('销售页 Java 试点开关', () => {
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
    window.localStorage.removeItem('erp.javaPilot');
  });

  it('开关关闭时仍只发旧的三个只读请求', async () => {
    const { calls } = installRoutes();
    render(<SalesPage />);
    await waitFor(() => expect(screen.getByText('SO-SYN-0001')).toBeInTheDocument());
    expect(getUrls(calls).sort()).toEqual([
      'GET /api/Customer?pageSize=200',
      'GET /api/Product',
      'GET /api/SalesOrder',
    ]);
  });

  it('开关开启时订单路径不变，展开行只请求一次履约详情', async () => {
    pilotOn();
    const { calls } = installRoutes({
      '/api/SalesOrder': () => jsonResponse(orders),
      '/api/SalesOrder/so-1/fulfillment': () => jsonResponse(FULFILLMENT),
    });
    render(<SalesPage />);
    await waitFor(() => expect(screen.getByText('SO-SYN-0001')).toBeInTheDocument());
    expect(getUrls(calls).sort()).toEqual([
      'GET /api/Customer?pageSize=200',
      'GET /api/Product',
      'GET /api/SalesOrder',
    ]);

    fireEvent.click(document.querySelector('.ant-table-row-expand-icon') as HTMLElement);
    await waitFor(() => expect(screen.getByText(/部分履约/)).toBeInTheDocument());
    expect(screen.getByTestId('sales-fulfillment')).toHaveAccessibleName('履约进度');
    expect(calls.filter((call) => call.url === '/api/SalesOrder/so-1/fulfillment')).toHaveLength(1);
    expect(getUrls(calls).some((line) => line.startsWith('POST'))).toBe(false);
  }, 15000);

  it('Java 返回 403 时显示无权限，且不重复请求', async () => {
    pilotOn();
    const { calls } = installRoutes({
      '/api/SalesOrder': () => jsonResponse({ status: 403, title: '无权访问', detail: '无权读取销售订单' }, 403),
    });
    render(<SalesPage />);
    expect(await screen.findByRole('alert')).toHaveTextContent('无权限');
    expect(screen.queryByText('SO-SYN-0001')).not.toBeInTheDocument();
    await new Promise((resolve) => setTimeout(resolve, 30));
    expect(calls.filter((call) => call.url === '/api/SalesOrder')).toHaveLength(1);
    expect(calls.some((call) => call.url.includes('/fulfillment'))).toBe(false);
    expect(readToken()).toBe('synthetic-bearer-token-not-real');
  });

  it('订单列表 404 时显示无数据', async () => {
    pilotOn();
    installRoutes({
      '/api/SalesOrder': () => jsonResponse({ status: 404, title: '资源不存在', detail: '无订单' }, 404),
    });
    render(<SalesPage />);
    expect(await screen.findByRole('status')).toHaveTextContent('无数据');
    expect(screen.queryByText('SO-SYN-0001')).not.toBeInTheDocument();
  });

  it('列表 401 时清理会话', async () => {
    pilotOn();
    const { calls } = installRoutes({
      '/api/SalesOrder': () => new Response('', { status: 401 }),
      '/api/Customer?pageSize=200': () => new Response('', { status: 401 }),
      '/api/Product': () => new Response('', { status: 401 }),
    });
    render(<SalesPage />);
    await waitFor(() => expect(readToken()).toBeNull());
    expect(calls).toHaveLength(3);
    expect(calls.some((call) => String(call.init.method || 'GET') !== 'GET')).toBe(false);
  });

  it('履约详情 404 时显示无数据', async () => {
    pilotOn();
    installRoutes({
      '/api/SalesOrder/so-1/fulfillment': () =>
        jsonResponse({ status: 404, title: '资源不存在', detail: '订单不存在' }, 404),
    });
    render(<SalesPage />);
    await waitFor(() => expect(screen.getByText('SO-SYN-0001')).toBeInTheDocument());
    fireEvent.click(document.querySelector('.ant-table-row-expand-icon') as HTMLElement);
    await waitFor(() => expect(screen.getByText('无数据')).toBeInTheDocument());
    expect(screen.queryByText(/履约详情加载失败/)).not.toBeInTheDocument();
    expect(screen.getByText('合成产品甲')).toBeInTheDocument();
  });

  it('履约 403 显示无权限且再次展开不重试', async () => {
    pilotOn();
    let fulfillmentHits = 0;
    const { calls } = installRoutes({
      '/api/SalesOrder/so-1/fulfillment': () => {
        fulfillmentHits += 1;
        return jsonResponse({ status: 403, title: '无权访问', detail: '无权读取销售订单' }, 403);
      },
    });
    render(<SalesPage />);
    await waitFor(() => expect(screen.getByText('SO-SYN-0001')).toBeInTheDocument());
    const expand = () => document.querySelector('.ant-table-row-expand-icon') as HTMLElement;
    fireEvent.click(expand());
    await waitFor(() => expect(screen.getByText('无权限')).toBeInTheDocument());
    expect(screen.queryByText(/履约详情加载失败/)).not.toBeInTheDocument();
    fireEvent.click(expand());
    fireEvent.click(expand());
    await new Promise((resolve) => setTimeout(resolve, 40));
    expect(fulfillmentHits).toBe(1);
    expect(calls.filter((call) => call.url.endsWith('/fulfillment'))).toHaveLength(1);
  });
});