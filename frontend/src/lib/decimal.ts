/**
 * Exact decimal helpers for **previews** of server-computed money (the server stays the authority).
 * Values are parsed into scaled `BigInt`s, so `0.1 + 0.2` problems of binary floats never appear.
 * Rounding mirrors the backend: HALF_UP to 2 decimal places (BD-3, `Money.lineAmount`).
 */

const DECIMAL = /^\d+(\.\d+)?$/;

/** True for a plain non-negative decimal string with at most `maxFraction` decimals (no sign, exponent or commas). */
export function isDecimal(value: string, maxFraction: number): boolean {
  const trimmed = value.trim();
  if (!DECIMAL.test(trimmed)) return false;
  const fraction = trimmed.split('.')[1] ?? '';
  return fraction.length <= maxFraction;
}

/** Parses a decimal string into an integer scaled by 10^scale; undefined if it has more decimals than `scale`. */
function toScaled(value: string, scale: number): bigint | undefined {
  const trimmed = value.trim();
  if (!DECIMAL.test(trimmed)) return undefined;
  const [whole, fraction = ''] = trimmed.split('.');
  if (fraction.length > scale) return undefined;
  return BigInt(whole + fraction.padEnd(scale, '0'));
}

function formatScaled(value: bigint, scale: number): string {
  const digits = value.toString().padStart(scale + 1, '0');
  return `${digits.slice(0, -scale)}.${digits.slice(-scale)}`;
}

/** round(quantity × unitPrice, 2) HALF_UP, as a `"0.00"` string; undefined while either input is invalid. */
export function lineAmount(quantity: string, unitPrice: string): string | undefined {
  const q = toScaled(quantity, 3);
  const p = toScaled(unitPrice, 4);
  if (q === undefined || p === undefined) return undefined;
  const product = q * p; // scale 7
  const cents = (product + 50_000n) / 100_000n; // HALF_UP to scale 2 (values are non-negative)
  return formatScaled(cents, 2);
}

/**
 * Compares two quantities (up to 3 decimals) exactly: negative, zero or positive like `a - b`; undefined while
 * either is not a valid quantity.
 */
export function compareQuantities(a: string, b: string): number | undefined {
  const x = toScaled(a, 3);
  const y = toScaled(b, 3);
  if (x === undefined || y === undefined) return undefined;
  return x === y ? 0 : x < y ? -1 : 1;
}

/** Compares two money amounts (up to 2 decimals) exactly; undefined while either is not a valid amount. */
export function compareAmounts(a: string, b: string): number | undefined {
  const x = toScaled(a, 2);
  const y = toScaled(b, 2);
  if (x === undefined || y === undefined) return undefined;
  return x === y ? 0 : x < y ? -1 : 1;
}

/** Share of `part` in `whole` as a percentage 0–100 for progress bars (display only, so a float is fine here). */
export function percentOf(part: string, whole: string): number {
  const w = Number(whole);
  if (!(w > 0)) return 0;
  return Math.min(100, Math.max(0, (Number(part) / w) * 100));
}

/** Sum of `"0.00"` amounts as a `"0.00"` string. */
export function sumAmounts(amounts: readonly string[]): string {
  let total = 0n;
  for (const amount of amounts) total += toScaled(amount, 2) ?? 0n;
  return formatScaled(total, 2);
}

/** Display a decimal string as money, e.g. `"1250.00"`, `"EUR"` → `€1,250.00`, without converting to a float. */
export function formatMoney(amount: string, currency: string): string {
  return new Intl.NumberFormat('en-US', { style: 'currency', currency }).format(
    amount as Intl.StringNumericLiteral,
  );
}

/** Display a quantity without trailing zeros, e.g. `"10.000"` → `10`, `"2.500"` → `2.5`. */
export function formatQuantity(quantity: string): string {
  return quantity.includes('.') ? quantity.replace(/\.?0+$/, '') : quantity;
}
