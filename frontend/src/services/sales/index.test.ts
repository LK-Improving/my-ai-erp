import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { writeSession } from '../../session/storage';
import {
  buildSalesOrderPayload,
  createSalesOrder,
  fetchSalesAnalysis,
  fetchSalesOverview,
  runSalesOrderAction,
} from './index';
import type { SalesProduct } from './index';

const products: SalesProduct[] = [
  { id: 'p-1', productCode: 'SYN-001', productName: '合成产品甲', standardPrice: 128.5 },
  { id: 'p-2', productCode: 'SYN-002', productName: '合成产品乙', standardPrice: 60 },
];

function jsonResponse(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

type Call = { url: string; init: RequestInit };

function recordCalls(routes: Record<string, (call: Call) => Response | Promise<Response>>) {
  const calls: Call[] = [];
  const fetchMock = vi.fn(async (url: string, init: RequestInit = {}) => {
    const call: Call = { url, init };
    calls.push(call);
    const handler = routes[url];
    if (!handler) return jsonResponse({ message: '未建模的请求 ' + url }, 500);
    return handler(call);
  });
  vi.stubGlobal('fetch', fetchMock);
  return { calls, fetchMock };
}

describe('销售域服务', () => {
  beforeEach(() => {
    writeSession('synthetic-bearer-token-not-real', {
      username: 'demo_admin',
      displayName: '合成演示用户',
      tenantId: 'tenant-synth',
    });
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('并发拉取订单/客户/产品，路径与 Bearer 保持旧版契约', async () => {
    const { calls } = recordCalls({
      '/api/SalesOrder': () => jsonResponse({ data: [{ id: 'so-1', orderNumber: 'SO-SYN-0001' }] }),
      '/api/Customer?pageSize=200': () =>
        jsonResponse({ data: { items: [{ id: 'c-1', customerName: '合成客户甲' }] } }),
      '/api/Product': () => jsonResponse({ data: { items: products } }),
    });

    const result = await fetchSalesOverview();

    expect(result.orders).toHaveLength(1);
    expect(result.customers).toHaveLength(1);
    expect(result.products).toHaveLength(2);
    const urls = calls.map((call) => call.url);
    expect(urls.sort()).toEqual([
      '/api/Customer?pageSize=200',
      '/api/Product',
      '/api/SalesOrder',
    ]);
    expect(result.ordersFromJavaPilot).toBe(false);
    expect(urls.filter((url) => url.includes('/Product'))).toEqual(['/api/Product']);
    expect(urls.some((url) => url.includes('://'))).toBe(false);
    expect(new Set(urls.map((url) => new URL(url, 'http://app.local').host))).toEqual(new Set(['app.local']));
    for (const call of calls) {
      expect((call.init.headers as Record<string, string>).Authorization).toBe(
        'Bearer synthetic-bearer-token-not-real',
      );
    }
  });

  it.each([{ pilot: 'off' }, { pilot: 'on' }])(
    '试点 $pilot 时，客户与产品仍请求原来的同源路径，销售产品不带 pageSize',
    async ({ pilot }) => {
      if (pilot === 'on') window.localStorage.setItem('erp.javaPilot', 'on');
      const { calls } = recordCalls({
        '/api/SalesOrder': () => jsonResponse({ data: [{ id: 'so-1', orderNumber: 'SO-SYN-0001' }] }),
        '/api/Customer?pageSize=200': () =>
          jsonResponse({ data: { items: [{ id: 'c-1', customerName: '合成客户甲' }] } }),
        '/api/Product': () => jsonResponse({ data: { items: products } }),
      });

      const result = await fetchSalesOverview();
      const urls = calls.map((call) => call.url);

      expect(result.ordersFromJavaPilot).toBe(pilot === 'on');
      expect(result.customers).toHaveLength(1);
      expect(result.products).toHaveLength(2);
      expect(urls.sort()).toEqual(['/api/Customer?pageSize=200', '/api/Product', '/api/SalesOrder']);
      expect(urls.filter((url) => url.includes('/Product'))).toEqual(['/api/Product']);
      expect(urls.some((url) => url.includes('://'))).toBe(false);
      expect(new Set(urls.map((url) => new URL(url, 'http://app.local').host))).toEqual(new Set(['app.local']));
    },
  );

  it('三个只读资源任一失败即整体失败，不返回半截数据', async () => {
    recordCalls({
      '/api/SalesOrder': () => jsonResponse({ data: [] }),
      '/api/Customer?pageSize=200': () => jsonResponse({ message: '客户服务不可用' }, 503),
      '/api/Product': () => jsonResponse({ data: { items: [] } }),
    });

    await expect(fetchSalesOverview()).rejects.toMatchObject({
      status: 503,
      message: '客户服务不可用',
    });
  });

  it('创建订单只发一次 POST /api/SalesOrder，请求体字段与旧版一致', async () => {
    const { calls } = recordCalls({
      '/api/SalesOrder': () => jsonResponse({ success: true, data: { id: 'so-new-1' } }),
    });

    const created = await createSalesOrder(
      {
        customerId: 'c-1',
        deliveryDate: '2026-11-20T00:00:00.000Z',
        salesPerson: '合成演示用户',
        notes: '合成备注',
        submitForApproval: true,
        items: [{ productId: 'p-1', quantity: 2 }, { productId: 'p-2', quantity: 1, unitPrice: 55 }],
      },
      products,
    );

    expect(created).toMatchObject({ id: 'so-new-1' });
    expect(calls).toHaveLength(1);
    const body = JSON.parse(String(calls[0].init.body));
    expect(body).toEqual({
      customerId: 'c-1',
      deliveryDate: '2026-11-20T00:00:00.000Z',
      salesPerson: '合成演示用户',
      notes: '合成备注',
      submitForApproval: true,
      items: [
        { productId: 'p-1', quantity: 2, unitPrice: 128.5, discount: 0 },
        { productId: 'p-2', quantity: 1, unitPrice: 55, discount: 0 },
      ],
    });
    expect(calls.some((call) => call.url.indexOf('/submit') >= 0)).toBe(false);
  });

  it('明细缺少产品时被丢弃，不会发出空明细订单', () => {
    const payload = buildSalesOrderPayload(
      { customerId: 'c-1', items: [{ productId: 'p-1', quantity: 1 }, { quantity: 3 }] },
      products,
    );
    expect(payload.items).toEqual([
      { productId: 'p-1', quantity: 1, unitPrice: 128.5, discount: 0 },
    ]);
    expect(payload.submitForApproval).toBe(false);
  });

  it('提交/审批/履约各自单次 POST，不做自动重试', async () => {
    const { calls } = recordCalls({
      '/api/SalesOrder/so-1/submit': () => jsonResponse({ success: true }),
      '/api/SalesOrder/so-1/approve': () => jsonResponse({ success: true }),
      '/api/SalesOrder/so-1/confirm-fulfillment': () => jsonResponse({ success: true }),
    });

    await runSalesOrderAction('so-1', 'submit');
    await runSalesOrderAction('so-1', 'approve');
    await runSalesOrderAction('so-1', 'confirm-fulfillment');

    expect(calls.map((call) => String(call.init.method) + ' ' + call.url)).toEqual([
      'POST /api/SalesOrder/so-1/submit',
      'POST /api/SalesOrder/so-1/approve',
      'POST /api/SalesOrder/so-1/confirm-fulfillment',
    ]);
  });

  it('取消订单使用带 Bearer 的单次 POST，并保留服务端拒绝原因', async () => {
    const { calls } = recordCalls({
      '/api/SalesOrder/so%2F1/cancel': () => jsonResponse({ success: false, message: '历史预留请人工核对' }, 409),
    });

    await expect(runSalesOrderAction('so/1', 'cancel')).rejects.toMatchObject({
      status: 409,
      message: '历史预留请人工核对',
    });
    expect(calls).toHaveLength(1);
    expect(calls[0].init.method).toBe('POST');
    expect((calls[0].init.headers as Record<string, string>).Authorization).toBe('Bearer synthetic-bearer-token-not-real');
  });

  it('写请求失败只失败一次，不自动重试', async () => {
    const { calls } = recordCalls({
      '/api/SalesOrder/so-1/approve': () => jsonResponse({ message: '当前用户无审批权限' }, 403),
    });

    await expect(runSalesOrderAction('so-1', 'approve')).rejects.toMatchObject({
      status: 403,
      message: '当前用户无审批权限',
    });
    expect(calls).toHaveLength(1);
  });

  it('AI 分析沿用旧版 analyze-dashboard 契约并带回 analysis', async () => {
    const { calls } = recordCalls({
      '/api/chat/analyze-dashboard': () => jsonResponse({ success: true, analysis: '## 合成分析' }),
    });

    const analysis = await fetchSalesAnalysis({
      salesAmount: 1000,
      orderCount: 2,
      inventoryAlerts: 0,
      customerCount: 1,
      recentOrders: 'SO-SYN-0001: 合成客户甲 1,000',
      tenantId: 'tenant-synth',
    });

    expect(analysis).toBe('## 合成分析');
    expect(calls[0].url).toBe('/api/chat/analyze-dashboard');
    expect(JSON.parse(String(calls[0].init.body))).toMatchObject({ tenantId: 'tenant-synth' });
  });

  it('分析返回空内容时给出明确占位文案', async () => {
    recordCalls({ '/api/chat/analyze-dashboard': () => jsonResponse({ success: false }) });
    await expect(fetchSalesAnalysis({ salesAmount: 0, orderCount: 0 })).resolves.toBe(
      'AI 未返回分析内容。',
    );
  });
});
