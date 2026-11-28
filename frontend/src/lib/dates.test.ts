import { describe, expect, it } from 'vitest';

import { formatDate, formatRelative } from './dates';

describe('dates', () => {
  it('shows a business date as it is, whatever the time zone', () => {
    expect(formatDate('2026-03-01')).toBe('Mar 1, 2026');
  });

  it('says how long ago an instant was', () => {
    const now = new Date('2026-11-28T12:00:00Z');
    expect(formatRelative('2026-11-28T11:59:30Z', now)).toBe('just now');
    expect(formatRelative('2026-11-28T11:55:00Z', now)).toBe('5 min ago');
    expect(formatRelative('2026-11-28T09:00:00Z', now)).toBe('3 h ago');
    expect(formatRelative('2026-11-27T11:00:00Z', now)).toBe('yesterday');
    expect(formatRelative('2026-11-24T12:00:00Z', now)).toBe('4 days ago');
    expect(formatRelative('2026-11-01T12:00:00Z', now)).toBe('Nov 1, 2026');
  });
});
