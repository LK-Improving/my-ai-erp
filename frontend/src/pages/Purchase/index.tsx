import {
  CheckOutlined,
  LoadingOutlined,
  PlusOutlined,
  RobotOutlined,
  SearchOutlined,
  ThunderboltOutlined,
} from '@ant-design/icons';
import { useEffect, useMemo, useRef, useState } from 'react';
import {
  Alert,
  Button,
  Card,
  DatePicker,
  Divider,
  Form,
  Input,
  InputNumber,
  Modal,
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
  createPurchaseOrder,
  fetchPurchaseAnalysis,
  fetchPurchaseOverview,
  runPurchaseOrderAction,
} from '../../services/purchase';
import type {
  PurchaseOrder,
  PurchaseOrderAction,
  PurchaseProduct,
  PurchaseSupplier,
} from '../../services/purchase';
import {
  buildPurchaseAnalysisInput,
  computePurchaseTotals,
  filterPurchaseOrders,
  formatDate,
  isDraftStatus,
  isPendingStatus,
  productSelectOptions,
  purchaseAnalysisPrefix,
  purchaseStatusColor,
  purchaseStatusText,
  supplierNameOf,
  supplierSelectOptions,
} from './logic';
import styles from './index.less';

const { Text } = Typography;

type PurchaseFormValues = {
  supplierId: string;
  expectedDeliveryDate?: { toISOString: () => string } | null;
  notes?: string;
  submitForApproval?: boolean;
  items?: Array<{
    productId?: string;
    quantity?: number;
    unitPrice?: number;
  }>;
};

/** 状态颜色仍按旧版语义映射，视觉统一为台账浅底细线徽标。 */
const PURCHASE_GOOD_STATUS = new Set([
  'Approved', '2', 'PartiallyReceived', '3', 'FullyReceived', '4', 'Closed', '5',
]);

function purchaseStatusClass(status: string | number): string {
  const key = String(status);
  if (key === 'PendingApproval' || key === '1') return styles.badgeWarn;
  if (key === 'Cancelled' || key === '6') return styles.badgeBad;
  if (PURCHASE_GOOD_STATUS.has(key)) return styles.badgeGood;
  return styles.badgeNeutral;
}

const ACTION_LABEL: Record<PurchaseOrderAction, string> = {
  submit: '提交审批',
  approve: '审批通过',
};

/**
 * 采购管理页：采购单列表/筛选、供应商与明细、创建草稿与提交、旧版 AI 分析。
 * 创建响应缺少订单标识时给出明确提示，不重发创建请求、不发提交请求。
 */
export default function PurchasePage() {
  const [form] = Form.useForm<PurchaseFormValues>();
  const [orders, setOrders] = useState<PurchaseOrder[]>([]);
  const [suppliers, setSuppliers] = useState<PurchaseSupplier[]>([]);
  const [products, setProducts] = useState<PurchaseProduct[]>([]);
  const [loading, setLoading] = useState(false);
  const [saving, setSaving] = useState(false);
  const [actionKey, setActionKey] = useState<string | null>(null);
  const [modalOpen, setModalOpen] = useState(false);
  const [searchText, setSearchText] = useState('');
  const [aiAnalysis, setAiAnalysis] = useState('');
  const [aiLoading, setAiLoading] = useState(false);
  const [createNotice, setCreateNotice] = useState<{ title: string; description: string } | null>(null);
  const [createSettled, setCreateSettled] = useState(false);
  const createAttempt = useRef<'idle' | 'creating' | 'settled'>('idle');
  const abortRef = useRef<AbortController | null>(null);
  const loadedOnce = useRef(false);

  const totals = useMemo(() => computePurchaseTotals(orders, suppliers), [orders, suppliers]);
  const filteredOrders = useMemo(
    () => filterPurchaseOrders(orders, searchText),
    [orders, searchText],
  );

  async function loadOrders() {
    setLoading(true);
    try {
      const overview = await fetchPurchaseOverview();
      setOrders(overview.orders);
      setSuppliers(overview.suppliers);
      setProducts(overview.products);
    } catch (error) {
      message.error('加载采购数据失败: ' + toErrorMessage(error));
    } finally {
      loadedOnce.current = true;
      setLoading(false);
    }
  }

  useEffect(() => {
    if (loadedOnce.current) return;
    void loadOrders();
    // 只在首次进入加载，与旧版 useEffect(fetchData, []) 等价。
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  async function handleCreate(values: PurchaseFormValues) {
    // 同一次创建尝试只发一次：in-flight 中重复触发直接忽略，
    // 已经拿到创建结果（缺 id 或提交失败）也不允许再从原弹窗重新发创建。
    if (createAttempt.current === 'creating') return;
    if (createAttempt.current === 'settled') {
      message.info('本次创建已完成，请先在采购订单列表中核对，再从列表提交或新建订单。');
      return;
    }

    createAttempt.current = 'creating';
    setSaving(true);
    setCreateNotice(null);
    try {
      const outcome = await createPurchaseOrder(
        {
          supplierId: values.supplierId,
          expectedDeliveryDate: values.expectedDeliveryDate
            ? values.expectedDeliveryDate.toISOString()
            : undefined,
          remark: values.notes,
          submitForApproval: values.submitForApproval ?? false,
          items: values.items ?? [],
        },
        products,
      );

      // 走到这里说明创建请求本身已成功，后续任何提示都不能说"创建失败"。
      createAttempt.current = 'settled';
      setCreateSettled(true);

      if (!outcome.hasId) {
        // 创建已发生但响应没有订单标识：不重发创建、不发提交。
        const notice =
          '采购订单已创建，但服务端响应未返回订单编号，无法自动提交审批。' +
          '请先在采购订单列表中核对本次单据；如确认未生成，请重新创建。' +
          '系统不会自动重试创建或提交请求。';
        setCreateNotice({ title: '订单编号未返回', description: notice });
        message.warning(notice);
        await loadOrders();
        return;
      }

      if (outcome.submitError) {
        // 创建成功、提交失败：订单已存在，只在列表继续，不重发创建。
        const notice =
          '采购订单已创建，但提交审批失败：' +
          toErrorMessage(outcome.submitError) +
          '。订单不会重复创建；请在采购订单列表中找到该单据后重新提交。';
        setCreateNotice({ title: '提交审批失败', description: notice });
        message.error('提交审批失败: ' + toErrorMessage(outcome.submitError));
        await loadOrders();
        return;
      }

      message.success(outcome.submitted ? '采购订单已创建并提交审批' : '采购订单已创建');
      setModalOpen(false);
      form.resetFields();
      await loadOrders();
    } catch (error) {
      if (error instanceof ApiError && [400, 401, 403, 422].includes(error.status)) {
        createAttempt.current = 'idle';
        message.error('创建失败: ' + toErrorMessage(error));
        setModalOpen(false);
        form.resetFields();
      } else {
        createAttempt.current = 'settled';
        setCreateSettled(true);
        setCreateNotice({
          title: '创建结果未确认',
          description: '请求未返回可确认结果，订单可能已创建。请先核对采购订单列表，不要重复提交。',
        });
        await loadOrders();
      }
    } finally {
      setSaving(false);
    }
  }

  async function handleAction(order: PurchaseOrder, action: PurchaseOrderAction) {
    const key = order.id + ':' + action;
    setActionKey(key);
    try {
      await runPurchaseOrderAction(order.id, action);
      message.success(ACTION_LABEL[action] + '成功');
      await loadOrders();
    } catch (error) {
      message.error(ACTION_LABEL[action] + '失败: ' + toErrorMessage(error));
    } finally {
      setActionKey(null);
    }
  }

  async function handleAnalysis(type: string) {
    if (aiLoading) return;
    setAiLoading(true);
    setAiAnalysis('');
    const controller = new AbortController();
    abortRef.current = controller;
    try {
      const analysis = await fetchPurchaseAnalysis(
        buildPurchaseAnalysisInput(orders, totals, readUser().tenantId as string | undefined),
        controller.signal,
      );
      setAiAnalysis((purchaseAnalysisPrefix[type] || '') + analysis);
    } catch (error) {
      setAiAnalysis('请求失败: ' + toErrorMessage(error));
    } finally {
      setAiLoading(false);
    }
  }

  const orderColumns: ColumnsType<PurchaseOrder> = [
    {
      title: '订单号',
      dataIndex: 'orderNo',
      key: 'orderNo',
      render: (value: string) => <span className={styles.orderNo}>{value || '-'}</span>,
    },
    { title: '供应商', key: 'supplierName', render: (_: unknown, order: PurchaseOrder) => supplierNameOf(order) },
    {
      title: '金额 (¥)',
      dataIndex: 'totalAmount',
      key: 'totalAmount',
      align: 'right',
      className: styles.amount,
      render: (v: number) => Number(v || 0).toLocaleString(),
    },
    {
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      render: (status: string | number) => (
        <Tag className={purchaseStatusClass(status)} color={purchaseStatusColor[String(status)] || 'default'}>
          <span data-status-tone={purchaseStatusClass(status)}>
            {purchaseStatusText[String(status)] ?? String(status ?? '-')}
          </span>
        </Tag>
      ),
    },
    { title: '日期', dataIndex: 'orderDate', key: 'orderDate', className: styles.dateCell, render: formatDate },
    {
      title: '操作',
      key: 'action',
      width: 200,
      render: (_: unknown, order: PurchaseOrder) => (
        <Space size="small" wrap>
          {isDraftStatus(order.status) && (
            <Button
              size="small"
              icon={<CheckOutlined />}
              loading={actionKey === order.id + ':submit'}
              onClick={() => void handleAction(order, 'submit')}
            >
              提交
            </Button>
          )}
          {isPendingStatus(order.status) && (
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
        </Space>
      ),
    },
  ];

  const supplierColumns: ColumnsType<PurchaseSupplier> = [
    { title: '供应商名称', dataIndex: 'supplierName', key: 'supplierName' },
    { title: '编码', dataIndex: 'supplierCode', key: 'supplierCode' },
    { title: '联系人', dataIndex: 'contactPerson', key: 'contactPerson', render: (v: string) => v || '-' },
    { title: '电话', dataIndex: 'contactPhone', key: 'contactPhone', render: (v: string) => v || '-' },
    { title: '等级', dataIndex: 'level', key: 'level', render: (v: string) => <Tag className={styles.badgeNeutral}>{v ?? '-'}</Tag> },
  ];

  return (
    <div className={styles.root}>
      <Card
        className={styles.analysisCard}
        title={
          <Space>
            <ThunderboltOutlined className={styles.analysisIcon} />
            <span>AI 采购分析</span>
          </Space>
        }
        extra={
          <Space wrap className={styles.analysisKinds}>
            {['供应商分析', '采购趋势', '全面分析'].map((label) => (
              <Tag key={label} className={styles.analysisTag} onClick={() => void handleAnalysis(label)}>
                {label}
              </Tag>
            ))}
          </Space>
        }
      >
        {!aiAnalysis && !aiLoading && (
          <div className={styles.analysisPlaceholder}>
            <RobotOutlined className={styles.placeholderIcon} />
            <div>点击上方标签，让 AI 分析采购数据</div>
          </div>
        )}
        {aiLoading && !aiAnalysis && (
          <div className={styles.analysisLoading}>
            <LoadingOutlined className={styles.analysisIcon} />
            <div className={styles.analysisHint}>AI 正在分析中...</div>
          </div>
        )}
        {aiAnalysis && <Text className={styles.analysisBody}>{aiAnalysis}</Text>}
        <Divider className={styles.analysisDivider} />
        <Button
          type="primary"
          icon={aiLoading ? <LoadingOutlined /> : <ThunderboltOutlined />}
          onClick={() => void handleAnalysis('全面分析')}
          loading={aiLoading}
          disabled={aiLoading}
        >
          {aiLoading ? '分析中...' : 'AI 智能分析'}
        </Button>
      </Card>

      <section className={styles.statsRow} aria-label="采购摘要">
        <div className={styles.summaryItem}>
          <h2 className={styles.summaryTitle}>采购总额</h2>
          <div className={styles.summaryValue}>
            <Statistic title="采购总额" value={totals.totalAmount} prefix="¥" precision={0} />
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

      <Tabs
        className={styles.tabs}
        items={[
          {
            key: 'orders',
            label: '采购订单',
            children: (
              <>
                <Space className={styles.toolbar}>
                  <Input
                    prefix={<SearchOutlined />}
                    placeholder="搜索订单号/供应商"
                    value={searchText}
                    onChange={(event) => setSearchText(event.target.value)}
                    className={styles.search}
                    allowClear
                  />
                  <Button
                    type="primary"
                    icon={<PlusOutlined />}
                    onClick={() => {
                      if (createAttempt.current === 'creating') return;
                      createAttempt.current = 'idle';
                      setCreateSettled(false);
                      setCreateNotice(null);
                      setModalOpen(true);
                    }}
                  >
                    新建采购订单
                  </Button>
                  <Button onClick={() => void loadOrders()}>刷新</Button>
                </Space>
                <Table
                  className={styles.table}
                  rowKey="id"
                  columns={orderColumns}
                  dataSource={filteredOrders}
                  loading={loading}
                  pagination={{ pageSize: 10 }}
                />
              </>
            ),
          },
          {
            key: 'suppliers',
            label: '供应商管理',
            children: (
              <Table
                className={styles.table}
                rowKey="id"
                columns={supplierColumns}
                dataSource={suppliers}
                pagination={{ pageSize: 10 }}
              />
            ),
          },
        ]}
      />

      <Modal
        title="新建采购订单"
        open={modalOpen}
        onCancel={() => {
          if (createAttempt.current === 'creating') return;
          setModalOpen(false);
          form.resetFields();
        }}
        onOk={() => form.submit()}
        confirmLoading={saving}
        closable={!saving}
        maskClosable={!saving}
        keyboard={!saving}
        cancelButtonProps={{ disabled: saving }}
        okButtonProps={{ disabled: saving || createSettled }}
        width={720}
        destroyOnHidden
        footer={undefined}
      >
        {createNotice && (
          <Alert
            className={styles.createNotice}
            type="warning"
            showIcon
            message={createNotice.title}
            description={createNotice.description}
          />
        )}
        <Form
          form={form}
          layout="vertical"
          onFinish={(values) => void handleCreate(values as PurchaseFormValues)}
          initialValues={{ submitForApproval: false, items: [{}] }}
        >
          <Form.Item name="supplierId" label="供应商" rules={[{ required: true, message: '请选择供应商' }]}>
            <Select
              showSearch
              optionFilterProp="label"
              options={supplierSelectOptions(suppliers)}
              placeholder="选择供应商"
            />
          </Form.Item>
          <Form.Item name="expectedDeliveryDate" label="预计交货日">
            <DatePicker className={styles.fullWidth} />
          </Form.Item>
          <Form.Item name="notes" label="备注">
            <Input.TextArea rows={2} />
          </Form.Item>
          <Form.List name="items">
            {(fields, { add, remove }) => (
              <>
                {fields.map(({ key, name, ...field }) => (
                  <Space key={key} align="baseline" className={styles.itemRow} wrap>
                    <Form.Item {...field} name={[name, 'productId']} rules={[{ required: true, message: '产品' }]}>
                      <Select
                        className={styles.productSelect}
                        showSearch
                        optionFilterProp="label"
                        placeholder="产品"
                        options={productSelectOptions(products)}
                      />
                    </Form.Item>
                    <Form.Item {...field} name={[name, 'quantity']} rules={[{ required: true, message: '数量' }]}>
                      <InputNumber min={1} placeholder="数量" />
                    </Form.Item>
                    <Form.Item {...field} name={[name, 'unitPrice']}>
                      <InputNumber min={0} placeholder="单价" />
                    </Form.Item>
                    <Button type="link" danger onClick={() => remove(name)}>
                      删除
                    </Button>
                  </Space>
                ))}
                <Button type="dashed" onClick={() => add()} block icon={<PlusOutlined />}>
                  添加明细
                </Button>
              </>
            )}
          </Form.List>
          <Form.Item name="submitForApproval" label="创建后" className={styles.submitMode}>
            <Select
              options={[
                { value: false, label: '仅保存草稿' },
                { value: true, label: '创建并提交审批' },
              ]}
            />
          </Form.Item>
        </Form>
      </Modal>
    </div>
  );
}