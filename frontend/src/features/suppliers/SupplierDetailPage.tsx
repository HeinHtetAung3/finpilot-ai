import { useState } from 'react';
import { Link, useParams } from 'react-router';

import { ErrorBlock, LoadingBlock, ReadOnlyNotice } from '../../components/Feedback';
import { StatusBadge } from '../../components/StatusBadge';
import { ApiError } from '../../lib/apiClient';
import { describeApiError, problemCode } from '../../lib/problems';
import { useHasRole } from '../session/roles';
import { useChangeSupplierStatus, useSupplier } from './supplierQueries';
import { DateDisplay, PageHeader, PrimaryLink, useConfirm, useToast } from '../../components/ui';

/** `/app/suppliers/:id`: supplier details with edit and deactivate/reactivate for clerks. */
export function SupplierDetailPage() {
  const { id = '' } = useParams();
  const supplier = useSupplier(id);
  const changeStatus = useChangeSupplierStatus(id);
  const confirm = useConfirm();
  const toast = useToast();
  const canManage = useHasRole('AP_CLERK');
  const [error, setError] = useState<string>();

  if (supplier.isPending) return <LoadingBlock label="Loading supplier…" />;
  if (supplier.isError) {
    return (
      <div className="space-y-4">
        {supplier.error instanceof ApiError && supplier.error.status === 404 ? (
          <div className="py-8 text-center">
            <h1 className="text-xl font-bold text-slate-900">Supplier not found</h1>
            <p className="mt-2 text-slate-600">It does not exist in your demo workspace.</p>
          </div>
        ) : (
          <ErrorBlock error={supplier.error} onRetry={() => void supplier.refetch()} />
        )}
        <Link to="/app/suppliers" className="font-medium text-brand-700 hover:underline">
          Back to suppliers
        </Link>
      </div>
    );
  }

  const s = supplier.data;
  const active = s.status === 'ACTIVE';

  const onToggle = async () => {
    const action = active ? 'deactivate' : 'reactivate';
    const ok = await confirm(
      active
        ? {
            title: `Deactivate ${s.supplierCode}?`,
            message:
              'It can no longer be used for new purchase orders or invoices. History is kept.',
            confirmLabel: 'Deactivate supplier',
            tone: 'danger',
          }
        : { title: `Reactivate ${s.supplierCode}?`, confirmLabel: 'Reactivate supplier' },
    );
    if (!ok) return;
    setError(undefined);
    try {
      await changeStatus.mutateAsync(action);
      toast.success(`${s.supplierCode} ${active ? 'deactivated' : 'reactivated'}.`);
    } catch (problem) {
      setError(
        problemCode(problem) === 'INVALID_STATE'
          ? 'The supplier status changed in the meantime. The page now shows the current status.'
          : describeApiError(problem),
      );
      void supplier.refetch();
    }
  };

  return (
    <div className="max-w-3xl space-y-6">
      <PageHeader
        breadcrumbs={[{ label: 'Suppliers', to: '/app/suppliers' }, { label: s.supplierCode }]}
        title={s.name}
        description={
          <span className="flex items-center gap-3">
            <span className="font-mono">{s.supplierCode}</span>
            <StatusBadge tone={active ? 'up' : 'pending'} label={active ? 'Active' : 'Inactive'} />
          </span>
        }
        actions={
          canManage && (
            <>
              <PrimaryLink to={`/app/suppliers/${s.id}/edit`}>Edit</PrimaryLink>
              <button
                type="button"
                onClick={() => void onToggle()}
                disabled={changeStatus.isPending}
                className="rounded-lg border border-line bg-card px-4 py-2 text-sm font-medium text-ink hover:bg-page focus-visible:outline-2 focus-visible:outline-brand-600 disabled:opacity-60"
              >
                {active ? 'Deactivate' : 'Reactivate'}
              </button>
            </>
          )
        }
      />

      {error && (
        <p role="alert" className="rounded-lg bg-red-50 px-4 py-2 text-sm text-red-800">
          {error}
        </p>
      )}

      {!canManage && (
        <ReadOnlyNotice>
          Switch to the AP Clerk or Finance Manager identity to change suppliers.
        </ReadOnlyNotice>
      )}

      <section
        aria-labelledby="supplier-details"
        className="rounded-2xl border border-line bg-card p-5 shadow-sm"
      >
        <h2 id="supplier-details" className="font-semibold text-ink">
          Details
        </h2>
        <dl className="mt-3 grid grid-cols-[auto_1fr] gap-x-6 gap-y-2 text-sm">
          <dt className="text-ink-muted">Contact</dt>
          <dd>{s.contactName ?? '—'}</dd>
          <dt className="text-ink-muted">E-mail</dt>
          <dd>{s.contactEmail ?? '—'}</dd>
          <dt className="text-ink-muted">Default currency</dt>
          <dd>{s.defaultCurrency}</dd>
          <dt className="text-ink-muted">Payment terms</dt>
          <dd>{s.paymentTermsDays} days</dd>
          <dt className="text-ink-muted">Last updated</dt>
          <dd>
            <DateDisplay value={s.updatedAt} />
          </dd>
          {s.deactivatedAt && (
            <>
              <dt className="text-ink-muted">Deactivated</dt>
              <dd>
                <DateDisplay value={s.deactivatedAt} />
              </dd>
            </>
          )}
        </dl>
      </section>
    </div>
  );
}
