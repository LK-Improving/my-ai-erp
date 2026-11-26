import { Alert, Button, Input, Table, Tabs, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useCallback, useEffect, useRef, useState } from 'react';
import { SearchOutlined } from '@ant-design/icons';
import { ApiError, toErrorMessage } from '../../services/request/errors';
import { bomKey, fetchBillsOfMaterial, fetchProductionOrders, productionOrderKey } from '../../services/production';
import type { BillOfMaterial, ProductionOrder } from '../../services/production';
import {
  MISSING_ROW_KEY,
  bomState,
  cellText,
  formatDate,
  orderStatusColor,
  orderStatusText,
  productNameOf,
} from './view';
import styles from './index.less';

/**
 * 生产管理：迁移旧版 frontend/src/pages/ProductionPage.jsx。
 * 保留两个页签（生产订单 / BOM管理）、`GET /api/ProductionOrder|Bom?pageSize=200`、
 * 加载 / 空态 / 失败提示，以及页面上实际存在的操作（刷新按钮）。
 *
 * 搜索框按旧行为保留：旧版只有 `searchText` 状态，从不参与过滤，这里同样只保留输入状态，
 * 不用它筛选行、也不发新请求。旧版没有新建、提交或审批入口，本页也不提供。
 *
 * 视觉：经营台账的页头—Tab—工具栏—紧凑表格—状态徽标；状态文案与取值口径由 view.ts 决定，未改动。
 */

/** 台账徽标：旧版语义色（完成=蓝底、草稿=警示、其余=蓝），统一到浅底细线。 */
const ORDER_BADGE: Record<string, string> = {
  green: styles.badgeGood,
  orange: styles.badgeWarn,
  blue: styles.badgeNeutral,
};

const defaultOrderColumns: ColumnsType<ProductionOrder> = [
  {
    title: '订单号',
    dataIndex: 'orderNo',
    key: 'orderNo',
    render: (value) => (
      <span data-testid="order-no" className={styles.codeCell}>
        {cellText(value)}
      </span>
    ),
  },
  {
    title: '产品',
    key: 'productName',
    render: (_, record) => <span data-testid="order-product">{productNameOf(record)}</span>,
  },
  {
    title: '计划数量',
    dataIndex: 'plannedQuantity',
    key: 'plannedQuantity',
    align: 'right',
    render: (value) => (
      <span data-testid="order-quantity" className={styles.numeric}>
        {cellText(value)}
      </span>
    ),
  },
  {
    title: '状态',
    dataIndex: 'status',
    key: 'status',
    render: (value: ProductionOrder['status']) => (
      <Tag data-testid="order-status" color={orderStatusColor(value)} className={ORDER_BADGE[orderStatusColor(value)]}>
        {orderStatusText(value)}
      </Tag>
    ),
  },
  {
    title: '计划日期',
    dataIndex: 'startDate',
    key: 'startDate',
    render: (value) => (
      <span data-testid="order-start-date" className={styles.dateCell}>
        {formatDate(value)}
      </span>
    ),
  },
];

const bomColumns: ColumnsType<BillOfMaterial> = [
  {
    title: 'BOM编码',
    dataIndex: 'bomCode',
    key: 'bomCode',
    render: (value) => (
      <span data-testid="bom-code" className={styles.codeCell}>
        {cellText(value)}
      </span>
    ),
  },
  {
    title: 'BOM名称',
    dataIndex: 'bomName',
    key: 'bomName',
    render: (value) => <span data-testid="bom-name">{cellText(value)}</span>,
  },
  {
    title: '版本',
    dataIndex: 'version',
    key: 'version',
    render: (value) => <span data-testid="bom-version">{cellText(value)}</span>,
  },
  {
    title: '状态',
    dataIndex: 'isActive',
    key: 'isActive',
    render: (value: BillOfMaterial['isActive']) => {
      const state = bomState(value);
      return (
        <Tag data-testid="bom-state" color={state.color} className={ORDER_BADGE[state.color]}>
          {state.text}
        </Tag>
      );
    },
  },
];

export default function ProductionPage() {
  const [orders, setOrders] = useState<ProductionOrder[]>([]);
  const [boms, setBoms] = useState<BillOfMaterial[]>([]);
  const [loading, setLoading] = useState(false);
  const [loadError, setLoadError] = useState<string | null>(null);
  // 旧版行为：输入框只维护自己的状态，不参与数据筛选。
  const [searchText, setSearchText] = useState('');
  const [activeTab, setActiveTab] = useState('orders');
  const abortRef = useRef<AbortController | null>(null);

  const load = useCallback(async () => {
    abortRef.current?.abort();
    const controller = new AbortController();
    abortRef.current = controller;
    setLoading(true);
    setLoadError(null);
    try {
      const [orderList, bomList] = await Promise.all([
        fetchProductionOrders(controller.signal),
        fetchBillsOfMaterial(controller.signal),
      ]);
      if (controller.signal.aborted) return;
      // 旧版展示全部返回行；只有完全没有 id 与自然键的异常记录才不渲染，
      // 因为 Ant Design 的 rowKey 不接受 null，也不允许退回不可靠的行索引。
      setOrders(orderList.filter((item) => productionOrderKey(item) !== null));
      setBoms(bomList.filter((item) => bomKey(item) !== null));
    } catch (error) {
      if (controller.signal.aborted || (error instanceof ApiError && error.aborted)) return;
      setOrders([]);
      setBoms([]);
      setLoadError(toErrorMessage(error, '生产数据加载失败，请稍后重试'));
    } finally {
      if (!controller.signal.aborted) setLoading(false);
    }
  }, []);

  useEffect(() => {
    void load();
    return () => abortRef.current?.abort();
  }, [load]);

  const failureAlert = (message: string) =>
    loadError ? (
      <Alert
        type="error"
        showIcon
        role="alert"
        className={styles.alert}
        message={message}
        description={loadError}
        action={
          <Button size="small" onClick={() => void load()}>
            重试读取
          </Button>
        }
      />
    ) : null;

  return (
    <div className={styles.root}>
      <header className={styles.pageHead}>
        <div>
          <h1 className={styles.pageTitle}>生产管理</h1>
          <p className={styles.pageHint}>查看生产订单与 BOM 台账，只读。</p>
        </div>
      </header>

      <Tabs
        className={styles.tabs}
        activeKey={activeTab}
        onChange={setActiveTab}
        items={[
          {
            key: 'orders',
            label: '生产订单',
            children: (
              <>
                <div className={styles.toolbar}>
                  <Input
                    prefix={<SearchOutlined />}
                    placeholder="搜索订单号/产品"
                    aria-label="搜索订单号/产品"
                    value={searchText}
                    onChange={(event) => setSearchText(event.target.value)}
                    className={styles.search}
                    allowClear
                  />
                  <Button onClick={() => void load()} loading={loading}>
                    刷新
                  </Button>
                </div>
                {failureAlert('生产数据加载失败')}
                <Table
                  className={styles.table}
                  rowKey={(record) => productionOrderKey(record) ?? MISSING_ROW_KEY}
                  columns={defaultOrderColumns}
                  dataSource={loadError ? [] : orders}
                  loading={loading}
                  pagination={{ pageSize: 10 }}
                  locale={{ emptyText: loadError ? '暂无数据（请求失败）' : '暂无生产订单' }}
                />
              </>
            ),
          },
          {
            key: 'boms',
            label: 'BOM管理',
            children: (
              <>
                {failureAlert('BOM 数据加载失败')}
                <Table
                  className={styles.table}
                  rowKey={(record) => bomKey(record) ?? MISSING_ROW_KEY}
                  columns={bomColumns}
                  dataSource={loadError ? [] : boms}
                  loading={loading}
                  pagination={{ pageSize: 10 }}
                  locale={{ emptyText: loadError ? '暂无数据（请求失败）' : '暂无 BOM 数据' }}
                />
              </>
            ),
          },
        ]}
      />
    </div>
  );
}
