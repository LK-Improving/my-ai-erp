import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { writeSession } from '../../session/storage';
import InventoryPage from './index';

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
  { id: 't-1', productId: 'p-1', transactionDate: '2026-11-16', type: 0, quantity: 7 },
  { id: 't-2', productId: 'p-2', transactionDate: '2026-11-18', type: 1, quantity: -8, warehouse: { warehouseName: '合成主仓' } },
  { id: 't-3', productId: 'p-3', transactionDate: '2026-11-18', type: 3, quantity: 1 },
];

type Call = { method: string; url: string; body: string | undefined };

function installFetch(handler?: (url: string, init: RequestInit) => Response) {
  const calls: Call[] = [];
  vi.stubGlobal(
    'fetch',
    vi.fn(async (url: string, init: RequestInit = {}) => {
      calls.push({ method: String(init.method ?? 'GET'), url, body: init.body as string | undefined });
      if (handler) return handler(url, init);
      if (url.endsWith('analyze-dashboard')) {
        return jsonResponse({ success: true, analysis: '- 建议补充合成螺丝' });
      }
      if (url.includes('Product')) return jsonResponse({ items: PRODUCTS });
      return jsonResponse({ items: TRANSACTIONS });
    }),
  );
  return calls;
}

describe('库存管理页面', () => {
  beforeEach(() => {
    writeSession('synthetic-bearer-token-not-real', {
      username: 'demo_admin',
      tenantId: 'tenant-synth',
    });
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    window.localStorage.clear();
  });

  it('进入页面并发读取产品与流水，渲染汇总行与三个标签', async () => {
    const calls = installFetch();
    render(<InventoryPage />);

    await waitFor(() => expect(screen.getByText('合成螺丝')).toBeInTheDocument());
    expect(calls.map((call) => call.method + ' ' + call.url)).toEqual([
      'GET /api/Product?pageSize=200',
      'GET /api/InventoryTransaction?pageSize=200',
    ]);
    for (const tab of ['库存总览', '库存预警', '出入库记录']) {
      expect(screen.getByRole('tab', { name: tab })).toBeInTheDocument();
    }
    // 汇总口径：仓库列固定「汇总」，价值 = 数量 × 成本价
    expect(screen.getAllByText('汇总').length).toBeGreaterThan(0);
    expect(screen.getByText('18')).toBeInTheDocument();
    expect(screen.getAllByText('低库存').length).toBeGreaterThan(0);
    expect(calls.some((call) => call.method === 'POST')).toBe(false);
  });

  it('搜索按产品名过滤，清空后恢复全量', async () => {
    installFetch();
    render(<InventoryPage />);
    await waitFor(() => expect(screen.getByText('合成面板')).toBeInTheDocument());

    const search = screen.getByLabelText('搜索产品/仓库');
    await userEvent.type(search, '螺丝');
    await waitFor(() => expect(screen.queryByText('合成面板')).not.toBeInTheDocument());
    expect(screen.getByText('合成螺丝')).toBeInTheDocument();

    await userEvent.clear(search);
    await waitFor(() => expect(screen.getByText('合成面板')).toBeInTheDocument());
  });

  it('「刷新」按钮重新读取两个只读资源，不新增写请求', async () => {
    const calls = installFetch();
    render(<InventoryPage />);
    await waitFor(() => expect(screen.getByText('合成螺丝')).toBeInTheDocument());

    const before = calls.length;
    await userEvent.click(screen.getByRole('button', { name: /刷新/ }));
    // 刷新只重发两个只读 GET，不产生写请求
    await waitFor(() => expect(calls.length).toBeGreaterThan(before));
    expect(calls.every((call) => call.method === 'GET')).toBe(true);
    await waitFor(() => {
      const urls = calls.slice(before).map((call) => call.url);
      expect(urls).toContain('/api/Product?pageSize=200');
      expect(urls).toContain('/api/InventoryTransaction?pageSize=200');
    });
  });

  it('刷新失败时保留上次库存数据与分析口径', async () => {
    let refreshFails = false;
    const calls = installFetch((url) => {
      if (url.endsWith('analyze-dashboard')) return jsonResponse({ success: true, analysis: '合成分析' });
      if (refreshFails) return jsonResponse({ message: '仓库服务不可用' }, 502);
      return jsonResponse({ items: url.includes('Product') ? PRODUCTS : TRANSACTIONS });
    });
    render(<InventoryPage />);
    await screen.findByText('合成螺丝');

    refreshFails = true;
    await userEvent.click(screen.getByRole('button', { name: /刷新/ }));
    await screen.findByText('暂时无法加载库存数据，列表保留上次读取结果');
    expect(screen.getByText('合成螺丝')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('tab', { name: '库存预警' }));
    expect(screen.getByText('暂时无法加载库存数据，列表保留上次读取结果')).toBeVisible();
    await userEvent.click(screen.getByRole('tab', { name: '出入库记录' }));
    expect(screen.getByText('暂时无法加载库存数据，列表保留上次读取结果')).toBeVisible();

    await userEvent.click(screen.getByRole('button', { name: '补货建议' }));
    await waitFor(() => expect(calls.some((call) => call.url.endsWith('analyze-dashboard'))).toBe(true));
    const analysisCall = calls.find((call) => call.url.endsWith('analyze-dashboard'));
    expect(JSON.parse(String(analysisCall?.body)).recentOrders).toContain('合成螺丝:7/10');
  });

  it('库存预警标签说明是前端口径，并列出缺口', async () => {
    installFetch();
    const { container } = render(<InventoryPage />);
    await waitFor(() => expect(screen.getByText('合成螺丝')).toBeInTheDocument());

    await userEvent.click(screen.getByRole('tab', { name: '库存预警' }));
    await waitFor(() =>
      expect(screen.getByText('低库存口径：当前库存数量低于产品安全库存（safetyStockLevel）')).toBeInTheDocument(),
    );
    expect(screen.getByText(/不宣称是服务端预警/)).toBeInTheDocument();

    // Tabs 切换后隐藏面板仍留在 DOM 里，这里只取可见的预警表（紧随 Alert 之后）。
    await waitFor(() => {
      const visible = Array.from(container.querySelectorAll('.ant-tabs-tabpane')).filter(
        (pane) => !(pane as HTMLElement).hidden && pane.className.includes('active'),
      );
      expect(visible).toHaveLength(1);
    });
    const activePane = Array.from(container.querySelectorAll('.ant-tabs-tabpane')).find(
      (pane) => !(pane as HTMLElement).hidden && pane.className.includes('active'),
    ) as HTMLElement;
    const rows = Array.from(activePane.querySelectorAll('.ant-table-tbody tr'));
    const cells = rows.map((row) => Array.from(row.querySelectorAll('td')).map((td) => td.textContent));
    // 合成螺丝 7 < 10（缺口 3）、合成面板 0 < 5（缺口 5）；合成样板 1 不小于 0
    expect(cells.map((row) => row[0])).toEqual(['合成螺丝', '合成面板']);
    expect(cells.map((row) => row[4])).toEqual(['3', '5']);
  });

  it('出入库记录按交易枚举翻译类型并展示往返数量', async () => {
    installFetch();
    render(<InventoryPage />);
    await waitFor(() => expect(screen.getByText('合成螺丝')).toBeInTheDocument());

    await userEvent.click(screen.getByRole('tab', { name: '出入库记录' }));
    const panel = await screen.findByRole('tabpanel');
    await waitFor(() => expect(within(panel).getByText('入库')).toBeInTheDocument());
    expect(within(panel).getByText('出库')).toBeInTheDocument();
    expect(within(panel).getByText('调整')).toBeInTheDocument();
    // 出库 -8 按绝对值 8 展示
    expect(within(panel).getByText('8')).toBeInTheDocument();
    expect(within(panel).getByText('合成主仓')).toBeInTheDocument();
    expect(within(panel).getAllByText('-').length).toBeGreaterThan(0);
  });

  it('AI 库存分析：请求体沿用旧版口径并渲染结果', async () => {
    const calls = installFetch();
    render(<InventoryPage />);
    await waitFor(() => expect(screen.getByText('合成螺丝')).toBeInTheDocument());

    await userEvent.click(screen.getByRole('button', { name: '补货建议' }));

    await waitFor(() => expect(screen.getByTestId('inventory-analysis-markdown')).toBeInTheDocument());
    const analysisCall = calls.find((call) => call.url.endsWith('analyze-dashboard'));
    expect(analysisCall?.method).toBe('POST');
    expect(JSON.parse(String(analysisCall?.body))).toEqual({
      salesAmount: 0,
      orderCount: 0,
      inventoryAlerts: 2,
      customerCount: 0,
      recentOrders: '库存总价值¥25, 产品3个, 低库存2个; 合成螺丝:7/10; 合成面板:0/5; 合成样板:1/0',
      tenantId: 'tenant-synth',
    });
    const markdown = screen.getByTestId('inventory-analysis-markdown');
    expect(within(markdown).getByText('补货建议')).toBeInTheDocument();
    expect(within(markdown).getByText('建议补充合成螺丝')).toBeInTheDocument();
  });

  it('加载失败给出提示且不渲染旧数据', async () => {
    installFetch(() => jsonResponse({ message: '仓库服务不可用' }, 502));
    render(<InventoryPage />);
    await waitFor(() => expect(screen.getByText('加载库存数据失败：仓库服务不可用')).toBeInTheDocument());
    expect(screen.queryByText('合成螺丝')).not.toBeInTheDocument();
  });

  it('没有产品时展示空表，且预警面板给出空态而不崩溃', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async (url: string) => {
        if (url.includes('Product')) return jsonResponse({ items: [] });
        return jsonResponse({ items: [] });
      }),
    );
    const { container } = render(<InventoryPage />);
    await waitFor(() => expect(screen.getByLabelText('搜索产品/仓库')).toBeInTheDocument());
    const overview = container.querySelector('.ant-tabs-tabpane-active');
    expect(overview).not.toBeNull();
    expect(await screen.findByText('暂无库存数据')).toBeInTheDocument();
    expect(overview?.querySelectorAll('.ant-table-tbody tr.ant-table-row')).toHaveLength(0);
    await userEvent.click(screen.getByRole('tab', { name: '库存预警' }));
    expect(
      await screen.findByText('低库存口径：当前库存数量低于产品安全库存（safetyStockLevel）'),
    ).toBeInTheDocument();
    const alerts = container.querySelector('.ant-tabs-tabpane-active');
    expect(alerts).not.toBeNull();
    // 空态：预警表渲染 Ant 的空占位，而不是渲染出假行
    await waitFor(() => expect(alerts?.querySelector('.ant-empty')).not.toBeNull());
    expect(alerts?.querySelectorAll('.ant-table-tbody tr.ant-table-row')).toHaveLength(0);
  });

  it('分析失败展示固定文案', async () => {
    installFetch((url) =>
      url.endsWith('analyze-dashboard') ? jsonResponse({ success: false }) : jsonResponse({ items: [] }),
    );
    render(<InventoryPage />);
    await waitFor(() => expect(screen.getByLabelText('搜索产品/仓库')).toBeInTheDocument());
    await userEvent.click(screen.getByRole('button', { name: '库存优化' }));
    await waitFor(() => expect(screen.getByText('分析失败，请稍后重试。')).toBeInTheDocument());
  });
});