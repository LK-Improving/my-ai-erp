import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import HRPage from './index';

/**
 * 人力页行为：三个页签、三个只读请求、加载/空态/失败，旧版刷新。
 * 搜索框保持旧行为：只维护输入状态，不筛选行、不发额外请求。
 * 部门「人数」沿用旧版纯前端口径。全部为合成夹具。
 */
const EMPLOYEES = [
  { id: 'e1', employeeCode: 'EMP-SYN-001', name: '张三', departmentId: 'd1', position: '工艺工程师', status: 0, department: { departmentName: '生产部' } },
  { id: 'e2', employeeCode: 'EMP-SYN-002', name: '李四', departmentId: 'd2', position: '会计', status: 'Leave', department: null },
  { id: 'e3', employeeCode: 'EMP-SYN-003', name: '王五', departmentId: 'd1', position: '班长', status: 'Active', department: { departmentName: '生产部' } },
];
const DEPARTMENTS = [
  { id: 'd1', departmentName: '生产部', departmentCode: 'D-SYN-01', manager: '张三' },
  { id: 'd2', departmentName: '财务部', departmentCode: 'D-SYN-02', manager: '李四' },
];
const ATTENDANCE = [
  { id: 'a1', employee: { name: '张三' }, attendanceDate: '2026-11-18T00:00:00Z', checkInTime: '09:01', checkOutTime: null, status: 0 },
  { id: 'a2', employee: null, attendanceDate: null, checkInTime: null, checkOutTime: null, status: 'Late' },
];

function jsonResponse(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
}

function routeFetch(handler: (url: string) => Response) {
  return vi.fn(async (url: string) => handler(url));
}

const defaultRoutes = (url: string) => {
  if (url.startsWith('/api/Employee')) return jsonResponse({ success: true, data: { items: EMPLOYEES } });
  if (url.startsWith('/api/Department')) return jsonResponse({ success: true, data: { items: DEPARTMENTS } });
  if (url.startsWith('/api/Attendance')) return jsonResponse({ success: true, data: { items: ATTENDANCE } });
  return jsonResponse({}, 500);
};

const activeRows = () => document.querySelectorAll('.ant-tabs-tabpane-active .ant-table-tbody tr.ant-table-row').length;

describe('人力资源页', () => {
  beforeEach(() => {
    window.localStorage.setItem('token', 'synthetic-bearer-token');
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('默认展示员工管理并渲染工号、姓名、部门、职位与状态', async () => {
    const fetchMock = routeFetch(defaultRoutes);
    vi.stubGlobal('fetch', fetchMock);

    render(<HRPage />);

    expect(await screen.findByText('EMP-SYN-001')).toBeInTheDocument();
    expect(screen.getByText('张三')).toBeInTheDocument();
    expect(screen.getByText('工艺工程师')).toBeInTheDocument();
    // 旧版 status===0 绿色但直出值；Leave 这类异常值原样显示。
    expect(screen.getByText('Leave')).toBeInTheDocument();
    expect(fetchMock).toHaveBeenCalledTimes(3);
  });

  it('部门页签的人数按 departmentId 前端计数（旧版口径），不是后端字段', async () => {
    vi.stubGlobal('fetch', routeFetch(defaultRoutes));

    render(<HRPage />);
    await screen.findByText('EMP-SYN-001');
    fireEvent.click(screen.getByRole('tab', { name: '部门管理' }));

    // 员工页签在隐藏面板里也保留「生产部」单元格，这里按编码定位部门表首行。
    expect(await screen.findByText('D-SYN-01')).toBeInTheDocument();
    expect(screen.getAllByText('生产部').length).toBeGreaterThan(0);
    // d1 关联 2 人（e1/e3），d2 关联 1 人（e2）
    expect(screen.getByTestId('department-count-d1')).toHaveTextContent('2');
    expect(screen.getByTestId('department-count-d2')).toHaveTextContent('1');
  });

  it('考勤页签显示员工、日期与缺口时间占位', async () => {
    vi.stubGlobal('fetch', routeFetch(defaultRoutes));

    render(<HRPage />);
    await screen.findByText('EMP-SYN-001');
    fireEvent.click(screen.getByRole('tab', { name: '考勤记录' }));

    expect(await screen.findByText('09:01')).toBeInTheDocument();
    expect(screen.getByText('Late')).toBeInTheDocument();
    // 缺失员工名与签退时间都按 '-' 处理
    expect(screen.getAllByText('-').length).toBeGreaterThanOrEqual(2);
  });

  it('空列表显示空态而不是失败', async () => {
    vi.stubGlobal('fetch', routeFetch(() => jsonResponse({ success: true, data: { items: [] } })));

    render(<HRPage />);

    expect(await screen.findByText('暂无员工数据')).toBeInTheDocument();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('失败时提示可读原因、清空列表且不重试', async () => {
    const fetchMock = routeFetch(() => jsonResponse({ message: '人事服务暂不可用' }, 500));
    vi.stubGlobal('fetch', fetchMock);

    render(<HRPage />);

    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent('员工数据加载失败');
    expect(alert).toHaveTextContent('人事服务暂不可用');
    expect(screen.getByText('暂无数据（请求失败）')).toBeInTheDocument();
    expect(fetchMock).toHaveBeenCalledTimes(3);
  });

  // 回归：旧版搜索框只有输入状态，不参与筛选。
  it('搜索框保持旧行为：可输入但不筛选行、不额外发请求', async () => {
    const fetchMock = routeFetch(defaultRoutes);
    vi.stubGlobal('fetch', fetchMock);

    render(<HRPage />);
    await screen.findByText('EMP-SYN-001');
    expect(activeRows()).toBe(3);

    fireEvent.change(screen.getByLabelText('搜索姓名/工号'), { target: { value: 'emp-syn-002' } });

    await waitFor(() => expect(screen.getByLabelText('搜索姓名/工号')).toHaveValue('emp-syn-002'));
    expect(activeRows()).toBe(3);
    expect(screen.getByText('EMP-SYN-001')).toBeInTheDocument();
    expect(fetchMock).toHaveBeenCalledTimes(3);
  });

  it('刷新按钮重新发起三个只读请求', async () => {
    const fetchMock = routeFetch(defaultRoutes);
    vi.stubGlobal('fetch', fetchMock);

    render(<HRPage />);
    await screen.findByText('EMP-SYN-001');
    fireEvent.click(screen.getByRole('button', { name: /^刷\s*新$/ }));

    await waitFor(() => expect(fetchMock).toHaveBeenCalledTimes(6));
  });
});
