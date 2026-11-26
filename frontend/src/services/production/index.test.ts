import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  BOM_PATH,
  PRODUCTION_ORDER_PATH,
  bomKey,
  fetchBillsOfMaterial,
  fetchProductionOrders,
  productionOrderKey,
} from './index';

/**
 * 生产域请求契约：路径、pageSize、方法与 Bearer 与旧版 ProductionPage.jsx:28-29 一致。
 * 行键只依赖 DTO 标识（id / orderNo / bomCode），不使用行索引。全部为合成响应。
 */
describe('生产域只读契约', () => {
  beforeEach(() => {
    window.localStorage.setItem('token', 'synthetic-bearer-token');
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('按旧版路径读取生产订单与 BOM，并全部携带 Bearer', async () => {
    const fetchMock = vi.fn(async (url: string) => {
      const body = url.startsWith('/api/Bom')
        ? { success: true, data: { items: [{ id: 'bom-1', bomCode: 'BOM-SYN-1', bomName: '合成物料', version: 'V1', isActive: true }] } }
        : { success: true, data: { items: [{ id: 'po-1', orderNo: 'MO-SYN-1', plannedQuantity: 12 }] } };
      return new Response(JSON.stringify(body), { status: 200, headers: { 'Content-Type': 'application/json' } });
    });
    vi.stubGlobal('fetch', fetchMock);

    const [orders, boms] = await Promise.all([fetchProductionOrders(), fetchBillsOfMaterial()]);

    expect(PRODUCTION_ORDER_PATH).toBe('/ProductionOrder?pageSize=200');
    expect(BOM_PATH).toBe('/Bom?pageSize=200');
    const calls = fetchMock.mock.calls as unknown as Array<[string, RequestInit]>;
    expect(calls.map(([url]) => url)).toEqual(['/api/ProductionOrder?pageSize=200', '/api/Bom?pageSize=200']);
    for (const [, init] of calls) {
      expect(init.method).toBe('GET');
      expect((init.headers as Record<string, string>).Authorization).toBe('Bearer synthetic-bearer-token');
    }
    expect(orders).toEqual([{ id: 'po-1', orderNo: 'MO-SYN-1', plannedQuantity: 12 }]);
    expect(boms[0]).toMatchObject({ bomCode: 'BOM-SYN-1', isActive: true });
  });

  it('兼容裸数组与 { items } 两种列表形状', async () => {
    const payloads = [JSON.stringify([{ id: 1 }]), JSON.stringify({ success: true, data: { items: [{ id: 2 }] } })];
    let call = 0;
    vi.stubGlobal('fetch', vi.fn(async () =>
      new Response(payloads[call++], { status: 200, headers: { 'Content-Type': 'application/json' } })));

    await expect(fetchProductionOrders()).resolves.toEqual([{ id: 1 }]);
    await expect(fetchBillsOfMaterial()).resolves.toEqual([{ id: 2 }]);
  });

  it('HTTP 失败抛出可判定错误并带服务端信息', async () => {
    vi.stubGlobal('fetch', vi.fn(async () =>
      new Response(JSON.stringify({ success: false, message: '生产订单服务不可用' }), {
        status: 503,
        headers: { 'Content-Type': 'application/json' },
      })));

    await expect(fetchProductionOrders()).rejects.toMatchObject({ status: 503, message: '生产订单服务不可用' });
  });

  it('401 清理本地会话，避免停留在受保护页', async () => {
    window.localStorage.setItem('user', '{"username":"demo"}');
    vi.stubGlobal('fetch', vi.fn(async () =>
      new Response(JSON.stringify({ message: '登录已失效' }), { status: 401, headers: { 'Content-Type': 'application/json' } })));

    await expect(fetchBillsOfMaterial()).rejects.toMatchObject({ status: 401, unauthorized: true });
    expect(window.localStorage.getItem('token')).toBeNull();
    expect(window.localStorage.getItem('user')).toBeNull();
  });
});

describe('生产域行键（替代不可靠的行索引）', () => {
  it('优先使用 DTO 主键 id', () => {
    expect(productionOrderKey({ id: 'g-1', orderNo: 'MO-1' })).toBe('po:g-1');
    expect(bomKey({ id: 'g-2', bomCode: 'BOM-1' })).toBe('bom:g-2');
  });

  it('缺少 id 时退回该域真实自然键 orderNo / bomCode', () => {
    expect(productionOrderKey({ orderNo: 'MO-SYN-009' })).toBe('po-no:MO-SYN-009');
    expect(bomKey({ bomCode: 'BOM-SYN-009' })).toBe('bom-code:BOM-SYN-009');
  });

  it('键值互不依赖数组下标：同一记录在不同位置得到同一键', () => {
    const record = { orderNo: 'MO-SYN-010' };
    const first = productionOrderKey(record);
    const shuffled = [{ orderNo: 'x' }, record].map(productionOrderKey)[1];
    expect(shuffled).toBe(first);
  });

  it('完全没有标识时返回 null，而不是编造索引键', () => {
    expect(productionOrderKey({})).toBeNull();
    expect(productionOrderKey({ orderNo: '   ' })).toBeNull();
    expect(bomKey({})).toBeNull();
  });
});