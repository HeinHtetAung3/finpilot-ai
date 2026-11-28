import { describeApiError } from '../../lib/problems';
import type { ExplanationFallback, MatchingResult } from '../../types/matching';
import { DISCREPANCY_INFO } from './discrepancyLabels';
import { useExplainResult } from './matchingQueries';

const FALLBACK_REASON: Record<ExplanationFallback, string> = {
  QUOTA: 'The AI limit of the demo is used up',
  BUSY: 'The AI is busy right now',
  UNAVAILABLE: 'The AI did not answer',
  NOT_GROUNDED: 'The AI text did not pass the check against the matching result',
};

/**
 * Plain-language explanation of a stored run, on request. It only describes the result: the discrepancies and the
 * comparison stay next to it and the text says whether an AI worded it.
 */
export function ExplanationPanel({ result }: { result: MatchingResult }) {
  const explain = useExplainResult(result);
  const e = explain.data;

  return (
    <section
      aria-labelledby="explanation-title"
      className="rounded-2xl border border-slate-200 bg-white shadow-sm p-4 text-sm"
    >
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h3 id="explanation-title" className="font-medium text-slate-900">
          In plain language
        </h3>
        {!e && (
          <button
            type="button"
            onClick={() => explain.mutate()}
            disabled={explain.isPending}
            className="rounded-lg border border-slate-300 px-3 py-1.5 font-medium text-slate-800 hover:bg-slate-50 disabled:opacity-60"
          >
            {explain.isPending ? 'Explaining…' : 'Explain this result'}
          </button>
        )}
      </div>
      <div aria-live="polite">
        {explain.isError && (
          <p role="alert" className="mt-2 rounded-lg bg-rose-50 px-4 py-2 text-rose-800">
            {describeApiError(explain.error)}
          </p>
        )}
        {e && (
          <>
            <p className="mt-2 text-slate-800">{e.summary}</p>
            <ul className="mt-3 space-y-3" aria-label="Explanations">
              {e.items.map((item, i) => (
                <li key={`${item.code}-${item.invoiceLine}-${i}`}>
                  <p className="font-medium text-slate-900">
                    {DISCREPANCY_INFO[item.code].title}
                    {item.invoiceLine !== null && ` · invoice line ${item.invoiceLine}`}
                  </p>
                  <p className="text-slate-700">{item.cause}</p>
                  <p className="text-slate-700">
                    <span className="font-medium">What you can do:</span> {item.nextStep}
                  </p>
                </li>
              ))}
            </ul>
            <p className="mt-3 text-xs text-slate-500">
              {e.source === 'AI'
                ? `Worded by AI (${e.model}). Its numbers were checked against the matching result, but the result itself is what counts.`
                : `${e.fallback ? `${FALLBACK_REASON[e.fallback]}, so this is the fixed wording. ` : ''}Written from the matching result with fixed sentences, without AI.`}{' '}
              An explanation changes nothing.
            </p>
          </>
        )}
      </div>
    </section>
  );
}
