import { useState } from 'react';
import { Link, useSearchParams } from 'react-router';

import { EmptyState, ErrorBlock } from '../../components/Feedback';
import {
  type Column,
  DataTable,
  DateDisplay,
  FilterBar,
  FilterInput,
  FilterSubmit,
  PageHeader,
  Pagination,
  TableSkeleton,
} from '../../components/ui';
import type { GoodsReceiptSummary } from '../../types/goodsReceipt';
import { useGoodsReceipts } from './goodsReceiptQueries';

const COLUMNS: Column<GoodsReceiptSummary>[] = [
  {
    key: 'receipt',
    header: 'Receipt',
    className: 'font-mono whitespace-nowrap',
    cell: (r) => (
      <Link
        to={`/app/goods-receipts/${r.id}`}
        className="font-medium text-brand-700 hover:underline"
      >
        {r.receiptNumber}
      </Link>
    ),
  },
  {
    key: 'po',
    header: 'Purchase order',
    className: 'font-mono whitespace-nowrap',
    cell: (r) => (
      <Link
        to={`/app/purchase-orders/${r.purchaseOrder.id}`}
        className="text-brand-700 hover:underline"
      >
        {r.purchaseOrder.poNumber}
      </Link>
    ),
  },
  {
    key: 'received',
    header: 'Received',
    className: 'whitespace-nowrap',
    cell: (r) => <DateDisplay value={r.receivedDate} mode="date" />,
  },
  { key: 'lines', header: 'Lines', numeric: true, cell: (r) => r.lineCount },
];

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

  const clear = () => {
    setRange({ from: '', to: '' });
    setParams(new URLSearchParams());
  };

  const data = receipts.data;
  const filtered = from !== undefined || to !== undefined;

  return (
    <div className="space-y-6">
      <PageHeader
        title="Goods receipts"
        description="Deliveries recorded against purchase orders. To record one, open an issued purchase order and choose “Receive goods”."
      />

      <FilterBar
        label="Filter goods receipts"
        onSubmit={() => update({ from: range.from, to: range.to, page: 0 })}
        onClear={clear}
        active={filtered}
      >
        <FilterInput
          label="Received from"
          type="date"
          value={range.from}
          onChange={(event) => setRange((r) => ({ ...r, from: event.target.value }))}
        />
        <FilterInput
          label="Received to"
          type="date"
          value={range.to}
          onChange={(event) => setRange((r) => ({ ...r, to: event.target.value }))}
        />
        <FilterSubmit>Filter</FilterSubmit>
      </FilterBar>

      {receipts.isPending ? (
        <TableSkeleton label="Loading goods receipts…" columns={4} />
      ) : receipts.isError ? (
        <ErrorBlock error={receipts.error} onRetry={() => void receipts.refetch()} />
      ) : (
        data && (
          <>
            <DataTable
              caption="Goods receipts"
              columns={COLUMNS}
              rows={data.items}
              rowKey={(r) => r.id}
              busy={receipts.isFetching}
              empty={
                <EmptyState
                  title={filtered ? 'No receipts in this date range.' : 'No goods receipts yet.'}
                >
                  {filtered ? 'Change the dates above, or clear them.' : null}
                </EmptyState>
              }
            />
            {data.items.length > 0 && (
              <Pagination page={data.page} noun="receipt" onPage={(p) => update({ page: p })} />
            )}
          </>
        )
      )}
    </div>
  );
}
