import { describe, expect, it } from 'vitest';

import { formatMoney, formatQuantity, isDecimal, lineAmount, sumAmounts } from './decimal';

describe('lineAmount (mirrors the server: round(qty × price, 2) HALF_UP)', () => {
  it.each([
    ['3', '12.5', '37.50'],
    ['2.5', '4.10', '10.25'],
    ['1', '0.005', '0.01'], // exactly half a cent rounds up
    ['1', '0.0049', '0.00'],
    ['0.333', '0.0150', '0.00'], // 0.004995
    ['3', '0.1', '0.30'], // no binary float error (0.30000000000000004)
    ['1000000', '10000000', '10000000000000.00'], // demo maximum fits NUMERIC(19,2)
  ])('%s × %s = %s', (quantity, price, expected) => {
    expect(lineAmount(quantity, price)).toBe(expected);
  });

  it.each([
    ['1.2345', '1'], // more than 3 quantity decimals
    ['1', '1.23456'], // more than 4 price decimals
    ['-1', '1'],
    ['1e3', '1'],
    ['', '1'],
    ['1,5', '1'],
  ])('is undefined for invalid input %s × %s', (quantity, price) => {
    expect(lineAmount(quantity, price)).toBeUndefined();
  });
});

describe('decimal helpers', () => {
  it('sums amounts exactly', () => {
    expect(sumAmounts(['0.10', '0.20'])).toBe('0.30');
    expect(sumAmounts([])).toBe('0.00');
  });

  it('checks decimal places', () => {
    expect(isDecimal('10.125', 3)).toBe(true);
    expect(isDecimal('10.1255', 3)).toBe(false);
    expect(isDecimal(' 7 ', 0)).toBe(true);
    expect(isDecimal('.5', 3)).toBe(false);
  });

  it('formats money from strings and trims quantity padding', () => {
    expect(formatMoney('1250.00', 'EUR')).toBe('€1,250.00');
    expect(formatMoney('0.30', 'USD')).toBe('$0.30');
    expect(formatQuantity('10.000')).toBe('10');
    expect(formatQuantity('2.500')).toBe('2.5');
    expect(formatQuantity('100')).toBe('100');
  });
});
