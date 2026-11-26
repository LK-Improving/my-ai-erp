/** 登录接口 `data.user` 的形状；字段沿用 .NET AuthController 现有契约。 */
export type SessionUser = {
  id?: string;
  username?: string;
  displayName?: string;
  role?: string;
  tenantId?: string;
  department?: string;
  [key: string]: unknown;
};

export type SessionState = {
  /** 已登录会话。 */
  authenticated: boolean;
  /** 原始 bearer token。 */
  token: string | null;
  user: SessionUser;
};
