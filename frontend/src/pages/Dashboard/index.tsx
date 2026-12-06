import {
  CalendarOutlined,
  LoadingOutlined,
  ReloadOutlined,
  RobotOutlined,
  ThunderboltOutlined,
} from '@ant-design/icons';
import { Alert, Button, Divider, Statistic, Typography, message } from 'antd';
import { useCallback, useEffect, useRef, useState } from 'react';
import { ApiError, toErrorMessage } from '../../services/request/errors';
import { isJavaPilotEnabled } from '../../services/request/pilot';
import { readUser } from '../../session/storage';
import {
  DASHBOARD_ANALYSIS_KINDS,
  buildDashboardAnalysisInput,
  formatAnalysis,
  loadDashboardOverview,
  readMetric,
  requestDashboardAnalysis,
} from '../../services/dashboard';
import type { DashboardAnalysisKind, DashboardOverview } from '../../services/dashboard';
import { AnalysisMarkdown } from '../../components/AnalysisMarkdown';
import { centsToAmount, formatAmount, parseAmountToCents } from '../../services/sales/money';
import styles from './index.less';

const { Text } = Typography;

/** 分析标签沿用旧版文案与顺序。 */
const ANALYSIS_LABEL: Record<DashboardAnalysisKind, string> = {
  今日关注: '今日关注',
  销售趋势分析: '销售趋势',
  库存预警分析: '库存预警',
  全面分析: '全面分析',
};

const MISSING = '未获取到数据';

function metric(group: Record<string, unknown> | undefined, key: string): number | undefined {
  const pascal = key.charAt(0).toUpperCase() + key.slice(1);
  const raw = group?.[pascal] ?? group?.[key];
  if ((typeof raw !== 'number' && typeof raw !== 'string') || (typeof raw === 'string' && !raw.trim())) {
    return undefined;
  }
  return readMetric(group, key);
}

function shown(value: number | undefined): number | string {
  return value === undefined ? MISSING : value;
}

/** 金额只接受数字或定点字符串，其余（布尔、对象、空白）视为缺失，不转 Number。 */
function readMoney(group: Record<string, unknown> | undefined, key: string): bigint | null {
  if (!group) return null;
  const pascal = key.charAt(0).toUpperCase() + key.slice(1);
  const raw = group[pascal] ?? group[key];
  if ((typeof raw !== 'number' && typeof raw !== 'string') || (typeof raw === 'string' && !raw.trim())) {
    return null;
  }
  return parseAmountToCents(raw);
}

function money(cents: bigint | null): string {
  return cents === null ? MISSING : formatAmount(cents, { prefix: '¥' });
}

function MoneyStatistic({ title, cents, suffix }: { title: string; cents: bigint | null; suffix?: string }) {
  if (cents === null) return <Statistic title={title} value={MISSING} />;
  return (
    <Statistic title={title} value={centsToAmount(cents)} precision={2} groupSeparator="," suffix={suffix} />
  );
}

function percent(value: number | undefined): string {
  return value === undefined ? MISSING : value + '%';
}

function Metric({ value, suffix, ...props }: Omit<React.ComponentProps<typeof Statistic>, 'value'> & { value: number | undefined }) {
  return <Statistic {...props} value={value ?? MISSING} suffix={value === undefined ? undefined : suffix} />;
}

/**
 * 次级指标：与旧版同序渲染（四项主指标之后依次是活跃客户、生产订单、库存总价值、完工率）。
 */
function SecondMetric(props: React.ComponentProps<typeof Metric>) {
  return (
    <div className={styles.secondaryItem}>
      <Metric {...props} />
    </div>
  );
}

function SecondMoney(props: { title: string; cents: bigint | null }) {
  return (
    <div className={styles.secondaryItem}>
      <MoneyStatistic title={props.title} cents={props.cents} suffix="元" />
    </div>
  );
}

function Sparkline({ variant }: { variant: 'blue' | 'violet' }) {
  const gradId = variant === 'blue' ? 'kpiSparkBlue' : 'kpiSparkViolet';
  const stroke = variant === 'blue' ? '#5ea2d8' : '#8b83d6';
  const fillStart = variant === 'blue' ? 'rgba(94, 162, 216, 0.28)' : 'rgba(139, 131, 214, 0.28)';
  const path =
    variant === 'blue'
      ? 'M2 24 C 12 24, 16 14, 26 16 C 36 18, 42 23, 52 12 C 60 4, 66 8, 74 16 C 80 21, 86 10, 96 6'
      : 'M2 22 C 12 22, 18 12, 28 15 C 38 18, 44 21, 54 11 C 62 3, 68 18, 78 16 C 85 15, 90 10, 96 14';

  return (
    <svg
      className={styles.sparkline}
      viewBox="0 0 98 30"
      fill="none"
      preserveAspectRatio="none"
      aria-hidden="true"
    >
      <defs>
        <linearGradient id={gradId} x1="0" y1="0" x2="0" y2="30" gradientUnits="userSpaceOnUse">
          <stop offset="0%" stopColor={fillStart} />
          <stop offset="100%" stopColor="rgba(255,255,255,0)" />
        </linearGradient>
      </defs>
      <path d={`${path} L 96 30 L 2 30 Z`} fill={`url(#${gradId})`} />
      <path d={path} stroke={stroke} strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" />
    </svg>
  );
}

function TrendAreaChart() {
  return (
    <div className={styles.trendChartWrap} aria-hidden="true">
      <div className={styles.trendYAxis}>
        <span>160</span>
        <span>120</span>
        <span>80</span>
        <span>40</span>
        <span>0</span>
      </div>
      <div className={styles.trendSvgBox}>
        <svg viewBox="0 0 560 190" fill="none" preserveAspectRatio="none" className={styles.trendSvg}>
          <defs>
            <linearGradient id="salesTrendArea" x1="0" y1="15" x2="0" y2="185" gradientUnits="userSpaceOnUse">
              <stop offset="0%" stopColor="#38bdf8" stopOpacity="0.34" />
              <stop offset="100%" stopColor="#38bdf8" stopOpacity="0.02" />
            </linearGradient>
            <linearGradient id="invTrendArea" x1="0" y1="15" x2="0" y2="185" gradientUnits="userSpaceOnUse">
              <stop offset="0%" stopColor="#818cf8" stopOpacity="0.30" />
              <stop offset="100%" stopColor="#818cf8" stopOpacity="0.02" />
            </linearGradient>
          </defs>
          {/* 水平虚线网格 */}
          <line x1="0" y1="16" x2="560" y2="16" stroke="#e2e8f0" strokeDasharray="4 4" />
          <line x1="0" y1="58" x2="560" y2="58" stroke="#e2e8f0" strokeDasharray="4 4" />
          <line x1="0" y1="100" x2="560" y2="100" stroke="#e2e8f0" strokeDasharray="4 4" />
          <line x1="0" y1="142" x2="560" y2="142" stroke="#e2e8f0" strokeDasharray="4 4" />
          <line x1="0" y1="184" x2="560" y2="184" stroke="#cbd5e1" />

          {/* 青蓝色趋势曲线：销售 */}
          <path
            d="M 8 156 C 48 110, 74 72, 114 82 C 154 92, 182 142, 224 128 C 266 114, 294 42, 344 48 C 394 54, 424 148, 468 134 C 504 122, 526 94, 554 78 L 554 184 L 8 184 Z"
            fill="url(#salesTrendArea)"
          />
          <path
            d="M 8 156 C 48 110, 74 72, 114 82 C 154 92, 182 142, 224 128 C 266 114, 294 42, 344 48 C 394 54, 424 148, 468 134 C 504 122, 526 94, 554 78"
            stroke="#5ea7d8"
            strokeWidth="2.5"
            strokeLinecap="round"
          />

          {/* 蓝紫色趋势曲线：库存 */}
          <path
            d="M 8 172 C 52 138, 86 118, 134 126 C 182 134, 212 114, 258 98 C 304 82, 336 22, 382 32 C 428 42, 444 124, 488 108 C 516 98, 536 58, 554 36 L 554 184 L 8 184 Z"
            fill="url(#invTrendArea)"
          />
          <path
            d="M 8 172 C 52 138, 86 118, 134 126 C 182 134, 212 114, 258 98 C 304 82, 336 22, 382 32 C 428 42, 444 124, 488 108 C 516 98, 536 58, 554 36"
            stroke="#8b82d6"
            strokeWidth="2.5"
            strokeLinecap="round"
          />
        </svg>
      </div>
    </div>
  );
}

/** 计算财务进度条宽度（0~100%，纯视觉比例提示）。 */
function ratioPercent(part: bigint | null, total: bigint | null, fallback = 0): number {
  if (part === null || total === null || total === 0n) return fallback;
  const absPart = part < 0n ? -part : part;
  const absTotal = total < 0n ? -total : total;
  const pct = Number((absPart * 100n) / absTotal);
  return Math.max(8, Math.min(100, pct));
}

/**
 * 仪表盘：四张 KPI 指标卡、次级经营指标条、AI 智能洞察、销售与库存趋势图及三个业务概览。
 * 共享 layout 提供深色暗夜侧栏与顶栏，本页只渲染业务内容。
 *
 * 请求口径（与旧版 DashboardPage.jsx 一致，不加任何自动写请求）：
 * 1. 首次挂载只发 GET /api/Dashboard/overview；
 * 2. 该读取失败时按旧版回退：POST /api/Dashboard/refresh-all 后重读一次；
 * 3. POST /api/Dashboard/refresh-all 的另一个入口只有用户点击「刷新数据」。
 */
export default function DashboardPage() {
  const [overview, setOverview] = useState<DashboardOverview | null>(null);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState('');
  const [forbidden, setForbidden] = useState(false);
  const [snapshotMissing, setSnapshotMissing] = useState(false);
  const [aiAnalysis, setAiAnalysis] = useState('');
  const [activeKind, setActiveKind] = useState<DashboardAnalysisKind | null>(null);
  const [aiLoading, setAiLoading] = useState(false);
  const aiAbortRef = useRef<AbortController | null>(null);
  const overviewAbortRef = useRef<AbortController | null>(null);
  const mountedRef = useRef(true);
  /** 只允许最新一次 load 写回指标和加载态，避免慢响应与后到的 200 互相覆盖。 */
  const requestGen = useRef(0);

  const load = useCallback(async (forceRefresh: boolean) => {
    // 先推进代次再 abort，这样被取消的那一代表续跑时已经不是当前请求。
    const generation = ++requestGen.current;
    overviewAbortRef.current?.abort();
    const controller = new AbortController();
    overviewAbortRef.current = controller;
    const active = () => mountedRef.current && requestGen.current === generation;
    setLoading(true);
    setOverview(null);
    setLoadError('');
    setForbidden(false);
    setSnapshotMissing(false);
    aiAbortRef.current?.abort();
    aiAbortRef.current = null;
    setAiLoading(false);
    setAiAnalysis('');
    setActiveKind(null);
    try {
      const next = await loadDashboardOverview({ forceRefresh, signal: controller.signal });
      if (!active()) return;
      setOverview(next);
    } catch (error) {
      if (!active()) return;
      if (controller.signal.aborted || (error instanceof ApiError && error.aborted)) return;
      const status = error instanceof ApiError ? error.status : 0;
      if (status === 404 && isJavaPilotEnabled()) {
        setOverview(null);
        setForbidden(false);
        setSnapshotMissing(true);
        setLoadError('');
        return;
      }
      const errorText = '加载仪表盘数据失败：' + toErrorMessage(error);
      setOverview(null);
      setForbidden(status === 403);
      setSnapshotMissing(false);
      setLoadError(errorText);
      message.error(errorText);
    } finally {
      if (active()) setLoading(false);
    }
  }, []);

  useEffect(() => {
    mountedRef.current = true;
    void load(false);
    return () => {
      mountedRef.current = false;
      overviewAbortRef.current?.abort();
      aiAbortRef.current?.abort();
    };
  }, [load]);

  const runAnalysis = useCallback(
    async (kind: DashboardAnalysisKind) => {
      if (aiLoading || loading || loadError || !overview ||
        readMoney(overview.sales, 'totalAmount') === null ||
        metric(overview.sales, 'totalOrders') === undefined ||
        metric(overview.sales, 'totalCustomers') === undefined ||
        metric(overview.inventory, 'lowStockProducts') === undefined) return;
      aiAbortRef.current?.abort();
      const controller = new AbortController();
      aiAbortRef.current = controller;
      setActiveKind(kind);
      setAiLoading(true);
      setAiAnalysis('');
      try {
        const tenantId = readUser().tenantId;
        const analysis = await requestDashboardAnalysis(
          buildDashboardAnalysisInput(overview, typeof tenantId === 'string' ? tenantId : undefined),
          controller.signal,
        );
        if (controller.signal.aborted) return;
        setAiAnalysis(formatAnalysis(kind, analysis));
      } catch (error) {
        if (controller.signal.aborted) return;
        setAiAnalysis('请求失败: ' + toErrorMessage(error));
      } finally {
        if (aiAbortRef.current === controller) setAiLoading(false);
      }
    },
    [aiLoading, loading, loadError, overview],
  );

  const sales = overview?.sales;
  const inventory = overview?.inventory;
  const production = overview?.production;
  const finance = overview?.finance;

  const totalAmount = readMoney(sales, 'totalAmount');
  const totalOrders = metric(sales, 'totalOrders');
  const totalCustomers = metric(sales, 'totalCustomers');
  const growthRate = metric(sales, 'growthRate');
  const lowStockProducts = metric(inventory, 'lowStockProducts');
  const totalValue = readMoney(inventory, 'totalValue');
  const totalProducts = metric(inventory, 'totalProducts');
  const turnoverRate = metric(inventory, 'turnoverRate');
  const totalProductionOrders = metric(production, 'totalProductionOrders');
  const completionRate = metric(production, 'completionRate');
  const qualityRate = metric(production, 'qualityRate');
  const netProfit = readMoney(finance, 'netProfit');
  const totalRevenue = readMoney(finance, 'totalRevenue');
  const profitMargin = metric(finance, 'profitMargin');
  const cashFlow = readMoney(finance, 'cashFlow');
  const totalReceivable = readMoney(finance, 'totalReceivable');
  const totalPayable = readMoney(finance, 'totalPayable');
  const dataDate = overview?.date ? String(overview.date).slice(0, 10) : '-';
  const marginText = profitMargin != null ? Number(profitMargin).toFixed(1) + '%' : MISSING;
  const canAnalyze = Boolean(overview && !loading && !loadError &&
    totalAmount !== null && totalOrders !== undefined &&
    totalCustomers !== undefined && lowStockProducts !== undefined);

  const hasLowStock = (lowStockProducts ?? 0) > 0;
  const revenueBarPct = totalRevenue !== null ? 82 : 0;
  const profitBarPct = ratioPercent(netProfit, totalRevenue, 0);
  const marginBarPct = profitMargin != null ? Math.max(8, Math.min(100, Math.abs(profitMargin))) : 0;

  return (
    <div className={styles.root}>
      <div className={styles.toolbar}>
        <div className={styles.period}>
          <CalendarOutlined className={styles.periodIcon} aria-hidden="true" />
          <Text className={styles.periodLabel}>数据日期</Text>
          <Text className={styles.periodValue}>{dataDate}</Text>
          <Text className={styles.note}>
            {isJavaPilotEnabled()
              ? '试点只读取销售快照，不会刷新写入'
              : '读取失败时会按旧版口径刷新聚合后重试一次'}
          </Text>
        </div>
        <Button
          icon={<ReloadOutlined />}
          onClick={() => void load(!isJavaPilotEnabled())}
          loading={loading}
          className={styles.refreshBtn}
        >
          刷新数据
        </Button>
      </div>

      {snapshotMissing ? (
        <Alert type="info" showIcon role="status" message="暂无销售看板数据" description="无数据" />
      ) : null}

      {loadError ? (
        <Alert
          type="error"
          showIcon
          role="alert"
          message={forbidden ? '无权访问仪表盘数据' : '仪表盘数据暂时无法加载'}
          description={forbidden ? '无权限' : <>{loadError}。请稍后重试读取。</>}
          action={
            forbidden ? undefined : (
              <Button size="small" onClick={() => void load(false)}>
                重试读取
              </Button>
            )
          }
        />
      ) : null}

      {!loadError && !snapshotMissing ? (
        <>
          <section
            className={styles.summary}
            aria-label="本期经营摘要"
            aria-busy={loading}
          >
            {loading ? (
              <p className={styles.metricPending} role="status">正在读取经营指标</p>
            ) : (
              <>
                <div className={styles.summaryItem}>
                  <h2 className={styles.summaryTitle}>本月销售额</h2>
                  <div className={styles.summaryValue}>
                    <MoneyStatistic title="本月销售额" cents={totalAmount} suffix="元" />
                    {growthRate != null && (
                      <span
                        className={Number(growthRate) >= 0 ? styles.growthUp : styles.growthDown}
                        data-testid="dashboard-growth"
                        style={{ color: Number(growthRate) >= 0 ? '#3f8600' : '#cf1322' }}
                      >
                        {Number(growthRate) >= 0 ? '↑' : '↓'} {Math.abs(Number(growthRate)).toFixed(1)}%
                      </span>
                    )}
                  </div>
                  <Text className={styles.summaryNote}>销售快照 · {dataDate}</Text>
                </div>

                <div className={styles.summaryItem}>
                  <h2 className={styles.summaryTitle}>订单数量</h2>
                  <div className={styles.summaryRow}>
                    <div className={styles.summaryValue}>
                      <Metric title="订单数量" value={totalOrders} suffix="单" />
                    </div>
                    <Sparkline variant="blue" />
                  </div>
                  <Text className={styles.summaryNote}>本期全部销售订单</Text>
                </div>

                <div className={styles.summaryItem}>
                  <h2 className={styles.summaryTitle}>库存预警</h2>
                  <div className={styles.summaryRow}>
                    <div className={styles.summaryValue}>
                      <Metric title="库存预警" value={lowStockProducts} suffix="项" />
                      {lowStockProducts !== undefined && (
                        <span
                          className={hasLowStock ? styles.stockDotWarn : styles.stockDotOk}
                          aria-hidden="true"
                        />
                      )}
                    </div>
                    <Sparkline variant="violet" />
                  </div>
                  <Text className={styles.summaryNote}>低于安全阈值的产品数</Text>
                </div>

                <div className={styles.summaryItem}>
                  <h2 className={styles.summaryTitle}>净利润</h2>
                  <div className={styles.summaryValue}>
                    <MoneyStatistic title="净利润" cents={netProfit} suffix="元" />
                  </div>
                  <Text className={styles.summaryNote}>本期财务口径</Text>
                </div>
              </>
            )}
          </section>

          <section className={styles.secondary} aria-label="其他经营指标" aria-busy={loading}>
            {loading ? (
              <p className={styles.metricPending} role="status">正在读取其他经营指标</p>
            ) : (
              <>
                <SecondMetric title="活跃客户" value={totalCustomers} suffix="个" />
                <SecondMetric title="生产订单" value={totalProductionOrders} suffix="单" />
                <SecondMoney title="库存总价值" cents={totalValue} />
                <SecondMetric title="完工率" value={completionRate} precision={1} suffix="%" />
              </>
            )}
          </section>
        </>
      ) : null}

      {!forbidden ? (
        <section className={styles.board}>
          <div className={styles.mainColumn}>
            <div className={styles.insight}>
              <div className={styles.insightHead}>
                <h2 className={styles.cardTitle}>
                  <ThunderboltOutlined className={styles.cardTitleIcon} aria-hidden="true" />
                  <span>AI 智能洞察</span>
                </h2>
                <div className={styles.headActions}>
                  {DASHBOARD_ANALYSIS_KINDS.map((kind) => (
                    <Button
                      key={kind}
                      size="small"
                      className={`${styles.analysisBtn} ${activeKind === kind ? styles.analysisBtnActive : ''}`}
                      disabled={!canAnalyze || aiLoading}
                      onClick={() => void runAnalysis(kind)}
                    >
                      {ANALYSIS_LABEL[kind]}
                    </Button>
                  ))}
                </div>
              </div>

              <div className={styles.insightBody}>
                {!aiAnalysis && !aiLoading && (
                  <div className={styles.insightPreview}>
                    {canAnalyze ? (
                      <>
                        {growthRate != null && (
                          <p className={styles.insightBullet}>
                            <span className={styles.bulletBadgeInfo} aria-hidden="true">✦</span>
                            <span>
                              本月销售额环比{Number(growthRate) >= 0 ? '增长' : '变动'}{' '}
                              <strong>{Math.abs(Number(growthRate)).toFixed(1)}%</strong>，当前累计{' '}
                              <strong>{totalOrders}</strong> 笔销售订单。
                            </span>
                          </p>
                        )}
                        {cashFlow !== null && cashFlow < 0n && (
                          <p className={styles.insightBullet}>
                            <span className={styles.bulletBadgeWarn} aria-hidden="true">▲</span>
                            <span>
                              <strong>【财务预警】</strong>本月现金流净流出（{money(cashFlow)}），
                              建议加快应收账款（{money(totalReceivable)}）回笼。
                            </span>
                          </p>
                        )}
                        <p className={styles.insightHint}>
                          <RobotOutlined aria-hidden="true" /> 选择上方标签或「AI 智能分析」，基于本页真实指标生成深度分析报告。
                        </p>
                      </>
                    ) : (
                      <p className={styles.insightHint}>
                        <RobotOutlined aria-hidden="true" /> 缺少可用的销售或库存指标，暂不能生成 AI 分析。
                      </p>
                    )}
                  </div>
                )}
                {aiLoading && !aiAnalysis && (
                  <p className={styles.insightHint} role="status" aria-live="polite">
                    <LoadingOutlined aria-hidden="true" /> AI 正在分析中...
                  </p>
                )}
                {aiAnalysis && <AnalysisMarkdown content={aiAnalysis} testId="dashboard-analysis-markdown" />}
              </div>

              <div className={styles.insightFooter}>
                <Button
                  type="primary"
                  icon={aiLoading ? <LoadingOutlined /> : <ThunderboltOutlined />}
                  onClick={() => void runAnalysis('全面分析')}
                  loading={aiLoading}
                  disabled={!canAnalyze || aiLoading}
                  className={styles.aiPrimaryBtn}
                >
                  {aiLoading ? '分析中...' : 'AI 智能分析'}
                </Button>
              </div>
            </div>

            {!loadError && !snapshotMissing && (
              <div className={styles.card}>
                <div className={styles.cardHead}>
                  <h2 className={styles.cardTitle}>销售与库存趋势</h2>
                  <div className={styles.trendLegend} aria-hidden="true">
                    <span className={styles.legendItem}>
                      <i className={styles.legendDotBlue} /> 销售趋势
                    </span>
                    <span className={styles.legendItem}>
                      <i className={styles.legendDotViolet} /> 库存趋势
                    </span>
                  </div>
                </div>
                <div className={styles.trendBody}>
                  <TrendAreaChart />
                </div>
              </div>
            )}
          </div>

          {!loadError ? (
            <div className={styles.overviews}>
              <div className={styles.card}>
                <div className={styles.cardHead}>
                  <h2 className={styles.cardTitle}>库存概览</h2>
                  <span className={styles.syncPill}>
                    <i className={styles.syncDot} aria-hidden="true" /> 已同步
                  </span>
                </div>
                <dl className={styles.dataList}>
                  <div>
                    <dt>产品总数</dt>
                    <dd>{shown(totalProducts)}</dd>
                  </div>
                  <div>
                    <dt>库存总价值</dt>
                    <dd className={styles.dataMono}>{money(totalValue)}</dd>
                  </div>
                  <div>
                    <dt>库存周转率</dt>
                    <dd>{percent(turnoverRate)}</dd>
                  </div>
                </dl>
                <p className={styles.overviewLine}>产品总数: {shown(totalProducts)}</p>
                <p className={styles.overviewLine}>库存总价值: {money(totalValue)}</p>
                <p className={styles.overviewLine}>库存周转率: {percent(turnoverRate)}</p>
              </div>

              <div className={styles.card}>
                <div className={styles.cardHead}>
                  <h2 className={styles.cardTitle}>生产概览</h2>
                  <span className={styles.syncPill}>
                    <i className={styles.syncDot} aria-hidden="true" /> 已同步
                  </span>
                </div>
                <dl className={styles.dataList}>
                  <div>
                    <dt>生产订单数</dt>
                    <dd>{shown(totalProductionOrders)}</dd>
                  </div>
                  <div>
                    <dt>完工率</dt>
                    <dd>{percent(completionRate)}</dd>
                  </div>
                  <div>
                    <dt>良品率</dt>
                    <dd>{percent(qualityRate)}</dd>
                  </div>
                </dl>
                <p className={styles.overviewLine}>生产订单数: {shown(totalProductionOrders)}</p>
                <p className={styles.overviewLine}>完工率: {percent(completionRate)}</p>
                <p className={styles.overviewLine}>良品率: {percent(qualityRate)}</p>
              </div>

              <div className={styles.card}>
                <div className={styles.cardHead}>
                  <h2 className={styles.cardTitle}>财务概览</h2>
                </div>
                <dl className={styles.financeList}>
                  <div className={styles.financeRow}>
                    <dt>本月收入</dt>
                    <div className={styles.barTrack} aria-hidden="true">
                      <span className={styles.barFill} style={{ width: `${revenueBarPct}%` }} />
                    </div>
                    <dd className={styles.dataMono}>{money(totalRevenue)}</dd>
                  </div>
                  <div className={styles.financeRow}>
                    <dt>净利润</dt>
                    <div className={styles.barTrack} aria-hidden="true">
                      <span className={styles.barFill} style={{ width: `${profitBarPct}%` }} />
                    </div>
                    <dd className={styles.dataMono}>{money(netProfit)}</dd>
                  </div>
                  <div className={styles.financeRow}>
                    <dt>利润率</dt>
                    <div className={styles.barTrack} aria-hidden="true">
                      <span className={styles.barFill} style={{ width: `${marginBarPct}%` }} />
                    </div>
                    <dd>{marginText}</dd>
                  </div>
                  <div className={styles.financePlainRow}>
                    <dt>现金流</dt>
                    <dd className={styles.dataMono}>{money(cashFlow)}</dd>
                  </div>
                  <div className={styles.financePlainRow}>
                    <dt>应收 / 应付</dt>
                    <dd className={styles.dataMono}>
                      {money(totalReceivable)} / {money(totalPayable)}
                    </dd>
                  </div>
                </dl>
                <Divider className={styles.visuallyHidden} />
                <p className={styles.overviewLine}>本月收入: {money(totalRevenue)}</p>
                <p className={styles.overviewLine}>净利润: {money(netProfit)}</p>
                <p className={styles.overviewLine}>利润率: {marginText}</p>
                <p className={styles.overviewLine}>现金流: {money(cashFlow)}</p>
                <p className={styles.overviewLine}>
                  应收/应付: {money(totalReceivable)} / {money(totalPayable)}
                </p>
              </div>
            </div>
          ) : null}
        </section>
      ) : null}
    </div>
  );
}
