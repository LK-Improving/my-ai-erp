import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { writeSession } from '../../session/storage';
import ApprovalPanel from './ApprovalPanel';

type Call = { method: string; url: string; body: unknown };

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

const PENDING = {
  success: true,
  data: {
    count: 2,
    items: [
      {
        id: 'APR-1',
        toolName: 'CreatePurchaseOrder',
        status: 0,
        requestedBy: 'demo_admin',
        parameters: { supplierId: 'SUP-SYN-1', quantity: 10 },
        createdAt: '2026-11-18T09:00:00',
      },
      {
        id: 'APR-2',
        toolName: 'AdjustInventory',
        status: 0,
        requestedBy: 'demo_admin',
        parameters: '{"productId":"P-SYN-2"}',
        createdAt: '2026-11-18T09:10:00',
      },
    ],
  },
};

describe('工具审批面板', () => {
  beforeEach(() => {
    writeSession('synthetic-bearer-token-not-real', { username: 'demo_admin' });
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('打开时只读拉取待审批，不自动批准任何一项', async () => {
    const calls: Call[] = [];
    vi.stubGlobal(
      'fetch',
      vi.fn(async (url: string, init: RequestInit = {}) => {
        calls.push({ method: String(init.method ?? 'GET'), url, body: init.body });
        return json(PENDING);
      }),
    );

    render(<ApprovalPanel visible onClose={() => undefined} />);

    await waitFor(() => {
      expect(screen.getByTestId('approval-item-APR-1')).toBeInTheDocument();
    });
    expect(calls.map((call) => call.url)).toEqual(['/api/approval/pending']);
    expect(calls.every((call) => call.method === 'GET')).toBe(true);
    // 状态严格区分：待审批标签，不是「已批准」。
    expect(screen.getByTestId('approval-status-APR-1')).toHaveTextContent('待审批');
    expect(screen.getByTestId('approval-status-APR-2')).toHaveTextContent('待审批');
  });

  it('批准只发一次写请求，并区分「已批准」与「执行回执」', async () => {
    const calls: Call[] = [];
    vi.stubGlobal(
      'fetch',
      vi.fn(async (url: string, init: RequestInit = {}) => {
        calls.push({ method: String(init.method ?? 'GET'), url, body: init.body });
        if (url === '/api/approval/pending') {
          const decided = calls.some((call) => call.method === 'POST');
          return json(decided ? { success: true, data: { count: 1, items: PENDING.data.items.slice(1) } } : PENDING);
        }
        if (url === '/api/approval/APR-1/approve') {
          return json({ success: true, data: { executionResult: '采购单 PO-SYN-9 已创建' } });
        }
        return json({ success: true });
      }),
    );

    render(<ApprovalPanel visible onClose={() => undefined} />);
    await waitFor(() => {
      expect(screen.getByTestId('approval-approve-APR-1')).toBeInTheDocument();
    });
    await userEvent.click(screen.getByTestId('approval-approve-APR-1'));

    await waitFor(() => {
      expect(screen.getByTestId('approval-receipt-APR-1')).toBeInTheDocument();
      expect(screen.queryByTestId('approval-approve-APR-1')).not.toBeInTheDocument();
    });
    const writes = calls.filter((call) => call.method === 'POST');
    expect(writes).toHaveLength(1);
    expect(writes[0].url).toBe('/api/approval/APR-1/approve');
    expect(JSON.parse(String(writes[0].body))).toEqual({
      approver: 'demo_admin',
      comment: '批准',
    });
    const receipt = screen.getByTestId('approval-receipt-APR-1');
    expect(receipt).toHaveTextContent('已批准');
    expect(receipt).toHaveTextContent('审批结论：已批准。');
    expect(receipt).toHaveTextContent('工具执行回执：采购单 PO-SYN-9 已创建');
    expect(receipt).not.toHaveTextContent('工具未执行前');
  });

  it('批准成功但没有 executionResult 时，不声称已执行', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async (url: string) => {
        if (url === '/api/approval/pending') return json(PENDING);
        return json({ success: true, data: {} });
      }),
    );

    render(<ApprovalPanel visible onClose={() => undefined} />);
    await waitFor(() => {
      expect(screen.getByTestId('approval-approve-APR-1')).toBeInTheDocument();
    });
    await userEvent.click(screen.getByTestId('approval-approve-APR-1'));

    await waitFor(() => {
      expect(screen.getByTestId('approval-receipt-APR-1')).toBeInTheDocument();
    });
    const receipt = screen.getByTestId('approval-receipt-APR-1');
    expect(receipt).toHaveTextContent('已批准');
    expect(receipt).toHaveTextContent('审批结论：已批准。');
    expect(receipt).toHaveTextContent('工具执行回执：服务端未返回');
    expect(receipt).not.toHaveTextContent('已执行。');
    expect(receipt).not.toHaveTextContent('执行成功');
  });

  it('拒绝走 /reject 且不携带执行回执', async () => {
    const calls: Call[] = [];
    vi.stubGlobal(
      'fetch',
      vi.fn(async (url: string, init: RequestInit = {}) => {
        calls.push({ method: String(init.method ?? 'GET'), url, body: init.body });
        if (url === '/api/approval/pending') return json(PENDING);
        return json({ success: true });
      }),
    );

    render(<ApprovalPanel visible onClose={() => undefined} />);
    await waitFor(() => {
      expect(screen.getByTestId('approval-reject-APR-2')).toBeInTheDocument();
    });
    await userEvent.click(screen.getByTestId('approval-reject-APR-2'));

    await waitFor(() => {
      expect(calls.some((call) => call.url === '/api/approval/APR-2/reject')).toBe(true);
    });
    const writes = calls.filter((call) => call.method === 'POST');
    expect(writes).toHaveLength(1);
    expect(JSON.parse(String(writes[0].body))).toMatchObject({ approver: 'demo_admin' });
    const receipt = screen.getByTestId('approval-receipt-APR-2');
    expect(receipt).toHaveTextContent('已拒绝');
    expect(receipt).toHaveTextContent('审批结论：已拒绝，工具不会被执行。');
    expect(receipt).not.toHaveTextContent('工具执行回执');
    expect(receipt).not.toHaveTextContent('已批准');
  });

  it('401 明确提示未授权，不重试写请求', async () => {
    const calls: Call[] = [];
    vi.stubGlobal(
      'fetch',
      vi.fn(async (url: string, init: RequestInit = {}) => {
        calls.push({ method: String(init.method ?? 'GET'), url, body: init.body });
        if (url === '/api/approval/pending') return json(PENDING);
        if (url.endsWith('/approve')) return json({ message: '未授权' }, 401);
        return json({});
      }),
    );

    render(<ApprovalPanel visible onClose={() => undefined} />);
    await waitFor(() => {
      expect(screen.getByTestId('approval-approve-APR-1')).toBeInTheDocument();
    });
    await userEvent.click(screen.getByTestId('approval-approve-APR-1'));

    await waitFor(() => {
      expect(screen.getByText('登录已失效，请重新登录后再处理审批。')).toBeInTheDocument();
    });
    expect(calls.filter((call) => call.url.endsWith('/approve'))).toHaveLength(1);
    expect(screen.queryByTestId('approval-receipt-APR-1')).toBeNull();
  });

  it('服务端 4xx 业务拒绝按错误提示，且不再重发', async () => {
    const calls: Call[] = [];
    vi.stubGlobal(
      'fetch',
      vi.fn(async (url: string, init: RequestInit = {}) => {
        calls.push({ method: String(init.method ?? 'GET'), url, body: init.body });
        if (url === '/api/approval/pending') return json(PENDING);
        if (url.endsWith('/approve')) return json({ message: '审批已过期' }, 400);
        return json({});
      }),
    );

    render(<ApprovalPanel visible onClose={() => undefined} />);
    await waitFor(() => {
      expect(screen.getByTestId('approval-approve-APR-1')).toBeInTheDocument();
    });
    await userEvent.click(screen.getByTestId('approval-approve-APR-1'));

    await waitFor(() => {
      expect(screen.getByText('审批已过期')).toBeInTheDocument();
    });
    expect(calls.filter((call) => call.url.endsWith('/approve'))).toHaveLength(1);
  });
});
