import { afterEach, describe, expect, it, vi } from 'vitest';

import config from '../../../config/config';

const { router } = config.proxy['/api'];

afterEach(() => vi.unstubAllEnvs());

describe('本地开发代理', () => {
  it.each([
    ['POST', '/api/chat/analyze-dashboard?example=1'],
    ['GET', '/api/CHAT/history/example'],
    ['POST', '/api/Tool-Gateway/execute/'],
    ['GET', '/api/knowledge/status'],
    ['POST', '/api/SalesOrder/11111111-1111-1111-1111-111111111111/cancel?source=ui'],
    ['GET', '/api/any-endpoint'],
  ])('%s %s 统一转发到 Java 后端', () => {
    vi.stubEnv('JAVA_PROXY_TARGET', 'http://127.0.0.1:8081');
    vi.stubEnv('API_PROXY_TARGET', 'http://127.0.0.1:1');
    expect(router()).toBe('http://127.0.0.1:8081');
  });

  it('未设置 JAVA_PROXY_TARGET 时回退到 API_PROXY_TARGET 或默认 8080', () => {
    vi.stubEnv('JAVA_PROXY_TARGET', '');
    vi.stubEnv('API_PROXY_TARGET', 'http://127.0.0.1:8082');
    expect(router()).toBe('http://127.0.0.1:8082');

    vi.stubEnv('API_PROXY_TARGET', '');
    expect(router()).toBe('http://127.0.0.1:8080');
  });
});
