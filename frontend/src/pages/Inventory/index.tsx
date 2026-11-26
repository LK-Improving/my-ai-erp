import {
  LoadingOutlined,
  ReloadOutlined,
  RobotOutlined,
  SearchOutlined,
  ThunderboltOutlined,
} from '@ant-design/icons';
import { Alert, Button, Input, Space, Spin, Table, Tabs, Tag, message } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { ApiError, toErrorMessage } from '../../services/request/errors';
import { readUser } from '../../session/storage';
import {
  INVENTORY_ANALYSIS_KINDS,
  buildInventoryAnalysisInput,
  fetchInventorySnapshot,
  filterInventoryRows,
  formatInventoryAnalysis,
  lowStockRows,
  requestInventoryAnalysis,
} from '../../services/inventory';
import type {
  InventoryAnalysisKind,
  InventoryRow,
  InventoryTransactionRow,
} from '../../services/inventory';
import { AnalysisMarkdown } from '../../components/AnalysisMarkdown';
import styles from './index.less';

/** 旧版三个分析标签的顺序与文案保持不变；视觉只在 Less 里换成台账浅底徽标。 */
const ANALYSIS_TAG_CLASS: Record<InventoryAnalysisKind, string> = {
  补货建议: styles.analysisTagWarn,
  库存优化: styles.analysisTagBrand,
  全面分析: styles.analysisTagNeutral,
};

/**
 * 库存管理：库存总览（搜索/刷新）、库存预警、出入库记录，以及旧版「AI 库存分析」面板。
 * 共享 layout 提供侧栏与顶栏，本页只渲染业务内容。
 *
 * 口径说明（与旧版 InventoryPage.jsx 一致）：
 * - 库存按 `GET /api/InventoryTransaction?pageSize=200` 的流水按产品累加，仓库列固定显示「汇总」；
 * - 安全库存取产品主数据 `safetyStockLevel`，库存价值取 `costPrice`；
 * - 低库存判定为「库存数量 < 安全库存」，是前端基于产品字段的口径，前端没有任何服务端预警接口，
 *   因此界面把它标注为「按产品安全库存口径」，不宣称是服务端预警结论。
 *
 * 视觉：统一为《经营台账》页头—工具栏—紧凑表格—状态徽标的节奏，见 my-ai-erp/docs/delivery/java-react-refactor/ui-spec.md。
 * 状态值、提示文案、过滤口径与请求完全沿用上一条注释的既有实现。
 */
export default function InventoryPage() {
  const [rows, setRows] = useState<InventoryRow[]>([]);
  const [transactions, setTransactions] = useState<InventoryTransactionRow[]>([]);
  const [loading, setLoading] = useState(false);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [searchText, setSearchText] = useState('');
  const [aiAnalysis, setAiAnalysis] = useState('');
  const [aiLoading, setAiLoading] = useState(false);
  const abortRef = useRef<AbortController | null>(null);
  const aiAbortRef = useRef<AbortController | null>(null);
  const mountedRef = useRef(true);

  const load = useCallback(async () => {
    abortRef.current?.abort();
    const controller = new AbortController();
    abortRef.current = controller;
    setLoading(true);
    setLoadError(null);
    try {
      const snapshot = await fetchInventorySnapshot(controller.signal);
      if (!mountedRef.current || controller.signal.aborted) return;
      setRows(snapshot.rows);
      setTransactions(snapshot.transactions);
    } catch (error) {
      if (!mountedRef.current) return;
      if (error instanceof ApiError && error.aborted) return;
      const detail = toErrorMessage(error);
      setLoadError(detail);
      message.error('加载库存数据失败：' + detail);
    } finally {
      if (mountedRef.current && abortRef.current === controller) setLoading(false);
    }
  }, []);

  useEffect(() => {
    mountedRef.current = true;
    void load();
    return () => {
      mountedRef.current = false;
      abortRef.current?.abort();
      aiAbortRef.current?.abort();
    };
  }, [load]);

  const filteredRows = useMemo(() => filterInventoryRows(rows, searchText), [rows, searchText]);
  const alerts = useMemo(() => lowStockRows(rows), [rows]);

  const runAnalysis = useCallback(
    async (kind: InventoryAnalysisKind) => {
      if (aiLoading) return;
      aiAbortRef.current?.abort();
      const controller = new AbortController();
      aiAbortRef.current = controller;
      setAiLoading(true);
      setAiAnalysis('');
      try {
        const tenantId = readUser().tenantId;
        const analysis = await requestInventoryAnalysis(
          buildInventoryAnalysisInput(rows, typeof tenantId === 'string' ? tenantId : undefined),
          controller.signal,
        );
        if (controller.signal.aborted) return;
        setAiAnalysis(formatInventoryAnalysis(kind, analysis));
      } catch (error) {
        if (controller.signal.aborted) return;
        setAiAnalysis('请求失败: ' + toErrorMessage(error));
      } finally {
        if (aiAbortRef.current === controller) setAiLoading(false);
      }
    },
    [aiLoading, rows],
  );

  const overviewColumns: ColumnsType<InventoryRow> = [
    { title: '产品', dataIndex: 'product', key: 'product' },
    { title: '仓库', dataIndex: 'warehouse', key: 'warehouse' },
    {
      title: '库存数量',
      dataIndex: 'quantity',
      key: 'quantity',
      align: 'right',
      className: styles.numeric,
    },
    {
      title: '安全库存',
      dataIndex: 'safetyStock',
      key: 'safetyStock',
      align: 'right',
      className: styles.numeric,
    },
    {
      title: '库存价值 (¥)',
      dataIndex: 'value',
      key: 'value',
      align: 'right',
      className: styles.numeric,
      render: (value: number) => Number(value ?? 0).toLocaleString(),
    },
    {
      title: '状态',
      key: 'status',
      render: (_: unknown, row: InventoryRow) =>
        row.quantity < row.safetyStock ? (
          <Tag className={styles.badgeBad} color="red">
            低库存
          </Tag>
        ) : (
          <Tag className={styles.badgeGood} color="green">
            正常
          </Tag>
        ),
    },
  ];

  const alertColumns: ColumnsType<InventoryRow & { gap: number }> = [
    { title: '产品', dataIndex: 'product', key: 'product' },
    { title: '仓库', dataIndex: 'warehouse', key: 'warehouse' },
    {
      title: '当前库存',
      dataIndex: 'quantity',
      key: 'quantity',
      align: 'right',
      render: (value: number) => <span className={styles.alertQuantity}>{value}</span>,
    },
    { title: '安全库存', dataIndex: 'safetyStock', key: 'safetyStock', align: 'right', className: styles.numeric },
    {
      title: '缺口',
      key: 'gap',
      align: 'right',
      render: (_: unknown, row: InventoryRow & { gap: number }) => (
        <span className={styles.alertGap}>{row.gap}</span>
      ),
    },
  ];

  const transactionColumns: ColumnsType<InventoryTransactionRow> = [
    { title: '日期', dataIndex: 'date', key: 'date', className: styles.dateCell },
    { title: '产品', dataIndex: 'product', key: 'product' },
    {
      title: '类型',
      dataIndex: 'type',
      key: 'type',
      render: (value: string) => (
        <Tag className={value === '入库' ? styles.badgeGood : styles.badgeWarn} color={value === '入库' ? 'green' : 'orange'}>
          {value}
        </Tag>
      ),
    },
    { title: '数量', dataIndex: 'quantity', key: 'quantity', align: 'right', className: styles.numeric },
    { title: '仓库', dataIndex: 'warehouse', key: 'warehouse' },
  ];

  const loadFailed = loadError !== null;

  return (
    <div className={styles.root}>
      <header className={styles.pageHead}>
        <div className={styles.pageHeading}>
          <h1 className={styles.pageTitle}>库存管理</h1>
          <p className={styles.pageHint}>
            按产品安全库存口径查看汇总库存、低库存提示与出入库流水。
          </p>
        </div>
      </header>

      <section className={styles.analysisCard} aria-labelledby="inventory-analysis-title">
        <div className={styles.cardHead}>
          <h2 id="inventory-analysis-title" className={styles.cardTitle}>
            <ThunderboltOutlined className={styles.cardTitleIcon} aria-hidden="true" />
            AI 库存分析
          </h2>
          <Space wrap className={styles.analysisKinds}>
            {INVENTORY_ANALYSIS_KINDS.map((kind) => (
              <Tag
                key={kind}
                color={kind === '补货建议' ? 'orange' : kind === '库存优化' ? 'blue' : 'green'}
                className={`${styles.analysisTag} ${ANALYSIS_TAG_CLASS[kind]}`}
                role="button"
                tabIndex={0}
                onClick={() => void runAnalysis(kind)}
                onKeyDown={(event) => {
                  if (event.key === 'Enter' || event.key === ' ') {
                    event.preventDefault();
                    void runAnalysis(kind);
                  }
                }}
              >
                {kind}
              </Tag>
            ))}
          </Space>
        </div>
        <div className={styles.analysisBody}>
          {!aiAnalysis && !aiLoading && (
            <div className={styles.placeholder}>
              <RobotOutlined className={styles.placeholderIcon} aria-hidden="true" />
              <span>点击上方标签，让 AI 分析库存数据</span>
            </div>
          )}
          {aiLoading && !aiAnalysis && (
            <div className={styles.placeholder} role="status" aria-busy="true">
              <LoadingOutlined className={styles.analysisLoading} aria-hidden="true" />
              <span className={styles.placeholderHint}>AI 正在分析中...</span>
            </div>
          )}
          {aiAnalysis && <AnalysisMarkdown content={aiAnalysis} testId="inventory-analysis-markdown" />}
        </div>
        <div className={styles.analysisFoot}>
          <Button
            type="primary"
            icon={aiLoading ? <LoadingOutlined /> : <ThunderboltOutlined />}
            onClick={() => void runAnalysis('全面分析')}
            loading={aiLoading}
            disabled={aiLoading}
          >
            {aiLoading ? '分析中...' : 'AI 智能分析'}
          </Button>
        </div>
      </section>

      {loadFailed ? (
        <Alert
          type="error"
          showIcon
          role="alert"
          className={styles.alert}
          message="暂时无法加载库存数据，列表保留上次读取结果"
          description={loadError}
          action={
            <Button size="small" onClick={() => void load()}>
              重试读取
            </Button>
          }
        />
      ) : null}
      <Tabs
        className={styles.tabs}
        items={[
          {
            key: 'overview',
            label: '库存总览',
            children: (
              <>
                <div className={styles.toolbar}>
                  <Input
                    prefix={<SearchOutlined />}
                    placeholder="搜索产品/仓库"
                    aria-label="搜索产品/仓库"
                    value={searchText}
                    onChange={(event) => setSearchText(event.target.value)}
                    className={styles.search}
                    allowClear
                  />
                  <Button icon={<ReloadOutlined />} onClick={() => void load()} loading={loading}>
                    刷新
                  </Button>
                </div>
                <Table<InventoryRow>
                  className={styles.table}
                  rowKey="key"
                  columns={overviewColumns}
                  dataSource={filteredRows}
                  loading={loading}
                  pagination={{ pageSize: 10 }}
                  locale={{ emptyText: loadFailed ? '暂无数据（读取失败）' : '暂无库存数据' }}
                />
              </>
            ),
          },
          {
            key: 'alerts',
            label: '库存预警',
            children: (
              <>
                <Alert
                  type="info"
                  showIcon
                  className={styles.alert}
                  message="低库存口径：当前库存数量低于产品安全库存（safetyStockLevel）"
                  description="该阈值来自产品主数据的前端比较，属于提示口径；后端暂无独立预警接口，因此这里不宣称是服务端预警。"
                />
                <Table<InventoryRow & { gap: number }>
                  className={styles.table}
                  rowKey="key"
                  columns={alertColumns}
                  dataSource={alerts}
                  pagination={{ pageSize: 10 }}
                />
              </>
            ),
          },
          {
            key: 'transactions',
            label: '出入库记录',
            children: (
              <>
                <Table<InventoryTransactionRow>
                  className={styles.table}
                  rowKey="key"
                  columns={transactionColumns}
                  dataSource={transactions}
                  loading={loading}
                  pagination={{ pageSize: 10 }}
                  locale={{ emptyText: loadFailed ? '暂无数据（读取失败）' : '暂无出入库记录' }}
                />
              </>
            ),
          },
        ]}
      />
      {loading && rows.length === 0 && !loadFailed ? (
        <div className={styles.loadingHint} role="status" aria-busy="true">
          <Spin size="small" /> 正在读取库存数据…
        </div>
      ) : null}
    </div>
  );
}
