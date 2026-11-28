import { useState } from 'react';
import { Link } from 'react-router';

import { ErrorBlock, LoadingBlock } from '../../components/Feedback';
import { StatusBadge } from '../../components/StatusBadge';
import { formatMoney, formatQuantity } from '../../lib/decimal';
import { describeApiError, problemCode } from '../../lib/problems';
import type { Invoice } from '../../types/invoice';
import type { Discrepancy, MatchingLine, MatchingResult } from '../../types/matching';
import { DISCREPANCY_INFO } from './discrepancyLabels';
import { ExplanationPanel } from './ExplanationPanel';
import {
  useInvoiceExceptions,
  useMatchingResult,
  useMatchingRuns,
  useRunMatching,
} from './matchingQueries';

interface MatchingSectionProps {
  invoice: Invoice;
  canManage: boolean;
}

/**
 * Three-way matching on the invoice detail (ui-design §4, BR-07): run the deterministic check, see why it matched or
 * not as a line-by-line comparison of invoice, purchase order and receipts, the invoice's exceptions and every run.
 * The result comes only from the backend's rule engine; nothing here decides anything.
 */
export function MatchingSection({ invoice, canManage }: MatchingSectionProps) {
  const runs = useMatchingRuns(invoice.id);
  const run = useRunMatching(invoice.id);
  const [selectedId, setSelectedId] = useState<string>();
  const [effect, setEffect] = useState<{ runId: string; opened: number; resolved: number }>();
  const [error, setError] = useState<string>();

  const latestId = runs.data?.items[0]?.id;
  const shownId = selectedId ?? latestId;
  const result = useMatchingResult(shownId);
  const canRun = canManage && invoice.status === 'DRAFT';

  const onRun = async () => {
    setError(undefined);
    try {
      const fresh = await run.mutateAsync();
      setSelectedId(fresh.id);
      setEffect({
        runId: fresh.id,
        opened: fresh.exceptionsOpened ?? 0,
        resolved: fresh.exceptionsResolved ?? 0,
      });
    } catch (e) {
      setError(
        problemCode(e) === 'INVALID_STATE'
          ? 'Only draft invoices are matched; the last result of a submitted invoice is kept as evidence.'
          : problemCode(e) === 'CONCURRENT_CHANGE'
            ? 'The invoice changed while matching started. Run matching again.'
            : describeApiError(e),
      );
    }
  };

  return (
    <section aria-labelledby="invoice-matching" className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h2 id="invoice-matching" className="font-semibold text-slate-900">
          Three-way matching
        </h2>
        {canRun && (
          <button
            type="button"
            onClick={() => void onRun()}
            disabled={run.isPending}
            className="rounded-lg bg-brand-700 px-4 py-2 text-sm font-medium text-white hover:bg-brand-800 disabled:opacity-60"
          >
            {run.isPending ? 'Matching…' : 'Run matching'}
          </button>
        )}
      </div>

      {invoice.matchStatus === 'OUTDATED' && (
        <p role="status" className="rounded-lg bg-amber-50 px-4 py-2 text-sm text-amber-900">
          The invoice or its purchase order changed after the last run, so that result is outdated.
          {canRun ? ' Run matching again.' : ''}
        </p>
      )}
      {error && (
        <p role="alert" className="rounded-lg bg-rose-50 px-4 py-2 text-sm text-rose-800">
          {error}
        </p>
      )}

      {runs.isPending ? (
        <LoadingBlock label="Loading matching results…" />
      ) : runs.isError ? (
        <ErrorBlock error={runs.error} onRetry={() => void runs.refetch()} />
      ) : runs.data.items.length === 0 ? (
        <p className="text-sm text-slate-600">
          Matching has not run yet.{' '}
          {canRun
            ? 'Run it to compare the invoice with its purchase order and goods receipts.'
            : ''}
        </p>
      ) : result.isPending ? (
        <LoadingBlock label="Loading the matching result…" />
      ) : result.isError ? (
        <ErrorBlock error={result.error} onRetry={() => void result.refetch()} />
      ) : (
        <RunResult
          result={result.data}
          currency={invoice.currency}
          isLatest={result.data.id === latestId}
          effect={effect?.runId === result.data.id ? effect : undefined}
        />
      )}

      <InvoiceExceptions invoiceId={invoice.id} />

      {runs.data && runs.data.items.length > 0 && (
        <details className="rounded-2xl border border-slate-200 bg-white shadow-sm p-4 text-sm">
          <summary className="cursor-pointer font-medium text-slate-900">
            Run history ({runs.data.items.length})
          </summary>
          <table className="mt-3 w-full text-left">
            <caption className="sr-only">Matching runs</caption>
            <thead className="text-slate-600">
              <tr>
                <th scope="col" className="py-1 pr-3 font-medium">
                  Run
                </th>
                <th scope="col" className="py-1 pr-3 font-medium">
                  Result
                </th>
                <th scope="col" className="py-1 pr-3 font-medium">
                  Checked by
                </th>
                <th scope="col" className="py-1 font-medium">
                  <span className="sr-only">View</span>
                </th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {runs.data.items.map((r) => (
                <tr key={r.id}>
                  <td className="py-1 pr-3 tabular-nums">{r.runNumber}</td>
                  <td className="py-1 pr-3">
                    {r.outcome === 'MATCHED'
                      ? 'Matched'
                      : `${r.discrepancyCount} discrepanc${r.discrepancyCount === 1 ? 'y' : 'ies'}`}
                  </td>
                  <td className="py-1 pr-3 text-slate-600">
                    {r.checkedBy?.displayName ?? '—'} · {new Date(r.checkedAt).toLocaleString()}
                  </td>
                  <td className="py-1 text-right">
                    <button
                      type="button"
                      onClick={() => setSelectedId(r.id)}
                      aria-pressed={r.id === shownId}
                      aria-label={`View run ${r.runNumber}`}
                      className="font-medium text-brand-700 hover:underline aria-pressed:text-slate-500 aria-pressed:no-underline"
                    >
                      {r.id === shownId ? 'Shown' : 'View'}
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </details>
      )}
    </section>
  );
}

interface RunResultProps {
  result: MatchingResult;
  currency: string;
  isLatest: boolean;
  effect?: { opened: number; resolved: number };
}

export function RunResult({ result, currency, isLatest, effect }: RunResultProps) {
  const matched = result.outcome === 'MATCHED';
  const headerFindings = result.discrepancies.filter((d) => d.invoiceLine === null);
  const lineFindings = (line: number) => result.discrepancies.filter((d) => d.invoiceLine === line);

  return (
    <div className="space-y-3">
      <div
        role="status"
        aria-label="Matching result"
        className={`rounded-xl border p-4 text-sm ${
          matched ? 'border-emerald-200 bg-emerald-50' : 'border-rose-200 bg-rose-50'
        }`}
      >
        <div className="flex flex-wrap items-center gap-2">
          <StatusBadge
            tone={matched ? 'up' : 'down'}
            label={
              matched
                ? 'Matched'
                : `${result.discrepancies.length} discrepanc${result.discrepancies.length === 1 ? 'y' : 'ies'}`
            }
          />
          <span className="text-slate-700">
            Run {result.runNumber}
            {!isLatest && ' (earlier run)'} · rules v{result.rulesVersion} ·{' '}
            {Number(result.priceTolerancePercent)} % price tolerance · checked by{' '}
            {result.checkedBy?.displayName ?? '—'} on {new Date(result.checkedAt).toLocaleString()}
          </span>
        </div>
        {effect && (effect.opened > 0 || effect.resolved > 0) && (
          <p className="mt-2 text-slate-700">
            {effect.opened > 0 &&
              `${effect.opened} exception${effect.opened === 1 ? '' : 's'} opened. `}
            {effect.resolved > 0 &&
              `${effect.resolved} exception${effect.resolved === 1 ? '' : 's'} resolved by this run.`}
          </p>
        )}
        {matched && (
          <p className="mt-2 text-emerald-900">
            Invoice, purchase order and receipts agree on every rule.
          </p>
        )}
      </div>

      {result.discrepancies.length > 0 && (
        <ul className="space-y-2" aria-label="Discrepancies">
          {[...headerFindings, ...result.discrepancies.filter((d) => d.invoiceLine !== null)].map(
            (d, i) => (
              <DiscrepancyItem key={`${d.code}-${d.invoiceLine}-${i}`} discrepancy={d} />
            ),
          )}
        </ul>
      )}

      {result.discrepancies.length > 0 && <ExplanationPanel key={result.id} result={result} />}

      {result.lines.length > 0 && (
        <div className="overflow-x-auto rounded-2xl border border-slate-200 bg-white shadow-sm">
          <table className="w-full text-left text-sm">
            <caption className="sr-only">Three-way comparison per line</caption>
            <thead className="border-b border-slate-200 bg-slate-50 text-xs uppercase tracking-wide text-slate-500">
              <tr>
                <th scope="col" className="px-3 py-2 font-medium">
                  Line
                </th>
                <th scope="col" className="px-3 py-2 text-right font-medium">
                  Invoiced
                </th>
                <th scope="col" className="px-3 py-2 text-right font-medium">
                  Ordered
                </th>
                <th scope="col" className="px-3 py-2 text-right font-medium">
                  Received
                </th>
                <th scope="col" className="px-3 py-2 text-right font-medium">
                  Billed elsewhere
                </th>
                <th scope="col" className="px-3 py-2 text-right font-medium">
                  Available
                </th>
                <th scope="col" className="px-3 py-2 text-right font-medium">
                  Invoice price
                </th>
                <th scope="col" className="px-3 py-2 text-right font-medium">
                  PO price
                </th>
                <th scope="col" className="px-3 py-2 font-medium">
                  Result
                </th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {result.lines.map((line) => (
                <ComparisonRow
                  key={line.invoiceLine}
                  line={line}
                  findings={lineFindings(line.invoiceLine)}
                  currency={currency}
                />
              ))}
            </tbody>
          </table>
        </div>
      )}
      <p className="text-xs text-slate-500">
        Available = received − quantity already billed on other submitted invoices. Drafts reserve
        nothing.
      </p>
    </div>
  );
}

function DiscrepancyItem({ discrepancy: d }: { discrepancy: Discrepancy }) {
  const info = DISCREPANCY_INFO[d.code];
  return (
    <li className="rounded-xl border border-rose-200 bg-white p-3 text-sm">
      <p className="flex flex-wrap items-center gap-2 font-medium text-slate-900">
        <span>{info.title}</span>
        <span className="rounded bg-slate-100 px-1.5 font-mono text-xs text-slate-600">
          {info.rule} · {d.code}
        </span>
        {d.invoiceLine !== null && (
          <span className="text-xs font-normal text-slate-500">
            invoice line {d.invoiceLine}
            {d.poLine !== null && ` · PO line ${d.poLine}`}
          </span>
        )}
      </p>
      <p className="mt-1 text-slate-700">{d.message}</p>
      {(d.expected || d.actual) && (
        <p className="mt-1 text-xs text-slate-600">
          Expected <span className="font-mono">{d.expected ?? '—'}</span> · found{' '}
          <span className="font-mono">{d.actual ?? '—'}</span>
        </p>
      )}
      <p className="mt-1 text-xs text-slate-500">Next step: {info.fix}</p>
    </li>
  );
}

function ComparisonRow({
  line,
  findings,
  currency,
}: {
  line: MatchingLine;
  findings: Discrepancy[];
  currency: string;
}) {
  const has = (...codes: Discrepancy['code'][]) => findings.some((f) => codes.includes(f.code));
  const flag = (on: boolean) => (on ? 'bg-amber-50 font-semibold text-amber-900' : '');
  const qty = (value: string | null) => (value === null ? '—' : formatQuantity(value));
  const price = (value: string | null) => (value === null ? '—' : formatMoney(value, currency));

  return (
    <tr>
      <td className="px-3 py-2 whitespace-nowrap">
        {line.invoiceLine}
        <span
          className={`block text-xs ${has('LINE_NOT_FOUND') ? 'text-amber-800' : 'text-slate-500'}`}
        >
          {line.poLine === null ? 'no PO line' : `PO line ${line.poLine}`}
        </span>
      </td>
      <td className={`px-3 py-2 text-right tabular-nums ${flag(has('QUANTITY_EXCEEDS_RECEIPTS'))}`}>
        {qty(line.invoicedQuantity)}
      </td>
      <td className="px-3 py-2 text-right tabular-nums">{qty(line.orderedQuantity)}</td>
      <td className={`px-3 py-2 text-right tabular-nums ${flag(has('MISSING_GOODS_RECEIPT'))}`}>
        {qty(line.receivedQuantity)}
      </td>
      <td className="px-3 py-2 text-right tabular-nums">{qty(line.previouslyBilledQuantity)}</td>
      <td className={`px-3 py-2 text-right tabular-nums ${flag(has('QUANTITY_EXCEEDS_RECEIPTS'))}`}>
        {qty(line.availableQuantity)}
      </td>
      <td
        className={`px-3 py-2 text-right whitespace-nowrap tabular-nums ${flag(has('UNIT_PRICE_MISMATCH'))}`}
      >
        {price(line.invoiceUnitPrice)}
      </td>
      <td
        className={`px-3 py-2 text-right whitespace-nowrap tabular-nums ${flag(has('UNIT_PRICE_MISMATCH'))}`}
      >
        {price(line.poUnitPrice)}
      </td>
      <td className="px-3 py-2">
        <StatusBadge
          tone={line.outcome === 'MATCHED' ? 'up' : 'down'}
          label={line.outcome === 'MATCHED' ? 'OK' : 'Discrepancy'}
        />
      </td>
    </tr>
  );
}

function InvoiceExceptions({ invoiceId }: { invoiceId: string }) {
  const exceptions = useInvoiceExceptions(invoiceId);
  if (exceptions.isPending || exceptions.isError || exceptions.data.items.length === 0) return null;
  const open = exceptions.data.items.filter((e) => e.status === 'OPEN');
  const resolved = exceptions.data.items.filter((e) => e.status === 'RESOLVED');

  return (
    <div className="rounded-2xl border border-slate-200 bg-white shadow-sm p-4 text-sm">
      <h3 className="font-medium text-slate-900">
        Exceptions of this invoice: {open.length} open, {resolved.length} resolved
      </h3>
      <ul className="mt-2 space-y-1">
        {[...open, ...resolved].map((e) => (
          <li key={e.id} className="flex flex-wrap items-center gap-2">
            <StatusBadge
              tone={e.status === 'OPEN' ? 'down' : 'neutral'}
              label={e.status === 'OPEN' ? 'Open' : 'Resolved'}
            />
            <Link to={`/app/exceptions/${e.id}`} className="text-brand-800 hover:underline">
              {DISCREPANCY_INFO[e.code].title}
            </Link>
            {e.invoiceLine !== null && (
              <span className="text-xs text-slate-500">line {e.invoiceLine}</span>
            )}
            {e.noteCount > 0 && (
              <span className="text-xs text-slate-500">
                · {e.noteCount} note{e.noteCount === 1 ? '' : 's'}
              </span>
            )}
          </li>
        ))}
      </ul>
      {open.length > 0 && (
        <p className="mt-2 text-xs text-slate-500">
          Open exceptions block submission. They clear only when the data is corrected and matching
          runs again.
        </p>
      )}
    </div>
  );
}
