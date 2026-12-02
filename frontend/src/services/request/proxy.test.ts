import { afterEach, describe, expect, it, vi } from 'vitest';

import config from '../../../config/config';

const { router } = config.proxy['/api'];

afterEach(() => vi.unstubAllEnvs());

describe('本地开发代理', () => {
  it.each([
    ['POST', '/api/chat/analyze-dashboard?example=1'],
    ['GET', '/api/CHAT/history/example'],
    ['POST', '/api/Tool-Gateway/execute/'],
    ['GET', '/api/tool-gateway/unknown'],
    ['POST', '/api/Approval/11111111-1111-1111-1111-111111111111/approve/'],
    ['GET', '/api/knowledge/status'],
    ['POST', '/api/knowledge/import?clearFirst=true'],
  ])('%s %s 由 Java 判断是否接受，不回退旧服务', (method, url) => {
    vi.stubEnv('JAVA_PROXY_TARGET', 'http://127.0.0.1:8081');
    vi.stubEnv('API_PROXY_TARGET', 'http://127.0.0.1:1');
    expect(router({ method, url })).toBe(process.env.JAVA_PROXY_TARGET);
  });

  it('保留其他旧路径的兼容回退', () => {
    vi.stubEnv('JAVA_PROXY_TARGET', 'http://127.0.0.1:8081');
    vi.stubEnv('API_PROXY_TARGET', 'http://127.0.0.1:1');
    expect(router({ method: 'GET', url: '/api/Knowledge' })).toBe(process.env.API_PROXY_TARGET);
  });
});
