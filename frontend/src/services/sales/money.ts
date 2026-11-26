/**
 * 金额的十进制处理：接口金额统一为定点字符串（如 "12500.25"、"9999999999999999.99"），
 * JavaScript 的 Number 只有 53 位有效数字，大额金额会丢失分位，因此这里不转 Number，
 * 改用 BigInt 以「分」为单位做加减与比较，显示时再拼回千分位字符串。
 */

const CENT = 2;

/** 把接口金额（字符串、数字或 null）解析为「分」的 BigInt；无法解析时返回 null。 */
export function parseAmountToCents(value: unknown): bigint | null {
  if (value === null || value === undefined || value === '') return null;
  const text = String(value).trim();
  if (!/^-?\d+(\.\d+)?$/.test(text)) return null;
  const negative = text.startsWith('-');
  const unsigned = negative ? text.slice(1) : text;
  const [integerPart, fractionPart = ''] = unsigned.split('.');
  const fraction = (fractionPart + '0'.repeat(CENT)).slice(0, CENT);
  const padded = fraction.padEnd(CENT, '0');
  const digits = BigInt(integerPart + padded);
  return negative ? -digits : digits;
}

/** 「分」转成两位小数的十进制字符串，不含千分位与货币符号。 */
export function centsToAmount(cents: bigint): string {
  const negative = cents < 0n;
  const digits = (negative ? -cents : cents).toString().padStart(CENT + 1, '0');
  const integerPart = digits.slice(0, -CENT);
  const fractionPart = digits.slice(-CENT);
  return (negative ? '-' : '') + integerPart + '.' + fractionPart;
}

/** 千分位格式化：12500.25 -> 12,500.25；不经过 Number。 */
export function formatAmount(cents: bigint | null, options: { prefix?: string } = {}): string {
  if (cents === null) return '-';
  const negative = cents < 0n;
  const digits = (negative ? -cents : cents).toString().padStart(CENT + 1, '0');
  const integerPart = digits.slice(0, -CENT);
  const fractionPart = digits.slice(-CENT);
  const grouped = integerPart.replace(/\B(?=(\d{3})+(?!\d))/g, ',');
  return (options.prefix ?? '') + (negative ? '-' : '') + grouped + '.' + fractionPart;
}

/** 金额求和：输入可以是任意个接口金额，全部为空时返回 null（不是 0）。 */
export function sumAmounts(values: unknown[]): bigint | null {
  let total: bigint | null = null;
  for (const value of values) {
    const cents = parseAmountToCents(value);
    if (cents === null) continue;
    total = (total ?? 0n) + cents;
  }
  return total;
}
