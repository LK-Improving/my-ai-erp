import { SearchOutlined } from '@ant-design/icons';
import { Alert, Button, Input, Table, Tabs, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useCallback, useEffect, useRef, useState } from 'react';
import {
  attendanceKey,
  departmentKey,
  employeeKey,
  fetchAttendance,
  fetchDepartments,
  fetchEmployees,
} from '../../services/hr';
import type { Attendance, Department, Employee } from '../../services/hr';
import { ApiError, toErrorMessage } from '../../services/request/errors';
import {
  MISSING_ROW_KEY,
  attendanceStatus,
  cellText,
  employeeCountOf,
  employeeStatus,
  formatDate,
} from './view';
import styles from './index.less';

/**
 * 人力资源：迁移旧版 frontend/src/pages/HRPage.jsx。
 * 保留三个页签（员工管理 / 部门管理 / 考勤记录）、
 * `GET /api/Employee|Department|Attendance?pageSize=200`、加载 / 空态 / 失败提示，
 * 以及页面上实际存在的操作（刷新按钮）。
 *
 * 搜索框按旧行为保留：旧版只维护 `searchText` 状态，从不参与过滤，这里同样只保留输入状态。
 * 部门「人数」沿用旧版的纯前端口径（按 departmentId 计数），不是后端统计。
 * 旧版没有新增、编辑或审批入口，本页也不提供。
 *
 * 视觉：经营台账的页头—Tab—工具栏—紧凑表格—状态徽标；状态文案与取值口径由 view.ts 决定，未改动。
 */

/** 台账徽标：旧版语义色（正常/在职=蓝底、其余=警示底），统一到浅底细线。 */
const STATE_BADGE: Record<string, string> = {
  green: styles.badgeGood,
  orange: styles.badgeWarn,
};

export default function HRPage() {
  const [employees, setEmployees] = useState<Employee[]>([]);
  const [departments, setDepartments] = useState<Department[]>([]);
  const [attendance, setAttendance] = useState<Attendance[]>([]);
  const [loading, setLoading] = useState(false);
  const [loadError, setLoadError] = useState<string | null>(null);
  // 旧版行为：搜索框只保存输入，不筛选数据。
  const [searchText, setSearchText] = useState('');
  const [activeTab, setActiveTab] = useState('employees');
  const abortRef = useRef<AbortController | null>(null);

  const load = useCallback(async () => {
    abortRef.current?.abort();
    const controller = new AbortController();
    abortRef.current = controller;
    setLoading(true);
    setLoadError(null);
    try {
      const [employeeList, departmentList, attendanceList] = await Promise.all([
        fetchEmployees(controller.signal),
        fetchDepartments(controller.signal),
        fetchAttendance(controller.signal),
      ]);
      if (controller.signal.aborted) return;
      // 旧版展示全部返回行；只有完全没有 id 与自然键的异常记录才不渲染，
      // 因为 Ant Design 的 rowKey 不接受 null，也不允许退回不可靠的行索引。
      setEmployees(employeeList.filter((item) => employeeKey(item) !== null));
      setDepartments(departmentList.filter((item) => departmentKey(item) !== null));
      setAttendance(attendanceList.filter((item) => attendanceKey(item) !== null));
    } catch (error) {
      if (controller.signal.aborted || (error instanceof ApiError && error.aborted)) return;
      setEmployees([]);
      setDepartments([]);
      setAttendance([]);
      setLoadError(toErrorMessage(error, '人力数据加载失败，请稍后重试'));
    } finally {
      if (!controller.signal.aborted) setLoading(false);
    }
  }, []);

  useEffect(() => {
    void load();
    return () => abortRef.current?.abort();
  }, [load]);

  const employeeColumns: ColumnsType<Employee> = [
    {
      title: '工号',
      dataIndex: 'employeeCode',
      key: 'employeeCode',
      render: (value) => <span className={styles.codeCell}>{cellText(value)}</span>,
    },
    { title: '姓名', dataIndex: 'name', key: 'name', render: (value) => cellText(value) },
    { title: '部门', key: 'departmentName', render: (_, record) => record.department?.departmentName || '-' },
    { title: '职位', dataIndex: 'position', key: 'position', render: (value) => cellText(value) },
    {
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      render: (value: Employee['status']) => {
        const state = employeeStatus(value);
        return (
          <Tag color={state.color} className={STATE_BADGE[state.color]}>
            {state.text}
          </Tag>
        );
      },
    },
  ];

  const departmentColumns: ColumnsType<Department> = [
    { title: '部门名称', dataIndex: 'departmentName', key: 'departmentName', render: (value) => cellText(value) },
    {
      title: '编码',
      dataIndex: 'departmentCode',
      key: 'departmentCode',
      render: (value) => <span className={styles.codeCell}>{cellText(value)}</span>,
    },
    { title: '负责人', dataIndex: 'manager', key: 'manager', render: (value) => cellText(value) },
    {
      title: '人数',
      key: 'employeeCount',
      align: 'right',
      render: (_, record) => (
        <span
          className={styles.numeric}
          data-testid={`department-count-${record.id ?? record.departmentCode ?? 'unknown'}`}
        >
          {employeeCountOf(employees, record)}
        </span>
      ),
    },
  ];

  const attendanceColumns: ColumnsType<Attendance> = [
    { title: '员工', key: 'employeeName', render: (_, record) => record.employee?.name || '-' },
    {
      title: '日期',
      dataIndex: 'attendanceDate',
      key: 'attendanceDate',
      render: (value) => <span className={styles.dateCell}>{formatDate(value)}</span>,
    },
    {
      title: '签到时间',
      dataIndex: 'checkInTime',
      key: 'checkInTime',
      render: (value) => <span className={styles.numeric}>{value || '-'}</span>,
    },
    {
      title: '签退时间',
      dataIndex: 'checkOutTime',
      key: 'checkOutTime',
      render: (value) => <span className={styles.numeric}>{value || '-'}</span>,
    },
    {
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      render: (value: Attendance['status']) => {
        const state = attendanceStatus(value);
        return (
          <Tag color={state.color} className={STATE_BADGE[state.color]}>
            {state.text}
          </Tag>
        );
      },
    },
  ];

  const failureAlert = (what: string) =>
    loadError ? (
      <Alert
        type="error"
        showIcon
        role="alert"
        className={styles.alert}
        message={`${what}加载失败`}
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
          <h1 className={styles.pageTitle}>人力资源</h1>
          <p className={styles.pageHint}>员工、部门与考勤台账，只读；部门人数为前端计数口径。</p>
        </div>
      </header>

      <Tabs
        className={styles.tabs}
        activeKey={activeTab}
        onChange={setActiveTab}
        items={[
          {
            key: 'employees',
            label: '员工管理',
            children: (
              <>
                <div className={styles.toolbar}>
                  <Input
                    prefix={<SearchOutlined />}
                    placeholder="搜索姓名/工号"
                    aria-label="搜索姓名/工号"
                    value={searchText}
                    onChange={(event) => setSearchText(event.target.value)}
                    className={styles.search}
                    allowClear
                  />
                  <Button onClick={() => void load()} loading={loading}>
                    刷新
                  </Button>
                </div>
                {failureAlert('员工数据')}
                <Table
                  className={styles.table}
                  rowKey={(record) => employeeKey(record) ?? MISSING_ROW_KEY}
                  columns={employeeColumns}
                  dataSource={loadError ? [] : employees}
                  loading={loading}
                  pagination={{ pageSize: 10 }}
                  locale={{ emptyText: loadError ? '暂无数据（请求失败）' : '暂无员工数据' }}
                />
              </>
            ),
          },
          {
            key: 'departments',
            label: '部门管理',
            children: (
              <>
                {failureAlert('部门数据')}
                <Table
                  className={styles.table}
                  rowKey={(record) => departmentKey(record) ?? MISSING_ROW_KEY}
                  columns={departmentColumns}
                  dataSource={loadError ? [] : departments}
                  loading={loading}
                  pagination={{ pageSize: 10 }}
                  locale={{ emptyText: loadError ? '暂无数据（请求失败）' : '暂无部门数据' }}
                />
              </>
            ),
          },
          {
            key: 'attendance',
            label: '考勤记录',
            children: (
              <>
                {failureAlert('考勤数据')}
                <Table
                  className={styles.table}
                  rowKey={(record) => attendanceKey(record) ?? MISSING_ROW_KEY}
                  columns={attendanceColumns}
                  dataSource={loadError ? [] : attendance}
                  loading={loading}
                  pagination={{ pageSize: 10 }}
                  locale={{ emptyText: loadError ? '暂无数据（请求失败）' : '暂无考勤数据' }}
                />
              </>
            ),
          },
        ]}
      />
    </div>
  );
}
