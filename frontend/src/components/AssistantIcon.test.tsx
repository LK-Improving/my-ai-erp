import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import ChatMessageList from '../features/assistant/ChatMessageList';
import GlobalAiEntry from '../features/assistant/GlobalAiEntry';
import SiderBar from '../layout/components/SiderBar';
import { writeSession } from '../session/storage';
import AssistantIcon from './AssistantIcon';

const router = vi.hoisted(() => ({ pathname: '/dashboard' }));

vi.mock('@umijs/max', async () => {
  const actual = await vi.importActual<Record<string, unknown>>('@umijs/max');
  return { ...actual, useLocation: () => ({ pathname: router.pathname, search: '' }) };
});

const PROTOTYPE_PATH = 'M12 3v3M8 6h8a4 4 0 0 1 4 4v6a3 3 0 0 1-3 3H7a3 3 0 0 1-3-3v-6a4 4 0 0 1 4-4zm0 6h.01m7.99 0h.01M9 16h6';

function expectAssistantIcon(element: Element) {
  const svg = element.tagName.toLowerCase() === 'svg' ? element : element.querySelector('svg');
  expect(svg).not.toBeNull();
  expect(svg).toHaveAttribute('viewBox', '0 0 24 24');
  expect(svg).toHaveAttribute('fill', 'none');
  expect(svg).toHaveAttribute('stroke', 'currentColor');
  expect(svg).toHaveAttribute('stroke-width', '1.65');
  expect(svg).toHaveAttribute('stroke-linecap', 'round');
  expect(svg).toHaveAttribute('stroke-linejoin', 'round');
  expect(svg).toHaveAttribute('aria-hidden', 'true');
  expect(svg).toHaveAttribute('focusable', 'false');
  expect(svg?.querySelectorAll('path')).toHaveLength(1);
  expect(svg?.querySelector('path')).toHaveAttribute('d', PROTOTYPE_PATH);
}

describe('原型 AI 助手标识', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('保留原型路径、线条和装饰性无障碍语义', () => {
    const { container } = render(<AssistantIcon className="test-icon" />);
    const icon = container.querySelector('svg');
    expect(icon).not.toBeNull();
    expectAssistantIcon(icon!);
    expect(icon).toHaveClass('test-icon');
  });

  it('导航、悬浮按钮、侧栏标题和命令面板的助手入口使用同一标识', async () => {
    writeSession('synthetic-bearer-token-not-real', { username: 'demo_admin' });
    vi.stubGlobal('fetch', vi.fn(async () => new Response(JSON.stringify({ messages: [], sessions: [], count: 0 }), {
      status: 200,
      headers: { 'Content-Type': 'application/json' },
    })));

    render(<><SiderBar /><GlobalAiEntry /></>);
    const menuItem = screen.getByText('AI助手').closest('li');
    expect(menuItem).not.toBeNull();
    expectAssistantIcon(menuItem!);
    const launcher = screen.getByRole('button', { name: '打开 AI 助手' });
    expectAssistantIcon(launcher);
    await userEvent.click(launcher);
    const panel = screen.getByTestId('ai-sidebar-panel');
    const header = panel.querySelector('div');
    expect(header).not.toBeNull();
    expectAssistantIcon(header!);

    fireEvent.keyDown(window, { key: 'k', ctrlKey: true });
    const paletteItem = await screen.findByTestId('command-palette-item-/ai-assistant');
    expectAssistantIcon(paletteItem);
    expect(screen.getByTestId('command-palette-item-/dashboard').querySelector('.anticon-dashboard')).not.toBeNull();
    await userEvent.type(screen.getByTestId('command-palette-input'), '模拟查询');
    await userEvent.click(screen.getByTestId('command-palette-ai-row'));
    const aiResult = await screen.findByTestId('command-palette-ai-result');
    expectAssistantIcon(aiResult);
    await waitFor(() => expect(screen.getByTestId('ai-sidebar-input')).toBeInTheDocument());
  });

  it('全页消息的助手身份使用原型标识，用户身份保持原样', () => {
    const { container } = render(
      <ChatMessageList
        variant="page"
        status="idle"
        agentProgress={null}
        messages={[
          { id: 'assistant-1', role: 'assistant', content: '您好' },
          { id: 'user-1', role: 'user', content: '你好' },
        ]}
      />,
    );
    const assistant = container.querySelector('[data-role="assistant"]');
    const user = container.querySelector('[data-role="user"]');
    expect(assistant).not.toBeNull();
    expect(user).not.toBeNull();
    expectAssistantIcon(assistant!);
    expect(user?.querySelector('.anticon-user')).not.toBeNull();
  });
});
