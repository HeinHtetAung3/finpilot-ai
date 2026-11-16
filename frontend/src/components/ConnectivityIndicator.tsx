import { useSystemStatus } from '../features/system/useSystemStatus';
import { StatusBadge } from './StatusBadge';

const POLL_MS = 30_000;

/** Compact header indicator: is the backend API reachable from this browser right now? */
export function ConnectivityIndicator() {
  const { ping } = useSystemStatus(POLL_MS);

  const { tone, label } =
    ping.state === 'ok'
      ? ({ tone: 'up', label: 'API connected' } as const)
      : ping.state === 'loading'
        ? ({ tone: 'pending', label: 'Connecting…' } as const)
        : ({ tone: 'down', label: 'API offline' } as const);

  return (
    <div role="status" aria-live="polite">
      <StatusBadge tone={tone} label={label} />
    </div>
  );
}
