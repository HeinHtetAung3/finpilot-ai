import { Link, useNavigate, useParams } from 'react-router';

import { ErrorBlock, LoadingBlock, ReadOnlyNotice } from '../../components/Feedback';
import { useHasRole } from '../session/roles';
import { SupplierForm, type SupplierFormValues } from './SupplierForm';
import { toSupplierFields } from './supplierSchema';
import { useCreateSupplier, useSupplier, useUpdateSupplier } from './supplierQueries';
import { useToast } from '../../components/ui';

const EMPTY: SupplierFormValues = {
  supplierCode: '',
  name: '',
  contactName: '',
  contactEmail: '',
  defaultCurrency: 'EUR',
  paymentTermsDays: 30,
};

function ClerkOnly() {
  return (
    <ReadOnlyNotice>
      Only the AP Clerk or Finance Manager can create or change suppliers. Switch identity in the
      header.
    </ReadOnlyNotice>
  );
}

/** `/app/suppliers/new` */
export function SupplierCreatePage() {
  const navigate = useNavigate();
  const toast = useToast();
  const create = useCreateSupplier();
  const canManage = useHasRole('AP_CLERK');

  return (
    <div className="max-w-3xl space-y-6">
      <Link to="/app/suppliers" className="text-sm font-medium text-brand-700 hover:underline">
        ← Suppliers
      </Link>
      <h1 className="text-2xl font-bold tracking-tight text-slate-900">New supplier</h1>
      {canManage ? (
        <SupplierForm
          mode="create"
          defaultValues={EMPTY}
          submitLabel="Create supplier"
          onCancel={() => navigate('/app/suppliers')}
          onSubmit={async (values) => {
            const created = await create.mutateAsync({
              supplierCode: values.supplierCode.toUpperCase(),
              ...toSupplierFields(values),
            });
            toast.success(`Supplier ${created.supplierCode} created.`);
            navigate(`/app/suppliers/${created.id}`);
          }}
        />
      ) : (
        <ClerkOnly />
      )}
    </div>
  );
}

/** `/app/suppliers/:id/edit` — sends the version it loaded; a newer server version is reported, not overwritten. */
export function SupplierEditPage() {
  const { id = '' } = useParams();
  const navigate = useNavigate();
  const toast = useToast();
  const supplier = useSupplier(id);
  const update = useUpdateSupplier(id);
  const canManage = useHasRole('AP_CLERK');

  if (supplier.isPending) return <LoadingBlock label="Loading supplier…" />;
  if (supplier.isError) return <ErrorBlock error={supplier.error} />;
  const s = supplier.data;

  return (
    <div className="max-w-3xl space-y-6">
      <Link
        to={`/app/suppliers/${s.id}`}
        className="text-sm font-medium text-brand-700 hover:underline"
      >
        ← {s.supplierCode}
      </Link>
      <h1 className="text-2xl font-bold tracking-tight text-slate-900">Edit supplier</h1>
      {canManage ? (
        <SupplierForm
          // Re-mount with fresh values whenever a newer version is loaded (e.g. after "Reload latest").
          key={s.version}
          mode="edit"
          defaultValues={{
            supplierCode: s.supplierCode,
            name: s.name,
            contactName: s.contactName ?? '',
            contactEmail: s.contactEmail ?? '',
            defaultCurrency: s.defaultCurrency,
            paymentTermsDays: s.paymentTermsDays,
          }}
          submitLabel="Save changes"
          onCancel={() => navigate(`/app/suppliers/${s.id}`)}
          onReloadLatest={() => void supplier.refetch()}
          onSubmit={async (values) => {
            await update.mutateAsync({ ...toSupplierFields(values), version: s.version });
            toast.success(`${s.supplierCode} saved.`);
            navigate(`/app/suppliers/${s.id}`);
          }}
        />
      ) : (
        <ClerkOnly />
      )}
    </div>
  );
}
