import { useId, type ReactNode } from 'react';

import { StatusBadge, type StatusTone } from '../../components/StatusBadge';
import type { CheckState } from './useSystemStatus';
import { useSystemStatus } from './useSystemStatus';

function toneOf(check: CheckState<unknown>, isHealthy = true): StatusTone {
  if (check.state === 'loading') return 'pending';
  if (check.state === 'error') return 'down';
  return isHealthy ? 'up' : 'down';
}

interface StatusCardProps {
  title: string;
  description: string;
  tone: StatusTone;
  label: string;
  children?: ReactNode;
}

function StatusCard({ title, description, tone, label, children }: StatusCardProps) {
  const headingId = useId();
  return (
    <section
      aria-labelledby={headingId}
      className="rounded-2xl border border-slate-200 bg-white shadow-sm p-5 shadow-sm"
    >
      <div className="flex items-start justify-between gap-4">
        <div>
          <h2 id={headingId} className="text-base font-semibold text-slate-900">
            {title}
          </h2>
          <p className="mt-1 text-sm text-slate-600">{description}</p>
        </div>
        <StatusBadge tone={tone} label={label} />
      </div>
      {children && <div className="mt-4 text-sm text-slate-700">{children}</div>}
    </section>
  );
}

/**
 * Phase 1 system status page: proves the browser → Vite proxy → Spring Boot → PostgreSQL chain works.
 * It is a diagnostics page, not the finance dashboard.
 */
export function SystemStatusPage() {
  const { ping, health, checkedAt, refresh } = useSystemStatus();
  const healthUp = health.state === 'ok' && health.data.status === 'UP';

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div>
          <h1 className="text-2xl font-bold tracking-tight text-slate-900">System status</h1>
          <p className="mt-1 text-sm text-slate-600">
            Connectivity checks for the local development stack.
            {checkedAt && <> Last checked {checkedAt.toLocaleTimeString()}.</>}
          </p>
        </div>
        <button
          type="button"
          onClick={refresh}
          className="rounded-lg bg-brand-700 px-4 py-2 text-sm font-medium text-white shadow-sm hover:bg-brand-800 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand-700"
        >
          Re-check
        </button>
      </div>

      <div className="grid gap-4 md:grid-cols-3">
        <StatusCard
          title="Frontend"
          description="React app served by Vite."
          tone="up"
          label="Running"
        />
        <StatusCard
          title="Backend API"
          description="GET /api/v1/system/ping"
          tone={toneOf(ping)}
          label={
            ping.state === 'ok'
              ? 'Connected'
              : ping.state === 'loading'
                ? 'Checking'
                : 'Unavailable'
          }
        >
          {ping.state === 'ok' && (
            <dl className="grid grid-cols-[auto_1fr] gap-x-3 gap-y-1">
              <dt className="text-slate-500">Service</dt>
              <dd className="font-mono">{ping.data.service}</dd>
              <dt className="text-slate-500">Server time</dt>
              <dd className="font-mono">{ping.data.time}</dd>
            </dl>
          )}
          {ping.state === 'error' && <p>Could not reach the API ({ping.message}).</p>}
        </StatusCard>
        <StatusCard
          title="Health (incl. database)"
          description="GET /actuator/health"
          tone={toneOf(health, healthUp)}
          label={
            health.state === 'ok'
              ? health.data.status
              : health.state === 'loading'
                ? 'Checking'
                : 'Unavailable'
          }
        >
          {health.state === 'ok' && (
            <p>
              {healthUp
                ? 'Backend reports UP, including its PostgreSQL connection.'
                : 'Backend reports a degraded state.'}
            </p>
          )}
          {health.state === 'error' && <p>Health check failed ({health.message}).</p>}
        </StatusCard>
      </div>
    </div>
  );
}
