import { Link, useParams } from 'react-router';

import { ErrorBlock, LoadingBlock } from '../../components/Feedback';
import { ApiError } from '../../lib/apiClient';
import { formatQuantity } from '../../lib/decimal';
import { useGoodsReceipt } from './goodsReceiptQueries';

/** `/app/goods-receipts/:id`: a posted receipt. Receipts are immutable, so there are no actions. */
export function GoodsReceiptDetailPage() {
  const { id = '' } = useParams();
  const receipt = useGoodsReceipt(id);

  if (receipt.isPending) return <LoadingBlock label="Loading goods receipt…" />;
  if (receipt.isError) {
    return (
      <div className="space-y-4">
        {receipt.error instanceof ApiError && receipt.error.status === 404 ? (
          <div className="py-8 text-center">
            <h1 className="text-xl font-bold text-slate-900">Goods receipt not found</h1>
            <p className="mt-2 text-slate-600">It does not exist in your demo workspace.</p>
          </div>
        ) : (
          <ErrorBlock error={receipt.error} onRetry={() => void receipt.refetch()} />
        )}
        <Link to="/app/goods-receipts" className="font-medium text-brand-700 hover:underline">
          Back to goods receipts
        </Link>
      </div>
    );
  }

  const r = receipt.data;
  return (
    <div className="max-w-3xl space-y-6">
      <Link to="/app/goods-receipts" className="text-sm font-medium text-brand-700 hover:underline">
        ← Goods receipts
      </Link>
      <div>
        <h1 className="text-2xl font-bold tracking-tight text-slate-900">
          <span className="font-mono">{r.receiptNumber}</span>
        </h1>
        <p className="mt-1 text-sm text-slate-600">
          For{' '}
          <Link
            to={`/app/purchase-orders/${r.purchaseOrder.id}`}
            className="font-mono text-brand-800 hover:underline"
          >
            {r.purchaseOrder.poNumber}
          </Link>{' '}
          · received {r.receivedDate}
        </p>
      </div>

      <section
        aria-labelledby="gr-details"
        className="rounded-2xl border border-slate-200 bg-white shadow-sm p-5 shadow-sm"
      >
        <h2 id="gr-details" className="font-semibold text-slate-900">
          Details
        </h2>
        <dl className="mt-3 grid grid-cols-[auto_1fr] gap-x-6 gap-y-2 text-sm">
          <dt className="text-slate-500">Received date</dt>
          <dd>{r.receivedDate}</dd>
          <dt className="text-slate-500">Notes</dt>
          <dd className="whitespace-pre-line">{r.notes ?? '—'}</dd>
          <dt className="text-slate-500">Posted</dt>
          <dd>{new Date(r.createdAt).toLocaleString()}</dd>
        </dl>
      </section>

      <div className="overflow-x-auto rounded-2xl border border-slate-200 bg-white shadow-sm">
        <table className="w-full text-left text-sm">
          <caption className="sr-only">Received lines</caption>
          <thead className="border-b border-slate-200 bg-slate-50 text-xs uppercase tracking-wide text-slate-500">
            <tr>
              <th scope="col" className="px-4 py-2 font-medium">
                PO line
              </th>
              <th scope="col" className="px-4 py-2 font-medium">
                Item
              </th>
              <th scope="col" className="px-4 py-2 text-right font-medium">
                Received
              </th>
            </tr>
          </thead>
          <tbody className="divide-y divide-slate-100">
            {r.lines.map((line) => (
              <tr key={line.id}>
                <td className="px-4 py-2 tabular-nums">{line.lineNumber}</td>
                <td className="px-4 py-2">{line.description}</td>
                <td className="px-4 py-2 text-right whitespace-nowrap tabular-nums">
                  {formatQuantity(line.quantityReceived)} {line.unitOfMeasure}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <p className="text-xs text-slate-500">
        Posted receipts cannot be edited or deleted; returns are out of scope for this demo.
      </p>
    </div>
  );
}
