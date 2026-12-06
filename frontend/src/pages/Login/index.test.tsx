import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import LoginPage from './index';

const navigate = vi.fn();
vi.mock('@umijs/max', async () => {
  const actual = await import('../../test/umijs-max-mock');
  return { ...actual, useNavigate: () => navigate };
});

function loginResponse(ok: boolean) {
  return new Response(
    JSON.stringify(ok ? { success: true, data: { token: 'jwt-9', user: { username: 'admin' } } } : { success: false, message: '用户名或密码错误' }),
    { status: 200, headers: { 'Content-Type': 'application/json' } },
  );
}

describe('登录页', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    navigate.mockReset();
  });

  it('提交后按原契约写入会话并进入受保护页面', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => loginResponse(true)));
    render(<LoginPage />);

    fireEvent.change(screen.getByPlaceholderText('用户名'), { target: { value: 'admin' } });
    fireEvent.change(screen.getByPlaceholderText('密码'), { target: { value: 'admin123' } });
    fireEvent.click(screen.getByRole('button', { name: /^登\s*录\s*系\s*统$/ }));

    await waitFor(() => expect(navigate).toHaveBeenCalledWith('/dashboard', { replace: true }));
    expect(window.localStorage.getItem('token')).toBe('jwt-9');
  });

  it('失败时停留当前页且不写入 token', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => loginResponse(false)));
    render(<LoginPage />);

    fireEvent.change(screen.getByPlaceholderText('用户名'), { target: { value: 'admin' } });
    fireEvent.change(screen.getByPlaceholderText('密码'), { target: { value: 'bad' } });
    fireEvent.click(screen.getByRole('button', { name: /^登\s*录\s*系\s*统$/ }));

    await waitFor(() => expect(screen.getByText('用户名或密码错误')).toBeInTheDocument());
    expect(navigate).not.toHaveBeenCalled();
    expect(window.localStorage.getItem('token')).toBeNull();
  });

  it('必填校验阻止空提交', async () => {
    const fetchMock = vi.fn();
    vi.stubGlobal('fetch', fetchMock);
    render(<LoginPage />);
    fireEvent.click(screen.getByRole('button', { name: /^登\s*录\s*系\s*统$/ }));
    await waitFor(() => expect(screen.getAllByText('请输入用户名').length).toBeGreaterThan(0));
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it('渲染暗亮分栏视觉与辅助入口', () => {
    render(<LoginPage />);
    expect(screen.getByText('欢迎回来')).toBeInTheDocument();
    expect(screen.getByText('AI Copilot')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '飞书' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '钉钉' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '忘记密码?' })).toBeInTheDocument();
  });
});
