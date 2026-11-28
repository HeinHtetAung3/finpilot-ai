import { useState } from 'react';
import { Link, useParams } from 'react-router';

import { ErrorBlock, LoadingBlock, ReadOnlyNotice } from '../../components/Feedback';
import { StatusBadge } from '../../components/StatusBadge';
import { ApiError } from '../../lib/apiClient';
import { describeApiError, problemCode } from '../../lib/problems';
import { useHasRole } from '../session/roles';
import { useChangeSupplierStatus, useSupplier } from './supplierQueries';
import { useConfirm } from '../../components/ui';

/** `/app/suppliers/:id`: supplier details with edit and deactivate/reactivate for clerks. */
export function SupplierDetailPage() {
  const { id = '' } = useParams();
  const supplier = useSupplier(id);
  const changeStatus = useChangeSupplierStatus(id);
  const confirm = useConfirm();
  const canManage = useHasRole('AP_CLERK');
  const [message, setMessage] = useState<{ kind: 'success' | 'error'; text: string }>();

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
            message: 'It can no longer be used for new purchase orders or invoices. History is kept.',
            confirmLabel: 'Deactivate supplier',
            tone: 'danger',
          }
        : { title: `Reactivate ${s.supplierCode}?`, confirmLabel: 'Reactivate supplier' },
    );
    if (!ok) return;
    setMessage(undefined);
    try {
      await changeStatus.mutateAsync(action);
      setMessage({
        kind: 'success',
        text: `${s.supplierCode} ${active ? 'deactivated' : 'reactivated'}.`,
      });
    } catch (error) {
      setMessage({
        kind: 'error',
        text:
          problemCode(error) === 'INVALID_STATE'
            ? 'The supplier status changed in the meantime. The page now shows the current status.'
            : describeApiError(error),
      });
      void supplier.refetch();
    }
  };

  return (
    <div className="max-w-3xl space-y-6">
      <Link to="/app/suppliers" className="text-sm font-medium text-brand-700 hover:underline">
        ← Suppliers
      </Link>
      <div className="flex flex-wrap items-start justify-between gap-4">
        <div>
          <h1 className="text-2xl font-bold tracking-tight text-slate-900">{s.name}</h1>
          <p className="mt-1 flex items-center gap-3 text-sm text-slate-600">
            <span className="font-mono">{s.supplierCode}</span>
            <StatusBadge tone={active ? 'up' : 'pending'} label={active ? 'Active' : 'Inactive'} />
          </p>
        </div>
        {canManage && (
          <div className="flex gap-2">
            <Link
              to={`/app/suppliers/${s.id}/edit`}
              className="rounded-lg bg-brand-700 px-4 py-2 text-sm font-medium text-white hover:bg-brand-800"
            >
              Edit
            </Link>
            <button
              type="button"
              onClick={() => void onToggle()}
              disabled={changeStatus.isPending}
              className="rounded-lg border border-slate-300 px-4 py-2 text-sm font-medium text-slate-800 hover:bg-slate-50 disabled:opacity-60"
            >
              {active ? 'Deactivate' : 'Reactivate'}
            </button>
          </div>
        )}
      </div>

      {message && (
        <p
          role={message.kind === 'error' ? 'alert' : 'status'}
          className={`rounded-lg px-4 py-2 text-sm ${
            message.kind === 'error' ? 'bg-rose-50 text-rose-800' : 'bg-emerald-50 text-emerald-800'
          }`}
        >
          {message.text}
        </p>
      )}

      {!canManage && (
        <ReadOnlyNotice>
          Switch to the AP Clerk or Finance Manager identity to change suppliers.
        </ReadOnlyNotice>
      )}

      <section
        aria-labelledby="supplier-details"
        className="rounded-2xl border border-slate-200 bg-white p-5 shadow-sm"
      >
        <h2 id="supplier-details" className="font-semibold text-slate-900">
          Details
        </h2>
        <dl className="mt-3 grid grid-cols-[auto_1fr] gap-x-6 gap-y-2 text-sm">
          <dt className="text-slate-500">Contact</dt>
          <dd>{s.contactName ?? '—'}</dd>
          <dt className="text-slate-500">E-mail</dt>
          <dd>{s.contactEmail ?? '—'}</dd>
          <dt className="text-slate-500">Default currency</dt>
          <dd>{s.defaultCurrency}</dd>
          <dt className="text-slate-500">Payment terms</dt>
          <dd>{s.paymentTermsDays} days</dd>
          <dt className="text-slate-500">Last updated</dt>
          <dd>{new Date(s.updatedAt).toLocaleString()}</dd>
          {s.deactivatedAt && (
            <>
              <dt className="text-slate-500">Deactivated</dt>
              <dd>{new Date(s.deactivatedAt).toLocaleString()}</dd>
            </>
          )}
        </dl>
      </section>
    </div>
  );
}
