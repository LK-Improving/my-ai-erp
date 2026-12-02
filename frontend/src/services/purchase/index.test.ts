import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { writeSession } from '../../session/storage';
import {
  buildPurchaseOrderPayload,
  createPurchaseOrder,
  fetchPurchaseAnalysis,
  fetchPurchaseOverview,
  readCreatedOrderId,
  runPurchaseOrderAction,
} from './index';
import type { PurchaseProduct } from './index';

const products: PurchaseProduct[] = [
  { id: 'p-1', productCode: 'SYN-001', productName: '合成物料甲', costPrice: 42, standardPrice: 50 },
  { id: 'p-2', productCode: 'SYN-002', productName: '合成物料乙', standardPrice: 18 },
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

const draftInput = {
  supplierId: 's-1',
  expectedDeliveryDate: '2026-11-22T00:00:00.000Z',
  remark: '合成采购备注',
  items: [{ productId: 'p-1', quantity: 10 }, { productId: 'p-2', quantity: 4, unitPrice: 17 }],
};

describe('采购域服务', () => {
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

  it('并发拉取订单/供应商/产品，路径与 Bearer 保持旧版契约', async () => {
    const { calls } = recordCalls({
      '/api/PurchaseOrder?pageSize=200': () =>
        jsonResponse({ data: { items: [{ id: 'po-1', orderNo: 'PO-SYN-0001' }] } }),
      '/api/Supplier?pageSize=200': () =>
        jsonResponse({ data: { items: [{ id: 's-1', supplierName: '合成供应商甲' }] } }),
      '/api/Product?pageSize=200': () => jsonResponse({ data: { items: products } }),
    });

    const result = await fetchPurchaseOverview();

    expect(result.orders).toHaveLength(1);
    expect(result.suppliers).toHaveLength(1);
    expect(result.products).toHaveLength(2);
    const urls = calls.map((call) => call.url);
    expect(urls.sort()).toEqual([
      '/api/Product?pageSize=200',
      '/api/PurchaseOrder?pageSize=200',
      '/api/Supplier?pageSize=200',
    ]);
    expect(urls).toContain('/api/Supplier?pageSize=200');
    expect(urls).toContain('/api/Product?pageSize=200');
    expect(urls.some((url) => url.includes('://') || url.includes('/Warehouse'))).toBe(false);
    expect(new Set(urls.map((url) => new URL(url, 'http://app.local').host))).toEqual(new Set(['app.local']));
    for (const call of calls) {
      expect((call.init.headers as Record<string, string>).Authorization).toBe(
        'Bearer synthetic-bearer-token-not-real',
      );
    }
  });

  it.each([{ pilot: 'off' }, { pilot: 'on' }])(
    '试点 $pilot 时，供应商与产品仍请求原来的同源路径',
    async ({ pilot }) => {
      if (pilot === 'on') window.localStorage.setItem('erp.javaPilot', 'on');
      const { calls } = recordCalls({
        '/api/PurchaseOrder?pageSize=200': () =>
          jsonResponse({ data: { items: [{ id: 'po-1', orderNo: 'PO-SYN-0001' }] } }),
        '/api/Supplier?pageSize=200': () =>
          jsonResponse({ data: { items: [{ id: 's-1', supplierName: '合成供应商甲' }] } }),
        '/api/Product?pageSize=200': () => jsonResponse({ data: { items: products } }),
      });

      const result = await fetchPurchaseOverview();
      const urls = calls.map((call) => call.url);

      expect(result.suppliers).toHaveLength(1);
      expect(result.products).toHaveLength(2);
      expect(urls.sort()).toEqual([
        '/api/Product?pageSize=200',
        '/api/PurchaseOrder?pageSize=200',
        '/api/Supplier?pageSize=200',
      ]);
      expect(urls).toContain('/api/Supplier?pageSize=200');
      expect(urls).toContain('/api/Product?pageSize=200');
      expect(urls.some((url) => url.includes('://') || url.includes('/Warehouse'))).toBe(false);
      expect(new Set(urls.map((url) => new URL(url, 'http://app.local').host))).toEqual(new Set(['app.local']));
    },
  );

  it('只读资源失败时整体失败并保留服务端文案', async () => {
    recordCalls({
      '/api/PurchaseOrder?pageSize=200': () => jsonResponse({ message: '采购服务不可用' }, 500),
      '/api/Supplier?pageSize=200': () => jsonResponse({ data: { items: [] } }),
      '/api/Product?pageSize=200': () => jsonResponse({ data: { items: [] } }),
    });
    await expect(fetchPurchaseOverview()).rejects.toMatchObject({ message: '采购服务不可用' });
  });

  it('创建响应没有 id：仅一次创建 POST、零提交请求、返回未提交结果', async () => {
    const { calls } = recordCalls({
      // 故意模拟后端只回 success、不带订单标识的响应。
      '/api/PurchaseOrder': () => jsonResponse({ success: true, data: {} }),
    });

    const outcome = await createPurchaseOrder({ ...draftInput, submitForApproval: true }, products);

    expect(outcome).toMatchObject({ hasId: false, submitted: false });
    expect(calls).toHaveLength(1);
    expect(String(calls[0].init.method)).toBe('POST');
    expect(calls[0].url).toBe('/api/PurchaseOrder');
    expect(calls.filter((call) => call.url.indexOf('/submit') >= 0)).toHaveLength(0);
  });

  it('创建响应为 null 或非对象时同样不提交、不重试', async () => {
    for (const body of [null, 'ok']) {
      const { calls } = recordCalls({
        '/api/PurchaseOrder': () => jsonResponse(body),
      });
      const outcome = await createPurchaseOrder({ ...draftInput, submitForApproval: true }, products);
      expect(outcome.hasId).toBe(false);
      expect(outcome.submitted).toBe(false);
      expect(calls).toHaveLength(1);
      vi.unstubAllGlobals();
    }
  });

  it('创建响应带 id 且选择提交时，恰好一次 create + 一次 submit', async () => {
    const { calls } = recordCalls({
      '/api/PurchaseOrder': () => jsonResponse({ success: true, data: { id: 'po-new-1' } }),
      '/api/PurchaseOrder/po-new-1/submit': () => jsonResponse({ success: true }),
    });

    const outcome = await createPurchaseOrder({ ...draftInput, submitForApproval: true }, products);

    expect(outcome).toMatchObject({ hasId: true, submitted: true });
    expect(calls.map((call) => String(call.init.method) + ' ' + call.url)).toEqual([
      'POST /api/PurchaseOrder',
      'POST /api/PurchaseOrder/po-new-1/submit',
    ]);
  });

  it('创建成功但提交失败：返回 hasId + submitError，且不复发创建', async () => {
    const { calls } = recordCalls({
      '/api/PurchaseOrder': () => jsonResponse({ success: true, data: { id: 'po-new-9' } }),
      '/api/PurchaseOrder/po-new-9/submit': () => jsonResponse({ message: '审批流未配置' }, 500),
    });

    const outcome = await createPurchaseOrder({ ...draftInput, submitForApproval: true }, products);

    expect(outcome.hasId).toBe(true);
    expect(outcome.submitted).toBe(false);
    expect(outcome.submitError).toBeTruthy();
    expect(calls.map((call) => String(call.init.method) + ' ' + call.url)).toEqual([
      'POST /api/PurchaseOrder',
      'POST /api/PurchaseOrder/po-new-9/submit',
    ]);
  });

  it('创建请求本身失败时抛错，提交不会发出', async () => {
    const { calls } = recordCalls({
      '/api/PurchaseOrder': () => jsonResponse({ message: '供应商已停用' }, 400),
    });
    await expect(
      createPurchaseOrder({ ...draftInput, submitForApproval: true }, products),
    ).rejects.toMatchObject({ status: 400, message: '供应商已停用' });
    expect(calls).toHaveLength(1);
  });

  it('默认仅保存草稿：带 id 也不发提交请求', async () => {
    const { calls } = recordCalls({
      '/api/PurchaseOrder': () => jsonResponse({ success: true, data: { id: 'po-new-2' } }),
    });

    const outcome = await createPurchaseOrder({ ...draftInput, submitForApproval: false }, products);

    expect(outcome).toMatchObject({ hasId: true, submitted: false });
    expect(calls).toHaveLength(1);
  });

  it('创建失败只尝试一次，不做自动重试', async () => {
    const { calls } = recordCalls({
      '/api/PurchaseOrder': () => jsonResponse({ message: '供应商已停用' }, 400),
    });

    await expect(createPurchaseOrder({ ...draftInput, submitForApproval: true }, products)).rejects.toMatchObject({
      status: 400,
      message: '供应商已停用',
    });
    expect(calls).toHaveLength(1);
  });

  it('订单标识兼容 id / orderId / purchaseOrderId，并忽略空白值', () => {
    expect(readCreatedOrderId({ id: 'a' })).toBe('a');
    expect(readCreatedOrderId({ orderId: 'b' })).toBe('b');
    expect(readCreatedOrderId({ purchaseOrderId: 'c' })).toBe('c');
    expect(readCreatedOrderId({ id: '   ' })).toBeNull();
    expect(readCreatedOrderId({})).toBeNull();
    expect(readCreatedOrderId(null)).toBeNull();
  });

  it('明细单价按成本价回落，税率缺省 0', () => {
    const payload = buildPurchaseOrderPayload({ ...draftInput }, products);
    expect(payload).toEqual({
      supplierId: 's-1',
      expectedDeliveryDate: '2026-11-22T00:00:00.000Z',
      remark: '合成采购备注',
      items: [
        { productId: 'p-1', quantity: 10, unitPrice: 42, taxRate: 0 },
        { productId: 'p-2', quantity: 4, unitPrice: 17, taxRate: 0 },
      ],
    });
  });

  it('提交与审批各自单次 POST', async () => {
    const { calls } = recordCalls({
      '/api/PurchaseOrder/po-1/submit': () => jsonResponse({ success: true }),
      '/api/PurchaseOrder/po-1/approve': () => jsonResponse({ success: true }),
    });
    await runPurchaseOrderAction('po-1', 'submit');
    await runPurchaseOrderAction('po-1', 'approve');
    expect(calls.map((call) => call.url)).toEqual([
      '/api/PurchaseOrder/po-1/submit',
      '/api/PurchaseOrder/po-1/approve',
    ]);
  });

  it('AI 分析失败时返回旧版占位文案，成功时返回 analysis', async () => {
    recordCalls({ '/api/chat/analyze-dashboard': () => jsonResponse({ success: true, analysis: '采购分析' }) });
    await expect(fetchPurchaseAnalysis({ salesAmount: 1, orderCount: 1 })).resolves.toBe('采购分析');

    vi.unstubAllGlobals();
    recordCalls({ '/api/chat/analyze-dashboard': () => jsonResponse({ success: false }) });
    await expect(fetchPurchaseAnalysis({ salesAmount: 1, orderCount: 1 })).resolves.toBe(
      '分析失败，请稍后重试。',
    );
  });
});