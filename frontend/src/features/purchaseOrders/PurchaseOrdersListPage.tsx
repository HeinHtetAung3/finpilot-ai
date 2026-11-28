import { Plus } from 'lucide-react';
import { useState } from 'react';
import { Link, useSearchParams } from 'react-router';

import { EmptyState, ErrorBlock, ReadOnlyNotice } from '../../components/Feedback';
import {
  type Column,
  CurrencyDisplay,
  DataTable,
  DateDisplay,
  FilterBar,
  FilterSelect,
  FilterSubmit,
  PageHeader,
  Pagination,
  PrimaryLink,
  SearchInput,
  TableSkeleton,
} from '../../components/ui';
import {
  PO_STATUSES,
  type PurchaseOrderStatus,
  type PurchaseOrderSummary,
} from '../../types/purchaseOrder';
import { useHasRole } from '../session/roles';
import { useSuppliers } from '../suppliers/supplierQueries';
import { PoStatusBadge } from './PoStatusBadge';
import { poStatusLabel } from './poStatus';
import { usePurchaseOrders } from './purchaseOrderQueries';

const COLUMNS: Column<PurchaseOrderSummary>[] = [
  {
    key: 'number',
    header: 'Number',
    className: 'font-mono whitespace-nowrap',
    cell: (o) => (
      <Link
        to={`/app/purchase-orders/${o.id}`}
        className="font-medium text-brand-700 hover:underline"
      >
        {o.poNumber}
      </Link>
    ),
  },
  { key: 'supplier', header: 'Supplier', cell: (o) => o.supplier.name },
  {
    key: 'date',
    header: 'Order date',
    className: 'whitespace-nowrap',
    cell: (o) => <DateDisplay value={o.orderDate} mode="date" />,
  },
  { key: 'lines', header: 'Lines', numeric: true, cell: (o) => o.lineCount },
  {
    key: 'total',
    header: 'Total (net)',
    numeric: true,
    className: 'whitespace-nowrap',
    cell: (o) => <CurrencyDisplay amount={o.totalAmount} currency={o.currency} />,
  },
  { key: 'status', header: 'Status', cell: (o) => <PoStatusBadge status={o.status} /> },
];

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

  const clear = () => {
    setSearch('');
    setParams(new URLSearchParams());
  };

  const filtered = q !== '' || status !== undefined || supplierId !== undefined;
  const data = orders.data;

  return (
    <div className="space-y-6">
      <PageHeader
        title="Purchase orders"
        description="Orders to fictional suppliers. Issued orders are frozen and are what invoices are matched against."
        actions={
          canManage && (
            <PrimaryLink to="/app/purchase-orders/new">
              <Plus aria-hidden="true" className="h-4 w-4" />
              New purchase order
            </PrimaryLink>
          )
        }
      />

      {!canManage && (
        <ReadOnlyNotice>
          Switch to the AP Clerk or Finance Manager identity to create or change purchase orders.
        </ReadOnlyNotice>
      )}

      <FilterBar
        label="Filter purchase orders"
        onSubmit={() => update({ q: search.trim(), page: 0 })}
        onClear={clear}
        active={filtered}
      >
        <SearchInput
          label="PO number"
          showLabel
          className="min-w-40 flex-1"
          value={search}
          onChange={(event) => setSearch(event.target.value)}
          maxLength={50}
          placeholder="e.g. PO-000001"
        />
        <FilterSelect
          label="Status"
          value={status ?? ''}
          onChange={(event) => update({ status: event.target.value, page: 0 })}
        >
          <option value="">All</option>
          {PO_STATUSES.map((s) => (
            <option key={s} value={s}>
              {poStatusLabel(s)}
            </option>
          ))}
        </FilterSelect>
        <FilterSelect
          label="Supplier"
          className="min-w-40"
          value={supplierId ?? ''}
          onChange={(event) => update({ supplierId: event.target.value, page: 0 })}
        >
          <option value="">All</option>
          {suppliers.data?.items.map((s) => (
            <option key={s.id} value={s.id}>
              {s.name}
            </option>
          ))}
        </FilterSelect>
        <FilterSubmit>Search</FilterSubmit>
      </FilterBar>

      {orders.isPending ? (
        <TableSkeleton label="Loading purchase orders…" columns={6} />
      ) : orders.isError ? (
        <ErrorBlock error={orders.error} onRetry={() => void orders.refetch()} />
      ) : (
        data && (
          <>
            <DataTable
              caption="Purchase orders"
              columns={COLUMNS}
              rows={data.items}
              rowKey={(o) => o.id}
              busy={orders.isFetching}
              empty={
                filtered ? (
                  <EmptyState title="No purchase orders match your filters.">
                    Change the filters above, or clear them.
                  </EmptyState>
                ) : (
                  <EmptyState title="No purchase orders yet.">
                    {canManage ? 'Create the first one with “New purchase order”.' : null}
                  </EmptyState>
                )
              }
            />
            {data.items.length > 0 && (
              <Pagination
                page={data.page}
                noun="purchase order"
                onPage={(p) => update({ page: p })}
              />
            )}
          </>
        )
      )}
    </div>
  );
}
