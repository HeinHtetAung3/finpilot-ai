import { ArrowRight } from 'lucide-react';
import { useState } from 'react';
import { Link, useNavigate, useParams, useSearchParams } from 'react-router';

import { ErrorBlock, LoadingBlock, ReadOnlyNotice } from '../../components/Feedback';
import { TabPanel, Tabs } from '../../components/Tabs';
import { ApiError } from '../../lib/apiClient';
import { compareAmounts, formatMoney, formatQuantity, sumAmounts } from '../../lib/decimal';
import { describeApiError, problemCode } from '../../lib/problems';
import type { Invoice } from '../../types/invoice';
import { InvoiceApproval } from '../approvals/InvoiceApproval';
import { DISCREPANCY_INFO } from '../matching/discrepancyLabels';
import { useInvoiceExceptions } from '../matching/matchingQueries';
import { MatchingSection } from '../matching/MatchingSection';
import { useHasRole } from '../session/roles';
import { InvoiceStatusBadge, MatchStatusBadge } from './InvoiceBadges';
import { InvoiceDocuments } from './InvoiceDocuments';
import { useDiscardInvoice, useInvoice, useInvoiceHistory } from './invoiceQueries';
import { INVOICE_STATUS_DISPLAY } from './invoiceStatus';
import { useConfirm } from '../../components/ui';

/**
 * `/app/invoices/:id`: the invoice as printed, in tabs (the tab is in the URL, `?tab=`): an overview with the
 * information, the matching result and the approval workflow; the lines with the PO lines they bill and the server's
 * line total against the stated amounts; matching; documents; the audit history. Drafts can be edited; a draft that
 * was never submitted can be discarded.
 */
const TAB_KEYS = ['overview', 'lines', 'matching', 'documents', 'history'] as const;
type TabKey = (typeof TAB_KEYS)[number];

export function InvoiceDetailPage() {
  const { id = '' } = useParams();
  const invoice = useInvoice(id);
  const exceptions = useInvoiceExceptions(id);
  const [params, setParams] = useSearchParams();
  const requested = params.get('tab');
  const tab: TabKey = TAB_KEYS.includes(requested as TabKey) ? (requested as TabKey) : 'overview';
  const selectTab = (key: TabKey) =>
    setParams(key === 'overview' ? {} : { tab: key }, { replace: true });
  const openExceptions = exceptions.data?.items.filter((e) => e.status === 'OPEN').length;
  const canManage = useHasRole('AP_CLERK');
  const [blockedRunId, setBlockedRunId] = useState<string>();

  if (invoice.isPending) return <LoadingBlock label="Loading invoice…" />;
  if (invoice.isError) {
    return (
      <div className="space-y-4">
        {invoice.error instanceof ApiError && invoice.error.status === 404 ? (
          <div className="py-8 text-center">
            <h1 className="text-xl font-bold text-slate-900">Invoice not found</h1>
            <p className="mt-2 text-slate-600">It does not exist in your demo workspace.</p>
          </div>
        ) : (
          <ErrorBlock error={invoice.error} onRetry={() => void invoice.refetch()} />
        )}
        <Link to="/app/invoices" className="font-medium text-brand-700 hover:underline">
          Back to invoices
        </Link>
      </div>
    );
  }

  const inv = invoice.data;
  return (
    <div className="max-w-5xl space-y-6">
      <Link to="/app/invoices" className="text-sm font-medium text-brand-700 hover:underline">
        ← Invoices
      </Link>
      <div className="flex flex-wrap items-start justify-between gap-4">
        <div>
          <h1 className="flex flex-wrap items-center gap-3 text-2xl font-bold tracking-tight text-slate-900">
            <span className="font-mono">{inv.reference}</span>
            <InvoiceStatusBadge status={inv.status} />
            <MatchStatusBadge status={inv.matchStatus} />
          </h1>
          <p className="mt-1 text-sm text-slate-600">
            <Link
              to={`/app/suppliers/${inv.supplier.id}`}
              className="text-brand-800 hover:underline"
            >
              {inv.supplier.name}
            </Link>{' '}
            · invoice no. <span className="font-mono">{inv.invoiceNumber}</span>
          </p>
        </div>
        {canManage && inv.status === 'DRAFT' && <DraftActions invoice={inv} />}
      </div>

      {!canManage && (
        <ReadOnlyNotice>
          Switch to the AP Clerk or Finance Manager identity to change invoices.
        </ReadOnlyNotice>
      )}

      {inv.possibleDuplicates.length > 0 && (
        <div
          role="alert"
          className="rounded-lg border border-amber-200 bg-amber-50 p-3 text-sm text-amber-900"
        >
          <p className="font-medium">Possible duplicate</p>
          <p className="mt-1">
            {inv.supplier.name} has{' '}
            {inv.possibleDuplicates.length === 1 ? 'another invoice' : 'other invoices'} with the
            same number:{' '}
            {inv.possibleDuplicates.map((d, i) => (
              <span key={d.id}>
                {i > 0 && ', '}
                <Link to={`/app/invoices/${d.id}`} className="font-mono font-medium underline">
                  {d.reference}
                </Link>{' '}
                ({INVOICE_STATUS_DISPLAY[d.status].label.toLowerCase()})
              </span>
            ))}
            . Only one of them can ever be submitted; matching will report the duplicate.
          </p>
        </div>
      )}

      <Tabs
        label="Invoice sections"
        items={[
          { key: 'overview', label: 'Overview' },
          { key: 'lines', label: 'Line items' },
          { key: 'matching', label: 'Matching', count: openExceptions },
          { key: 'documents', label: 'Documents' },
          { key: 'history', label: 'History' },
        ]}
        selected={tab}
        onSelect={selectTab}
      >
        {(panel) => (
          <TabPanel panel={panel}>
            {tab === 'overview' && (
              <div className="space-y-6">
                <div className="grid gap-4 lg:grid-cols-2">
                  <InvoiceInformation invoice={inv} />
                  <MatchingSummary invoice={inv} onOpen={() => selectTab('matching')} />
                </div>
                <InvoiceApproval
                  invoice={inv}
                  canManage={canManage}
                  onBlocked={(run) => {
                    setBlockedRunId(run.id);
                    selectTab('matching');
                  }}
                />
              </div>
            )}
            {tab === 'lines' && <LinesAndTotals invoice={inv} />}
            {/* Remounted after a blocked submission, so it shows the run that blocked it. */}
            {tab === 'matching' && (
              <MatchingSection key={blockedRunId} invoice={inv} canManage={canManage} />
            )}
            {tab === 'documents' && <InvoiceDocuments invoice={inv} canManage={canManage} />}
            {tab === 'history' && <History invoiceId={inv.id} />}
          </TabPanel>
        )}
      </Tabs>
    </div>
  );
}

function InvoiceInformation({ invoice: inv }: { invoice: Invoice }) {
  return (
    <section
      aria-labelledby="invoice-details"
      className="rounded-2xl border border-slate-200 bg-white p-5 shadow-sm"
    >
      <h2 id="invoice-details" className="font-semibold text-slate-900">
        Invoice information
      </h2>
      <dl className="mt-3 grid grid-cols-[auto_1fr] gap-x-6 gap-y-2 text-sm">
        <dt className="text-slate-500">Supplier</dt>
        <dd>
          <Link to={`/app/suppliers/${inv.supplier.id}`} className="text-brand-800 hover:underline">
            {inv.supplier.name}
          </Link>
        </dd>
        <dt className="text-slate-500">Total (stated)</dt>
        <dd className="font-semibold tabular-nums">{formatMoney(inv.totalAmount, inv.currency)}</dd>
        <dt className="text-slate-500">Purchase order</dt>
        <dd>
          {inv.purchaseOrder ? (
            <Link
              to={`/app/purchase-orders/${inv.purchaseOrder.id}`}
              className="font-mono text-brand-800 hover:underline"
            >
              {inv.purchaseOrder.poNumber}
            </Link>
          ) : (
            'None (matching will report it)'
          )}
        </dd>
        <dt className="text-slate-500">Invoice date</dt>
        <dd>{inv.invoiceDate}</dd>
        <dt className="text-slate-500">Due date</dt>
        <dd>{inv.dueDate ?? '—'}</dd>
        <dt className="text-slate-500">Currency</dt>
        <dd>{inv.currency}</dd>
        <dt className="text-slate-500">Source</dt>
        <dd>
          {inv.source === 'AI_EXTRACTION' ? 'Reviewed reading of a document' : 'Entered manually'}
        </dd>
        <dt className="text-slate-500">Revision</dt>
        <dd>{inv.revision}</dd>
        <dt className="text-slate-500">Notes</dt>
        <dd className="whitespace-pre-line">{inv.notes ?? '—'}</dd>
      </dl>
    </section>
  );
}

/** The latest matching result in short; the Matching tab has the full comparison. */
function MatchingSummary({ invoice: inv, onOpen }: { invoice: Invoice; onOpen: () => void }) {
  const exceptions = useInvoiceExceptions(inv.id);
  const open = exceptions.data?.items.filter((e) => e.status === 'OPEN') ?? [];
  const tone =
    inv.matchStatus === 'EXCEPTION'
      ? 'border-rose-200 bg-rose-50/40'
      : inv.matchStatus === 'MATCHED'
        ? 'border-emerald-200 bg-emerald-50/40'
        : 'border-slate-200 bg-white';
  return (
    <section
      aria-labelledby="invoice-matching-summary"
      className={`flex flex-col rounded-2xl border p-5 shadow-sm ${tone}`}
    >
      <h2 id="invoice-matching-summary" className="font-semibold text-slate-900">
        Matching result
      </h2>
      <div className="mt-3">
        <MatchStatusBadge status={inv.matchStatus} />
      </div>
      {open.length > 0 ? (
        <ul className="mt-3 list-inside list-disc space-y-1 text-sm text-rose-900">
          {open.map((e) => (
            <li key={e.id}>
              {DISCREPANCY_INFO[e.code].title}
              {e.invoiceLine !== null && ` (line ${e.invoiceLine})`}
            </li>
          ))}
        </ul>
      ) : (
        <p className="mt-3 text-sm text-slate-600">
          {inv.matchStatus === 'MATCHED'
            ? 'Invoice, purchase order and receipts agree on every rule.'
            : inv.matchStatus === 'NOT_RUN'
              ? 'Matching has not run yet.'
              : inv.matchStatus === 'OUTDATED'
                ? 'The data changed after the last run; run matching again.'
                : 'No open exceptions.'}
        </p>
      )}
      <button
        type="button"
        onClick={onOpen}
        className="mt-auto inline-flex items-center gap-1 pt-4 text-sm font-medium text-brand-700 hover:underline"
      >
        View matching details <ArrowRight aria-hidden="true" className="h-4 w-4" />
      </button>
    </section>
  );
}

function LinesAndTotals({ invoice: inv }: { invoice: Invoice }) {
  const subtotalOk = compareAmounts(inv.linesTotal, inv.subtotalAmount) === 0;
  const totalOk =
    compareAmounts(sumAmounts([inv.subtotalAmount, inv.taxAmount]), inv.totalAmount) === 0;
  const money = (amount: string) => formatMoney(amount, inv.currency);

  return (
    <section aria-labelledby="invoice-lines" className="space-y-2">
      <h2 id="invoice-lines" className="font-semibold text-slate-900">
        Lines
      </h2>
      <div className="overflow-x-auto rounded-2xl border border-slate-200 bg-white shadow-sm">
        <table className="w-full text-left text-sm">
          <caption className="sr-only">Invoice lines</caption>
          <thead className="border-b border-slate-200 bg-slate-50 text-xs uppercase tracking-wide text-slate-500">
            <tr>
              <th scope="col" className="px-4 py-2 font-medium">
                #
              </th>
              <th scope="col" className="px-4 py-2 font-medium">
                Item
              </th>
              <th scope="col" className="px-4 py-2 font-medium">
                PO line
              </th>
              <th scope="col" className="px-4 py-2 text-right font-medium">
                Quantity
              </th>
              <th scope="col" className="px-4 py-2 text-right font-medium">
                Unit price
              </th>
              <th scope="col" className="px-4 py-2 text-right font-medium">
                Amount
              </th>
            </tr>
          </thead>
          <tbody className="divide-y divide-slate-100">
            {inv.lines.map((line) => {
              const otherOrder =
                line.purchaseOrderLine !== null &&
                line.purchaseOrderLine.purchaseOrderId !== inv.purchaseOrder?.id;
              return (
                <tr key={line.id}>
                  <td className="px-4 py-2 tabular-nums">{line.lineNumber}</td>
                  <td className="px-4 py-2">{line.description}</td>
                  <td className="px-4 py-2">
                    {line.purchaseOrderLine ? (
                      <>
                        Line {line.purchaseOrderLine.lineNumber}
                        {otherOrder && (
                          <span className="block text-xs text-amber-800">of another order</span>
                        )}
                      </>
                    ) : (
                      <span className="text-slate-500">Not linked</span>
                    )}
                  </td>
                  <td className="px-4 py-2 text-right whitespace-nowrap tabular-nums">
                    {formatQuantity(line.quantity)}
                  </td>
                  <td className="px-4 py-2 text-right whitespace-nowrap tabular-nums">
                    {money(line.unitPrice)}
                  </td>
                  <td className="px-4 py-2 text-right whitespace-nowrap tabular-nums">
                    {money(line.lineAmount)}
                  </td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>

      <div className="ml-auto max-w-sm rounded-2xl border border-slate-200 bg-white shadow-sm p-4 text-sm">
        <h3 className="sr-only">Totals</h3>
        <dl className="grid grid-cols-[1fr_auto] gap-x-4 gap-y-1 tabular-nums">
          <dt className="text-slate-500">Lines total (computed)</dt>
          <dd className="text-right">{money(inv.linesTotal)}</dd>
          <dt className="text-slate-500">Subtotal (stated)</dt>
          <dd className={`text-right ${subtotalOk ? '' : 'font-medium text-amber-800'}`}>
            {money(inv.subtotalAmount)}
          </dd>
          <dt className="text-slate-500">Tax (stated)</dt>
          <dd className="text-right">{money(inv.taxAmount)}</dd>
          <dt className="font-semibold text-slate-900">Total (stated)</dt>
          <dd className={`text-right font-semibold ${totalOk ? '' : 'text-amber-800'}`}>
            {money(inv.totalAmount)}
          </dd>
        </dl>
        <p role="status" className="mt-2 text-xs text-slate-600">
          {subtotalOk && totalOk
            ? '✓ The stated amounts add up.'
            : `⚠ ${!subtotalOk ? 'The lines do not add up to the stated subtotal. ' : ''}${
                !totalOk ? 'Subtotal + tax does not equal the stated total. ' : ''
              }Matching will report a total mismatch.`}
        </p>
      </div>
    </section>
  );
}

function DraftActions({ invoice }: { invoice: Invoice }) {
  const navigate = useNavigate();
  const discard = useDiscardInvoice(invoice.id);
  const confirm = useConfirm();
  const [error, setError] = useState<string>();

  const onDiscard = async () => {
    const ok = await confirm({
      title: `Discard draft ${invoice.reference}?`,
      message: 'This deletes the draft and its lines.',
      confirmLabel: 'Discard draft',
      tone: 'danger',
    });
    if (!ok) return;
    setError(undefined);
    try {
      await discard.mutateAsync();
      navigate('/app/invoices');
    } catch (e) {
      setError(
        problemCode(e) === 'INVALID_STATE'
          ? 'This invoice is no longer a draft.'
          : describeApiError(e),
      );
    }
  };

  return (
    <div className="space-y-2">
      <div className="flex flex-wrap gap-2">
        <Link
          to={`/app/invoices/${invoice.id}/edit`}
          className="rounded-lg bg-brand-700 px-4 py-2 text-sm font-medium text-white hover:bg-brand-800"
        >
          Edit
        </Link>
        {invoice.revision === 1 && (
          <button
            type="button"
            onClick={() => void onDiscard()}
            disabled={discard.isPending}
            className="rounded-lg border border-rose-300 px-4 py-2 text-sm font-medium text-rose-800 hover:bg-rose-50 disabled:opacity-60"
          >
            Discard draft
          </button>
        )}
      </div>
      {invoice.revision > 1 && (
        <p className="text-xs text-slate-500">
          Submitted before, so it keeps its approval history and cannot be discarded.
        </p>
      )}
      {error && (
        <p role="alert" className="text-sm text-rose-700">
          {error}
        </p>
      )}
    </div>
  );
}

const ACTION_LABELS: Record<string, string> = {
  INVOICE_CREATED: 'Created',
  INVOICE_UPDATED: 'Updated',
  INVOICE_MATCHED: 'Matching run',
  DISCREPANCIES_EXPLAINED: 'Discrepancies explained',
  INVOICE_DOCUMENT_ATTACHED: 'Document attached',
  INVOICE_DOCUMENT_REMOVED: 'Document removed',
  INVOICE_SUBMITTED: 'Submitted',
  INVOICE_SUBMISSION_BLOCKED: 'Submission blocked',
  INVOICE_APPROVED: 'Approved',
  INVOICE_REJECTED: 'Rejected',
  INVOICE_REVISED: 'Revised',
  INVOICE_PAYMENT_READY: 'Payment-ready',
};

function History({ invoiceId }: { invoiceId: string }) {
  const history = useInvoiceHistory(invoiceId);

  return (
    <section aria-labelledby="invoice-history" className="space-y-2">
      <h2 id="invoice-history" className="font-semibold text-slate-900">
        History
      </h2>
      {history.isPending ? (
        <LoadingBlock label="Loading history…" />
      ) : history.isError ? (
        <ErrorBlock error={history.error} onRetry={() => void history.refetch()} />
      ) : history.data.length === 0 ? (
        <p className="text-sm text-slate-600">
          Created with the demo data (no actions by a demo identity yet).
        </p>
      ) : (
        <ol className="space-y-3 rounded-2xl border border-slate-200 bg-white shadow-sm p-4 text-sm">
          {history.data.map((entry, index) => (
            <li key={`${entry.occurredAt}-${index}`}>
              <p>
                <span className="font-medium text-slate-900">
                  {ACTION_LABELS[entry.action] ?? entry.action}
                </span>{' '}
                by {entry.actorDisplayName} ·{' '}
                <time dateTime={entry.occurredAt} className="text-slate-500">
                  {new Date(entry.occurredAt).toLocaleString()}
                </time>
              </p>
              <p className="text-slate-600">{entry.summary}</p>
              {Object.keys(entry.changes).length > 0 && (
                <ul className="mt-1 list-inside list-disc text-xs text-slate-600">
                  {Object.entries(entry.changes).map(([field, change]) => (
                    <li key={field}>
                      <span className="font-mono">{field}</span>: {change.from ?? '—'} →{' '}
                      {change.to ?? '—'}
                    </li>
                  ))}
                </ul>
              )}
            </li>
          ))}
        </ol>
      )}
    </section>
  );
}
