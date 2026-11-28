import { formatDate, formatDateTime, formatRelative } from '../../lib/dates';
import { useNow } from '../../lib/useNow';

/**
 * A date or time as a `<time>` element. `relative` shows "5 min ago" with the exact time as a tooltip; business dates
 * (`YYYY-MM-DD`) use `date`.
 */
export function DateDisplay({
  value,
  mode = 'datetime',
}: {
  value: string;
  mode?: 'date' | 'datetime' | 'relative';
}) {
  if (mode === 'relative') return <RelativeTime value={value} />;
  return (
    <time dateTime={value}>{mode === 'date' ? formatDate(value) : formatDateTime(value)}</time>
  );
}

function RelativeTime({ value }: { value: string }) {
  const now = useNow(60_000);
  return (
    <time dateTime={value} title={formatDateTime(value)}>
      {formatRelative(value, now)}
    </time>
  );
}
