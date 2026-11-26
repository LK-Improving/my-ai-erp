import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { writeSession } from '../../session/storage';
import PurchasePage from './index';

type Call = { url: string; init: RequestInit };

const orders = [
  {
    id: 'po-1',
    orderNo: 'PO-SYN-0001',
    supplier: { supplierName: '合成供应商甲' },
    totalAmount: 4200,
    status: 'Draft',
    orderDate: '2026-11-18T00:00:00Z',
    items: [{ productId: 'p-1', productName: '合成物料甲', quantity: 10, unitPrice: 42, taxRate: 0 }],
  },
  {
    id: 'po-2',
    orderNo: 'PO-SYN-0002',
    supplier: { supplierName: '合成供应商乙' },
    totalAmount: 900,
    status: 1,
    orderDate: '2026-11-17T00:00:00Z',
    items: [],
  },
];

const suppliers = [
  { id: 's-1', supplierCode: 'SUP-SYN-1', supplierName: '合成供应商甲', contactPerson: '合成联系人', level: 'A' },
];
const products = [{ id: 'p-1', productCode: 'SYN-001', productName: '合成物料甲', costPrice: 42 }];

function jsonResponse(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

function installRoutes(overrides: Record<string, () => Response | Promise<Response>> = {}) {
  const calls: Call[] = [];
  const reads: Record<string, () => Response | Promise<Response>> = {
    '/api/PurchaseOrder?pageSize=200': () => jsonResponse({ data: { items: orders } }),
    '/api/Supplier?pageSize=200': () => jsonResponse({ data: { items: suppliers } }),
    '/api/Product?pageSize=200': () => jsonResponse({ data: { items: products } }),
  };
  const fetchMock = vi.fn(async (url: string, init: RequestInit = {}) => {
    const call = { url, init };
    calls.push(call);
    const method = String(init.method || 'GET');
    const handler = method === 'GET' ? reads[url] : overrides[method + ' ' + url];
    if (!handler) return jsonResponse({ message: '未建模的请求 ' + method + ' ' + url }, 500);
    return handler();
  });
  vi.stubGlobal('fetch', fetchMock);
  return { calls, fetchMock };
}

async function fillCreateForm() {
  fireEvent.click(screen.getByRole('button', { name: /新建采购订单/ }));
  const dialog = await screen.findByRole('dialog');

  fireEvent.mouseDown(dialog.querySelector('#supplierId') as HTMLElement);
  const supplierOption = await waitFor(() => {
    const found = Array.from(document.querySelectorAll('.ant-select-item-option')).find(
      (node) => node.textContent === '合成供应商甲',
    );
    if (!found) throw new Error('供应商选项未出现');
    return found as HTMLElement;
  });
  fireEvent.click(supplierOption);

  fireEvent.mouseDown(dialog.querySelector('#items_0_productId') as HTMLElement);
  const productOption = await waitFor(() => {
    const found = Array.from(document.querySelectorAll('.ant-select-item-option')).find(
      (node) => node.textContent === '合成物料甲',
    );
    if (!found) throw new Error('产品选项未出现');
    return found as HTMLElement;
  });
  fireEvent.click(productOption);

  fireEvent.change(dialog.querySelector('#items_0_quantity') as HTMLElement, { target: { value: '5' } });
  return dialog;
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

describe('采购管理页', () => {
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

  it('首屏按旧版三个只读契约加载并展示统计与采购单', async () => {
    const { calls } = installRoutes();
    render(<PurchasePage />);

    await waitFor(() => expect(screen.getByText('PO-SYN-0001')).toBeInTheDocument());
    expect(calls.filter((call) => String(call.init.method || 'GET') === 'GET')).toHaveLength(3);
    for (const call of calls) {
      expect((call.init.headers as Record<string, string>).Authorization).toBe(
        'Bearer synthetic-bearer-token-not-real',
      );
    }
    expect(screen.getByText('合成供应商甲')).toBeInTheDocument();
    // 数字枚举 1 也计入待审批（旧版两套枚举兼容）；用统计标题选择器避免与状态 Tag 混淆
    const stats = screen.getAllByText('待审批', { selector: '.ant-statistic-title' });
    expect(stats).toHaveLength(1);
    const pendingCard = stats[0].closest('.ant-statistic') as HTMLElement;
    expect(within(pendingCard).getByText('1')).toBeInTheDocument();
    const amountCard = screen
      .getAllByText('采购总额', { selector: '.ant-statistic-title' })[0]
      .closest('.ant-statistic') as HTMLElement;
    expect(within(amountCard).getByText('5,100')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('tab', { name: '供应商管理' }));
    await waitFor(() => expect(screen.getByText('SUP-SYN-1')).toBeInTheDocument());
  });

  it('搜索按订单号/供应商过滤', async () => {
    installRoutes();
    render(<PurchasePage />);
    await waitFor(() => expect(screen.getByText('PO-SYN-0001')).toBeInTheDocument());
    fireEvent.change(screen.getByPlaceholderText('搜索订单号/供应商'), { target: { value: '供应商乙' } });
    await waitFor(() => expect(screen.queryByText('PO-SYN-0001')).not.toBeInTheDocument());
    expect(screen.getByText('PO-SYN-0002')).toBeInTheDocument();
  });

  it('默认仅保存草稿：一次创建 POST、零提交请求', async () => {
    const { calls } = installRoutes({
      'POST /api/PurchaseOrder': () => jsonResponse({ success: true, data: { id: 'po-new-1' } }),
    });
    render(<PurchasePage />);
    await waitForRow('PO-SYN-0001');

    const dialog = await fillCreateForm();
    fireEvent.click(within(dialog).getByRole('button', { name: /^(OK|确\s*定)$/ }));

    // 调试点：先确认创建请求确实发出，再确认成功提示与弹窗关闭。
    await waitFor(
      () => expect(calls.filter((call) => call.url === '/api/PurchaseOrder').length).toBeGreaterThan(0),
      { timeout: 4000 },
    );
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument(), { timeout: 4000 });
    expect(screen.getByText('采购订单已创建')).toBeInTheDocument();
    expect(screen.queryByText('采购订单已创建并提交审批')).not.toBeInTheDocument();
    const creates = calls.filter((call) => call.url === '/api/PurchaseOrder' && call.init.method === 'POST');
    expect(creates).toHaveLength(1);
    expect(calls.filter((call) => call.url.indexOf('/submit') >= 0)).toHaveLength(0);
    const body = JSON.parse(String(creates[0].init.body));
    expect(body).toMatchObject({ supplierId: 's-1' });
    expect(body.items).toEqual([{ productId: 'p-1', quantity: 5, unitPrice: 42, taxRate: 0 }]);
    expect((creates[0].init.headers as Record<string, string>).Authorization).toBe(
      'Bearer synthetic-bearer-token-not-real',
    );
  }, 20000);

  it('创建并提交审批（有 id）：一次创建 + 一次提交', async () => {
    const { calls } = installRoutes({
      'POST /api/PurchaseOrder': () => jsonResponse({ success: true, data: { id: 'po-new-2' } }),
      'POST /api/PurchaseOrder/po-new-2/submit': () => jsonResponse({ success: true }),
    });
    render(<PurchasePage />);
    await waitFor(() => expect(screen.getByText('PO-SYN-0001')).toBeInTheDocument());

    const dialog = await fillCreateForm();
    fireEvent.mouseDown(dialog.querySelector('#submitForApproval') as HTMLElement);
    const submitOption = await waitFor(() => {
      const found = Array.from(document.querySelectorAll('.ant-select-item-option')).find(
        (node) => node.textContent === '创建并提交审批',
      );
      if (!found) throw new Error('创建方式选项未出现');
      return found as HTMLElement;
    });
    fireEvent.click(submitOption);
    fireEvent.click(within(dialog).getByRole('button', { name: /^(OK|确\s*定)$/ }));

    await waitFor(() => expect(screen.getByText('采购订单已创建并提交审批')).toBeInTheDocument());
    expect(calls.filter((call) => call.url === '/api/PurchaseOrder' && call.init.method === 'POST')).toHaveLength(1);
    expect(calls.filter((call) => call.url === '/api/PurchaseOrder/po-new-2/submit')).toHaveLength(1);
  }, 20000);

  it('创建响应没有 id：一次创建 POST、零提交请求、给出明确提示', async () => {
    const { calls } = installRoutes({
      'POST /api/PurchaseOrder': () => jsonResponse({ success: true, data: {} }),
    });
    render(<PurchasePage />);
    await waitFor(() => expect(screen.getByText('PO-SYN-0001')).toBeInTheDocument());

    const dialog = await fillCreateForm();
    fireEvent.mouseDown(dialog.querySelector('#submitForApproval') as HTMLElement);
    const submitOption = await waitFor(() => {
      const found = Array.from(document.querySelectorAll('.ant-select-item-option')).find(
        (node) => node.textContent === '创建并提交审批',
      );
      if (!found) throw new Error('创建方式选项未出现');
      return found as HTMLElement;
    });
    fireEvent.click(submitOption);
    fireEvent.click(within(dialog).getByRole('button', { name: /^(OK|确\s*定)$/ }));

    await waitFor(() => expect(screen.getByText('订单编号未返回')).toBeInTheDocument());
    // 提示出现在 message.warning 与弹窗警示框（Alert 描述）；弹窗保持打开供用户核对。
    const openDialog = screen.getByRole('dialog');
    expect(openDialog.textContent).toContain('服务端响应未返回订单编号');
    expect(openDialog.textContent).toContain('不会自动重试创建或提交请求');
    expect(screen.getAllByText(/采购订单已创建，但服务端响应未返回订单编号/).length).toBeGreaterThanOrEqual(1);

    const creates = calls.filter((call) => call.url === '/api/PurchaseOrder' && call.init.method === 'POST');
    expect(creates).toHaveLength(1);
    expect(calls.filter((call) => call.url.indexOf('/submit') >= 0)).toHaveLength(0);
    // 提示后不自动关闭弹窗，避免用户以为提交成功。
    expect(screen.getByRole('dialog')).toBeInTheDocument();
  }, 20000);

  it('创建成功但提交失败：提示已创建未提交，不复用创建请求', async () => {
    const { calls } = installRoutes({
      'POST /api/PurchaseOrder': () => jsonResponse({ success: true, data: { id: 'po-new-3' } }),
      'POST /api/PurchaseOrder/po-new-3/submit': () => jsonResponse({ message: '审批流未配置' }, 500),
    });
    render(<PurchasePage />);
    await waitForRow('PO-SYN-0001');

    const dialog = await fillCreateForm();
    fireEvent.mouseDown(dialog.querySelector('#submitForApproval') as HTMLElement);
    const submitOption = await waitFor(() => {
      const found = Array.from(document.querySelectorAll('.ant-select-item-option')).find(
        (node) => node.textContent === '创建并提交审批',
      );
      if (!found) throw new Error('创建方式选项未出现');
      return found as HTMLElement;
    });
    fireEvent.click(submitOption);
    fireEvent.click(within(dialog).getByRole('button', { name: /^(OK|确\s*定)$/ }));

    const openDialog = screen.getByRole('dialog');
    await waitFor(() => expect(within(openDialog).getByText('提交审批失败')).toBeInTheDocument(), { timeout: 4000 });
    expect(within(openDialog).getByText('提交审批失败')).toBeInTheDocument();
    expect(within(openDialog).queryByText('订单编号未返回')).not.toBeInTheDocument();
    expect(openDialog.textContent).toContain('采购订单已创建，但提交审批失败');
    expect(openDialog.textContent).toContain('审批流未配置');
    expect(openDialog.textContent).toContain('订单不会重复创建');
    // 不能误报成创建失败
    expect(screen.queryByText(/^创建失败/)).not.toBeInTheDocument();

    // 创建仍然只发一次，提交也只尝试一次
    expect(calls.filter((call) => call.url === '/api/PurchaseOrder' && call.init.method === 'POST')).toHaveLength(1);
    expect(calls.filter((call) => call.url === '/api/PurchaseOrder/po-new-3/submit')).toHaveLength(1);
  }, 20000);

  it('创建已结算后再点确认不会重发创建或提交（最多一次创建）', async () => {
    const { calls } = installRoutes({
      // 缺 id 分支：创建已发生但没有标识
      'POST /api/PurchaseOrder': () => jsonResponse({ success: true, data: {} }),
    });
    render(<PurchasePage />);
    await waitForRow('PO-SYN-0001');

    const dialog = await fillCreateForm();
    fireEvent.mouseDown(dialog.querySelector('#submitForApproval') as HTMLElement);
    const submitOption = await waitFor(() => {
      const found = Array.from(document.querySelectorAll('.ant-select-item-option')).find(
        (node) => node.textContent === '创建并提交审批',
      );
      if (!found) throw new Error('创建方式选项未出现');
      return found as HTMLElement;
    });
    fireEvent.click(submitOption);
    const ok = within(dialog).getByRole('button', { name: /^(OK|确\s*定)$/ });
    fireEvent.click(ok);
    await waitFor(() => expect(screen.getByText('订单编号未返回')).toBeInTheDocument(), { timeout: 4000 });

    // 确认按钮在创建结算后禁用，再点也不会发请求
    expect(ok).toBeDisabled();
    fireEvent.click(ok);
    fireEvent.click(ok);
    await new Promise((resolve) => setTimeout(resolve, 200));

    expect(calls.filter((call) => call.url === '/api/PurchaseOrder' && call.init.method === 'POST')).toHaveLength(1);
    expect(calls.filter((call) => call.url.indexOf('/submit') >= 0)).toHaveLength(0);
  }, 20000);

  it('请求挂起时禁止关闭及重复触发；网络失败后不自动或在同一弹窗重试', async () => {
    let rejectCreate: (reason: Error) => void = () => undefined;
    const pendingCreate = new Promise<Response>((_, reject) => { rejectCreate = reject; });
    const { calls } = installRoutes({ 'POST /api/PurchaseOrder': () => pendingCreate });
    render(<PurchasePage />);
    await waitForRow('PO-SYN-0001');
    const dialog = await fillCreateForm();
    const ok = within(dialog).getByRole('button', { name: /^(OK|确\s*定)$/ });
    fireEvent.click(ok);
    fireEvent.click(ok);
    const creates = () => calls.filter((call) => call.url === '/api/PurchaseOrder' && call.init.method === 'POST');
    await waitFor(() => expect(ok).toBeDisabled());
    const cancel = within(dialog).getByRole('button', { name: /Cancel|取\s*消/ });
    expect(cancel).toBeDisabled();
    fireEvent.click(cancel);
    fireEvent.keyDown(dialog, { key: 'Escape', code: 'Escape' });
    expect(screen.getByRole('dialog')).toBe(dialog);
    expect(creates()).toHaveLength(1);
    rejectCreate(new Error('connection closed'));
    await waitFor(() => expect(within(dialog).getByText('创建结果未确认')).toBeInTheDocument());
    expect(ok).toBeDisabled();
    fireEvent.click(ok);
    expect(creates()).toHaveLength(1);
    expect(calls.some((call) => call.url.endsWith('/submit'))).toBe(false);
  }, 20000);

  it('创建请求本身失败时才报创建失败，并允许重新发起', async () => {
    const { calls } = installRoutes({
      'POST /api/PurchaseOrder': () => jsonResponse({ message: '供应商已停用' }, 400),
    });
    render(<PurchasePage />);
    await waitForRow('PO-SYN-0001');

    const dialog = await fillCreateForm();
    fireEvent.click(within(dialog).getByRole('button', { name: /^(OK|确\s*定)$/ }));

    await waitFor(() => expect(screen.getByText(/创建失败: 供应商已停用/)).toBeInTheDocument(), { timeout: 4000 });
    expect(calls.filter((call) => call.url === '/api/PurchaseOrder' && call.init.method === 'POST')).toHaveLength(1);
    expect(calls.filter((call) => call.url.indexOf('/submit') >= 0)).toHaveLength(0);
  }, 20000);

  it('草稿行提交、待审批行审批各单次 POST', async () => {
    const { calls } = installRoutes({
      'POST /api/PurchaseOrder/po-1/submit': () => jsonResponse({ success: true }),
      'POST /api/PurchaseOrder/po-2/approve': () => jsonResponse({ success: true }),
    });
    render(<PurchasePage />);
    await waitForRow('PO-SYN-0001');

    fireEvent.click(await waitForEnabledButton(/提\s*交/, 0));
    await waitFor(() => expect(calls.some((call) => call.url === '/api/PurchaseOrder/po-1/submit')).toBe(true), {
      timeout: 4000,
    });

    await waitForRow('PO-SYN-0002');
    fireEvent.click(await waitForEnabledButton(/审\s*批/, 0));
    await waitFor(() => expect(calls.some((call) => call.url === '/api/PurchaseOrder/po-2/approve')).toBe(true), {
      timeout: 4000,
    });

    expect(calls.filter((call) => String(call.init.method) === 'POST')).toHaveLength(2);
  }, 20000);

  it('审批失败提示服务端文案且不重试', async () => {
    const { calls } = installRoutes({
      'POST /api/PurchaseOrder/po-2/approve': () => jsonResponse({ message: '当前用户无审批权限' }, 403),
    });
    render(<PurchasePage />);
    await waitForRow('PO-SYN-0002');
    fireEvent.click(await waitForEnabledButton(/审\s*批/, 0));
    await waitFor(() => expect(screen.getByText(/审批通过失败: 当前用户无审批权限/)).toBeInTheDocument(), {
      timeout: 4000,
    });
    expect(calls.filter((call) => call.url === '/api/PurchaseOrder/po-2/approve')).toHaveLength(1);
  }, 20000);

  it('加载失败提示错误', async () => {
    installRoutes({});
    vi.stubGlobal('fetch', vi.fn(async () => jsonResponse({ message: '采购服务不可用' }, 500)));
    render(<PurchasePage />);
    await waitFor(() => expect(screen.getByText(/加载采购数据失败: 采购服务不可用/)).toBeInTheDocument());
  });

  it('AI 分析带上旧版前缀并命中 analyze-dashboard', async () => {
    const { calls } = installRoutes({
      'POST /api/chat/analyze-dashboard': () => jsonResponse({ success: true, analysis: '合成采购分析' }),
    });
    render(<PurchasePage />);
    await waitFor(() => expect(screen.getByText('PO-SYN-0001')).toBeInTheDocument());

    fireEvent.click(screen.getByText('供应商分析'));

    await waitFor(() => expect(screen.getByText(/\*\*供应商性价比分析\*\*/)).toBeInTheDocument(), { timeout: 4000 });
    const analysisCalls = calls.filter((call) => call.url === '/api/chat/analyze-dashboard');
    expect(analysisCalls).toHaveLength(1);
    expect(JSON.parse(String(analysisCalls[0].init.body))).toMatchObject({
      salesAmount: 5100,
      orderCount: 2,
      customerCount: 1,
      tenantId: 'tenant-synth',
    });
  });

  it('AI 分析返回 success=false 时展示旧版占位文案', async () => {
    installRoutes({
      'POST /api/chat/analyze-dashboard': () => jsonResponse({ success: false }),
    });
    render(<PurchasePage />);
    await waitFor(() => expect(screen.getByText('PO-SYN-0001')).toBeInTheDocument());
    fireEvent.click(screen.getByText('采购趋势'));
    await waitFor(() => expect(screen.getByText(/分析失败，请稍后重试。/)).toBeInTheDocument(), { timeout: 4000 });
  });

  it('未知采购状态保持中性，不显示为正常状态', async () => {
    orders.splice(0, orders.length, { ...orders[0], id: 'po-unknown', orderNo: 'PO-SYN-UNKNOWN', status: 'Mystery' });
    installRoutes();
    render(<PurchasePage />);
    await waitFor(() => expect(document.body.textContent).toContain('PO-SYN-UNKNOWN'));
    const status = Array.from(document.querySelectorAll('.ant-tag')).find((node) => node.textContent === 'Mystery');
    expect(status?.className).toContain('ant-tag-default');
    expect(status?.className).not.toContain('ant-tag-green');
  });
});