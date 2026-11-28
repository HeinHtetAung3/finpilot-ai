import { Check } from 'lucide-react';

const STEPS = ['Choose a document', 'Read it', 'Check the fields', 'Confirm as a draft'] as const;

/**
 * Where a document reading stands (ui-design §12.6 D7). Honest steps, no percentage: reading is one request to the
 * server, so there is nothing to measure. `current` is 1–4; `done` marks every step complete (confirmed).
 */
export function ReadingSteps({
  current,
  done = false,
}: {
  current: 1 | 2 | 3 | 4;
  done?: boolean;
}) {
  return (
    <ol aria-label="Reading steps" className="flex flex-wrap gap-x-6 gap-y-2 text-sm">
      {STEPS.map((label, index) => {
        const step = index + 1;
        const complete = done || step < current;
        const active = !done && step === current;
        return (
          <li
            key={label}
            aria-current={active ? 'step' : undefined}
            className="flex items-center gap-2"
          >
            <span
              aria-hidden="true"
              className={`flex h-6 w-6 shrink-0 items-center justify-center rounded-full text-xs font-semibold ${
                complete
                  ? 'bg-success text-white'
                  : active
                    ? 'bg-brand-600 text-white'
                    : 'bg-slate-100 text-ink-muted'
              }`}
            >
              {complete ? <Check className="h-3.5 w-3.5" /> : step}
            </span>
            <span className={active ? 'font-medium text-ink' : 'text-ink-muted'}>
              {label}
              {complete && <span className="sr-only"> (done)</span>}
            </span>
          </li>
        );
      })}
    </ol>
  );
}
