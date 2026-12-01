import { FilePlus2, ScanText } from 'lucide-react';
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
  INVOICE_STATUSES,
  type InvoiceStatus,
  type InvoiceSummary,
  MATCH_STATUSES,
  type MatchStatus,
} from '../../types/invoice';
import { useHasRole } from '../session/roles';
import { useSuppliers } from '../suppliers/supplierQueries';
import { InvoiceStatusBadge, MatchStatusBadge } from './InvoiceBadges';
import { useInvoices } from './invoiceQueries';
import { INVOICE_STATUS_DISPLAY, MATCH_STATUS_DISPLAY } from './invoiceStatus';

const COLUMNS: Column<InvoiceSummary>[] = [
  {
    key: 'reference',
    // The order under the reference, so the table fits a laptop screen next to the sidebar.
    header: 'Reference / PO',
    className: 'font-mono whitespace-nowrap',
    cell: (i) => (
      <>
        <Link to={`/app/invoices/${i.id}`} className="block font-medium text-link hover:underline">
          {i.reference}
        </Link>
        <span className="block text-xs text-ink-muted">
          {i.purchaseOrder ? i.purchaseOrder.poNumber : 'No PO'}
        </span>
      </>
    ),
  },
  {
    key: 'supplier',
    header: 'Supplier / number',
    cell: (i) => (
      <>
        {i.supplier.name}
        <span className="block font-mono text-xs text-ink-muted">{i.invoiceNumber}</span>
      </>
    ),
  },
  {
    key: 'date',
    header: 'Invoice date',
    className: 'whitespace-nowrap',
    cell: (i) => <DateDisplay value={i.invoiceDate} mode="date" />,
  },
  {
    key: 'total',
    header: 'Total (stated)',
    numeric: true,
    className: 'whitespace-nowrap',
    cell: (i) => <CurrencyDisplay amount={i.totalAmount} currency={i.currency} />,
  },
  {
    key: 'status',
    header: 'Status',
    cell: (i) => (
      <span className="flex flex-wrap gap-1">
        <InvoiceStatusBadge status={i.status} />
        <MatchStatusBadge status={i.matchStatus} />
      </span>
    ),
  },
];

const oneOf = <T extends string>(values: readonly T[], value: string | null): T | undefined =>
  values.includes(value as T) ? (value as T) : undefined;

/**
 * `/app/invoices`: filterable, paged invoice list. Filters live in the URL
 * (`?q=&status=&matchStatus=&supplierId=&page=`). Totals are the amounts stated by the supplier.
 */
export function InvoicesListPage() {
  const [params, setParams] = useSearchParams();
  const q = params.get('q') ?? '';
  const status = oneOf<InvoiceStatus>(INVOICE_STATUSES, params.get('status'));
  const matchStatus = oneOf<MatchStatus>(MATCH_STATUSES, params.get('matchStatus'));
  const supplierId = params.get('supplierId') ?? undefined;
  const page = Math.max(0, Number(params.get('page') ?? 0) || 0);
  const [search, setSearch] = useState(q);
  const canManage = useHasRole('AP_CLERK');

  const invoices = useInvoices({ q: q || undefined, status, matchStatus, supplierId, page });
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

  const filtered =
    q !== '' || status !== undefined || matchStatus !== undefined || supplierId !== undefined;
  const data = invoices.data;

  return (
    <div className="space-y-6">
      <PageHeader
        title="Invoices"
        description="Supplier invoices entered as printed. Matching against the purchase order and receipts decides whether one may be submitted."
        actions={
          canManage && (
            <>
              <Link
                to="/app/extractions"
                className="inline-flex items-center gap-2 rounded-lg border border-line bg-card px-4 py-2 text-sm font-medium text-ink hover:bg-page focus-visible:outline-2 focus-visible:outline-brand-600"
              >
                <ScanText aria-hidden="true" className="h-4 w-4" />
                Read from document
              </Link>
              <PrimaryLink to="/app/invoices/new">
                <FilePlus2 aria-hidden="true" className="h-4 w-4" />
                New invoice
              </PrimaryLink>
            </>
          )
        }
      />

      {!canManage && (
        <ReadOnlyNotice>
          Switch to the AP Clerk or Finance Manager identity to enter or change invoices.
        </ReadOnlyNotice>
      )}

      <FilterBar
        label="Filter invoices"
        onSubmit={() => update({ q: search.trim(), page: 0 })}
        onClear={clear}
        active={filtered}
      >
        <SearchInput
          label="Reference or invoice number"
          showLabel
          className="min-w-52 flex-[2]"
          value={search}
          onChange={(event) => setSearch(event.target.value)}
          maxLength={50}
          placeholder="e.g. AP-000001 or CF-88231"
        />
        <FilterSelect
          label="Status"
          className="min-w-36 flex-1"
          value={status ?? ''}
          onChange={(event) => update({ status: event.target.value, page: 0 })}
        >
          <option value="">All</option>
          {INVOICE_STATUSES.map((s) => (
            <option key={s} value={s}>
              {INVOICE_STATUS_DISPLAY[s].label}
            </option>
          ))}
        </FilterSelect>
        <FilterSelect
          label="Matching"
          className="min-w-36 flex-1"
          value={matchStatus ?? ''}
          onChange={(event) => update({ matchStatus: event.target.value, page: 0 })}
        >
          <option value="">All</option>
          {MATCH_STATUSES.map((s) => (
            <option key={s} value={s}>
              {MATCH_STATUS_DISPLAY[s].label}
            </option>
          ))}
        </FilterSelect>
        <FilterSelect
          label="Supplier"
          className="min-w-40 flex-1"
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

      {invoices.isPending ? (
        <TableSkeleton label="Loading invoices…" columns={6} />
      ) : invoices.isError ? (
        <ErrorBlock error={invoices.error} onRetry={() => void invoices.refetch()} />
      ) : (
        data && (
          <>
            <DataTable
              caption="Invoices"
              columns={COLUMNS}
              rows={data.items}
              rowKey={(i) => i.id}
              busy={invoices.isFetching}
              empty={
                filtered ? (
                  <EmptyState title="No invoices match your filters.">
                    Change the filters above, or clear them.
                  </EmptyState>
                ) : (
                  <EmptyState title="No invoices yet.">
                    {canManage ? 'Enter the first one with “New invoice”.' : null}
                  </EmptyState>
                )
              }
            />
            {data.items.length > 0 && (
              <Pagination page={data.page} noun="invoice" onPage={(p) => update({ page: p })} />
            )}
          </>
        )
      )}
    </div>
  );
}
