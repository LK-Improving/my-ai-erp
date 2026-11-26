import { describe, expect, it, afterEach } from 'vitest';
import { isJavaPilotEnabled } from './pilot';

const KEY = 'erp.javaPilot';

function remember() {
  try {
    return globalThis.localStorage?.getItem(KEY) ?? null;
  } catch {
    return null;
  }
}

function restore(value: string | null) {
  try {
    if (value === null) globalThis.localStorage?.removeItem(KEY);
    else globalThis.localStorage?.setItem(KEY, value);
  } catch {
    // 无 localStorage 的环境不还原
  }
}

describe('Java 只读试点开关', () => {
  const initial = remember();

  afterEach(() => restore(initial));

  it('默认关闭：没有设置时不启用', () => {
    restore(null);
    expect(isJavaPilotEnabled()).toBe(false);
  });

  it('只有显式设置为 on 才启用', () => {
    restore('on');
    expect(isJavaPilotEnabled()).toBe(true);
    restore('true');
    expect(isJavaPilotEnabled()).toBe(false);
    restore('ON ');
    expect(isJavaPilotEnabled()).toBe(false);
  });

  it('localStorage 不可用时不抛错，按关闭处理', () => {
    const original = globalThis.localStorage;
    Object.defineProperty(globalThis, 'localStorage', {
      configurable: true,
      get() {
        throw new Error('blocked');
      },
    });
    try {
      expect(isJavaPilotEnabled()).toBe(false);
    } finally {
      Object.defineProperty(globalThis, 'localStorage', { configurable: true, value: original });
    }
  });
});
