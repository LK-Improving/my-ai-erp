import { afterEach, describe, expect, it, vi } from 'vitest';
import { writeSession } from '../../session/storage';
import {
  TXN_TYPE_LABELS,
  buildInventoryAnalysisInput,
  buildInventoryRows,
  buildTransactionRows,
  fetchInventorySnapshot,
  filterInventoryRows,
  formatInventoryAnalysis,
  inventoryTotalValue,
  lowStockRows,
  requestInventoryAnalysis,
} from './index';

function jsonResponse(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

const PRODUCTS = [
  { id: 'p-1', productName: '合成螺丝', safetyStockLevel: 10, costPrice: 2.5 },
  { id: 'p-2', productName: '合成面板', safetyStockLevel: 5, costPrice: 100 },
  { id: 'p-3', productName: '合成样板', safetyStockLevel: 0, costPrice: 7 },
];

const TRANSACTIONS = [
  { id: 't-1', productId: 'p-1', transactionDate: '2026-11-16', type: 0, quantity: 4 },
  { id: 't-2', productId: 'p-1', transactionDate: '2026-11-17', type: 0, quantity: 3 },
  { id: 't-3', productId: 'p-2', transactionDate: '2026-11-18', type: 1, quantity: -8 },
  { id: 't-4', productId: 'p-3', transactionDate: '2026-11-18', type: 2, quantity: 1 },
];

describe('库存域服务', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    window.localStorage.clear();
  });

  it('按 productId 累加流水并保留旧版保护：非负、取整', () => {
    const rows = buildInventoryRows(PRODUCTS, TRANSACTIONS);
    expect(rows.map((row) => [row.product, row.quantity, row.safetyStock, row.value])).toEqual([
      ['合成螺丝', 7, 10, 18],
      ['合成面板', 0, 5, 0],
      ['合成样板', 1, 0, 7],
    ]);
    // 负数流水不能让库存变成负值
    expect(buildInventoryRows([PRODUCTS[0]], [{ id: 'x', productId: 'p-1', quantity: -50 }])[0].quantity).toBe(0);
    // 小数按四舍五入取整
    expect(buildInventoryRows([PRODUCTS[0]], [{ id: 'x', productId: 'p-1', quantity: 2.6 }])[0].quantity).toBe(3);
  });

  it('缺失安全库存与成本价按 0 处理，不产生 NaN', () => {
    const rows = buildInventoryRows([{ id: 'p-9', productName: '无主数据' }], []);
    expect(rows[0]).toEqual({
      key: 'p-9',
      product: '无主数据',
      warehouse: '汇总',
      quantity: 0,
      safetyStock: 0,
      value: 0,
    });
  });

  it('出入库记录：数量取绝对值、类型按交易枚举翻译、关联缺失回落占位', () => {
    const rows = buildTransactionRows([
      ...TRANSACTIONS,
      {
        id: 't-5',
        transactionDate: '2026-11-18',
        type: 3,
        quantity: -2,
        product: { productName: '合成螺丝' },
        warehouse: { warehouseName: '合成主仓' },
      },
      { id: 't-6', type: 99, quantity: 1 },
    ]);
    expect(rows[0]).toEqual({
      key: 't-1',
      date: '2026-11-16',
      product: '-',
      type: '入库',
      quantity: 4,
      warehouse: '-',
    });
    expect(rows[3].type).toBe('调拨');
    expect(rows[4]).toMatchObject({ product: '合成螺丝', type: '调整', quantity: 2, warehouse: '合成主仓' });
    expect(rows[5]).toMatchObject({ product: '-', type: '99', warehouse: '-' });
    expect(TXN_TYPE_LABELS).toEqual({ '0': '入库', '1': '出库', '2': '调拨', '3': '调整' });
    expect(buildTransactionRows([{ id: 's-2', type: '2' }, { id: 's-3', type: '3' }]).map((row) => row.type))
      .toEqual(['调拨', '调整']);
  });

  it('并发拉取两个只读资源，带 Bearer 且兼容 items 包装', async () => {
    writeSession('synthetic-bearer-token-not-real', { tenantId: 'tenant-synth' });
    const calls: Array<{ url: string; method: string; auth: string | undefined }> = [];
    vi.stubGlobal(
      'fetch',
      vi.fn(async (url: string, init: RequestInit = {}) => {
        calls.push({
          url,
          method: String(init.method ?? 'GET'),
          auth: (init.headers as Record<string, string> | undefined)?.Authorization,
        });
        if (url.includes('Product')) return jsonResponse({ success: true, data: { items: PRODUCTS } });
        return jsonResponse({ success: true, data: { items: TRANSACTIONS } });
      }),
    );

    const snapshot = await fetchInventorySnapshot();
    expect(calls.map((call) => call.method + ' ' + call.url)).toEqual([
      'GET /api/Product?pageSize=200',
      'GET /api/InventoryTransaction?pageSize=200',
    ]);
    expect(calls.some((call) => call.url.includes('://') || call.url.includes('/Warehouse'))).toBe(false);
    expect(new Set(calls.map((call) => new URL(call.url, 'http://app.local').host))).toEqual(
      new Set(['app.local']),
    );
    expect(calls.every((call) => call.auth === 'Bearer synthetic-bearer-token-not-real')).toBe(true);
    expect(snapshot.rows).toHaveLength(3);
    expect(snapshot.transactions).toHaveLength(4);
  });

  it.each([{ pilot: 'off' }, { pilot: 'on' }])(
    '试点 $pilot 时，产品列表仍请求原来的同源路径',
    async ({ pilot }) => {
      window.localStorage.clear();
      writeSession('synthetic-bearer-token-not-real', { tenantId: 'tenant-synth' });
      if (pilot === 'on') window.localStorage.setItem('erp.javaPilot', 'on');
      const calls: string[] = [];
      vi.stubGlobal(
        'fetch',
        vi.fn(async (url: string, init: RequestInit = {}) => {
          calls.push(String(init.method ?? 'GET') + ' ' + url);
          if (url.includes('Product')) return jsonResponse({ success: true, data: { items: PRODUCTS } });
          return jsonResponse({ success: true, data: { items: TRANSACTIONS } });
        }),
      );

      await fetchInventorySnapshot();
      expect(calls).toEqual(['GET /api/Product?pageSize=200', 'GET /api/InventoryTransaction?pageSize=200']);
      expect(calls.some((line) => line.includes('://') || line.includes('/Warehouse'))).toBe(false);
      expect(new Set(calls.map((line) => new URL(line.slice(4), 'http://app.local').host))).toEqual(
        new Set(['app.local']),
      );
    },
  );

  it('任一资源失败则整体失败，不展示半截库存', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async (url: string) =>
        url.includes('Product') ? jsonResponse({ message: '产品服务不可用' }, 500) : jsonResponse({ items: [] }),
      ),
    );
    await expect(fetchInventorySnapshot()).rejects.toMatchObject({ status: 500 });
  });

  it('低库存口径：仅严格小于安全库存，缺口为安全库存减当前库存', () => {
    const rows = buildInventoryRows(PRODUCTS, TRANSACTIONS);
    const alerts = lowStockRows(rows);
    // p-1: 7 < 10 命中；p-2: 0 < 5 命中；p-3: 1 < 0 不命中
    expect(alerts.map((row) => [row.product, row.quantity, row.gap])).toEqual([
      ['合成螺丝', 7, 3],
      ['合成面板', 0, 5],
    ]);
    // 相等不算低库存（边界）
    expect(
      lowStockRows([{ key: 'k', product: '等值', warehouse: '汇总', quantity: 5, safetyStock: 5, value: 0 }]),
    ).toEqual([]);
  });

  it('筛选：产品名或仓库名包含关键词，大小写不敏感，空白关键词返回全量', () => {
    const rows = buildInventoryRows(PRODUCTS, TRANSACTIONS);
    expect(filterInventoryRows(rows, '')).toHaveLength(3);
    expect(filterInventoryRows(rows, '   ')).toHaveLength(3);
    expect(filterInventoryRows(rows, '螺丝').map((row) => row.product)).toEqual(['合成螺丝']);
    expect(filterInventoryRows(rows, '汇总')).toHaveLength(3);
    expect(filterInventoryRows(rows, '不存在的产品')).toEqual([]);
    // 缺失产品名不应抛错
    expect(
      filterInventoryRows(
        [{ key: 'k', product: undefined as unknown as string, warehouse: '汇总', quantity: 0, safetyStock: 0, value: 0 }],
        '汇总',
      ),
    ).toHaveLength(1);
  });

  it('库存总额与分析请求体口径与旧版一致', () => {
    const rows = buildInventoryRows(PRODUCTS, TRANSACTIONS);
    expect(inventoryTotalValue(rows)).toBe(25);

    const input = buildInventoryAnalysisInput(rows, 'tenant-synth');
    expect(input.salesAmount).toBe(0);
    expect(input.orderCount).toBe(0);
    expect(input.customerCount).toBe(0);
    expect(input.inventoryAlerts).toBe(2);
    expect(input.tenantId).toBe('tenant-synth');
    expect(input.recentOrders).toBe(
      '库存总价值¥25, 产品3个, 低库存2个; 合成螺丝:7/10; 合成面板:0/5; 合成样板:1/0',
    );
    // 空库存也应给出可读摘要，不回落到 undefined
    expect(buildInventoryAnalysisInput([], undefined).recentOrders).toBe('库存总价值¥0, 产品0个, 低库存0个; ');
    expect(buildInventoryAnalysisInput([], undefined).tenantId).toBe('demo-tenant');
  });

  it('分析接口复用 /api/chat/analyze-dashboard 并读取 analysis', async () => {
    const bodies: unknown[] = [];
    vi.stubGlobal(
      'fetch',
      vi.fn(async (_url: string, init: RequestInit = {}) => {
        bodies.push(JSON.parse(String(init.body)));
        return jsonResponse({ success: true, analysis: '1) 补货 2) 清理滞销' });
      }),
    );
    const analysis = await requestInventoryAnalysis(buildInventoryAnalysisInput([], undefined));
    expect(analysis).toBe('1) 补货 2) 清理滞销');
    expect(bodies[0]).toMatchObject({ salesAmount: 0, inventoryAlerts: 0, tenantId: 'demo-tenant' });
  });

  it('分析失败与非 2xx 都能给出可判定结果', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => jsonResponse({ success: false })));
    await expect(requestInventoryAnalysis(buildInventoryAnalysisInput([], undefined))).resolves.toBe(
      '分析失败，请稍后重试。',
    );

    vi.stubGlobal('fetch', vi.fn(async () => jsonResponse({ message: '分析服务超时' }, 504)));
    await expect(requestInventoryAnalysis(buildInventoryAnalysisInput([], undefined))).rejects.toMatchObject({
      status: 504,
      message: '分析服务超时',
    });
  });

  it('分析标题沿用旧版文案，空正文不拼接标题', () => {
    expect(formatInventoryAnalysis('补货建议', '建议补货')).toBe('📦 **补货建议**\n\n建议补货');
    expect(formatInventoryAnalysis('库存优化', '')).toBe('');
  });
});
