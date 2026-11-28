import { useState, type FormEvent } from 'react';
import { Link, useNavigate, useParams } from 'react-router';

import { ErrorBlock, LoadingBlock, ReadOnlyNotice } from '../../components/Feedback';
import { inputClass } from '../../components/FormField';
import { compareQuantities, formatQuantity, isDecimal } from '../../lib/decimal';
import { describeApiError, fieldViolations, problemCode } from '../../lib/problems';
import type { LineProgress } from '../../types/goodsReceipt';
import { usePurchaseOrder } from '../purchaseOrders/purchaseOrderQueries';
import { useHasRole } from '../session/roles';
import { useOrderReceiving, usePostGoodsReceipt } from './goodsReceiptQueries';
import { useToast } from '../../components/ui';

/** Today's date in the visitor's time zone as `YYYY-MM-DD`. */
function today(): string {
  const now = new Date();
  return new Date(now.getTime() - now.getTimezoneOffset() * 60_000).toISOString().slice(0, 10);
}

const newKey = () => crypto.randomUUID();

/**
 * `/app/purchase-orders/:id/receive` (ui-design §4): every PO line with its open quantity; the visitor enters what
 * arrived (blank = not in this delivery). Over-receipt is flagged live; the server checks again under the PO row lock.
 */
export function ReceiveGoodsPage() {
  const { id = '' } = useParams();
  const order = usePurchaseOrder(id);
  const receiving = useOrderReceiving(id);
  const canManage = useHasRole('AP_CLERK');

  if (order.isPending || receiving.isPending)
    return <LoadingBlock label="Loading purchase order…" />;
  if (order.isError) return <ErrorBlock error={order.error} />;
  if (receiving.isError) return <ErrorBlock error={receiving.error} />;
  const po = order.data;
  const open = po.status === 'ISSUED' || po.status === 'PARTIALLY_RECEIVED';

  return (
    <div className="max-w-3xl space-y-6">
      <Link
        to={`/app/purchase-orders/${po.id}`}
        className="text-sm font-medium text-brand-700 hover:underline"
      >
        ← {po.poNumber}
      </Link>
      <div>
        <h1 className="text-2xl font-bold tracking-tight text-slate-900">Receive goods</h1>
        <p className="mt-1 text-sm text-slate-600">
          {po.poNumber} · {po.supplier.name}
        </p>
      </div>
      {!canManage ? (
        <ReadOnlyNotice>
          Only the AP Clerk or Finance Manager can record goods receipts. Switch identity in the
          header.
        </ReadOnlyNotice>
      ) : !open ? (
        <ReadOnlyNotice>
          Goods can only be received against an issued or partially received purchase order.
        </ReadOnlyNotice>
      ) : (
        <ReceiveForm
          purchaseOrderId={po.id}
          orderDate={po.orderDate}
          lines={receiving.data.lines}
          onReload={() => void receiving.refetch()}
        />
      )}
    </div>
  );
}

interface ReceiveFormProps {
  purchaseOrderId: string;
  orderDate: string;
  lines: LineProgress[];
  onReload: () => void;
}

function ReceiveForm({ purchaseOrderId, orderDate, lines, onReload }: ReceiveFormProps) {
  const navigate = useNavigate();
  const toast = useToast();
  const post = usePostGoodsReceipt(purchaseOrderId);
  const [receivedDate, setReceivedDate] = useState(today);
  const [notes, setNotes] = useState('');
  const [quantities, setQuantities] = useState<Record<string, string>>({});
  const [serverLineErrors, setServerLineErrors] = useState<Record<string, string>>({});
  const [dateError, setDateError] = useState<string>();
  const [formError, setFormError] = useState<string>();
  // One key per submission attempt: a retry of the same request is replayed, never posted twice.
  const [idempotencyKey, setIdempotencyKey] = useState(newKey);

  const lineError = (line: LineProgress): string | undefined => {
    const value = (quantities[line.purchaseOrderItemId] ?? '').trim();
    if (value === '') return serverLineErrors[line.purchaseOrderItemId];
    if (!isDecimal(value, 3)) return 'Enter a number with up to 3 decimals.';
    if (compareQuantities(value, '0') !== 1) return 'Enter a quantity greater than 0.';
    if ((compareQuantities(value, line.quantityRemaining) ?? 0) > 0) {
      return `Only ${formatQuantity(line.quantityRemaining)} ${line.unitOfMeasure} are still open.`;
    }
    return serverLineErrors[line.purchaseOrderItemId];
  };

  const entered = lines.filter((l) => (quantities[l.purchaseOrderItemId] ?? '').trim() !== '');
  const hasLineErrors = lines.some((l) => lineError(l) !== undefined);

  const setQuantity = (lineId: string, value: string) => {
    setQuantities((current) => ({ ...current, [lineId]: value }));
    setServerLineErrors((current) => {
      const next = { ...current };
      delete next[lineId];
      return next;
    });
  };

  const submit = async (event: FormEvent) => {
    event.preventDefault();
    setFormError(undefined);
    setDateError(undefined);
    if (receivedDate === '' || receivedDate < orderDate) {
      setDateError(`The received date cannot be before the order date (${orderDate}).`);
      return;
    }
    if (entered.length === 0) {
      setFormError('Enter the quantity received for at least one line.');
      return;
    }
    if (hasLineErrors) return;

    const sent = entered.map((l) => l.purchaseOrderItemId);
    try {
      const receipt = await post.mutateAsync({
        key: idempotencyKey,
        request: {
          receivedDate,
          notes: notes.trim() === '' ? null : notes.trim(),
          lines: entered.map((l) => ({
            purchaseOrderItemId: l.purchaseOrderItemId,
            quantity: quantities[l.purchaseOrderItemId].trim(),
          })),
        },
      });
      toast.success(`Receipt ${receipt.receiptNumber} posted.`);
      navigate(`/app/goods-receipts/${receipt.id}`);
    } catch (error) {
      const code = problemCode(error);
      const violations = fieldViolations(error);
      if (code === 'OVER_RECEIPT' || code === 'REFERENCE_NOT_FOUND') {
        // errors[].field is `lines[i].quantity` with i = index in the request we sent.
        const byLine: Record<string, string> = {};
        for (const v of violations) {
          const index = Number(/^lines\[(\d+)\]/.exec(v.field)?.[1]);
          if (Number.isInteger(index) && sent[index]) byLine[sent[index]] = v.message;
        }
        setServerLineErrors(byLine);
        setFormError(
          code === 'OVER_RECEIPT'
            ? 'Another receipt was posted in the meantime; the open quantities below are now up to date. Nothing was posted.'
            : describeApiError(error),
        );
        onReload();
      } else if (code === 'INVALID_RECEIVED_DATE') {
        setDateError(violations[0]?.message ?? describeApiError(error));
      } else if (code === 'IDEMPOTENCY_KEY_REUSED') {
        setFormError(
          'An earlier attempt of this receipt may already have been posted. Check the receipts on the purchase order before posting again.',
        );
        setIdempotencyKey(newKey());
      } else if (code === 'INVALID_STATE') {
        setFormError(
          'This purchase order no longer accepts receipts (it was received, closed or cancelled).',
        );
      } else {
        // Network errors and timeouts keep the key: retrying the same request cannot post twice.
        setFormError(describeApiError(error));
      }
    }
  };

  return (
    <form onSubmit={(event) => void submit(event)} noValidate className="space-y-5">
      {formError && (
        <p
          role="alert"
          className="rounded-lg border border-rose-200 bg-rose-50 p-3 text-sm text-rose-800"
        >
          {formError}
        </p>
      )}

      <div className="grid gap-5 sm:grid-cols-2">
        <div>
          <label htmlFor="received-date" className="block text-sm font-medium text-slate-800">
            Received date
          </label>
          <input
            id="received-date"
            type="date"
            value={receivedDate}
            min={orderDate}
            max={today()}
            onChange={(event) => setReceivedDate(event.target.value)}
            aria-invalid={Boolean(dateError)}
            aria-describedby={dateError ? 'received-date-error' : undefined}
            className={inputClass}
          />
          {dateError && (
            <p id="received-date-error" className="mt-1 text-xs font-medium text-rose-700">
              {dateError}
            </p>
          )}
        </div>
        <div>
          <label htmlFor="receipt-notes" className="block text-sm font-medium text-slate-800">
            Notes (optional)
          </label>
          <input
            id="receipt-notes"
            value={notes}
            maxLength={1000}
            onChange={(event) => setNotes(event.target.value)}
            className={inputClass}
          />
        </div>
      </div>

      <fieldset className="space-y-4 rounded-2xl border border-slate-200 bg-white shadow-sm p-5">
        <legend className="px-1 font-semibold text-slate-900">Quantities received</legend>
        <ol className="space-y-4">
          {lines.map((line) => {
            const done = line.quantityRemaining === '0.000';
            // Blank lines are skipped, so they only show a server error; typed values are checked live.
            const error = lineError(line);
            const inputId = `receive-${line.purchaseOrderItemId}`;
            return (
              <li
                key={line.purchaseOrderItemId}
                aria-label={`Line ${line.lineNumber}`}
                className="grid gap-2 border-b border-slate-100 pb-4 sm:grid-cols-[1fr_auto] sm:items-end"
              >
                <div className="text-sm">
                  <p className="font-medium text-slate-900">
                    {line.lineNumber}. {line.description}
                  </p>
                  <p className="text-slate-600 tabular-nums">
                    Ordered {formatQuantity(line.quantityOrdered)} · received{' '}
                    {formatQuantity(line.quantityReceived)} · open{' '}
                    {formatQuantity(line.quantityRemaining)} {line.unitOfMeasure}
                  </p>
                </div>
                <div className="sm:w-48">
                  <label htmlFor={inputId} className="block text-sm font-medium text-slate-800">
                    Receive now ({line.unitOfMeasure})
                  </label>
                  <div className="flex gap-2">
                    <input
                      id={inputId}
                      value={quantities[line.purchaseOrderItemId] ?? ''}
                      onChange={(event) =>
                        setQuantity(line.purchaseOrderItemId, event.target.value)
                      }
                      inputMode="decimal"
                      disabled={done}
                      placeholder={done ? 'Complete' : ''}
                      aria-invalid={Boolean(error)}
                      aria-describedby={error ? `${inputId}-error` : undefined}
                      className={`${inputClass} text-right tabular-nums disabled:bg-slate-100`}
                    />
                    {!done && (
                      <button
                        type="button"
                        onClick={() =>
                          setQuantity(
                            line.purchaseOrderItemId,
                            formatQuantity(line.quantityRemaining),
                          )
                        }
                        className="mt-1 shrink-0 rounded-lg border border-slate-300 px-2 text-xs font-medium text-slate-700 hover:bg-slate-50"
                        aria-label={`Receive all open on line ${line.lineNumber}`}
                      >
                        All
                      </button>
                    )}
                  </div>
                  {error && (
                    <p id={`${inputId}-error`} className="mt-1 text-xs font-medium text-rose-700">
                      {error}
                    </p>
                  )}
                </div>
              </li>
            );
          })}
        </ol>
        <p className="text-xs text-slate-500">
          Leave a line blank if it was not part of this delivery. Receipts cannot be edited after
          posting.
        </p>
      </fieldset>

      <div className="flex gap-3">
        <button
          type="submit"
          disabled={post.isPending}
          className="rounded-lg bg-brand-700 px-4 py-2 text-sm font-medium text-white hover:bg-brand-800 disabled:opacity-60"
        >
          {post.isPending ? 'Posting…' : 'Post receipt'}
        </button>
        <button
          type="button"
          onClick={() => navigate(`/app/purchase-orders/${purchaseOrderId}`)}
          className="rounded-lg border border-slate-300 px-4 py-2 text-sm font-medium text-slate-800 hover:bg-slate-50"
        >
          Cancel
        </button>
      </div>
    </form>
  );
}
