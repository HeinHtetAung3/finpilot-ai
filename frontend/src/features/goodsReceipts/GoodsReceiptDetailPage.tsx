import { Link, useParams } from 'react-router';

import { ErrorBlock, LoadingBlock } from '../../components/Feedback';
import { ApiError } from '../../lib/apiClient';
import { formatQuantity } from '../../lib/decimal';
import { type Column, DataTable, DateDisplay, PageHeader } from '../../components/ui';
import type { GoodsReceiptLine } from '../../types/goodsReceipt';
import { useGoodsReceipt } from './goodsReceiptQueries';

const LINE_COLUMNS: Column<GoodsReceiptLine>[] = [
  { key: 'line', header: 'PO line', numeric: true, cell: (line) => line.lineNumber },
  { key: 'item', header: 'Item', cell: (line) => line.description },
  {
    key: 'received',
    header: 'Received',
    numeric: true,
    className: 'whitespace-nowrap',
    cell: (line) => `${formatQuantity(line.quantityReceived)} ${line.unitOfMeasure}`,
  },
];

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
      <PageHeader
        breadcrumbs={[
          { label: 'Goods receipts', to: '/app/goods-receipts' },
          { label: r.receiptNumber },
        ]}
        title={<span className="font-mono">{r.receiptNumber}</span>}
        description={
          <>
            For{' '}
            <Link
              to={`/app/purchase-orders/${r.purchaseOrder.id}`}
              className="font-mono text-brand-700 hover:underline"
            >
              {r.purchaseOrder.poNumber}
            </Link>{' '}
            · received <DateDisplay value={r.receivedDate} mode="date" />
          </>
        }
      />

      <section
        aria-labelledby="gr-details"
        className="rounded-2xl border border-line bg-card p-5 shadow-sm"
      >
        <h2 id="gr-details" className="font-semibold text-ink">
          Details
        </h2>
        <dl className="mt-3 grid grid-cols-[auto_1fr] gap-x-6 gap-y-2 text-sm">
          <dt className="text-ink-muted">Received date</dt>
          <dd>
            <DateDisplay value={r.receivedDate} mode="date" />
          </dd>
          <dt className="text-ink-muted">Notes</dt>
          <dd className="whitespace-pre-line">{r.notes ?? '—'}</dd>
          <dt className="text-ink-muted">Posted</dt>
          <dd>
            <DateDisplay value={r.createdAt} />
          </dd>
        </dl>
      </section>

      <DataTable
        caption="Received lines"
        columns={LINE_COLUMNS}
        rows={r.lines}
        rowKey={(line) => line.id}
      />
      <p className="text-xs text-ink-muted">
        Posted receipts cannot be edited or deleted; returns are out of scope for this demo.
      </p>
    </div>
  );
}
