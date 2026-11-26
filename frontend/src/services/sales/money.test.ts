import { describe, expect, it } from 'vitest';
import { centsToAmount, formatAmount, parseAmountToCents, sumAmounts } from './money';

describe('金额十进制处理', () => {
  it('解析定点字符串为分，不经过 Number', () => {
    expect(parseAmountToCents('12500.25')).toBe(1250025n);
    expect(parseAmountToCents('-2.50')).toBe(-250n);
    expect(parseAmountToCents('0.00')).toBe(0n);
    expect(parseAmountToCents('0.5')).toBe(50n);
  });

  it('超过双精度安全整数的大额金额保持精确', () => {
    expect(parseAmountToCents('9999999999999999.99')).toBe(999999999999999999n);
    expect(centsToAmount(999999999999999999n)).toBe('9999999999999999.99');
  });

  it('求和结果精确，不出现 10,000,000,000,000,100.00 这类失真', () => {
    const total = sumAmounts(['9999999999999999.99', '99.55']);
    expect(formatAmount(total)).toBe('10,000,000,000,000,099.54');
  });

  it('空值与非数字不参与计算，全空时返回 null', () => {
    expect(parseAmountToCents(null)).toBeNull();
    expect(parseAmountToCents('')).toBeNull();
    expect(parseAmountToCents('abc')).toBeNull();
    expect(sumAmounts([null, undefined, ''])).toBeNull();
    expect(sumAmounts([null, '10.00'])).toBe(1000n);
  });

  it('格式化输出两位小数与千分位，支持负数与货币前缀', () => {
    expect(formatAmount(1250025n)).toBe('12,500.25');
    expect(formatAmount(-250n, { prefix: '¥' })).toBe('¥-2.50');
    expect(formatAmount(0n, { prefix: '¥' })).toBe('¥0.00');
    expect(formatAmount(null)).toBe('-');
  });
});
