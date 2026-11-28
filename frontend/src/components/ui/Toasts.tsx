import { CircleAlert, CircleCheck, X } from 'lucide-react';
import { type ReactNode, useCallback, useMemo, useRef, useState } from 'react';

import { type ToastApi, ToastContext } from './toastContext';

type ToastTone = 'success' | 'error';
interface Toast {
  id: number;
  tone: ToastTone;
  message: string;
}
const DISMISS_AFTER_MS = 6000;

/**
 * Holds the toasts in live regions that exist from the start, so screen readers announce each new one (successes
 * politely, errors assertively). Toasts close after a few seconds or with their close button; at most three show.
 */
export function ToastProvider({ children }: { children: ReactNode }) {
  const [toasts, setToasts] = useState<Toast[]>([]);
  const nextId = useRef(1);

  const dismiss = useCallback((id: number) => {
    setToasts((all) => all.filter((t) => t.id !== id));
  }, []);

  const show = useCallback(
    (tone: ToastTone, message: string) => {
      const id = nextId.current++;
      setToasts((all) => [...all.slice(-2), { id, tone, message }]);
      window.setTimeout(() => dismiss(id), DISMISS_AFTER_MS);
    },
    [dismiss],
  );

  const api = useMemo<ToastApi>(
    () => ({ success: (m) => show('success', m), error: (m) => show('error', m) }),
    [show],
  );

  const list = (tone: ToastTone) =>
    toasts
      .filter((t) => t.tone === tone)
      .map((t) => <ToastItem key={t.id} toast={t} onDismiss={dismiss} />);

  return (
    <ToastContext.Provider value={api}>
      {children}
      <section
        aria-label="Notifications"
        className="pointer-events-none fixed right-4 bottom-24 z-40 flex w-[min(24rem,calc(100vw-2rem))] flex-col gap-2"
      >
        <div aria-live="polite" className="flex flex-col gap-2">
          {list('success')}
        </div>
        <div aria-live="assertive" className="flex flex-col gap-2">
          {list('error')}
        </div>
      </section>
    </ToastContext.Provider>
  );
}

function ToastItem({ toast, onDismiss }: { toast: Toast; onDismiss: (id: number) => void }) {
  const success = toast.tone === 'success';
  const Icon = success ? CircleCheck : CircleAlert;
  return (
    <div
      className={`pointer-events-auto flex animate-toast-in items-start gap-3 rounded-xl border bg-card p-3 text-sm text-ink shadow-lg ${
        success ? 'border-green-200' : 'border-red-200'
      }`}
    >
      <Icon
        aria-hidden="true"
        className={`mt-0.5 h-4 w-4 shrink-0 ${success ? 'text-success' : 'text-danger'}`}
      />
      <p className="flex-1">{toast.message}</p>
      <button
        type="button"
        onClick={() => onDismiss(toast.id)}
        aria-label="Dismiss notification"
        className="rounded p-0.5 text-ink-muted hover:text-ink focus-visible:outline-2 focus-visible:outline-brand-600"
      >
        <X aria-hidden="true" className="h-4 w-4" />
      </button>
    </div>
  );
}
