import ReactMarkdown, { type Components } from 'react-markdown';
import remarkGfm from 'remark-gfm';
import styles from './AnalysisMarkdown.less';

// AI 分析结果 / 对话回复共用的 Markdown 渲染（只读展示，不发请求）。
//
// 旧版用 react-markdown + remark-gfm（frontend/src/components/MarkdownContent.jsx）。
// 本轮只恢复这两条既有依赖，把「最小 Markdown 子集」换回真实的 GFM 输出：
// 表格、删除线、任务列表、行内代码、代码块、引用块都回到旧版行为。
//
// 两条安全约束，别在这里放宽：
// 1. **不启用 raw HTML**：不引入 rehype-raw，react-markdown 默认就把 HTML 当文本转义，
//    因此不存在注入面。
// 2. 外链与外图不自动携带登录上下文：图片一律不加载远程资源（只用 alt 文字占位），
//    链接改成 target=_blank + rel=noopener noreferrer，并且只保留 http(s) 协议；
//    没有 referrer/cookie 依赖，也就不会把会话带出去。

export type AnalysisMarkdownProps = {
  content: string;
  /** 便于测试与埋点定位渲染结果，默认 analysis-markdown。业务页按这个 testId 取值。 */
  testId?: string;
};

/** 只放行 http/https：javascript:、data: 等协议一律降级为纯文本。 */
function safeHref(href: string | undefined): string | undefined {
  if (!href) return undefined;
  const trimmed = href.trim();
  if (!/^https?:\/\//i.test(trimmed) && !trimmed.startsWith('/') && !trimmed.startsWith('#')) {
    return undefined;
  }
  return trimmed;
}

const components: Components = {
  // 标题统一降级到 h3-h5，避免 AI 输出里的 h1 抢页面层级。
  h1: ({ children }) => <h3 className={styles.heading}>{children}</h3>,
  h2: ({ children }) => <h3 className={styles.heading}>{children}</h3>,
  h3: ({ children }) => <h3 className={styles.heading}>{children}</h3>,
  h4: ({ children }) => <h4 className={styles.heading}>{children}</h4>,
  h5: ({ children }) => <h5 className={styles.heading}>{children}</h5>,
  h6: ({ children }) => <h5 className={styles.heading}>{children}</h5>,
  p: ({ children }) => <p className={styles.paragraph}>{children}</p>,
  ul: ({ children }) => <ul className={styles.list}>{children}</ul>,
  ol: ({ children }) => <ol className={styles.list}>{children}</ol>,
  table: ({ children }) => (
    <div className={styles.tableWrapper}>
      <table className={styles.table}>{children}</table>
    </div>
  ),
  a: ({ href, children }) => {
    const safe = safeHref(href);
    if (!safe) return <span className={styles.plainLink}>{children}</span>;
    return (
      <a
        href={safe}
        target="_blank"
        rel="noopener noreferrer"
        className={styles.link}
      >
        {children}
      </a>
    );
  },
  // 不加载远程图片：模型输出里的外链图片不会被自动请求，文字照常保留。
  img: ({ alt }) => (
    <span className={styles.imagePlaceholder} data-testid="analysis-markdown-image">
      {alt ? '[' + String(alt) + ']' : '[图片]'}
    </span>
  ),
};

/** 工作台、库存、销售、采购与对话共用（只读展示，不发任何请求）。 */
export function AnalysisMarkdown({ content, testId = 'analysis-markdown' }: AnalysisMarkdownProps) {
  const text = typeof content === 'string' ? content : '';
  if (!text) return null;
  return (
    <div className={styles.root} data-testid={testId}>
      <ReactMarkdown remarkPlugins={[remarkGfm]} components={components}>
        {text}
      </ReactMarkdown>
    </div>
  );
}

export default AnalysisMarkdown;
