import { fireEvent, render, screen, within } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import ConversationHistorySidebar from './ConversationHistorySidebar';

describe('历史会话列表', () => {
  it('保留完整标题，并支持选择、创建、重命名和删除', async () => {
    const title = '请完整分析本月销售趋势并列出关键风险';
    const onSelect = vi.fn();
    const onCreate = vi.fn();
    const onRename = vi.fn();
    const onDelete = vi.fn();
    render(
      <ConversationHistorySidebar
        sessions={[{ conversationId: 'conversation-1', title, updatedAt: '2026-11-18T08:00:00Z' }]}
        activeConversationId="conversation-1"
        loading={false}
        onSelect={onSelect}
        onCreate={onCreate}
        onRename={onRename}
        onDelete={onDelete}
      />,
    );

    const item = screen.getByTestId('conversation-item-conversation-1');
    expect(within(item).getByText(title)).toHaveTextContent(title);
    expect(within(item).getByText(title)).not.toHaveClass('ant-typography-ellipsis');
    fireEvent.click(item);
    expect(onSelect).toHaveBeenCalledWith('conversation-1');
    fireEvent.click(screen.getByTestId('conversation-create'));
    expect(onCreate).toHaveBeenCalledOnce();

    fireEvent.click(within(item).getByRole('button', { name: '重命名会话' }));
    const input = screen.getByTestId('conversation-title-input');
    fireEvent.change(input, { target: { value: '新会话名称' } });
    fireEvent.keyDown(input, { key: 'Enter' });
    expect(onRename).toHaveBeenCalledWith('conversation-1', '新会话名称');
    expect(onSelect).toHaveBeenCalledOnce();

    fireEvent.click(within(item).getByRole('button', { name: '删除会话' }));
    expect(onDelete).not.toHaveBeenCalled();
    fireEvent.click(await screen.findByRole('button', { name: /^删\s*除$/ }));
    expect(onDelete).toHaveBeenCalledWith('conversation-1');
  });
});
