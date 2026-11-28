import { useState, type FormEvent } from 'react';
import { Link, useNavigate, useParams } from 'react-router';

import { ErrorBlock, LoadingBlock, ReadOnlyNotice } from '../../components/Feedback';
import { ApiError } from '../../lib/apiClient';
import { formatMoney, formatQuantity } from '../../lib/decimal';
import { describeApiError, problemCode } from '../../lib/problems';
import type { PurchaseOrder } from '../../types/purchaseOrder';
import { ReceivingSection } from '../goodsReceipts/ReceivingSection';
import { useHasRole } from '../session/roles';
import { PoStatusBadge } from './PoStatusBadge';
import {
  useCancelPurchaseOrder,
  useClosePurchaseOrder,
  useDiscardPurchaseOrder,
  useIssuePurchaseOrder,
  usePurchaseOrder,
} from './purchaseOrderQueries';
import { DateDisplay, PageHeader, useConfirm, useToast } from '../../components/ui';

type Message = { kind: 'success' | 'error'; text: string };

/**
 * `/app/purchase-orders/:id`: header, lines and derived total. Clerks can edit, issue or discard a draft and cancel
 * an issued order (with a reason). Every rule is enforced again by the server; this page only offers what applies.
 */
export function PurchaseOrderDetailPage() {
  const { id = '' } = useParams();
  const order = usePurchaseOrder(id);
  const canManage = useHasRole('AP_CLERK');
  const [message, setMessage] = useState<Message>();
  const toast = useToast();
  // Successes are confirmed with a toast; failures stay on the page, next to what they are about.
  const show = (next: Message | undefined) => {
    if (next?.kind === 'success') {
      toast.success(next.text);
      setMessage(undefined);
    } else {
      setMessage(next);
    }
  };

  if (order.isPending) return <LoadingBlock label="Loading purchase order…" />;
  if (order.isError) {
    return (
      <div className="space-y-4">
        {order.error instanceof ApiError && order.error.status === 404 ? (
          <div className="py-8 text-center">
            <h1 className="text-xl font-bold text-slate-900">Purchase order not found</h1>
            <p className="mt-2 text-slate-600">It does not exist in your demo workspace.</p>
          </div>
        ) : (
          <ErrorBlock error={order.error} onRetry={() => void order.refetch()} />
        )}
        <Link to="/app/purchase-orders" className="font-medium text-brand-700 hover:underline">
          Back to purchase orders
        </Link>
      </div>
    );
  }

  const po = order.data;
  const onFailure = (error: unknown) => {
    setMessage({
      kind: 'error',
      text:
        problemCode(error) === 'INVALID_STATE'
          ? 'This purchase order changed in the meantime. The page now shows its current state.'
          : describeApiError(error),
    });
    void order.refetch();
  };

  return (
    <div className="max-w-5xl space-y-6">
      <PageHeader
        breadcrumbs={[
          { label: 'Purchase orders', to: '/app/purchase-orders' },
          { label: po.poNumber },
        ]}
        title={
          <span className="flex flex-wrap items-center gap-3">
            <span className="font-mono">{po.poNumber}</span>
            <PoStatusBadge status={po.status} />
          </span>
        }
        description={
          <>
            <Link
              to={`/app/suppliers/${po.supplier.id}`}
              className="text-brand-700 hover:underline"
            >
              {po.supplier.name}
            </Link>{' '}
            <span className="font-mono">({po.supplier.supplierCode})</span>
          </>
        }
        actions={
          canManage && <Actions po={po} onMessage={show} onFailure={onFailure} key={po.version} />
        }
      />

      {message && (
        <p
          role={message.kind === 'error' ? 'alert' : 'status'}
          className={`rounded-lg px-4 py-2 text-sm ${
            message.kind === 'error' ? 'bg-red-50 text-red-800' : 'bg-green-50 text-green-800'
          }`}
        >
          {message.text}
        </p>
      )}

      {!canManage && (
        <ReadOnlyNotice>
          Switch to the AP Clerk or Finance Manager identity to change purchase orders.
        </ReadOnlyNotice>
      )}

      <section
        aria-labelledby="po-details"
        className="rounded-2xl border border-line bg-card p-5 shadow-sm"
      >
        <h2 id="po-details" className="font-semibold text-slate-900">
          Details
        </h2>
        <dl className="mt-3 grid grid-cols-[auto_1fr] gap-x-6 gap-y-2 text-sm">
          <dt className="text-ink-muted">Order date</dt>
          <dd>
            <DateDisplay value={po.orderDate} mode="date" />
          </dd>
          <dt className="text-ink-muted">Expected delivery</dt>
          <dd>
            {po.expectedDeliveryDate ? (
              <DateDisplay value={po.expectedDeliveryDate} mode="date" />
            ) : (
              '—'
            )}
          </dd>
          <dt className="text-ink-muted">Currency</dt>
          <dd>{po.currency}</dd>
          <dt className="text-ink-muted">Notes</dt>
          <dd className="whitespace-pre-line">{po.notes ?? '—'}</dd>
          {po.issuedAt && (
            <>
              <dt className="text-ink-muted">Issued</dt>
              <dd>
                <DateDisplay value={po.issuedAt} />
              </dd>
            </>
          )}
          {po.cancelledAt && (
            <>
              <dt className="text-ink-muted">Cancelled</dt>
              <dd>
                <DateDisplay value={po.cancelledAt} /> — {po.cancelReason}
              </dd>
            </>
          )}
          {po.closedAt && (
            <>
              <dt className="text-ink-muted">Closed</dt>
              <dd>
                <DateDisplay value={po.closedAt} /> — {po.closeReason}
              </dd>
            </>
          )}
        </dl>
      </section>

      <section aria-labelledby="po-lines" className="space-y-2">
        <h2 id="po-lines" className="font-semibold text-slate-900">
          Lines
        </h2>
        <div className="overflow-x-auto rounded-2xl border border-slate-200 bg-white shadow-sm">
          <table className="w-full text-left text-sm">
            <caption className="sr-only">Purchase order lines</caption>
            <thead className="border-b border-slate-200 bg-slate-50 text-xs uppercase tracking-wide text-slate-500">
              <tr>
                <th scope="col" className="px-4 py-2 font-medium">
                  #
                </th>
                <th scope="col" className="px-4 py-2 font-medium">
                  Item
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
              {po.lines.map((line) => (
                <tr key={line.id}>
                  <td className="px-4 py-2 tabular-nums">{line.lineNumber}</td>
                  <td className="px-4 py-2">
                    {line.description}
                    {line.itemCode && (
                      <span className="ml-2 font-mono text-xs text-slate-500">{line.itemCode}</span>
                    )}
                  </td>
                  <td className="px-4 py-2 text-right whitespace-nowrap tabular-nums">
                    {formatQuantity(line.quantity)} {line.unitOfMeasure}
                  </td>
                  <td className="px-4 py-2 text-right whitespace-nowrap tabular-nums">
                    {formatMoney(line.unitPrice, po.currency)}
                  </td>
                  <td className="px-4 py-2 text-right whitespace-nowrap tabular-nums">
                    {formatMoney(line.lineAmount, po.currency)}
                  </td>
                </tr>
              ))}
            </tbody>
            <tfoot className="border-t border-slate-200 font-semibold">
              <tr>
                <th scope="row" colSpan={4} className="px-4 py-2 text-right">
                  Total (net of tax)
                </th>
                <td className="px-4 py-2 text-right whitespace-nowrap tabular-nums">
                  {formatMoney(po.totalAmount, po.currency)}
                </td>
              </tr>
            </tfoot>
          </table>
        </div>
        <p className="text-xs text-slate-500">
          Amounts are computed by the server: quantity × unit price, rounded half-up to 2 decimals.
        </p>
      </section>

      {po.status !== 'DRAFT' && po.status !== 'CANCELLED' && (
        <ReceivingSection purchaseOrderId={po.id} closed={po.status === 'CLOSED'} />
      )}
    </div>
  );
}

interface ActionsProps {
  po: PurchaseOrder;
  onMessage: (message: Message | undefined) => void;
  onFailure: (error: unknown) => void;
}

function Actions({ po, onMessage, onFailure }: ActionsProps) {
  const navigate = useNavigate();
  const issue = useIssuePurchaseOrder(po.id);
  const discard = useDiscardPurchaseOrder(po.id);
  const cancel = useCancelPurchaseOrder(po.id);
  const close = useClosePurchaseOrder(po.id);
  const confirm = useConfirm();
  const busy = issue.isPending || discard.isPending || cancel.isPending || close.isPending;

  const onIssue = async () => {
    const ok = await confirm({
      title: `Issue ${po.poNumber}?`,
      message: 'Issued purchase orders can no longer be edited.',
      confirmLabel: 'Issue purchase order',
    });
    if (!ok) return;
    onMessage(undefined);
    try {
      await issue.mutateAsync();
      onMessage({ kind: 'success', text: `${po.poNumber} issued.` });
    } catch (error) {
      onFailure(error);
    }
  };

  const onDiscard = async () => {
    const ok = await confirm({
      title: `Discard draft ${po.poNumber}?`,
      message: 'This deletes the draft and its lines.',
      confirmLabel: 'Discard draft',
      tone: 'danger',
    });
    if (!ok) return;
    onMessage(undefined);
    try {
      await discard.mutateAsync();
      navigate('/app/purchase-orders');
    } catch (error) {
      onFailure(error);
    }
  };

  const withReason =
    (action: (reason: string) => Promise<unknown>, done: string) => async (reason: string) => {
      onMessage(undefined);
      try {
        await action(reason);
        onMessage({ kind: 'success', text: `${po.poNumber} ${done}.` });
      } catch (error) {
        onFailure(error);
      }
    };

  const receiveLink = (
    <Link
      to={`/app/purchase-orders/${po.id}/receive`}
      className="rounded-lg bg-brand-700 px-4 py-2 text-sm font-medium text-white hover:bg-brand-800"
    >
      Receive goods
    </Link>
  );

  if (po.status === 'DRAFT') {
    return (
      <div className="flex flex-wrap gap-2">
        <Link
          to={`/app/purchase-orders/${po.id}/edit`}
          className="rounded-lg border border-slate-300 px-4 py-2 text-sm font-medium text-slate-800 hover:bg-slate-50"
        >
          Edit
        </Link>
        <button
          type="button"
          onClick={() => void onIssue()}
          disabled={busy}
          className="rounded-lg bg-brand-700 px-4 py-2 text-sm font-medium text-white hover:bg-brand-800 disabled:opacity-60"
        >
          Issue
        </button>
        <button
          type="button"
          onClick={() => void onDiscard()}
          disabled={busy}
          className="rounded-lg border border-rose-300 px-4 py-2 text-sm font-medium text-rose-800 hover:bg-rose-50 disabled:opacity-60"
        >
          Discard draft
        </button>
      </div>
    );
  }

  if (po.status === 'ISSUED') {
    return (
      <div className="flex flex-wrap items-start gap-2">
        {receiveLink}
        <ReasonAction
          id="cancel"
          openLabel="Cancel order…"
          label="Reason for cancelling"
          submitLabel="Cancel purchase order"
          busy={busy}
          onSubmit={withReason((reason) => cancel.mutateAsync(reason), 'cancelled')}
        />
      </div>
    );
  }

  if (po.status === 'PARTIALLY_RECEIVED') {
    return (
      <div className="flex flex-wrap items-start gap-2">
        {receiveLink}
        <ReasonAction
          id="close"
          openLabel="Close order…"
          label="Reason for closing (the open quantity will not be delivered)"
          submitLabel="Close purchase order"
          busy={busy}
          onSubmit={withReason((reason) => close.mutateAsync(reason), 'closed')}
        />
      </div>
    );
  }

  return null;
}

interface ReasonActionProps {
  id: string;
  openLabel: string;
  label: string;
  submitLabel: string;
  busy: boolean;
  onSubmit: (reason: string) => Promise<void>;
}

/** A button that opens a short form asking for a 10–500 character reason (cancel and short close). */
function ReasonAction({ id, openLabel, label, submitLabel, busy, onSubmit }: ReasonActionProps) {
  const [open, setOpen] = useState(false);
  const [reason, setReason] = useState('');
  const [error, setError] = useState<string>();

  const submit = async (event: FormEvent) => {
    event.preventDefault();
    const trimmed = reason.trim();
    if (trimmed.length < 10 || trimmed.length > 500) {
      setError('Give a reason of 10 to 500 characters.');
      return;
    }
    setError(undefined);
    await onSubmit(trimmed);
  };

  if (!open) {
    return (
      <button
        type="button"
        onClick={() => setOpen(true)}
        className="rounded-lg border border-rose-300 px-4 py-2 text-sm font-medium text-rose-800 hover:bg-rose-50"
      >
        {openLabel}
      </button>
    );
  }

  return (
    <form
      onSubmit={(event) => void submit(event)}
      noValidate
      className="w-full max-w-md space-y-2 rounded-2xl border border-slate-200 bg-white shadow-sm p-4 sm:w-auto"
    >
      <label htmlFor={`${id}-reason`} className="block text-sm font-medium text-slate-800">
        {label}
      </label>
      <textarea
        id={`${id}-reason`}
        value={reason}
        onChange={(event) => setReason(event.target.value)}
        rows={2}
        maxLength={500}
        aria-invalid={Boolean(error)}
        aria-describedby={error ? `${id}-reason-error` : undefined}
        className="block w-full rounded-lg border border-slate-300 px-3 py-2 text-sm aria-[invalid=true]:border-rose-500"
      />
      {error && (
        <p id={`${id}-reason-error`} className="text-xs font-medium text-rose-700">
          {error}
        </p>
      )}
      <div className="flex gap-2">
        <button
          type="submit"
          disabled={busy}
          className="rounded-lg bg-rose-700 px-4 py-2 text-sm font-medium text-white hover:bg-rose-800 disabled:opacity-60"
        >
          {submitLabel}
        </button>
        <button
          type="button"
          onClick={() => setOpen(false)}
          className="rounded-lg border border-slate-300 px-4 py-2 text-sm font-medium text-slate-800 hover:bg-slate-50"
        >
          Keep it
        </button>
      </div>
    </form>
  );
}
