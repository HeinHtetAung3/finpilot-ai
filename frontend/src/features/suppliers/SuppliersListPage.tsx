import { Search } from 'lucide-react';
import { useState, type FormEvent } from 'react';
import { Link, useSearchParams } from 'react-router';

import { EmptyState, ErrorBlock, LoadingBlock, ReadOnlyNotice } from '../../components/Feedback';
import { StatusBadge } from '../../components/StatusBadge';
import type { SupplierStatus } from '../../types/supplier';
import { useHasRole } from '../session/roles';
import { useSuppliers } from './supplierQueries';

/**
 * `/app/suppliers`: searchable, filterable, paged supplier list. Filters live in the URL (`?q=&status=&page=`), so
 * they survive reloads and the back button.
 */
export function SuppliersListPage() {
  const [params, setParams] = useSearchParams();
  const q = params.get('q') ?? '';
  const status = (params.get('status') as SupplierStatus | null) ?? undefined;
  const page = Math.max(0, Number(params.get('page') ?? 0) || 0);
  const [search, setSearch] = useState(q);
  const canManage = useHasRole('AP_CLERK');

  // Page size uses the server default (20), so URLs stay short.
  const suppliers = useSuppliers({ q: q || undefined, status, page });

  const update = (next: { q?: string; status?: string; page?: number }) => {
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

  const filtered = q !== '' || status !== undefined;
  const data = suppliers.data;

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div>
          <h1 className="text-2xl font-bold tracking-tight text-slate-900">Suppliers</h1>
          <p className="mt-1 text-sm text-slate-600">Fictional vendors in your demo workspace.</p>
        </div>
        {canManage && (
          <Link
            to="/app/suppliers/new"
            className="rounded-lg bg-brand-700 px-4 py-2 text-sm font-medium text-white hover:bg-brand-800"
          >
            New supplier
          </Link>
        )}
      </div>

      {!canManage && (
        <ReadOnlyNotice>
          Switch to the AP Clerk or Finance Manager identity to create or change suppliers.
        </ReadOnlyNotice>
      )}

      <form
        role="search"
        onSubmit={onSearch}
        className="flex flex-wrap items-end gap-3 rounded-2xl border border-slate-200 bg-white shadow-sm p-4"
      >
        <div className="min-w-48 flex-1">
          <label htmlFor="supplier-search" className="block text-sm font-medium text-slate-800">
            Search code or name
          </label>
          <div className="relative">
            <Search
              aria-hidden="true"
              className="pointer-events-none absolute top-1/2 left-3 mt-0.5 h-4 w-4 -translate-y-1/2 text-slate-400"
            />
            <input
              id="supplier-search"
              type="search"
              value={search}
              onChange={(event) => setSearch(event.target.value)}
              maxLength={100}
              className="mt-1 w-full rounded-lg border border-slate-300 py-2 pr-3 pl-9 text-sm"
            />
          </div>
        </div>
        <div>
          <label htmlFor="supplier-status" className="block text-sm font-medium text-slate-800">
            Status
          </label>
          <select
            id="supplier-status"
            value={status ?? ''}
            onChange={(event) => update({ status: event.target.value, page: 0 })}
            className="mt-1 rounded-lg border border-slate-300 px-3 py-2 text-sm"
          >
            <option value="">All</option>
            <option value="ACTIVE">Active</option>
            <option value="INACTIVE">Inactive</option>
          </select>
        </div>
        <button
          type="submit"
          className="rounded-lg border border-slate-300 px-4 py-2 text-sm font-medium text-slate-800 hover:bg-slate-50"
        >
          Search
        </button>
      </form>

      {suppliers.isPending ? (
        <LoadingBlock label="Loading suppliers…" />
      ) : suppliers.isError ? (
        <ErrorBlock error={suppliers.error} onRetry={() => void suppliers.refetch()} />
      ) : data && data.items.length === 0 ? (
        filtered ? (
          <EmptyState title="No suppliers match your filters.">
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
          <EmptyState title="No suppliers yet.">
            {canManage ? 'Create the first one with “New supplier”.' : null}
          </EmptyState>
        )
      ) : (
        data && (
          <>
            <div
              className="overflow-x-auto rounded-2xl border border-slate-200 bg-white shadow-sm"
              aria-busy={suppliers.isFetching}
            >
              <table className="stack-table w-full text-left text-sm">
                <caption className="sr-only">Suppliers</caption>
                <thead className="border-b border-slate-200 bg-slate-50 text-xs uppercase tracking-wide text-slate-500">
                  <tr>
                    <th scope="col" className="px-4 py-2 font-medium">
                      Code
                    </th>
                    <th scope="col" className="px-4 py-2 font-medium">
                      Name
                    </th>
                    <th scope="col" className="px-4 py-2 font-medium">
                      Currency
                    </th>
                    <th scope="col" className="px-4 py-2 text-right font-medium">
                      Terms
                    </th>
                    <th scope="col" className="px-4 py-2 font-medium">
                      Status
                    </th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100">
                  {data.items.map((supplier) => (
                    <tr key={supplier.id} className="hover:bg-slate-50">
                      <td data-label="Code" className="px-4 py-2 font-mono whitespace-nowrap">
                        <Link
                          to={`/app/suppliers/${supplier.id}`}
                          className="font-medium text-brand-800 hover:underline"
                        >
                          {supplier.supplierCode}
                        </Link>
                      </td>
                      <td data-label="Name" className="px-4 py-2">
                        {supplier.name}
                      </td>
                      <td data-label="Currency" className="px-4 py-2">
                        {supplier.defaultCurrency}
                      </td>
                      <td
                        data-label="Terms"
                        className="px-4 py-2 text-right whitespace-nowrap tabular-nums"
                      >
                        {supplier.paymentTermsDays} days
                      </td>
                      <td data-label="Status" className="px-4 py-2">
                        <StatusBadge
                          tone={supplier.status === 'ACTIVE' ? 'up' : 'pending'}
                          label={supplier.status === 'ACTIVE' ? 'Active' : 'Inactive'}
                        />
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            <nav aria-label="Pagination" className="flex items-center justify-between text-sm">
              <p className="text-slate-600">
                {data.page.totalElements} supplier{data.page.totalElements === 1 ? '' : 's'} · page{' '}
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
