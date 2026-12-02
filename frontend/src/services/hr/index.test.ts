import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  ATTENDANCE_PATH,
  DEPARTMENT_PATH,
  EMPLOYEE_PATH,
  attendanceKey,
  departmentKey,
  employeeKey,
  fetchAttendance,
  fetchDepartments,
  fetchEmployees,
} from './index';

/**
 * 人力域请求契约：路径、pageSize 与 Bearer 与旧版 HRPage.jsx:29-31 一致。全部为合成响应。
 */
describe('人力域只读契约', () => {
  beforeEach(() => {
    window.localStorage.setItem('token', 'synthetic-bearer-token');
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('按旧版路径读取员工、部门与考勤，并全部携带 Bearer', async () => {
    const fetchMock = vi.fn(async (url: string) => {
      const map: Record<string, unknown> = {
        '/api/Employee?pageSize=200': { success: true, data: { items: [{ id: 'e1', name: '张三', departmentId: 'd1' }] } },
        '/api/Department?pageSize=200': { success: true, data: { items: [{ id: 'd1', departmentName: '合成部门' }] } },
        '/api/Attendance?pageSize=200': { success: true, data: { items: [{ id: 'a1', employee: { name: '张三' } }] } },
      };
      return new Response(JSON.stringify(map[url]), { status: 200, headers: { 'Content-Type': 'application/json' } });
    });
    vi.stubGlobal('fetch', fetchMock);

    const [employees, departments, attendance] = await Promise.all([
      fetchEmployees(),
      fetchDepartments(),
      fetchAttendance(),
    ]);

    expect(EMPLOYEE_PATH).toBe('/Employee?pageSize=200');
    expect(DEPARTMENT_PATH).toBe('/Department?pageSize=200');
    expect(ATTENDANCE_PATH).toBe('/Attendance?pageSize=200');
    const calls = fetchMock.mock.calls as unknown as Array<[string, RequestInit]>;
    const urls = calls.map(([url]) => url);
    expect(urls.sort()).toEqual([
      '/api/Attendance?pageSize=200',
      '/api/Department?pageSize=200',
      '/api/Employee?pageSize=200',
    ]);
    expect(urls).toContain('/api/Department?pageSize=200');
    expect(urls.some((url) => url.includes('://') || url.includes('/Warehouse'))).toBe(false);
    expect(new Set(urls.map((url) => new URL(url, 'http://app.local').host))).toEqual(new Set(['app.local']));
    for (const [, init] of calls) {
      expect(init.method).toBe('GET');
      expect((init.headers as Record<string, string>).Authorization).toBe('Bearer synthetic-bearer-token');
    }
    expect(employees[0]).toMatchObject({ id: 'e1', departmentId: 'd1' });
    expect(departments[0]).toMatchObject({ departmentName: '合成部门' });
    expect(attendance[0]).toMatchObject({ employee: { name: '张三' } });
  });

  it.each([{ pilot: 'off' }, { pilot: 'on' }])(
    '试点 $pilot 时，部门列表仍请求原来的同源路径',
    async ({ pilot }) => {
      if (pilot === 'on') window.localStorage.setItem('erp.javaPilot', 'on');
      const fetchMock = vi.fn(async (url: string) => {
        const body =
          url === '/api/Department?pageSize=200'
            ? { success: true, data: { items: [{ id: 'd1', departmentName: '合成部门' }] } }
            : { message: '未建模的请求 ' + url };
        const status = url === '/api/Department?pageSize=200' ? 200 : 500;
        return new Response(JSON.stringify(body), {
          status,
          headers: { 'Content-Type': 'application/json' },
        });
      });
      vi.stubGlobal('fetch', fetchMock);

      const departments = await fetchDepartments();
      const urls = (fetchMock.mock.calls as unknown as Array<[string]>).map(([url]) => url);

      expect(departments[0]).toMatchObject({ departmentName: '合成部门' });
      expect(urls).toEqual(['/api/Department?pageSize=200']);
      expect(urls.some((url) => url.includes('://') || url.includes('/Warehouse'))).toBe(false);
      expect(new Set(urls.map((url) => new URL(url, 'http://app.local').host))).toEqual(new Set(['app.local']));
    },
  );

  it('空数组响应归一化为 []，不当成错误', async () => {
    vi.stubGlobal('fetch', vi.fn(async () =>
      new Response(JSON.stringify({ success: true, data: { items: [] } }), {
        status: 200,
        headers: { 'Content-Type': 'application/json' },
      })));
    await expect(fetchEmployees()).resolves.toEqual([]);
  });

  it('HTTP 失败抛出可判定错误', async () => {
    vi.stubGlobal('fetch', vi.fn(async () =>
      new Response(JSON.stringify({ message: '考勤服务暂不可用' }), {
        status: 500,
        headers: { 'Content-Type': 'application/json' },
      })));
    await expect(fetchAttendance()).rejects.toMatchObject({ status: 500, message: '考勤服务暂不可用' });
  });
});

describe('人力域行键（替代不可靠的行索引）', () => {
  it('优先使用 DTO 主键 id', () => {
    expect(employeeKey({ id: 'e1', employeeCode: 'EMP-1' })).toBe('emp:e1');
    expect(departmentKey({ id: 'd1', departmentCode: 'D-1' })).toBe('dept:d1');
    expect(attendanceKey({ id: 'a1', employeeId: 'e1', attendanceDate: '2026-11-18' })).toBe('att:a1');
  });

  it('缺少 id 时退回自然键 employeeCode / departmentCode', () => {
    expect(employeeKey({ employeeCode: 'EMP-SYN-009' })).toBe('emp-code:EMP-SYN-009');
    expect(departmentKey({ departmentCode: 'D-SYN-009' })).toBe('dept-code:D-SYN-009');
  });

  it('考勤按 (EmployeeId, AttendanceDate) 兜底：同名员工不同日期互不冲突', () => {
    const day1 = attendanceKey({ employeeId: 'e1', attendanceDate: '2026-11-18' });
    const day2 = attendanceKey({ employeeId: 'e1', attendanceDate: '2026-11-19' });
    expect(day1).toBe('att-emp:e1@2026-11-18');
    expect(day1).not.toBe(day2);
  });

  it('没有任何可用标识时返回 null，不编造索引键', () => {
    expect(employeeKey({})).toBeNull();
    expect(departmentKey({ id: '   ' })).toBeNull();
    expect(attendanceKey({ employeeId: 'e1' })).toBeNull();
  });
});
