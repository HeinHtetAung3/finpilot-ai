import { describe, expect, it } from 'vitest';

import { formatTimeRemaining } from './timeRemaining';

const NOW = new Date('2026-01-15T10:00:00Z');
const at = (iso: string) => new Date(iso);

describe('formatTimeRemaining', () => {
  it.each([
    ['2026-01-15T13:42:30Z', '3 h 42 min'],
    ['2026-01-15T12:00:00Z', '2 h'],
    ['2026-01-15T10:12:59Z', '12 min'],
    ['2026-01-15T10:00:30Z', 'less than a minute'],
    ['2026-01-15T10:00:00Z', 'expired'],
    ['2026-01-15T09:00:00Z', 'expired'],
  ])('until %s → %s', (target, expected) => {
    expect(formatTimeRemaining(at(target), NOW)).toBe(expected);
  });
});
