import { normalizeList, requestData } from '../request/client';

/**
 * 人力域只读契约（与旧版 HRPage.jsx:29-31 一致）：
 * - GET /api/Employee?pageSize=200
 * - GET /api/Department?pageSize=200
 * - GET /api/Attendance?pageSize=200
 * 三个请求都带 Bearer；响应按 `{ items }` / `{ data: { items } }` / 裸数组归一化。
 * 旧版没有新增、编辑或审批入口，这里也不提供。
 * `GET /api/Supplier`、`GET /api/Product?pageSize=200`、`GET /api/Department?pageSize=200`
 * 在试点开启时同样属于这组只读路由，调用代码不分支。
 * 仓库没有页面调用方，不要新增 `/api/Warehouse` 请求。
 */

export const EMPLOYEE_PATH = '/Employee?pageSize=200';
export const DEPARTMENT_PATH = '/Department?pageSize=200';
export const ATTENDANCE_PATH = '/Attendance?pageSize=200';

export type Employee = {
  id?: number | string;
  employeeCode?: string | null;
  name?: string | null;
  departmentId?: number | string | null;
  department?: { departmentName?: string | null } | null;
  position?: string | null;
  status?: number | string | null;
};

export type Department = {
  id?: number | string;
  departmentName?: string | null;
  departmentCode?: string | null;
  manager?: string | null;
};

export type Attendance = {
  id?: number | string;
  employeeId?: number | string | null;
  employee?: { name?: string | null } | null;
  attendanceDate?: string | null;
  checkInTime?: string | null;
  checkOutTime?: string | null;
  status?: number | string | null;
};

export async function fetchEmployees(signal?: AbortSignal): Promise<Employee[]> {
  const payload = await requestData<unknown>(EMPLOYEE_PATH, { signal });
  return normalizeList<Employee>(payload);
}

export async function fetchDepartments(signal?: AbortSignal): Promise<Department[]> {
  const payload = await requestData<unknown>(DEPARTMENT_PATH, { signal });
  return normalizeList<Department>(payload);
}

export async function fetchAttendance(signal?: AbortSignal): Promise<Attendance[]> {
  const payload = await requestData<unknown>(ATTENDANCE_PATH, { signal });
  return normalizeList<Attendance>(payload);
}

function keyPart(value: unknown): string | null {
  if (value === null || value === undefined) return null;
  const text = String(value).trim();
  return text ? text : null;
}

/** 员工行键：优先 id，缺失时退回自然键 employeeCode（Employee 实体必填字段）。 */
export function employeeKey(employee: Employee): string | null {
  const id = keyPart(employee.id);
  if (id) return `emp:${id}`;
  const code = keyPart(employee.employeeCode);
  return code ? `emp-code:${code}` : null;
}

/** 部门行键：优先 id，缺失时退回自然键 departmentCode（Department 实体必填字段）。 */
export function departmentKey(department: Department): string | null {
  const id = keyPart(department.id);
  if (id) return `dept:${id}`;
  const code = keyPart(department.departmentCode);
  return code ? `dept-code:${code}` : null;
}

/**
 * 考勤行键：优先 id；Attendance 没有单号类自然键，实体上用 (EmployeeId, AttendanceDate)
 * 区分同一员工的每日记录，故按该组合兜底。两者都缺失时返回 null。
 */
export function attendanceKey(record: Attendance): string | null {
  const id = keyPart(record.id);
  if (id) return `att:${id}`;
  const employeeId = keyPart(record.employeeId);
  const date = keyPart(record.attendanceDate);
  if (employeeId && date) return `att-emp:${employeeId}@${date}`;
  return null;
}
