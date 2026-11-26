import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import ProductionPage from './index';

/**
 * 生产页行为：两个页签、两个只读请求、加载/空态/失败，以及旧版实际存在的操作（刷新）。
 * 搜索框保持旧行为：只维护输入状态，不筛选行、不额外发请求。
 * 所有响应为合成夹具，不连接真实后端。
 */
const ORDERS = [
  { id: 'o1', orderNo: 'MO-SYN-001', plannedQuantity: 120, status: 0, startDate: '2026-11-18T00:00:00Z', product: { productName: '合成产品甲' } },
  { id: 'o2', orderNo: 'MO-SYN-002', plannedQuantity: 40, status: 3, startDate: null, product: null },
];
const BOMS = [{ id: 'b1', bomCode: 'BOM-SYN-001', bomName: '合成结构件', version: 'V2', isActive: false }];

function jsonResponse(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
}

function routeFetch(handler: (url: string) => Response) {
  return vi.fn(async (url: string) => handler(url));
}

const defaultRoutes = (url: string) =>
  url.startsWith('/api/Bom')
    ? jsonResponse({ success: true, data: { items: BOMS } })
    : jsonResponse({ success: true, data: { items: ORDERS } });

const activeRows = () => document.querySelectorAll('.ant-tabs-tabpane-active .ant-table-tbody tr.ant-table-row').length;

describe('生产管理页', () => {
  beforeEach(() => {
    window.localStorage.setItem('token', 'synthetic-bearer-token');
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('加载生产订单并按旧版列展示状态与去源日期', async () => {
    const fetchMock = routeFetch(defaultRoutes);
    vi.stubGlobal('fetch', fetchMock);

    render(<ProductionPage />);

    expect(await screen.findByText('MO-SYN-001')).toBeInTheDocument();
    const names = screen.getAllByTestId('order-product').map((node) => node.textContent);
    const quantities = screen.getAllByTestId('order-quantity').map((node) => node.textContent);
    const statuses = screen.getAllByTestId('order-status').map((node) => node.textContent);
    const dates = screen.getAllByTestId('order-start-date').map((node) => node.textContent);
    // 旧版 `r.product?.productName || '-'`：第二条无 product 时显示 '-'
    expect(names).toEqual(['合成产品甲', '-']);
    expect(quantities).toEqual(['120', '40']);
    // 旧版直接渲染原始状态值，颜色口径 Draft(0) 橙色、Completed(3) 绿色
    expect(statuses).toEqual(['0', '3']);
    expect(screen.getAllByTestId('order-status')[0]).toHaveClass('ant-tag-orange');
    expect(screen.getAllByTestId('order-status')[1]).toHaveClass('ant-tag-green');
    // startDate 为 null 时显示 '-'
    expect(dates[1]).toBe('-');
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });

  it('BOM 页签展示编码、名称、版本与启用/停用', async () => {
    vi.stubGlobal('fetch', routeFetch(defaultRoutes));

    render(<ProductionPage />);
    await screen.findByText('MO-SYN-001');
    fireEvent.click(screen.getByRole('tab', { name: 'BOM管理' }));

    expect(await screen.findByText('BOM-SYN-001')).toBeInTheDocument();
    expect(screen.getByTestId('bom-name')).toHaveTextContent('合成结构件');
    expect(screen.getByTestId('bom-version')).toHaveTextContent('V2');
    // isActive=false -> '停用' + 橙色（旧版 color: s ? 'green' : 'orange'）
    expect(screen.getByTestId('bom-state')).toHaveTextContent('停用');
    expect(screen.getByTestId('bom-state')).toHaveClass('ant-tag-orange');
  });

  it('空列表显示空态而不是报错', async () => {
    vi.stubGlobal('fetch', routeFetch(() => jsonResponse({ success: true, data: { items: [] } })));

    render(<ProductionPage />);

    expect(await screen.findByText('暂无生产订单')).toBeInTheDocument();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('请求失败显示可读错误、清空数据且不重试', async () => {
    const fetchMock = routeFetch(() => jsonResponse({ success: false, message: '生产订单服务不可用' }, 503));
    vi.stubGlobal('fetch', fetchMock);

    render(<ProductionPage />);

    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent('生产数据加载失败');
    expect(alert).toHaveTextContent('生产订单服务不可用');
    expect(screen.getByText('暂无数据（请求失败）')).toBeInTheDocument();
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });

  // 回归：旧版搜索框只有输入状态，不参与筛选。
  it('搜索框保持旧行为：可输入但不筛选行、不额外发请求', async () => {
    const fetchMock = routeFetch(defaultRoutes);
    vi.stubGlobal('fetch', fetchMock);

    render(<ProductionPage />);
    await screen.findByText('MO-SYN-001');
    expect(activeRows()).toBe(2);

    fireEvent.change(screen.getByLabelText('搜索订单号/产品'), { target: { value: '合成产品甲' } });

    await waitFor(() => expect(screen.getByLabelText('搜索订单号/产品')).toHaveValue('合成产品甲'));
    expect(activeRows()).toBe(2);
    expect(screen.getByText('MO-SYN-002')).toBeInTheDocument();
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });

  it('刷新按钮重新发起两个只读请求', async () => {
    const fetchMock = routeFetch(defaultRoutes);
    vi.stubGlobal('fetch', fetchMock);

    render(<ProductionPage />);
    await screen.findByText('MO-SYN-001');

    fireEvent.click(screen.getByRole('button', { name: /^刷\s*新$/ }));

    await waitFor(() => expect(fetchMock).toHaveBeenCalledTimes(4));
  });
});
