import { useState, type FormEvent } from 'react';
import { Link, useSearchParams } from 'react-router';

import { EmptyState, ErrorBlock, LoadingBlock } from '../../components/Feedback';
import { useGoodsReceipts } from './goodsReceiptQueries';

const ISO_DATE = /^\d{4}-\d{2}-\d{2}$/;
const dateParam = (value: string | null) => (value && ISO_DATE.test(value) ? value : undefined);

/**
 * `/app/goods-receipts`: every receipt in the workspace, newest first, with an optional received-date range in the
 * URL (`?from=&to=&page=`). Receipts are posted from a purchase order ("Receive goods").
 */
export function GoodsReceiptsListPage() {
  const [params, setParams] = useSearchParams();
  const from = dateParam(params.get('from'));
  const to = dateParam(params.get('to'));
  const page = Math.max(0, Number(params.get('page') ?? 0) || 0);
  const [range, setRange] = useState({ from: from ?? '', to: to ?? '' });
  const receipts = useGoodsReceipts({ from, to, page });

  const update = (next: Record<string, string | number | undefined>) => {
    const merged = new URLSearchParams(params);
    for (const [key, value] of Object.entries(next)) {
      if (value === undefined || value === '' || value === 0) merged.delete(key);
      else merged.set(key, String(value));
    }
    setParams(merged);
  };

  const onFilter = (event: FormEvent) => {
    event.preventDefault();
    update({ from: range.from, to: range.to, page: 0 });
  };

  const data = receipts.data;
  const filtered = from !== undefined || to !== undefined;

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-bold tracking-tight text-slate-900">Goods receipts</h1>
        <p className="mt-1 text-sm text-slate-600">
          Deliveries recorded against purchase orders. To record one, open an issued purchase order
          and choose “Receive goods”.
        </p>
      </div>

      <form
        role="search"
        onSubmit={onFilter}
        className="flex flex-wrap items-end gap-3 rounded-2xl border border-slate-200 bg-white shadow-sm p-4"
      >
        <div>
          <label htmlFor="gr-from" className="block text-sm font-medium text-slate-800">
            Received from
          </label>
          <input
            id="gr-from"
            type="date"
            value={range.from}
            onChange={(event) => setRange((r) => ({ ...r, from: event.target.value }))}
            className="mt-1 rounded-lg border border-slate-300 px-3 py-2 text-sm"
          />
        </div>
        <div>
          <label htmlFor="gr-to" className="block text-sm font-medium text-slate-800">
            Received to
          </label>
          <input
            id="gr-to"
            type="date"
            value={range.to}
            onChange={(event) => setRange((r) => ({ ...r, to: event.target.value }))}
            className="mt-1 rounded-lg border border-slate-300 px-3 py-2 text-sm"
          />
        </div>
        <button
          type="submit"
          className="rounded-lg border border-slate-300 px-4 py-2 text-sm font-medium text-slate-800 hover:bg-slate-50"
        >
          Filter
        </button>
      </form>

      {receipts.isPending ? (
        <LoadingBlock label="Loading goods receipts…" />
      ) : receipts.isError ? (
        <ErrorBlock error={receipts.error} onRetry={() => void receipts.refetch()} />
      ) : data && data.items.length === 0 ? (
        <EmptyState title={filtered ? 'No receipts in this date range.' : 'No goods receipts yet.'}>
          {filtered && (
            <button
              type="button"
              onClick={() => {
                setRange({ from: '', to: '' });
                setParams(new URLSearchParams());
              }}
              className="font-medium text-brand-700 underline"
            >
              Clear filters
            </button>
          )}
        </EmptyState>
      ) : (
        data && (
          <>
            <div
              className="overflow-x-auto rounded-2xl border border-slate-200 bg-white shadow-sm"
              aria-busy={receipts.isFetching}
            >
              <table className="stack-table w-full text-left text-sm">
                <caption className="sr-only">Goods receipts</caption>
                <thead className="border-b border-slate-200 bg-slate-50 text-xs uppercase tracking-wide text-slate-500">
                  <tr>
                    <th scope="col" className="px-4 py-2 font-medium">
                      Receipt
                    </th>
                    <th scope="col" className="px-4 py-2 font-medium">
                      Purchase order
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
                  {data.items.map((receipt) => (
                    <tr key={receipt.id} className="hover:bg-slate-50">
                      <td data-label="Receipt" className="px-4 py-2 font-mono whitespace-nowrap">
                        <Link
                          to={`/app/goods-receipts/${receipt.id}`}
                          className="font-medium text-brand-800 hover:underline"
                        >
                          {receipt.receiptNumber}
                        </Link>
                      </td>
                      <td
                        data-label="Purchase order"
                        className="px-4 py-2 font-mono whitespace-nowrap"
                      >
                        <Link
                          to={`/app/purchase-orders/${receipt.purchaseOrder.id}`}
                          className="text-brand-800 hover:underline"
                        >
                          {receipt.purchaseOrder.poNumber}
                        </Link>
                      </td>
                      <td data-label="Received" className="px-4 py-2 whitespace-nowrap">
                        {receipt.receivedDate}
                      </td>
                      <td data-label="Lines" className="px-4 py-2 text-right tabular-nums">
                        {receipt.lineCount}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            <nav aria-label="Pagination" className="flex items-center justify-between text-sm">
              <p className="text-slate-600">
                {data.page.totalElements} receipt{data.page.totalElements === 1 ? '' : 's'} · page{' '}
                {data.page.number + 1} of {Math.max(1, data.page.totalPages)}
              </p>
              <div className="flex gap-2">
                <button
                  type="button"
                  disabled={page === 0}
                  onClick={() => update({ page: page - 1 })}
                  className="rounded-lg border border-slate-300 px-3 py-1 disabled:opacity-40"
                >
                  Previous
                </button>
                <button
                  type="button"
                  disabled={page + 1 >= data.page.totalPages}
                  onClick={() => update({ page: page + 1 })}
                  className="rounded-lg border border-slate-300 px-3 py-1 disabled:opacity-40"
                >
                  Next
                </button>
              </div>
            </nav>
          </>
        )
      )}
    </div>
  );
}
