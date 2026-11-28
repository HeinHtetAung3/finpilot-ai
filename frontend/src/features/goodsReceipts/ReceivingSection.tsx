import { Link } from 'react-router';

import { ErrorBlock, LoadingBlock } from '../../components/Feedback';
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
      <h2 id="po-receiving" className="font-semibold text-slate-900">
        Receiving
      </h2>
      {receiving.isPending ? (
        <LoadingBlock label="Loading receiving progress…" />
      ) : receiving.isError ? (
        <ErrorBlock error={receiving.error} onRetry={() => void receiving.refetch()} />
      ) : (
        <>
          <ul className="space-y-3 rounded-2xl border border-slate-200 bg-white shadow-sm p-4">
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
                      className={`h-full rounded-full ${percent >= 100 ? 'bg-emerald-500' : 'bg-sky-500'}`}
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
            <div className="overflow-x-auto rounded-2xl border border-slate-200 bg-white shadow-sm">
              <table className="w-full text-left text-sm">
                <caption className="sr-only">Goods receipts for this order</caption>
                <thead className="border-b border-slate-200 bg-slate-50 text-xs uppercase tracking-wide text-slate-500">
                  <tr>
                    <th scope="col" className="px-4 py-2 font-medium">
                      Receipt
                    </th>
                    <th scope="col" className="px-4 py-2 font-medium">
                      Received
                    </th>
                    <th scope="col" className="px-4 py-2 text-right font-medium">
                      Lines
                    </th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100">
                  {receiving.data.receipts.map((receipt) => (
                    <tr key={receipt.id}>
                      <td className="px-4 py-2 font-mono whitespace-nowrap">
                        <Link
                          to={`/app/goods-receipts/${receipt.id}`}
                          className="font-medium text-brand-800 hover:underline"
                        >
                          {receipt.receiptNumber}
                        </Link>
                      </td>
                      <td className="px-4 py-2 whitespace-nowrap">{receipt.receivedDate}</td>
                      <td className="px-4 py-2 text-right tabular-nums">{receipt.lineCount}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </>
      )}
    </section>
  );
}
