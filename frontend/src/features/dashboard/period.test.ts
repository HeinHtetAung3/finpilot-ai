import { describe, expect, it } from 'vitest';

import { periodQuery } from './period';

describe('dashboard period presets', () => {
  it('sends nothing for the default, so the server picks its own 8 weeks', () => {
    expect(periodQuery('8w', new Date(2026, 10, 28))).toBe('');
  });

  it('starts on the Monday the given number of weeks back and ends today', () => {
    // Saturday 28 November 2026: this week started on Monday 23 November.
    const saturday = new Date(2026, 10, 28, 15, 30);
    expect(periodQuery('4w', saturday)).toBe('?from=2026-11-02&to=2026-11-28');
    expect(periodQuery('13w', saturday)).toBe('?from=2026-08-31&to=2026-11-28');
    expect(periodQuery('26w', saturday)).toBe('?from=2026-06-01&to=2026-11-28');
  });

  it('treats Monday and Sunday as the first and last day of a week', () => {
    expect(periodQuery('4w', new Date(2026, 10, 23))).toBe('?from=2026-11-02&to=2026-11-23');
    expect(periodQuery('4w', new Date(2026, 10, 29))).toBe('?from=2026-11-02&to=2026-11-29');
  });
});
