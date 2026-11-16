import type { ReactNode } from 'react';

import { describeApiError } from '../lib/problems';

/** Loading placeholder with an accessible busy state. */
export function LoadingBlock({ label }: { label: string }) {
  return (
    <div role="status" aria-busy="true" className="space-y-2 py-6">
      <span className="sr-only">{label}</span>
      <div aria-hidden="true" className="h-4 w-1/3 animate-pulse rounded bg-slate-200" />
      <div aria-hidden="true" className="h-4 w-2/3 animate-pulse rounded bg-slate-200" />
      <div aria-hidden="true" className="h-4 w-1/2 animate-pulse rounded bg-slate-200" />
    </div>
  );
}

/** Error panel with the user-facing message for `error` and an optional retry. */
export function ErrorBlock({ error, onRetry }: { error: unknown; onRetry?: () => void }) {
  return (
    <div
      role="alert"
      className="rounded-lg border border-rose-200 bg-rose-50 p-4 text-sm text-rose-800"
    >
      <p>{describeApiError(error)}</p>
      {onRetry && (
        <button
          type="button"
          onClick={onRetry}
          className="mt-2 font-medium underline hover:no-underline"
        >
          Try again
        </button>
      )}
    </div>
  );
}

/** Friendly empty state with an optional call to action. */
export function EmptyState({ title, children }: { title: string; children?: ReactNode }) {
  return (
    <div className="rounded-xl border border-dashed border-slate-300 p-8 text-center">
      <p className="font-medium text-slate-800">{title}</p>
      {children && <div className="mt-2 text-sm text-slate-600">{children}</div>}
    </div>
  );
}

/** Explains why change controls are missing for the current identity (the server enforces it too). */
export function ReadOnlyNotice({ children }: { children: ReactNode }) {
  return (
    <p className="rounded-lg bg-slate-100 px-4 py-2 text-sm text-slate-700">
      <span className="font-medium">Read-only for your identity.</span> {children}
    </p>
  );
}
