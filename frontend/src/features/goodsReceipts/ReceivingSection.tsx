import { Link } from 'react-router';

import { ErrorBlock, LoadingBlock } from '../../components/Feedback';
import { ActivityTimeline } from '../../components/ui';
import { formatQuantity, percentOf } from '../../lib/decimal';
import { useOrderReceiving } from './goodsReceiptQueries';

/**
 * Per-line receiving progress (ordered / received / remaining) and the order's receipts, on the PO detail page
 * (ui-design §4). Invoiced quantities join this view when invoices exist.
 */
export function ReceivingSection({
  purchaseOrderId,
  closed = false,
}: {
  purchaseOrderId: string;
  /** A short-closed order's open quantity will never arrive. */
  closed?: boolean;
}) {
  const receiving = useOrderReceiving(purchaseOrderId);

  return (
    <section aria-labelledby="po-receiving" className="space-y-3">
      <h2 id="po-receiving" className="font-semibold text-ink">
        Receiving
      </h2>
      {receiving.isPending ? (
        <LoadingBlock label="Loading receiving progress…" />
      ) : receiving.isError ? (
        <ErrorBlock error={receiving.error} onRetry={() => void receiving.refetch()} />
      ) : (
        <>
          <ul className="space-y-3 rounded-2xl border border-line bg-card p-4 shadow-sm">
            {receiving.data.lines.map((line) => {
              const percent = percentOf(line.quantityReceived, line.quantityOrdered);
              const label = `Line ${line.lineNumber} received`;
              return (
                <li key={line.purchaseOrderItemId} className="space-y-1 text-sm">
                  <div className="flex flex-wrap items-baseline justify-between gap-2">
                    <span>
                      <span className="tabular-nums text-slate-500">{line.lineNumber}.</span>{' '}
                      {line.description}
                    </span>
                    <span className="tabular-nums text-slate-700">
                      {formatQuantity(line.quantityReceived)} of{' '}
                      {formatQuantity(line.quantityOrdered)} {line.unitOfMeasure} received
                      {line.quantityRemaining !== '0.000' &&
                        (closed
                          ? ` · ${formatQuantity(line.quantityRemaining)} not delivered (closed)`
                          : ` · ${formatQuantity(line.quantityRemaining)} open`)}
                    </span>
                  </div>
                  <div
                    role="progressbar"
                    aria-label={label}
                    aria-valuemin={0}
                    aria-valuemax={100}
                    aria-valuenow={Math.round(percent)}
                    className="h-2 overflow-hidden rounded-full bg-slate-100"
                  >
                    <div
                      className={`h-full rounded-full ${percent >= 100 ? 'bg-success' : 'bg-brand-600'}`}
                      style={{ width: `${percent}%` }}
                    />
                  </div>
                </li>
              );
            })}
          </ul>

          {receiving.data.receipts.length === 0 ? (
            <p className="text-sm text-slate-600">No goods have been received yet.</p>
          ) : (
            <div className="rounded-2xl border border-line bg-card p-5 shadow-sm">
              <h3 className="mb-4 text-sm font-semibold text-ink">Receiving history</h3>
              <ActivityTimeline
                label="Goods receipts for this order"
                items={receiving.data.receipts.map((receipt) => ({
                  id: receipt.id,
                  // When the goods arrived, not when the receipt was keyed in.
                  at: receipt.receivedDate,
                  tone: 'success',
                  title: (
                    <>
                      <Link
                        to={`/app/goods-receipts/${receipt.id}`}
                        className="font-mono text-brand-700 hover:underline"
                      >
                        {receipt.receiptNumber}
                      </Link>{' '}
                      · {receipt.lineCount} line{receipt.lineCount === 1 ? '' : 's'} received
                    </>
                  ),
                }))}
              />
            </div>
          )}
        </>
      )}
    </section>
  );
}
