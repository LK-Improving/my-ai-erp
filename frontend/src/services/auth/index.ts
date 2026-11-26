import { requestJson } from '../request/client';
import { ApiError } from '../request/errors';
import { clearSession, writeSession } from '../../session/storage';
import type { SessionUser } from '../../session/types';

export type LoginPayload = {
  username: string;
  password: string;
};

export type LoginResult = {
  token: string;
  user: SessionUser;
};

type RawLoginResponse = {
  success?: boolean;
  message?: string;
  data?: { token?: string; user?: SessionUser };
  token?: string;
  user?: SessionUser;
};

/**
 * 登录契约保持不变：`POST /api/auth/login` -> `{ success, message, data: { token, user } }`，
 * 成功后仍写入 localStorage 的 `token` 与 `user` 键。
 */
export async function login(payload: LoginPayload): Promise<LoginResult> {
  const { data } = await requestJson<RawLoginResponse>('/auth/login', {
    method: 'POST',
    body: payload,
    auth: false,
    clearSessionOnUnauthorized: false,
  });

  const body = (data ?? {}) as RawLoginResponse;
  const loginData = body.data ?? body;
  const token = loginData.token;
  if (!token) {
    throw new ApiError(body.message ?? '登录失败，请检查用户名和密码', { status: 200, body });
  }
  const result: LoginResult = { token, user: loginData.user ?? {} };
  writeSession(result.token, result.user);
  return result;
}

/** 退出登录：只清理本地会话，后端无登出接口契约。 */
export function logout(): void {
  clearSession();
}
