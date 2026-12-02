import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { writeSession } from '../../session/storage';
import PurchaseDrafts from './PurchaseDrafts';

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

const PENDING = {
  id: '22222222-2222-2222-2222-222222222222',
  requester: 'p7-maker',
  payload: {
    supplierId: 'cccccccc-0000-0000-0000-000000000001',
    supplierName: '华北演示供应商',
    items: [
      {
        productId: 'cccccccc-0000-0000-0000-000000000002',
        productName: '工业密封圈',
        unit: '箱',
        quantity: 4,
        unitPrice: '25.50',
      },
    ],
  },
  status: 'pending',
  canConfirm: false,
  canDecide: true,
};

describe('采购草稿提案面板', () => {
  beforeEach(() => {
    writeSession('synthetic-bearer-token-not-real', { username: 'p7-reviewer' });
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('404 时提示采购草稿试点未启用', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => json({ success: false, message: '采购草稿试点未启用' }, 404)));
    render(<PurchaseDrafts />);
    await waitFor(() => {
      expect(screen.getByText('采购草稿试点未启用')).toBeInTheDocument();
    });
  });

  it('批准采购草稿后展示采购订单号回执', async () => {
    const user = userEvent.setup();
    vi.stubGlobal(
      'fetch',
      vi.fn(async (url: string) => {
        if (url === '/api/approval/purchase-drafts') {
          return json({ success: true, data: [PENDING] });
        }
        return json({
          success: true,
          data: {
            ...PENDING,
            status: 'executed',
            canDecide: false,
            orderId: '33333333-3333-3333-3333-333333333333',
            orderNumber: 'PO202612021234',
          },
        });
      }),
    );

    render(<PurchaseDrafts />);
    await waitFor(() => {
      expect(screen.getByText('华北演示供应商')).toBeInTheDocument();
    });
    expect(screen.getByText(/单位：箱/)).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: '批准并创建草稿' }));
    await user.click(await screen.findByRole('button', { name: /确\s*定|OK/i }));

    await waitFor(() => {
      expect(screen.getByText(/PO202612021234/)).toBeInTheDocument();
    });
    expect(screen.getByText('已创建采购草稿')).toBeInTheDocument();
  });
});
