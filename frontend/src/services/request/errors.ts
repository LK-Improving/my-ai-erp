/** 统一错误类型：把 HTTP 失败、网络失败和业务失败收敛成一个可判定对象。 */
export class ApiError extends Error {
  /** HTTP 状态码；网络失败时为 0。 */
  readonly status: number;
  /** 会话失效（401）：调用方据此触发重新登录。 */
  readonly unauthorized: boolean;
  /** 异步请求被 AbortSignal 取消。 */
  readonly aborted: boolean;
  /** 服务端返回的原始错误体；解析失败时为 null。 */
  readonly body: unknown;

  constructor(message: string, options: {
    status?: number;
    unauthorized?: boolean;
    aborted?: boolean;
    body?: unknown;
  } = {}) {
    super(message);
    this.name = 'ApiError';
    this.status = options.status ?? 0;
    this.unauthorized = options.unauthorized ?? false;
    this.aborted = options.aborted ?? false;
    this.body = options.body ?? null;
  }
}

/** 把任意抛出物转成给用户看的文案，避免把 undefined 渲染进界面。 */
export function toErrorMessage(error: unknown, fallback = '请求失败，请稍后重试'): string {
  if (error instanceof ApiError) return error.message;
  if (error instanceof Error && error.message) return error.message;
  return fallback;
}
