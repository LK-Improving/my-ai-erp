import type { Attendance, Department, Employee } from '../../services/hr';

/** 员工状态：旧版 `0 || 'Active'` 绿色，其余橙色；缺失显示 '-'。 */
export function employeeStatus(status: Employee['status']): { text: string; color: 'green' | 'orange' } {
  const active = status === 0 || status === 'Active';
  return { text: statusText(status), color: active ? 'green' : 'orange' };
}

/** 考勤状态：旧版 `0 || 'Normal'` 绿色，其余橙色；缺失显示 '-'。 */
export function attendanceStatus(status: Attendance['status']): { text: string; color: 'green' | 'orange' } {
  const normal = status === 0 || status === 'Normal';
  return { text: statusText(status), color: normal ? 'green' : 'orange' };
}

function statusText(status: unknown): string {
  return status === null || status === undefined || status === '' ? '-' : String(status);
}

/**
 * 旧版部门「人数」列是纯前端口径：`employees.filter(e => e.departmentId === r.id).length`。
 * 不是后端统计字段，部门 id 缺失时按 0 计。
 */
export function employeeCountOf(employees: Employee[], department: Department): number {
  const id = department.id;
  if (id === undefined || id === null) return 0;
  return employees.filter((employee) => employee.departmentId === id).length;
}

export function formatDate(value: string | null | undefined): string {
  if (!value) return '-';
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? '-' : date.toLocaleDateString();
}

export function cellText(value: unknown): string {
  return value === null || value === undefined || value === '' ? '-' : String(value);
}
/**
 * 行标识缺失时的占位键：Ant Design 的 rowKey 必须是 Key，不接受 null。
 * 该占位只表示「DTO 没有可用标识」，由标记函数在加载时过滤掉这类记录，
 * 因此不会随机体下标或渲染顺序变化。
 */
export const MISSING_ROW_KEY = 'missing-identity';
