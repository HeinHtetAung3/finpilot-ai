import { Search } from 'lucide-react';
import { useState, type FormEvent } from 'react';
import { Link, useSearchParams } from 'react-router';

import { EmptyState, ErrorBlock, LoadingBlock, ReadOnlyNotice } from '../../components/Feedback';
import { formatMoney } from '../../lib/decimal';
import { PO_STATUSES, type PurchaseOrderStatus } from '../../types/purchaseOrder';
import { useHasRole } from '../session/roles';
import { useSuppliers } from '../suppliers/supplierQueries';
import { PoStatusBadge } from './PoStatusBadge';
import { poStatusLabel } from './poStatus';
import { usePurchaseOrders } from './purchaseOrderQueries';

const isStatus = (value: string | null): value is PurchaseOrderStatus =>
  PO_STATUSES.includes(value as PurchaseOrderStatus);

/**
 * `/app/purchase-orders`: filterable, paged PO list. Filters live in the URL (`?q=&status=&supplierId=&page=`).
 * Totals are derived by the server from the lines and arrive as decimal strings.
 */
export function PurchaseOrdersListPage() {
  const [params, setParams] = useSearchParams();
  const q = params.get('q') ?? '';
  const rawStatus = params.get('status');
  const status = isStatus(rawStatus) ? rawStatus : undefined;
  const supplierId = params.get('supplierId') ?? undefined;
  const page = Math.max(0, Number(params.get('page') ?? 0) || 0);
  const [search, setSearch] = useState(q);
  const canManage = useHasRole('AP_CLERK');

  const orders = usePurchaseOrders({ q: q || undefined, status, supplierId, page });
  // Filter options: every supplier (inactive ones still have historical orders).
  const suppliers = useSuppliers({ size: 100, sort: 'name' });

  const update = (next: Record<string, string | number | undefined>) => {
    const merged = new URLSearchParams(params);
    for (const [key, value] of Object.entries(next)) {
      if (value === undefined || value === '' || value === 0) merged.delete(key);
      else merged.set(key, String(value));
    }
    setParams(merged);
  };

  const onSearch = (event: FormEvent) => {
    event.preventDefault();
    update({ q: search.trim(), page: 0 });
  };

  const filtered = q !== '' || status !== undefined || supplierId !== undefined;
  const data = orders.data;

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div>
          <h1 className="text-2xl font-bold tracking-tight text-slate-900">Purchase orders</h1>
          <p className="mt-1 text-sm text-slate-600">
            Orders to fictional suppliers. Issued orders are frozen and are what invoices are
            matched against.
          </p>
        </div>
        {canManage && (
          <Link
            to="/app/purchase-orders/new"
            className="rounded-lg bg-brand-700 px-4 py-2 text-sm font-medium text-white hover:bg-brand-800"
          >
            New purchase order
          </Link>
        )}
      </div>

      {!canManage && (
        <ReadOnlyNotice>
          Switch to the AP Clerk or Finance Manager identity to create or change purchase orders.
        </ReadOnlyNotice>
      )}

      <form
        role="search"
        onSubmit={onSearch}
        className="flex flex-wrap items-end gap-3 rounded-2xl border border-slate-200 bg-white shadow-sm p-4"
      >
        <div className="min-w-40 flex-1">
          <label htmlFor="po-search" className="block text-sm font-medium text-slate-800">
            PO number
          </label>
          <div className="relative">
            <Search
              aria-hidden="true"
              className="pointer-events-none absolute top-1/2 left-3 mt-0.5 h-4 w-4 -translate-y-1/2 text-slate-400"
            />
            <input
              id="po-search"
              type="search"
              value={search}
              onChange={(event) => setSearch(event.target.value)}
              maxLength={50}
              placeholder="e.g. PO-000001"
              className="mt-1 w-full rounded-lg border border-slate-300 py-2 pr-3 pl-9 text-sm"
            />
          </div>
        </div>
        <div>
          <label htmlFor="po-status" className="block text-sm font-medium text-slate-800">
            Status
          </label>
          <select
            id="po-status"
            value={status ?? ''}
            onChange={(event) => update({ status: event.target.value, page: 0 })}
            className="mt-1 rounded-lg border border-slate-300 px-3 py-2 text-sm"
          >
            <option value="">All</option>
            {PO_STATUSES.map((s) => (
              <option key={s} value={s}>
                {poStatusLabel(s)}
              </option>
            ))}
          </select>
        </div>
        <div className="min-w-40">
          <label htmlFor="po-supplier" className="block text-sm font-medium text-slate-800">
            Supplier
          </label>
          <select
            id="po-supplier"
            value={supplierId ?? ''}
            onChange={(event) => update({ supplierId: event.target.value, page: 0 })}
            className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
          >
            <option value="">All</option>
            {suppliers.data?.items.map((s) => (
              <option key={s.id} value={s.id}>
                {s.name}
              </option>
            ))}
          </select>
        </div>
        <button
          type="submit"
          className="rounded-lg border border-slate-300 px-4 py-2 text-sm font-medium text-slate-800 hover:bg-slate-50"
        >
          Search
        </button>
      </form>

      {orders.isPending ? (
        <LoadingBlock label="Loading purchase orders…" />
      ) : orders.isError ? (
        <ErrorBlock error={orders.error} onRetry={() => void orders.refetch()} />
      ) : data && data.items.length === 0 ? (
        filtered ? (
          <EmptyState title="No purchase orders match your filters.">
            <button
              type="button"
              onClick={() => {
                setSearch('');
                setParams(new URLSearchParams());
              }}
              className="font-medium text-brand-700 underline"
            >
              Clear filters
            </button>
          </EmptyState>
        ) : (
          <EmptyState title="No purchase orders yet.">
            {canManage ? 'Create the first one with “New purchase order”.' : null}
          </EmptyState>
        )
      ) : (
        data && (
          <>
            <div
              className="overflow-x-auto rounded-2xl border border-slate-200 bg-white shadow-sm"
              aria-busy={orders.isFetching}
            >
              <table className="stack-table w-full text-left text-sm">
                <caption className="sr-only">Purchase orders</caption>
                <thead className="border-b border-slate-200 bg-slate-50 text-xs uppercase tracking-wide text-slate-500">
                  <tr>
                    <th scope="col" className="px-4 py-2 font-medium">
                      Number
                    </th>
                    <th scope="col" className="px-4 py-2 font-medium">
                      Supplier
                    </th>
                    <th scope="col" className="px-4 py-2 font-medium">
                      Order date
                    </th>
                    <th scope="col" className="px-4 py-2 text-right font-medium">
                      Lines
                    </th>
                    <th scope="col" className="px-4 py-2 text-right font-medium">
                      Total (net)
                    </th>
                    <th scope="col" className="px-4 py-2 font-medium">
                      Status
                    </th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100">
                  {data.items.map((order) => (
                    <tr key={order.id} className="hover:bg-slate-50">
                      <td data-label="Number" className="px-4 py-2 font-mono whitespace-nowrap">
                        <Link
                          to={`/app/purchase-orders/${order.id}`}
                          className="font-medium text-brand-800 hover:underline"
                        >
                          {order.poNumber}
                        </Link>
                      </td>
                      <td data-label="Supplier" className="px-4 py-2">
                        {order.supplier.name}
                      </td>
                      <td data-label="Order date" className="px-4 py-2 whitespace-nowrap">
                        {order.orderDate}
                      </td>
                      <td data-label="Lines" className="px-4 py-2 text-right tabular-nums">
                        {order.lineCount}
                      </td>
                      <td
                        data-label="Total (net)"
                        className="px-4 py-2 text-right whitespace-nowrap tabular-nums"
                      >
                        {formatMoney(order.totalAmount, order.currency)}
                      </td>
                      <td data-label="Status" className="px-4 py-2">
                        <PoStatusBadge status={order.status} />
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            <nav aria-label="Pagination" className="flex items-center justify-between text-sm">
              <p className="text-slate-600">
                {data.page.totalElements} purchase order{data.page.totalElements === 1 ? '' : 's'} ·
                page {data.page.number + 1} of {Math.max(1, data.page.totalPages)}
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
