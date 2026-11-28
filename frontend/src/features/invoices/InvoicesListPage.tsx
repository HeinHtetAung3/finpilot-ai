import { Search } from 'lucide-react';
import { useState, type FormEvent } from 'react';
import { Link, useSearchParams } from 'react-router';

import { EmptyState, ErrorBlock, LoadingBlock, ReadOnlyNotice } from '../../components/Feedback';
import { formatMoney } from '../../lib/decimal';
import {
  INVOICE_STATUSES,
  MATCH_STATUSES,
  type InvoiceStatus,
  type MatchStatus,
} from '../../types/invoice';
import { useHasRole } from '../session/roles';
import { useSuppliers } from '../suppliers/supplierQueries';
import { InvoiceStatusBadge, MatchStatusBadge } from './InvoiceBadges';
import { useInvoices } from './invoiceQueries';
import { INVOICE_STATUS_DISPLAY, MATCH_STATUS_DISPLAY } from './invoiceStatus';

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

  const onSearch = (event: FormEvent) => {
    event.preventDefault();
    update({ q: search.trim(), page: 0 });
  };

  const filtered =
    q !== '' || status !== undefined || matchStatus !== undefined || supplierId !== undefined;
  const data = invoices.data;
  const select = 'mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 text-sm';

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div>
          <h1 className="text-2xl font-bold tracking-tight text-slate-900">Invoices</h1>
          <p className="mt-1 text-sm text-slate-600">
            Supplier invoices entered as printed. Matching against the purchase order and receipts
            decides whether one may be submitted.
          </p>
        </div>
        {canManage && (
          <div className="flex flex-wrap gap-2">
            <Link
              to="/app/extractions"
              className="rounded-lg border border-slate-300 px-4 py-2 text-sm font-medium text-slate-800 hover:bg-slate-50"
            >
              Read from document
            </Link>
            <Link
              to="/app/invoices/new"
              className="rounded-lg bg-brand-700 px-4 py-2 text-sm font-medium text-white hover:bg-brand-800"
            >
              New invoice
            </Link>
          </div>
        )}
      </div>

      {!canManage && (
        <ReadOnlyNotice>
          Switch to the AP Clerk or Finance Manager identity to enter or change invoices.
        </ReadOnlyNotice>
      )}

      <form
        role="search"
        onSubmit={onSearch}
        className="grid gap-3 rounded-2xl border border-slate-200 bg-white shadow-sm p-4 sm:grid-cols-2 lg:grid-cols-[2fr_1fr_1fr_1fr_auto] lg:items-end"
      >
        <div>
          <label htmlFor="invoice-search" className="block text-sm font-medium text-slate-800">
            Reference or invoice number
          </label>
          <div className="relative">
            <Search
              aria-hidden="true"
              className="pointer-events-none absolute top-1/2 left-3 mt-0.5 h-4 w-4 -translate-y-1/2 text-slate-400"
            />
            <input
              id="invoice-search"
              type="search"
              value={search}
              onChange={(event) => setSearch(event.target.value)}
              maxLength={50}
              placeholder="e.g. AP-000001 or CF-88231"
              className={`${select} pl-9`}
            />
          </div>
        </div>
        <div>
          <label htmlFor="invoice-status" className="block text-sm font-medium text-slate-800">
            Status
          </label>
          <select
            id="invoice-status"
            value={status ?? ''}
            onChange={(event) => update({ status: event.target.value, page: 0 })}
            className={select}
          >
            <option value="">All</option>
            {INVOICE_STATUSES.map((s) => (
              <option key={s} value={s}>
                {INVOICE_STATUS_DISPLAY[s].label}
              </option>
            ))}
          </select>
        </div>
        <div>
          <label htmlFor="invoice-match" className="block text-sm font-medium text-slate-800">
            Matching
          </label>
          <select
            id="invoice-match"
            value={matchStatus ?? ''}
            onChange={(event) => update({ matchStatus: event.target.value, page: 0 })}
            className={select}
          >
            <option value="">All</option>
            {MATCH_STATUSES.map((s) => (
              <option key={s} value={s}>
                {MATCH_STATUS_DISPLAY[s].label}
              </option>
            ))}
          </select>
        </div>
        <div>
          <label htmlFor="invoice-supplier" className="block text-sm font-medium text-slate-800">
            Supplier
          </label>
          <select
            id="invoice-supplier"
            value={supplierId ?? ''}
            onChange={(event) => update({ supplierId: event.target.value, page: 0 })}
            className={select}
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

      {invoices.isPending ? (
        <LoadingBlock label="Loading invoices…" />
      ) : invoices.isError ? (
        <ErrorBlock error={invoices.error} onRetry={() => void invoices.refetch()} />
      ) : data && data.items.length === 0 ? (
        filtered ? (
          <EmptyState title="No invoices match your filters.">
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
          <EmptyState title="No invoices yet.">
            {canManage ? 'Enter the first one with “New invoice”.' : null}
          </EmptyState>
        )
      ) : (
        data && (
          <>
            <div
              className="overflow-x-auto rounded-2xl border border-slate-200 bg-white shadow-sm"
              aria-busy={invoices.isFetching}
            >
              <table className="stack-table w-full text-left text-sm">
                <caption className="sr-only">Invoices</caption>
                <thead className="border-b border-slate-200 bg-slate-50 text-xs uppercase tracking-wide text-slate-500">
                  <tr>
                    <th scope="col" className="px-4 py-2 font-medium">
                      Reference
                    </th>
                    <th scope="col" className="px-4 py-2 font-medium">
                      Supplier / number
                    </th>
                    <th scope="col" className="px-4 py-2 font-medium">
                      PO
                    </th>
                    <th scope="col" className="px-4 py-2 font-medium">
                      Invoice date
                    </th>
                    <th scope="col" className="px-4 py-2 text-right font-medium">
                      Total (stated)
                    </th>
                    <th scope="col" className="px-4 py-2 font-medium">
                      Status
                    </th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100">
                  {data.items.map((invoice) => (
                    <tr key={invoice.id} className="hover:bg-slate-50">
                      <td data-label="Reference" className="px-4 py-2 font-mono whitespace-nowrap">
                        <Link
                          to={`/app/invoices/${invoice.id}`}
                          className="font-medium text-brand-800 hover:underline"
                        >
                          {invoice.reference}
                        </Link>
                      </td>
                      <td data-label="Supplier / number" className="px-4 py-2">
                        {invoice.supplier.name}
                        <span className="block font-mono text-xs text-slate-500">
                          {invoice.invoiceNumber}
                        </span>
                      </td>
                      <td data-label="PO" className="px-4 py-2 font-mono whitespace-nowrap">
                        {invoice.purchaseOrder?.poNumber ?? '—'}
                      </td>
                      <td data-label="Invoice date" className="px-4 py-2 whitespace-nowrap">
                        {invoice.invoiceDate}
                      </td>
                      <td
                        data-label="Total (stated)"
                        className="px-4 py-2 text-right whitespace-nowrap tabular-nums"
                      >
                        {formatMoney(invoice.totalAmount, invoice.currency)}
                      </td>
                      <td data-label="Status" className="px-4 py-2">
                        <div className="flex flex-wrap gap-1">
                          <InvoiceStatusBadge status={invoice.status} />
                          <MatchStatusBadge status={invoice.matchStatus} />
                        </div>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            <nav aria-label="Pagination" className="flex items-center justify-between text-sm">
              <p className="text-slate-600">
                {data.page.totalElements} invoice{data.page.totalElements === 1 ? '' : 's'} · page{' '}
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
