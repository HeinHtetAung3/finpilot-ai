import { useState, type ReactNode } from 'react';
import { Link, useNavigate, useParams } from 'react-router';

import { DocumentPreview } from '../../components/DocumentPreview';
import { ErrorBlock, LoadingBlock, ReadOnlyNotice } from '../../components/Feedback';
import { StatusBadge, type StatusTone } from '../../components/StatusBadge';
import { ApiError } from '../../lib/apiClient';
import { describeApiError, problemCode } from '../../lib/problems';
import type { ExtractedField, Extraction } from '../../types/extraction';
import { InvoiceForm } from '../invoices/InvoiceForm';
import { toInvoiceRequest } from '../invoices/invoiceSchema';
import { usePurchaseOrder, usePurchaseOrders } from '../purchaseOrders/purchaseOrderQueries';
import { useHasRole } from '../session/roles';
import { useSuppliers } from '../suppliers/supplierQueries';
import { extractionPreviewUrl } from './extractionApi';
import {
  CONFIDENCE_LABELS,
  fieldLabel,
  fieldNotes,
  findOrder,
  findSupplier,
  needsCheck,
  toFormValues,
  valueOf,
} from './extractionPrefill';
import { useConfirmExtraction, useDiscardExtraction, useExtraction } from './extractionQueries';
import { DateDisplay, PageHeader, useConfirm } from '../../components/ui';
import { ReadingSteps } from './ReadingSteps';

const CONFIDENCE_TONES: Record<ExtractedField['confidenceLevel'], StatusTone> = {
  HIGH: 'up',
  MEDIUM: 'neutral',
  LOW: 'warn',
  UNKNOWN: 'warn',
};
const REVIEW_LABELS: Record<ExtractedField['reviewState'], string> = {
  UNREVIEWED: '—',
  ACCEPTED: 'Accepted',
  CORRECTED: 'Corrected',
  REJECTED: 'Not used',
};

/**
 * `/app/extractions/:id` (ui-design §10): the document next to an editable invoice filled with what was read. Values
 * the reader was unsure about must be ticked off against the document before Confirm is enabled; the confirmed
 * invoice passes the same server rules as manual entry.
 */
export function ExtractionDetailPage() {
  const { id = '' } = useParams();
  const extraction = useExtraction(id);
  const canManage = useHasRole('AP_CLERK');
  const [notice, setNotice] = useState<string>();

  if (extraction.isPending) return <LoadingBlock label="Loading reading…" />;
  if (extraction.isError) {
    return (
      <div className="space-y-4">
        {extraction.error instanceof ApiError && extraction.error.status === 404 ? (
          <div className="py-8 text-center">
            <h1 className="text-xl font-bold text-slate-900">Reading not found</h1>
            <p className="mt-2 text-slate-600">It does not exist in your demo workspace.</p>
          </div>
        ) : (
          <ErrorBlock error={extraction.error} onRetry={() => void extraction.refetch()} />
        )}
        <Link to="/app/extractions" className="font-medium text-brand-700 hover:underline">
          Back to readings
        </Link>
      </div>
    );
  }

  const e = extraction.data;
  const waiting = e.status === 'SUCCEEDED' && e.reviewStatus === 'NOT_REVIEWED';

  return (
    <div className="space-y-6">
      <PageHeader
        breadcrumbs={[
          { label: 'Document readings', to: '/app/extractions' },
          { label: e.filename },
        ]}
        title={
          <span className="break-words">{`${waiting ? 'Review' : 'Reading of'} ${e.filename}`}</span>
        }
        description={
          <>
            Read for {e.requestedBy} on <DateDisplay value={e.createdAt} /> by{' '}
            {e.simulated ? 'the demo reader (fixed results, not AI)' : `${e.provider} ${e.model}`}
          </>
        }
      />

      {(e.status === 'PENDING' || waiting || e.reviewStatus === 'CONFIRMED') && (
        <ReadingSteps
          current={e.status === 'PENDING' ? 2 : waiting ? 3 : 4}
          done={e.reviewStatus === 'CONFIRMED'}
        />
      )}

      {notice && (
        <p role="alert" className="rounded-lg bg-rose-50 px-4 py-2 text-sm text-rose-800">
          {notice}
        </p>
      )}

      {e.status === 'PENDING' ? (
        <p role="status" className="rounded-lg bg-slate-100 px-4 py-3 text-sm text-slate-700">
          The document is being read…
        </p>
      ) : e.status !== 'SUCCEEDED' ? (
        <div
          role="status"
          className="space-y-2 rounded-xl border border-amber-200 bg-amber-50 p-4 text-sm text-amber-900"
        >
          <p className="font-medium">The document was not read.</p>
          <p>{e.errorMessage}</p>
          <p className="flex flex-wrap gap-4">
            {canManage && <ManualLink />}
            <Link to="/app/extractions" className="font-medium text-brand-800 underline">
              Try another document
            </Link>
          </p>
        </div>
      ) : waiting ? (
        canManage ? (
          <Review
            key={e.id}
            extraction={e}
            onOutdated={(message) => {
              setNotice(message);
              void extraction.refetch();
            }}
          />
        ) : (
          <>
            <ReadOnlyNotice>
              Switch to the AP Clerk or Finance Manager identity to review this reading.
            </ReadOnlyNotice>
            <SideBySide extraction={e}>
              <FieldTable extraction={e} />
            </SideBySide>
          </>
        )
      ) : (
        <div className="space-y-4">
          <p
            role="status"
            className="rounded-lg border border-slate-200 bg-white px-4 py-3 text-sm text-slate-700"
          >
            {e.reviewStatus === 'DISCARDED' ? (
              <>Discarded by {e.reviewedBy}; no invoice was created.</>
            ) : e.invoice ? (
              <>
                Confirmed by {e.reviewedBy} as{' '}
                <Link
                  to={`/app/invoices/${e.invoice.id}`}
                  className="font-mono text-brand-800 hover:underline"
                >
                  {e.invoice.reference}
                </Link>
                .
              </>
            ) : (
              <>Confirmed by {e.reviewedBy}; the draft was discarded later.</>
            )}
          </p>
          <FieldTable extraction={e} />
        </div>
      )}
    </div>
  );
}

function ManualLink() {
  return (
    <Link to="/app/invoices/new" className="font-medium text-brand-800 underline">
      Enter the invoice manually
    </Link>
  );
}

function SideBySide({ extraction: e, children }: { extraction: Extraction; children: ReactNode }) {
  return (
    <div className="grid items-start gap-6 lg:grid-cols-2">
      <section aria-label="Document" className="min-w-0 lg:sticky lg:top-4">
        {e.documentAvailable ? (
          <DocumentPreview
            filename={e.filename}
            mediaType={e.mediaType}
            url={extractionPreviewUrl(e.id)}
          />
        ) : (
          <p className="text-sm text-slate-600">The document is no longer available.</p>
        )}
      </section>
      <div className="min-w-0 space-y-6">{children}</div>
    </div>
  );
}

function Review({
  extraction: e,
  onOutdated,
}: {
  extraction: Extraction;
  onOutdated: (message: string) => void;
}) {
  const navigate = useNavigate();
  const confirm = useConfirmExtraction(e.id);
  const discard = useDiscardExtraction(e.id);
  const ask = useConfirm();
  const [checked, setChecked] = useState<ReadonlySet<string>>(new Set());
  const [error, setError] = useState<string>();

  // Link the read names to this workspace's records (exact matches only) before the form opens.
  const suppliers = useSuppliers({ status: 'ACTIVE', size: 100, sort: 'name' });
  const supplier = findSupplier(suppliers.data?.items ?? [], valueOf(e, 'supplierName'));
  const orders = usePurchaseOrders({ supplierId: supplier?.id });
  const orderSummary = supplier
    ? findOrder(orders.data?.items ?? [], valueOf(e, 'purchaseOrderNumber'))
    : undefined;
  const order = usePurchaseOrder(orderSummary?.id ?? '', orderSummary !== undefined);
  // `isPlaceholderData`: the list of the previous supplier filter must not be searched.
  const loading =
    suppliers.isPending ||
    orders.isPending ||
    orders.isPlaceholderData ||
    (orderSummary !== undefined && order.isPending);

  const toCheck = e.fields.filter(needsCheck);
  const open = toCheck.filter((f) => !checked.has(f.path)).length;

  const toggle = (path: string) =>
    setChecked((current) => {
      const next = new Set(current);
      if (!next.delete(path)) next.add(path);
      return next;
    });

  const onDiscard = async () => {
    const ok = await ask({
      title: 'Discard this reading?',
      message: 'The uploaded document is deleted.',
      confirmLabel: 'Discard reading',
      tone: 'danger',
    });
    if (!ok) return;
    setError(undefined);
    try {
      await discard.mutateAsync();
      navigate('/app/extractions');
    } catch (problem) {
      if (problemCode(problem) === 'INVALID_STATE') onOutdated(ALREADY_REVIEWED);
      else setError(describeApiError(problem));
    }
  };

  return (
    <SideBySide extraction={e}>
      <p
        role="note"
        className="rounded-lg border border-amber-200 bg-amber-50 p-3 text-sm text-amber-900"
      >
        <span className="font-medium">
          {e.simulated ? 'Example suggestions:' : 'AI suggestions:'}
        </span>{' '}
        you are responsible for the values you confirm.
      </p>

      {toCheck.length > 0 && (
        <fieldset className="rounded-xl border border-amber-200 bg-white p-4 text-sm">
          <legend className="px-1 font-semibold text-slate-900">
            Check these against the document
          </legend>
          <ul className="space-y-2">
            {toCheck.map((f) => (
              <li key={f.path}>
                <label className="flex items-start gap-2">
                  <input
                    type="checkbox"
                    checked={checked.has(f.path)}
                    onChange={() => toggle(f.path)}
                    className="mt-1"
                  />
                  <span>
                    <span className="font-medium">{fieldLabel(f.path)}</span>:{' '}
                    {f.value === null ? 'not found' : `read as “${f.value}”`}{' '}
                    <StatusBadge
                      tone={CONFIDENCE_TONES[f.confidenceLevel]}
                      label={CONFIDENCE_LABELS[f.confidenceLevel]}
                    />
                  </span>
                </label>
              </li>
            ))}
          </ul>
          <p role="status" className="mt-3 text-xs text-slate-600">
            {open === 0
              ? 'All unsure values are checked.'
              : `${open} of ${toCheck.length} still to check before you can confirm.`}
          </p>
        </fieldset>
      )}

      {error && (
        <p role="alert" className="rounded-lg bg-rose-50 px-4 py-2 text-sm text-rose-800">
          {error}
        </p>
      )}

      {suppliers.isError || orders.isError || order.isError ? (
        <ErrorBlock
          error={suppliers.error ?? orders.error ?? order.error}
          onRetry={() => {
            void suppliers.refetch();
            void orders.refetch();
            if (orderSummary) void order.refetch();
          }}
        />
      ) : loading ? (
        <LoadingBlock label="Preparing the form…" />
      ) : (
        <InvoiceForm
          defaultValues={toFormValues(e, supplier, order.data)}
          fieldNotes={fieldNotes(e)}
          submitLabel="Confirm as draft"
          submitDisabled={open > 0}
          onCancel={() => navigate('/app/extractions')}
          onSubmit={async (values) => {
            try {
              const confirmed = await confirm.mutateAsync(toInvoiceRequest(values));
              navigate(
                confirmed.invoice ? `/app/invoices/${confirmed.invoice.id}` : '/app/invoices',
              );
            } catch (problem) {
              if (problemCode(problem) !== 'INVALID_STATE') throw problem;
              onOutdated(ALREADY_REVIEWED);
            }
          }}
        />
      )}

      <p className="flex flex-wrap items-center gap-4 text-sm">
        <button
          type="button"
          onClick={() => void onDiscard()}
          disabled={discard.isPending}
          className="rounded-lg border border-rose-300 px-4 py-2 font-medium text-rose-800 hover:bg-rose-50 disabled:opacity-60"
        >
          Discard reading
        </button>
        <ManualLink />
      </p>
    </SideBySide>
  );
}

const ALREADY_REVIEWED = 'This reading was already reviewed. The current state is shown now.';

function FieldTable({ extraction: e }: { extraction: Extraction }) {
  const reviewed = e.reviewStatus === 'CONFIRMED';
  return (
    <div className="overflow-x-auto rounded-2xl border border-slate-200 bg-white shadow-sm">
      <table className="w-full text-left text-sm">
        <caption className="sr-only">Values read from the document</caption>
        <thead className="border-b border-slate-200 bg-slate-50 text-xs uppercase tracking-wide text-slate-500">
          <tr>
            <th scope="col" className="px-3 py-2 font-medium">
              Field
            </th>
            <th scope="col" className="px-3 py-2 font-medium">
              Read
            </th>
            <th scope="col" className="px-3 py-2 font-medium">
              Confidence
            </th>
            {reviewed && (
              <th scope="col" className="px-3 py-2 font-medium">
                Review
              </th>
            )}
          </tr>
        </thead>
        <tbody className="divide-y divide-slate-100">
          {e.fields.map((f) => (
            <tr key={f.path}>
              <th scope="row" className="px-3 py-2 font-normal text-slate-600">
                {fieldLabel(f.path)}
              </th>
              <td className="px-3 py-2">
                {f.value ?? <i className="text-slate-500">not found</i>}
              </td>
              <td className="px-3 py-2">
                <StatusBadge
                  tone={CONFIDENCE_TONES[f.confidenceLevel]}
                  label={CONFIDENCE_LABELS[f.confidenceLevel]}
                />
              </td>
              {reviewed && (
                <td className="px-3 py-2">
                  {REVIEW_LABELS[f.reviewState]}
                  {f.correctedValue !== null && ` to “${f.correctedValue}”`}
                </td>
              )}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
