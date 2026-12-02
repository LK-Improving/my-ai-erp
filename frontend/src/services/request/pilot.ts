/**
 * Java 只读试点开关（P1 销售快照、P2 订单列表与履约详情，以及已冻结的主数据 GET）。
 *
 * 默认关闭：关闭时所有请求仍走旧 .NET 接口，行为与未引入试点前完全一致。
 * 仅在隔离环境显式设置 localStorage['erp.javaPilot'] = 'on' 才启用，
 * 用来验证 React 与新 Java 接口的真联调；不引入构建期变量，也不改共享传输。
 */
const PILOT_KEY = 'erp.javaPilot';

export function isJavaPilotEnabled(): boolean {
  try {
    return globalThis.localStorage?.getItem(PILOT_KEY) === 'on';
  } catch {
    return false;
  }
}
