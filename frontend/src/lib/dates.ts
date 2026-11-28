/**
 * One way to show dates and times across the app (ui-design §12.3). Instants from the API are ISO-8601 UTC and are
 * shown in the visitor's time zone; business dates (invoice date, due date) are `YYYY-MM-DD` and are shown as they
 * are, never shifted by a time zone.
 */
const LOCALE = 'en-US';

const BUSINESS_DATE = /^\d{4}-\d{2}-\d{2}$/;

function toDate(value: string): Date {
  if (BUSINESS_DATE.test(value)) {
    const [y, m, d] = value.split('-').map(Number);
    return new Date(y, m - 1, d);
  }
  return new Date(value);
}

/** "Nov 28, 2026". */
export function formatDate(value: string): string {
  return toDate(value).toLocaleDateString(LOCALE, {
    year: 'numeric',
    month: 'short',
    day: 'numeric',
  });
}

/** "Nov 28, 2026, 2:05 PM". */
export function formatDateTime(value: string): string {
  return toDate(value).toLocaleString(LOCALE, {
    year: 'numeric',
    month: 'short',
    day: 'numeric',
    hour: 'numeric',
    minute: '2-digit',
  });
}

/** "just now", "5 min ago", "3 h ago", "yesterday", "4 days ago", then the date itself. */
export function formatRelative(value: string, now: Date): string {
  const seconds = Math.round((now.getTime() - toDate(value).getTime()) / 1000);
  if (seconds < 0) return formatDateTime(value);
  if (seconds < 60) return 'just now';
  const minutes = Math.floor(seconds / 60);
  if (minutes < 60) return `${minutes} min ago`;
  const hours = Math.floor(minutes / 60);
  if (hours < 24) return `${hours} h ago`;
  const days = Math.floor(hours / 24);
  if (days === 1) return 'yesterday';
  if (days < 7) return `${days} days ago`;
  return formatDate(value);
}
