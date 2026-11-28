/**
 * The dashboard's period presets (ui-design §12.6 D3). The default sends no dates, so the server picks its own
 * default (the last 8 weeks up to today); the others send `from`/`to` as ISO dates, always within the server's
 * 366-day limit. Weeks start on Monday, as on the server.
 */
export const PERIODS = [
  { key: '4w', label: '4 weeks', weeks: 4 },
  { key: '8w', label: '8 weeks', weeks: 8 },
  { key: '13w', label: '13 weeks', weeks: 13 },
  { key: '26w', label: '26 weeks', weeks: 26 },
] as const;

export type PeriodKey = (typeof PERIODS)[number]['key'];

export const DEFAULT_PERIOD: PeriodKey = '8w';

export function isPeriodKey(value: string | null): value is PeriodKey {
  return PERIODS.some((p) => p.key === value);
}

function iso(date: Date): string {
  const y = date.getFullYear();
  const m = String(date.getMonth() + 1).padStart(2, '0');
  const d = String(date.getDate()).padStart(2, '0');
  return `${y}-${m}-${d}`;
}

/** The summary's query string for a preset: empty for the default, otherwise `?from=…&to=…`. */
export function periodQuery(key: PeriodKey, today: Date): string {
  if (key === DEFAULT_PERIOD) return '';
  const weeks = PERIODS.find((p) => p.key === key)!.weeks;
  const monday = new Date(today.getFullYear(), today.getMonth(), today.getDate());
  monday.setDate(monday.getDate() - ((monday.getDay() + 6) % 7) - (weeks - 1) * 7);
  return `?from=${iso(monday)}&to=${iso(today)}`;
}
