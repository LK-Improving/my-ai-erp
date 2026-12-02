import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { writeSession } from '../../session/storage';
import SalesDrafts from './SalesDrafts';

type Call = { method: string; url: string; body: unknown };

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

const PROPOSED = {
  id: '11111111-1111-1111-1111-111111111111',
  requester: 's7-maker',
  payload: {
    customerId: '11111111-0000-0000-0000-000000000001',
    customerName: '华东演示客户',
    items: [
      {
        productId: '11111111-0000-0000-0000-000000000002',
        productName: '精密阀门A型',
        unit: '件',
        quantity: 3,
        unitPrice: '125.50',
      },
    ],
  },
  status: 'proposed',
  canConfirm: true,
  canDecide: false,
};

const PENDING = {
  ...PROPOSED,
  status: 'pending',
  canConfirm: false,
  canDecide: true,
};

describe('销售草稿提案面板', () => {
  beforeEach(() => {
    writeSession('synthetic-bearer-token-not-real', { username: 's7-maker' });
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('404 时明确提示销售草稿试点未启用', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async () => json({ success: false, message: '销售草稿试点未启用' }, 404)),
    );

    render(<SalesDrafts />);

    await waitFor(() => {
      expect(screen.getByText('销售草稿试点未启用')).toBeInTheDocument();
    });
  });

  it('申请人可核对单位并确认送审，确认请求不携带请求体', async () => {
    const user = userEvent.setup();
    const calls: Call[] = [];
    vi.stubGlobal(
      'fetch',
      vi.fn(async (url: string, init: RequestInit = {}) => {
        calls.push({ method: String(init.method ?? 'GET'), url, body: init.body });
        if (url === '/api/approval/sales-drafts') {
          return json({ success: true, data: [PROPOSED] });
        }
        return json({ success: true, data: { ...PROPOSED, status: 'pending', canConfirm: false } });
      }),
    );

    render(<SalesDrafts />);

    await waitFor(() => {
      expect(screen.getByText('华东演示客户')).toBeInTheDocument();
    });
    expect(screen.getByText(/单位：件/)).toBeInTheDocument();
    expect(screen.getByText(/125\.50/)).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: '确认并送审' }));
    await user.click(await screen.findByRole('button', { name: /确\s*定|OK/i }));

    await waitFor(() => {
      expect(screen.getByText('待另一位授权人审批')).toBeInTheDocument();
    });
    const post = calls.find((c) => c.method === 'POST');
    expect(post?.url).toBe(`/api/approval/sales-drafts/${PROPOSED.id}/confirm`);
    expect(post?.body).toBeUndefined();
  });

  it('另一位授权人批准后展示销售订单草稿执行回执', async () => {
    const user = userEvent.setup();
    const calls: Call[] = [];
    vi.stubGlobal(
      'fetch',
      vi.fn(async (url: string, init: RequestInit = {}) => {
        calls.push({ method: String(init.method ?? 'GET'), url, body: init.body });
        if (url === '/api/approval/sales-drafts') {
          return json({ success: true, data: [PENDING] });
        }
        return json({
          success: true,
          data: {
            ...PENDING,
            status: 'executed',
            canDecide: false,
            orderId: '22222222-2222-2222-2222-222222222222',
            orderNumber: 'SO-20261202-TEST01',
          },
        });
      }),
    );

    render(<SalesDrafts />);

    await waitFor(() => {
      expect(screen.getByRole('button', { name: '批准并创建草稿' })).toBeInTheDocument();
    });

    await user.click(screen.getByRole('button', { name: '批准并创建草稿' }));
    await user.click(await screen.findByRole('button', { name: /确\s*定|OK/i }));

    await waitFor(() => {
      expect(screen.getByText(/SO-20261202-TEST01/)).toBeInTheDocument();
    });
    expect(screen.getByText('已创建订单草稿')).toBeInTheDocument();
    const post = calls.find((c) => c.method === 'POST');
    expect(post?.url).toBe(`/api/approval/sales-drafts/${PENDING.id}/approve`);
    expect(post?.body).toBeUndefined();
  });

  it('拒绝提案后更新为已拒绝且不展示订单回执', async () => {
    const user = userEvent.setup();
    vi.stubGlobal(
      'fetch',
      vi.fn(async (url: string) => {
        if (url === '/api/approval/sales-drafts') {
          return json({ success: true, data: [PENDING] });
        }
        return json({ success: true, data: { ...PENDING, status: 'rejected', canDecide: false } });
      }),
    );

    render(<SalesDrafts />);

    await waitFor(() => {
      expect(screen.getByRole('button', { name: /拒\s*绝/ })).toBeInTheDocument();
    });

    await user.click(screen.getByRole('button', { name: /拒\s*绝/ }));
    await user.click(await screen.findByRole('button', { name: /确\s*定|OK/i }));

    await waitFor(() => {
      expect(screen.getByText('已拒绝')).toBeInTheDocument();
    });
    expect(screen.queryByText(/执行回执/)).not.toBeInTheDocument();
  });
});
