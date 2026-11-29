import { describe, expect, it } from 'vitest';

import { daysSince } from './stages';

describe('daysSince', () => {
  it('counts calendar days in the visitor’s time zone, so it agrees with the date shown', () => {
    const now = new Date(2026, 10, 29, 9, 0); // 29 Nov, 09:00 local
    expect(daysSince(new Date(2026, 10, 29, 1, 0).toISOString(), now)).toBe(0);
    // Late yesterday is "1 day", even though fewer than 24 hours passed.
    expect(daysSince(new Date(2026, 10, 28, 23, 30).toISOString(), now)).toBe(1);
    expect(daysSince(new Date(2026, 10, 11, 12, 0).toISOString(), now)).toBe(18);
    // A clock slightly ahead never gives a negative age.
    expect(daysSince(new Date(2026, 10, 30, 0, 5).toISOString(), now)).toBe(0);
  });
});
