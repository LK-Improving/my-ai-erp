import {
  CheckOutlined,
  LoadingOutlined,
  PlayCircleOutlined,
  PlusOutlined,
  RobotOutlined,
  SearchOutlined,
  ThunderboltOutlined,
} from '@ant-design/icons';
import { useEffect, useMemo, useRef, useState } from 'react';
import type { ReactNode } from 'react';
import {
  Alert,
  Button,
  Card,
  Col,
  DatePicker,
  Divider,
  Form,
  Input,
  InputNumber,
  Modal,
  Popconfirm,
  Row,
  Select,
  Space,
  Statistic,
  Table,
  Tabs,
  Tag,
  Typography,
  message,
} from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { ApiError, toErrorMessage } from '../../services/request/errors';
import { readUser } from '../../session/storage';
import {
  createSalesOrder,
  fetchSalesAnalysis,
  fetchSalesOrderFulfillment,
  fetchSalesOverview,
  runSalesOrderAction,
} from '../../services/sales';
import type {
  SalesCustomer,
  SalesOrder,
  SalesOrderAction,
  SalesOrderFulfillment,
  SalesProduct,
} from '../../services/sales';
import {
  buildSalesAnalysisInput,
  computeSalesTotals,
  customerSelectOptions,
  filterSalesOrders,
  formatDate,
  formatMoney,
  productSelectOptions,
  salesStatusColor,
  salesStatusText,
  salesTotalDecimal,
  salesTotalTitle,
  visibleSalesActions,
} from './logic';
import styles from './index.less';

const { Text } = Typography;

type SalesFormValues = {
  customerId: string;
  deliveryDate?: { toISOString: () => string } | null;
  notes?: string;
  submitForApproval?: boolean;
  items?: Array<{
    productId?: string;
    quantity?: number;
    unitPrice?: number;
    discount?: number;
    notes?: string;
  }>;
};

/** 状态颜色仍按旧版语义映射，视觉统一为台账浅底细线徽标。 */
const SALES_GOOD_STATUS = new Set(['Approved', 'Processing', 'Shipped', 'Delivered', 'Completed']);

function salesStatusClass(status: string): string {
  if (status === 'PendingApproval') return styles.badgeWarn;
  if (status === 'Rejected' || status === 'Cancelled') return styles.badgeBad;
  if (SALES_GOOD_STATUS.has(status)) return styles.badgeGood;
  return styles.badgeNeutral;
}

const ACTION_LABEL: Record<SalesOrderAction, string> = {
  submit: '提交审批',
  approve: '审批通过',
  cancel: '取消订单',
  'confirm-fulfillment': '启动履约',
};

function FulfillmentPanel(props: {
  detail?: SalesOrderFulfillment;
  error?: string;
  notice?: 'forbidden' | 'missing';
}) {
  let body: ReactNode = null;
  if (props.notice === 'forbidden') body = <Typography.Text type="danger">无权限</Typography.Text>;
  else if (props.notice === 'missing') body = <Typography.Text>无数据</Typography.Text>;
  else if (props.error) body = <Typography.Text type="danger">履约详情加载失败：{props.error}</Typography.Text>;
  else if (props.detail) {
    body = (
      <>
        <Typography.Text strong>
          履约进度：{props.detail.fulfillmentStage ?? '-'}
          {props.detail.isCompleted ? '（已完成）' : ''}
        </Typography.Text>
        <Table
          size="small"
          rowKey={(step) => String(step.stepName) + String(step.completedAt)}
          pagination={false}
          dataSource={props.detail.steps}
          columns={[
            { title: '步骤', dataIndex: 'stepName' },
            { title: '状态', dataIndex: 'status' },
            { title: '完成时间', dataIndex: 'completedAt', render: (value) => formatDate(value) },
            { title: '备注', dataIndex: 'remark' },
          ]}
        />
      </>
    );
  }
  return (
    <section className={styles.fulfillment} aria-label="履约进度" data-testid="sales-fulfillment">
      {body}
    </section>
  );
}

/**
 * 销售管理页：列表/筛选、订单明细展开、客户与产品目录、创建/提交/审批/履约，以及旧版 AI 分析。
 * 布局与顶栏由共享 layout 提供，本页只渲染业务内容，不改共享布局与传输。
 */
export default function SalesPage() {
  const [form] = Form.useForm<SalesFormValues>();
  const [orders, setOrders] = useState<SalesOrder[]>([]);
  const [customers, setCustomers] = useState<SalesCustomer[]>([]);
  const [products, setProducts] = useState<SalesProduct[]>([]);
  const [loading, setLoading] = useState(false);
  const [saving, setSaving] = useState(false);
  const [actionKey, setActionKey] = useState<string | null>(null);
  const [modalOpen, setModalOpen] = useState(false);
  const [searchText, setSearchText] = useState('');
  const [aiAnalysis, setAiAnalysis] = useState('');
  const [aiLoading, setAiLoading] = useState(false);
  const [fulfillments, setFulfillments] = useState<Record<string, SalesOrderFulfillment>>({});
  const [fulfillmentErrors, setFulfillmentErrors] = useState<Record<string, string>>({});
  const [fulfillmentNotice, setFulfillmentNotice] = useState<Record<string, 'forbidden' | 'missing'>>({});
  const [loadNotice, setLoadNotice] = useState<'forbidden' | 'missing' | ''>('');
  /** 403/401 已是终态：再展开同一行不再发请求。 */
  const terminalFulfillment = useRef<Set<string>>(new Set());
  const requestedFulfillment = useRef<Set<string>>(new Set());
  const fulfillmentVersion = useRef<Record<string, number>>({});
  const abortRef = useRef<AbortController | null>(null);
  const loadedOnce = useRef(false);

  const totals = useMemo(() => computeSalesTotals(orders), [orders]);
  const totalDecimal = salesTotalDecimal(totals.totalAmount);
  const filteredOrders = useMemo(
    () => filterSalesOrders(orders, searchText),
    [orders, searchText],
  );

  async function loadOrders() {
    setLoading(true);
    try {
      const overview = await fetchSalesOverview();
      setOrders(overview.orders);
      setCustomers(overview.customers);
      setProducts(overview.products);
      setLoadNotice('');
    } catch (error) {
      const status = error instanceof ApiError ? error.status : 0;
      setLoadNotice(status === 403 ? 'forbidden' : status === 404 ? 'missing' : '');
      message.error('加载销售数据失败: ' + toErrorMessage(error));
    } finally {
      loadedOnce.current = true;
      setLoading(false);
    }
  }

  /**
   * 展开行按需读取履约详情：只在展开时请求一次，失败记在本行，不阻断列表。
   * 已成功的行不重复请求；取消成功后强制刷新，并忽略较早请求的响应。
   */
  async function loadFulfillment(orderId: string, expanded: boolean, refresh = false) {
    if (!expanded || (!refresh && fulfillments[orderId]) || terminalFulfillment.current.has(orderId)) return;
    requestedFulfillment.current.add(orderId);
    const version = (fulfillmentVersion.current[orderId] ?? 0) + 1;
    fulfillmentVersion.current[orderId] = version;
    if (refresh) {
      setFulfillments((current) => {
        const next = { ...current };
        delete next[orderId];
        return next;
      });
      setFulfillmentNotice((current) => {
        const next = { ...current };
        delete next[orderId];
        return next;
      });
      setFulfillmentErrors((current) => ({ ...current, [orderId]: '' }));
    }
    if (fulfillmentErrors[orderId] === undefined) {
      setFulfillmentErrors((current) => ({ ...current, [orderId]: '' }));
    }
    try {
      const detail = await fetchSalesOrderFulfillment(orderId);
      if (fulfillmentVersion.current[orderId] !== version) return;
      setFulfillments((current) => ({ ...current, [orderId]: detail }));
      setFulfillmentErrors((current) => ({ ...current, [orderId]: '' }));
      setFulfillmentNotice((current) => {
        if (!(orderId in current)) return current;
        const next = { ...current };
        delete next[orderId];
        return next;
      });
    } catch (error) {
      if (fulfillmentVersion.current[orderId] !== version) return;
      const status = error instanceof ApiError ? error.status : 0;
      if (status === 403 || status === 401) terminalFulfillment.current.add(orderId);
      setFulfillments((current) => {
        const next = { ...current };
        delete next[orderId];
        return next;
      });
      if (status === 403 || status === 404) {
        setFulfillmentNotice((current) => ({
          ...current,
          [orderId]: status === 403 ? 'forbidden' : 'missing',
        }));
        setFulfillmentErrors((current) => ({ ...current, [orderId]: '' }));
        return;
      }
      setFulfillmentErrors((current) => ({ ...current, [orderId]: toErrorMessage(error) }));
    }
  }

  useEffect(() => {
    if (loadedOnce.current) return;
    void loadOrders();
    // 只在首次进入加载，与旧版 useEffect(fetchData, []) 等价。
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  async function handleCreate(values: SalesFormValues) {
    const user = readUser();
    setSaving(true);
    try {
      await createSalesOrder(
        {
          customerId: values.customerId,
          deliveryDate: values.deliveryDate ? values.deliveryDate.toISOString() : undefined,
          salesPerson: String(user.displayName || user.username || ''),
          notes: values.notes,
          submitForApproval: values.submitForApproval ?? false,
          items: values.items ?? [],
        },
        products,
      );
      message.success('销售订单已创建');
      setModalOpen(false);
      form.resetFields();
      await loadOrders();
    } catch (error) {
      message.error('创建失败: ' + toErrorMessage(error));
    } finally {
      setSaving(false);
    }
  }

  async function handleAction(order: SalesOrder, action: SalesOrderAction) {
    const key = order.id + ':' + action;
    setActionKey(key);
    try {
      await runSalesOrderAction(order.id, action);
      if (action === 'cancel' && requestedFulfillment.current.has(order.id)) {
        void loadFulfillment(order.id, true, true);
      }
      message.success(ACTION_LABEL[action] + '成功');
      await loadOrders();
    } catch (error) {
      message.error(ACTION_LABEL[action] + '失败: ' + toErrorMessage(error));
    } finally {
      setActionKey(null);
    }
  }

  async function handleAnalysis() {
    if (aiLoading) return;
    setAiLoading(true);
    setAiAnalysis('');
    const controller = new AbortController();
    abortRef.current = controller;
    try {
      const analysis = await fetchSalesAnalysis(
        buildSalesAnalysisInput(orders, totals, readUser().tenantId as string | undefined),
        controller.signal,
      );
      setAiAnalysis(analysis);
    } catch (error) {
      setAiAnalysis('请求失败: ' + toErrorMessage(error));
    } finally {
      setAiLoading(false);
    }
  }

  const orderColumns: ColumnsType<SalesOrder> = [
    {
      title: '订单号',
      dataIndex: 'orderNumber',
      key: 'orderNumber',
      width: 170,
      render: (value: string) => <span className={styles.orderNo}>{value || '-'}</span>,
    },
    { title: '客户', dataIndex: 'customerName', key: 'customerName', render: (value: string) => value || '-' },
    {
      title: '金额',
      dataIndex: 'netAmount',
      key: 'netAmount',
      align: 'right',
      className: styles.amount,
      render: formatMoney,
    },
    {
      title: '毛利',
      dataIndex: 'grossMargin',
      key: 'grossMargin',
      align: 'right',
      className: styles.amount,
      render: formatMoney,
    },
    {
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      render: (status: string) => (
        <Tag className={salesStatusClass(status)} color={salesStatusColor[status] || 'default'}>
          <span data-status-tone={salesStatusClass(status)}>{salesStatusText[status] || status}</span>
        </Tag>
      ),
    },
    { title: '日期', dataIndex: 'orderDate', key: 'orderDate', className: styles.dateCell, render: formatDate },
    {
      title: '操作',
      key: 'action',
      width: 260,
      render: (_: unknown, order: SalesOrder) => {
        const visible = visibleSalesActions(order.status);
        return (
          <Space size="small" wrap>
            {visible.submit && (
              <Button
                size="small"
                icon={<CheckOutlined />}
                loading={actionKey === order.id + ':submit'}
                onClick={() => void handleAction(order, 'submit')}
              >
                提交
              </Button>
            )}
            {visible.approve && (
              <Button
                size="small"
                type="primary"
                icon={<CheckOutlined />}
                loading={actionKey === order.id + ':approve'}
                onClick={() => void handleAction(order, 'approve')}
              >
                审批
              </Button>
            )}
            {readUser().role?.toLowerCase() === 'admin' &&
              ['Draft', 'PendingApproval', 'Approved'].includes(String(order.status)) && (
                <Popconfirm
                  title="确认取消销售订单？"
                  description="取消后订单将无法继续处理。缺货时生成或复用的生产草稿不会自动取消，请人工核对。"
                  okText="确认取消"
                  cancelText="返回"
                  onConfirm={() => handleAction(order, 'cancel')}
                >
                  <Button size="small" danger loading={actionKey === order.id + ':cancel'}>
                    取消订单
                  </Button>
                </Popconfirm>
              )}
            {visible.fulfill && (
              <Button
                size="small"
                icon={<PlayCircleOutlined />}
                loading={actionKey === order.id + ':confirm-fulfillment'}
                onClick={() => void handleAction(order, 'confirm-fulfillment')}
              >
                履约
              </Button>
            )}
          </Space>
        );
      },
    },
  ];

  const customerColumns: ColumnsType<SalesCustomer> = [
    { title: '客户编码', dataIndex: 'customerCode', key: 'customerCode' },
    { title: '客户名称', dataIndex: 'customerName', key: 'customerName' },
    { title: '联系人', dataIndex: 'contactPerson', key: 'contactPerson', render: (v: string) => v || '-' },
    { title: '电话', dataIndex: 'contactPhone', key: 'contactPhone', render: (v: string) => v || '-' },
    {
      title: '等级',
      dataIndex: 'level',
      key: 'level',
      render: (v: string) => <Tag className={styles.badgeNeutral}>{v}</Tag>,
    },
    {
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      render: (v: string) => (
        <Tag className={v === 'Active' ? styles.badgeGood : styles.badgeNeutral}>{v}</Tag>
      ),
    },
  ];

  const productColumns: ColumnsType<SalesProduct> = [
    { title: '产品编码', dataIndex: 'productCode', key: 'productCode' },
    { title: '产品名称', dataIndex: 'productName', key: 'productName' },
    { title: '分类', dataIndex: 'category', key: 'category', render: (v: string) => v || '-' },
    { title: '单位', dataIndex: 'unit', key: 'unit', render: (v: string) => v || '-' },
    {
      title: '标准价',
      dataIndex: 'standardPrice',
      key: 'standardPrice',
      align: 'right',
      className: styles.amount,
      render: formatMoney,
    },
  ];

  const itemColumns: ColumnsType<NonNullable<SalesOrder['items']>[number]> = [
    { title: '产品', dataIndex: 'productName', key: 'productName' },
    { title: '数量', dataIndex: 'quantity', key: 'quantity', align: 'right', className: styles.amount },
    { title: '单价', dataIndex: 'unitPrice', key: 'unitPrice', align: 'right', className: styles.amount, render: formatMoney },
    { title: '金额', dataIndex: 'lineTotal', key: 'lineTotal', align: 'right', className: styles.amount, render: formatMoney },
  ];

  const analysisPlaceholder: ReactNode = (
    <div className={styles.analysisPlaceholder}>
      <RobotOutlined className={styles.placeholderIcon} />
      <div>点击上方标签，让 AI 基于真实销售订单进行分析</div>
    </div>
  );

  return (
    <div className={styles.root}>
      {loadNotice === 'forbidden' ? (
        <Alert type="error" showIcon role="alert" message="无权限" />
      ) : loadNotice === 'missing' ? (
        <Alert type="info" showIcon role="status" message="无数据" />
      ) : null}
      <section className={styles.statsRow} aria-label="销售摘要">
        <div className={styles.summaryItem}>
          <h2 className={styles.summaryTitle}>销售额</h2>
          <div
            className={`${styles.summaryValue} ${styles.summaryMoney}`}
            title={salesTotalTitle(totals.totalAmount)}
            data-sales-total={totalDecimal}
          >
            <Statistic title="销售额" value={totalDecimal} precision={2} prefix="¥" />
          </div>
        </div>
        <div className={styles.summaryItem}>
          <h2 className={styles.summaryTitle}>订单数</h2>
          <div className={styles.summaryValue}>
            <Statistic title="订单数" value={orders.length} />
          </div>
        </div>
        <div className={styles.summaryItem}>
          <h2 className={styles.summaryTitle}>待审批</h2>
          <div className={styles.summaryValue}>
            <Statistic title="待审批" value={totals.pending} />
          </div>
        </div>
        <div className={styles.summaryItem}>
          <h2 className={styles.summaryTitle}>已审批</h2>
          <div className={styles.summaryValue}>
            <Statistic title="已审批" value={totals.approved} />
          </div>
        </div>
      </section>

      <Card
        className={styles.analysisCard}
        title={
          <Space>
            <ThunderboltOutlined className={styles.analysisIcon} />
            <span>AI 销售分析</span>
          </Space>
        }
        extra={
          <Space wrap className={styles.analysisKinds}>
            <Tag className={styles.analysisTag} onClick={() => void handleAnalysis()}>
              销售趋势
            </Tag>
            <Tag className={styles.analysisTag} onClick={() => void handleAnalysis()}>
              客户分析
            </Tag>
            <Tag className={styles.analysisTag} onClick={() => void handleAnalysis()}>
              全面分析
            </Tag>
          </Space>
        }
      >
        {!aiAnalysis && !aiLoading && analysisPlaceholder}
        {aiLoading && !aiAnalysis && (
          <div className={styles.analysisLoading}>
            <LoadingOutlined className={styles.analysisIcon} />
            <div>AI 正在分析...</div>
          </div>
        )}
        {aiAnalysis && <Text className={styles.analysisBody}>{aiAnalysis}</Text>}
        <Divider className={styles.analysisDivider} />
        <Button
          type="primary"
          icon={aiLoading ? <LoadingOutlined /> : <ThunderboltOutlined />}
          onClick={() => void handleAnalysis()}
          loading={aiLoading}
        >
          AI 智能分析
        </Button>
      </Card>

      <Tabs
        className={styles.tabs}
        items={[
          {
            key: 'orders',
            label: '销售订单',
            children: (
              <>
                <Space className={styles.toolbar} wrap>
                  <Input
                    prefix={<SearchOutlined />}
                    placeholder="搜索订单号/客户"
                    value={searchText}
                    onChange={(event) => setSearchText(event.target.value)}
                    className={styles.search}
                    allowClear
                  />
                  <Button onClick={() => void loadOrders()}>刷新</Button>
                  <Button type="primary" icon={<PlusOutlined />} onClick={() => setModalOpen(true)}>
                    新建订单
                  </Button>
                </Space>
                <Table
                  className={styles.table}
                  rowKey="id"
                  columns={orderColumns}
                  dataSource={filteredOrders}
                  loading={loading}
                  pagination={{ pageSize: 10 }}
                  expandable={{
                    onExpand: (expanded, record: SalesOrder) => {
                      void loadFulfillment(record.id, expanded);
                    },
                    expandedRowRender: (record: SalesOrder) => (
                      <>
                        <Table
                          className={styles.table}
                          rowKey="productId"
                          size="small"
                          pagination={false}
                          columns={itemColumns}
                          dataSource={record.items || []}
                        />
                        <FulfillmentPanel
                          detail={fulfillments[record.id]}
                          error={fulfillmentErrors[record.id]}
                          notice={fulfillmentNotice[record.id]}
                        />
                      </>
                    ),
                  }}
                />
              </>
            ),
          },
          {
            key: 'customers',
            label: '客户管理',
            children: (
              <Table
                className={styles.table}
                rowKey="id"
                columns={customerColumns}
                dataSource={customers}
                loading={loading}
                pagination={{ pageSize: 10 }}
              />
            ),
          },
          {
            key: 'products',
            label: '产品目录',
            children: (
              <Table
                className={styles.table}
                rowKey="id"
                columns={productColumns}
                dataSource={products}
                loading={loading}
                pagination={{ pageSize: 10 }}
              />
            ),
          },
        ]}
      />

      <Modal
        title="新建销售订单"
        open={modalOpen}
        onCancel={() => setModalOpen(false)}
        onOk={() => form.submit()}
        confirmLoading={saving}
        width={760}
        destroyOnHidden
      >
        <Form
          form={form}
          layout="vertical"
          onFinish={(values) => void handleCreate(values as SalesFormValues)}
          initialValues={{ submitForApproval: true, items: [{}] }}
        >
          <Row gutter={16}>
            <Col span={12}>
              <Form.Item name="customerId" label="客户" rules={[{ required: true, message: '请选择客户' }]}>
                <Select showSearch optionFilterProp="label" options={customerSelectOptions(customers)} />
              </Form.Item>
            </Col>
            <Col span={12}>
              <Form.Item name="deliveryDate" label="交付日期">
                <DatePicker className={styles.fullWidth} />
              </Form.Item>
            </Col>
          </Row>
          <Form.List name="items">
            {(fields, { add, remove }) => (
              <>
                {fields.map(({ key, name, ...field }) => (
                  <Row gutter={12} key={key} align="middle">
                    <Col span={10}>
                      <Form.Item {...field} name={[name, 'productId']} label="产品" rules={[{ required: true, message: '请选择产品' }]}>
                        <Select
                          showSearch
                          optionFilterProp="label"
                          options={productSelectOptions(products)}
                          onChange={(value: string) => {
                            const product = products.find((candidate) => candidate.id === value);
                            const items = form.getFieldValue('items') || [];
                            items[name] = { ...items[name], productId: value, unitPrice: product?.standardPrice || 0 };
                            form.setFieldsValue({ items });
                          }}
                        />
                      </Form.Item>
                    </Col>
                    <Col span={4}>
                      <Form.Item {...field} name={[name, 'quantity']} label="数量" rules={[{ required: true, message: '数量' }]}>
                        <InputNumber min={1} precision={0} className={styles.fullWidth} />
                      </Form.Item>
                    </Col>
                    <Col span={5}>
                      <Form.Item {...field} name={[name, 'unitPrice']} label="单价">
                        <InputNumber min={0} precision={2} className={styles.fullWidth} />
                      </Form.Item>
                    </Col>
                    <Col span={3}>
                      <Form.Item {...field} name={[name, 'discount']} label="折扣">
                        <InputNumber min={0} precision={2} className={styles.fullWidth} />
                      </Form.Item>
                    </Col>
                    <Col span={2}>
                      <Button danger disabled={fields.length === 1} onClick={() => remove(name)}>
                        删
                      </Button>
                    </Col>
                  </Row>
                ))}
                <Button type="dashed" block onClick={() => add({ quantity: 1, discount: 0 })}>
                  添加明细
                </Button>
              </>
            )}
          </Form.List>
          <Form.Item name="notes" label="备注">
            <Input.TextArea rows={3} />
          </Form.Item>
          <Form.Item name="submitForApproval" label="创建方式">
            <Select
              options={[
                { value: true, label: '创建后提交审批' },
                { value: false, label: '仅保存草稿' },
              ]}
            />
          </Form.Item>
        </Form>
      </Modal>
    </div>
  );
}
