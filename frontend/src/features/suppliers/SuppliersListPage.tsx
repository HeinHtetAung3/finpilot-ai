import { Plus } from 'lucide-react';
import { useState } from 'react';
import { Link, useSearchParams } from 'react-router';

import { EmptyState, ErrorBlock, ReadOnlyNotice } from '../../components/Feedback';
import { StatusBadge } from '../../components/StatusBadge';
import {
  type Column,
  DataTable,
  FilterBar,
  FilterSelect,
  FilterSubmit,
  PageHeader,
  Pagination,
  PrimaryLink,
  SearchInput,
  TableSkeleton,
} from '../../components/ui';
import { CURRENCIES, type CurrencyCode } from '../../types/api';
import type { Supplier, SupplierStatus } from '../../types/supplier';
import { useHasRole } from '../session/roles';
import { useSuppliers } from './supplierQueries';

const isCurrency = (value: string | null): value is CurrencyCode =>
  CURRENCIES.includes(value as CurrencyCode);

const COLUMNS: Column<Supplier>[] = [
  {
    key: 'code',
    header: 'Code',
    className: 'font-mono whitespace-nowrap',
    cell: (s) => (
      <Link to={`/app/suppliers/${s.id}`} className="font-medium text-brand-700 hover:underline">
        {s.supplierCode}
      </Link>
    ),
  },
  { key: 'name', header: 'Name', cell: (s) => s.name },
  { key: 'currency', header: 'Currency', cell: (s) => s.defaultCurrency },
  {
    key: 'terms',
    header: 'Terms',
    numeric: true,
    className: 'whitespace-nowrap',
    cell: (s) => `${s.paymentTermsDays} days`,
  },
  {
    key: 'status',
    header: 'Status',
    cell: (s) => (
      <StatusBadge
        tone={s.status === 'ACTIVE' ? 'up' : 'pending'}
        label={s.status === 'ACTIVE' ? 'Active' : 'Inactive'}
      />
    ),
  },
];

/**
 * `/app/suppliers`: searchable, filterable, paged supplier list. Filters live in the URL
 * (`?q=&status=&currency=&page=`), so they survive reloads and the back button.
 */
export function SuppliersListPage() {
  const [params, setParams] = useSearchParams();
  const q = params.get('q') ?? '';
  const status = (params.get('status') as SupplierStatus | null) ?? undefined;
  const rawCurrency = params.get('currency');
  const currency = isCurrency(rawCurrency) ? rawCurrency : undefined;
  const page = Math.max(0, Number(params.get('page') ?? 0) || 0);
  const [search, setSearch] = useState(q);
  const canManage = useHasRole('AP_CLERK');

  // Page size uses the server default (20), so URLs stay short.
  const suppliers = useSuppliers({ q: q || undefined, status, currency, page });

  const update = (next: { q?: string; status?: string; currency?: string; page?: number }) => {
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

  const filtered = q !== '' || status !== undefined || currency !== undefined;
  const data = suppliers.data;

  return (
    <div className="space-y-6">
      <PageHeader
        title="Suppliers"
        description="Fictional vendors in your demo workspace."
        actions={
          canManage && (
            <PrimaryLink to="/app/suppliers/new">
              <Plus aria-hidden="true" className="h-4 w-4" />
              New supplier
            </PrimaryLink>
          )
        }
      />

      {!canManage && (
        <ReadOnlyNotice>
          Switch to the AP Clerk or Finance Manager identity to create or change suppliers.
        </ReadOnlyNotice>
      )}

      <FilterBar
        label="Filter suppliers"
        onSubmit={() => update({ q: search.trim(), page: 0 })}
        onClear={clear}
        active={filtered}
      >
        <SearchInput
          label="Search code or name"
          showLabel
          className="min-w-48 flex-1"
          value={search}
          onChange={(event) => setSearch(event.target.value)}
          maxLength={100}
        />
        <FilterSelect
          label="Status"
          value={status ?? ''}
          onChange={(event) => update({ status: event.target.value, page: 0 })}
        >
          <option value="">All</option>
          <option value="ACTIVE">Active</option>
          <option value="INACTIVE">Inactive</option>
        </FilterSelect>
        <FilterSelect
          label="Currency"
          value={currency ?? ''}
          onChange={(event) => update({ currency: event.target.value, page: 0 })}
        >
          <option value="">All</option>
          {CURRENCIES.map((c) => (
            <option key={c} value={c}>
              {c}
            </option>
          ))}
        </FilterSelect>
        <FilterSubmit>Search</FilterSubmit>
      </FilterBar>

      {suppliers.isPending ? (
        <TableSkeleton label="Loading suppliers…" columns={5} />
      ) : suppliers.isError ? (
        <ErrorBlock error={suppliers.error} onRetry={() => void suppliers.refetch()} />
      ) : (
        data && (
          <>
            <DataTable
              caption="Suppliers"
              columns={COLUMNS}
              rows={data.items}
              rowKey={(s) => s.id}
              busy={suppliers.isFetching}
              empty={
                filtered ? (
                  <EmptyState title="No suppliers match your filters.">
                    Change the filters above, or clear them.
                  </EmptyState>
                ) : (
                  <EmptyState title="No suppliers yet.">
                    {canManage ? 'Create the first one with “New supplier”.' : null}
                  </EmptyState>
                )
              }
            />
            {data.items.length > 0 && (
              <Pagination page={data.page} noun="supplier" onPage={(p) => update({ page: p })} />
            )}
          </>
        )
      )}
    </div>
  );
}
