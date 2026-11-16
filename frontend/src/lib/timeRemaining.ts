/**
 * Human-readable time left until `target`, e.g. "3 h 42 min", "12 min", "less than a minute" or "expired".
 * Pure function so it can be unit-tested without timers.
 */
export function formatTimeRemaining(target: Date, now: Date): string {
  const totalMinutes = Math.floor((target.getTime() - now.getTime()) / 60_000);
  if (target.getTime() <= now.getTime()) return 'expired';
  if (totalMinutes < 1) return 'less than a minute';
  const hours = Math.floor(totalMinutes / 60);
  const minutes = totalMinutes % 60;
  if (hours === 0) return `${minutes} min`;
  return minutes === 0 ? `${hours} h` : `${hours} h ${minutes} min`;
}
