import {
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

/** 分析标签沿用旧版文案与顺序；视觉统一为线框按钮，不再按颜色区分语义。 */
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
 * 次级指标：与旧版同序渲染（四项主指标之后依次是活跃客户、生产订单、净利润、库存总价值、完工率），
 * 但脱离主摘要，收进摘要下方一条低对比小字横条，视觉上降为次级层次。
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

/**
 * 仪表盘：一条细线分隔的四项主指标摘要、次级真实指标、紧凑的 AI 洞察区与三个业务概览。
 * 共享 layout 提供侧栏与顶栏，本页只渲染业务内容。
 *
 * 视觉取自《经营台账》原型工作台：白底、冷灰分隔线、克制蓝，金额与数量用等宽数字。
 * 数字仍用 antd Statistic 渲染（只取标题与数值），保持既有可测口径与旧版展示精度。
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
    try {
      const next = await loadDashboardOverview({ forceRefresh, signal: controller.signal });
      // 响应已经 resolve 就不能再看 signal.aborted：cleanup 可能在成功之后才 abort，
      // 若这里提前 return，finally 又因代次或 mounted 对不上而不收起加载，页面会停在「正在读取」。
      if (!active()) return;
      setOverview(next);
    } catch (error) {
      if (!active()) return;
      if (controller.signal.aborted || (error instanceof ApiError && error.aborted)) return;
      const status = error instanceof ApiError ? error.status : 0;
      // 试点 404 是「没有快照」，不是可回补的读取失败：空态，不弹失败，也不引导重试写入。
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

  return (
    <div className={styles.root}>
      <div className={styles.toolbar}>
        <div className={styles.period}>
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
                className={styles.growth}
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
          <div className={styles.summaryValue}>
            <Metric title="订单数量" value={totalOrders} suffix="单" />
          </div>
          <Text className={styles.summaryNote}>本期全部销售订单</Text>
        </div>

        <div className={styles.summaryItem}>
          <h2 className={styles.summaryTitle}>库存预警</h2>
          <div className={styles.summaryValue}>
            <Metric title="库存预警" value={lowStockProducts} suffix="项" />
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
        <div className={styles.insight}>
          <div className={styles.cardHead}>
            <h2 className={styles.cardTitle}>
              <ThunderboltOutlined className={styles.cardTitleIcon} aria-hidden="true" />
              <span>AI 智能洞察</span>
            </h2>
            <div className={styles.headActions}>
              {DASHBOARD_ANALYSIS_KINDS.map((kind) => (
                <Button key={kind} size="small" className={styles.analysisBtn} disabled={!canAnalyze || aiLoading} onClick={() => void runAnalysis(kind)}>
                  {ANALYSIS_LABEL[kind]}
                </Button>
              ))}
            </div>
          </div>

          <div className={styles.insightBody}>
            {!aiAnalysis && !aiLoading && (
              <p className={styles.insightHint}>
                <RobotOutlined aria-hidden="true" /> {canAnalyze ? '选择上方标签或「AI 智能分析」，基于本页真实指标生成分析。' : '缺少可用的销售或库存指标，暂不能生成 AI 分析。'}
              </p>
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
            >
              {aiLoading ? '分析中...' : 'AI 智能分析'}
            </Button>
          </div>
        </div>

        {!loadError ? (
        <div className={styles.overviews}>
          <div className={styles.card}>
            <div className={styles.cardHead}>
              <h2 className={styles.cardTitle}>库存概览</h2>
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
            <dl className={styles.dataList}>
              <div>
                <dt>本月收入</dt>
                <dd className={styles.dataMono}>{money(totalRevenue)}</dd>
              </div>
              <div>
                <dt>净利润</dt>
                <dd className={styles.dataMono}>{money(netProfit)}</dd>
              </div>
              <div>
                <dt>利润率</dt>
                <dd>{marginText}</dd>
              </div>
              <div>
                <dt>现金流</dt>
                <dd className={styles.dataMono}>{money(cashFlow)}</dd>
              </div>
              <div>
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
