import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { AnalysisMarkdown } from './AnalysisMarkdown';

describe('AnalysisMarkdown', () => {
  it('保留默认 testId，业务页消费方式不变', () => {
    render(<AnalysisMarkdown content={'# 标题\n\n正文'} />);
    expect(screen.getByTestId('analysis-markdown')).toBeInTheDocument();
  });

  it('自定义 testId 仍然生效', () => {
    render(<AnalysisMarkdown content="正文" testId="chat-markdown-1" />);
    expect(screen.getByTestId('chat-markdown-1')).toBeInTheDocument();
  });

  it('GFM 表格、删除线、行内代码回到旧版输出', () => {
    render(
      <AnalysisMarkdown
        content={[
          '| 商品 | 库存 |',
          '| --- | --- |',
          '| 编码-SYN-1 | 12 |',
          '',
          '~~已作废~~ 与 `PO-SYN-9`',
        ].join('\n')}
      />,
    );
    const root = screen.getByTestId('analysis-markdown');
    expect(root.querySelector('table')).not.toBeNull();
    expect(root.querySelectorAll('th')).toHaveLength(2);
    expect(root.querySelector('del')).not.toBeNull();
    expect(root.querySelector('code')).not.toBeNull();
  });

  it('不渲染 raw HTML：脚本与内联事件按纯文本转义', () => {
    render(
      <AnalysisMarkdown content={'<script>alert(1)</script><img src=x onerror=alert(2)>'} />,
    );
    const root = screen.getByTestId('analysis-markdown');
    expect(root.querySelector('script')).toBeNull();
    expect(root.querySelector('img')).toBeNull();
    expect(root.textContent).toContain('<script>');
  });

  it('外链不自动带登录上下文：target=_blank + rel=noopener，非 http(s) 协议降级为文本', () => {
    render(
      <AnalysisMarkdown
        content={'[正常](https://example.com/x) [危险](javascript:alert(1))'}
      />,
    );
    const root = screen.getByTestId('analysis-markdown');
    const anchors = Array.from(root.querySelectorAll('a'));
    expect(anchors).toHaveLength(1);
    expect(anchors[0].getAttribute('href')).toBe('https://example.com/x');
    expect(anchors[0].getAttribute('target')).toBe('_blank');
    expect(anchors[0].getAttribute('rel')).toBe('noopener noreferrer');
    // javascript: 链接没有生成 <a>，只剩文字。
    expect(root.textContent).toContain('危险');
  });

  it('外部图片不发起加载，只保留 alt 文字', () => {
    render(<AnalysisMarkdown content={'![合成图片](https://example.com/pic.png)'} />);
    const root = screen.getByTestId('analysis-markdown');
    expect(root.querySelector('img')).toBeNull();
    expect(screen.getByTestId('analysis-markdown-image')).toHaveTextContent('[合成图片]');
  });

  it('空内容不渲染容器', () => {
    const { container } = render(<AnalysisMarkdown content="" />);
    expect(container.firstChild).toBeNull();
  });
});
