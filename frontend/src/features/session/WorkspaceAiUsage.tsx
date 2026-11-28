import { ErrorBlock } from '../../components/Feedback';
import { Skeleton } from '../../components/ui';
import type { AiFeatureUsage } from '../../types/aiUsage';
import { useAiUsage } from '../assistant/aiUsageQueries';

function describe(feature: AiFeatureUsage): string {
  const left =
    feature.limit !== null && feature.remaining !== null
      ? `${feature.remaining} of ${feature.limit} left`
      : 'no limit';
  switch (feature.mode) {
    case 'AI':
      return `AI · ${left}`;
    case 'DEMO':
      return `Demo reader, not AI · ${left}`;
    case 'RULES':
      return 'Fixed rules, without AI · no limit';
    case 'OFF':
      return 'Not available';
  }
}

/** The AI usage of this workspace (ui-design §12.6 D4): who answers each AI feature and what is left. */
export function WorkspaceAiUsage() {
  const usage = useAiUsage();
  return (
    <section
      aria-labelledby="workspace-ai"
      className="rounded-2xl border border-line bg-card p-5 shadow-sm"
    >
      <h2 id="workspace-ai" className="font-semibold text-ink">
        AI in this workspace
      </h2>
      <p className="mt-1 text-sm text-ink-muted">
        AI only suggests: it reads documents and words answers. Matching and approvals never use it.
      </p>
      {usage.isPending ? (
        <div role="status" aria-busy="true" className="mt-3 space-y-2">
          <span className="sr-only">Loading AI usage…</span>
          <Skeleton className="h-4 w-2/3" />
          <Skeleton className="h-4 w-1/2" />
        </div>
      ) : usage.isError ? (
        <div className="mt-3">
          <ErrorBlock error={usage.error} onRetry={() => void usage.refetch()} />
        </div>
      ) : (
        <dl
          aria-label="AI usage"
          className="mt-3 grid grid-cols-[auto_1fr] gap-x-4 gap-y-1 text-sm"
        >
          <dt className="text-ink-muted">Document reading</dt>
          <dd>{describe(usage.data.documentReading)}</dd>
          <dt className="text-ink-muted">Matching explanations</dt>
          <dd>{describe(usage.data.explanations)}</dd>
          <dt className="text-ink-muted">Assistant questions</dt>
          <dd>{describe(usage.data.assistant)}</dd>
        </dl>
      )}
    </section>
  );
}

/** What this demo deliberately does not do, so nobody mistakes it for a finance system. */
export function DemoLimitations() {
  return (
    <section
      aria-labelledby="workspace-limits"
      className="rounded-2xl border border-line bg-card p-5 shadow-sm"
    >
      <h2 id="workspace-limits" className="font-semibold text-ink">
        What this demo does not do
      </h2>
      <ul className="mt-3 list-inside list-disc space-y-1 text-sm text-ink-muted">
        <li>No real money moves: "payment-ready" is a status only, nothing is paid.</li>
        <li>No real suppliers, documents or people: every record is synthetic.</li>
        <li>No e-mails or messages are sent, and nothing leaves the demo.</li>
        <li>No export or download of reports.</li>
        <li>No manual way to close an exception: correct the data and match again.</li>
        <li>No accounts or passwords: identities are switched, not signed in.</li>
        <li>Data lasts only as long as this workspace; it is deleted when it expires.</li>
      </ul>
    </section>
  );
}
