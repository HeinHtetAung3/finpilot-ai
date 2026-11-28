import { Link, useNavigate, useParams } from 'react-router';

import { ErrorBlock, LoadingBlock, ReadOnlyNotice } from '../../components/Feedback';
import { formatQuantity } from '../../lib/decimal';
import type { Invoice } from '../../types/invoice';
import { useHasRole } from '../session/roles';
import { InvoiceForm } from './InvoiceForm';
import { useCreateInvoice, useInvoice, useUpdateInvoice } from './invoiceQueries';
import { EMPTY_INVOICE_LINE, toInvoiceRequest, type InvoiceFormValues } from './invoiceSchema';
import { useToast } from '../../components/ui';

/** Today's date in the visitor's time zone as `YYYY-MM-DD`. */
function today(): string {
  const now = new Date();
  return new Date(now.getTime() - now.getTimezoneOffset() * 60_000).toISOString().slice(0, 10);
}

function ClerkOnly() {
  return (
    <ReadOnlyNotice>
      Only the AP Clerk or Finance Manager can enter or change invoices. Switch identity in the
      header.
    </ReadOnlyNotice>
  );
}

/** `/app/invoices/new`: a manual draft, numbered by the server (e.g. AP-000004). */
export function InvoiceCreatePage() {
  const navigate = useNavigate();
  const toast = useToast();
  const create = useCreateInvoice();
  const canManage = useHasRole('AP_CLERK');
  const defaults: InvoiceFormValues = {
    supplierId: '',
    purchaseOrderId: '',
    invoiceNumber: '',
    invoiceDate: today(),
    dueDate: '',
    currency: 'EUR',
    subtotalAmount: '',
    taxAmount: '0.00',
    totalAmount: '',
    notes: '',
    lines: [{ ...EMPTY_INVOICE_LINE }],
  };

  return (
    <div className="max-w-5xl space-y-6">
      <Link to="/app/invoices" className="text-sm font-medium text-brand-700 hover:underline">
        ← Invoices
      </Link>
      <h1 className="text-2xl font-bold tracking-tight text-slate-900">New invoice</h1>
      {canManage ? (
        <InvoiceForm
          defaultValues={defaults}
          submitLabel="Save draft"
          onCancel={() => navigate('/app/invoices')}
          onSubmit={async (values) => {
            const created = await create.mutateAsync(toInvoiceRequest(values));
            toast.success(`Invoice ${created.reference} created as a draft.`);
            navigate(`/app/invoices/${created.id}`);
          }}
        />
      ) : (
        <ClerkOnly />
      )}
    </div>
  );
}

function toFormValues(invoice: Invoice): InvoiceFormValues {
  return {
    supplierId: invoice.supplier.id,
    purchaseOrderId: invoice.purchaseOrder?.id ?? '',
    invoiceNumber: invoice.invoiceNumber,
    invoiceDate: invoice.invoiceDate,
    dueDate: invoice.dueDate ?? '',
    currency: invoice.currency,
    subtotalAmount: invoice.subtotalAmount,
    taxAmount: invoice.taxAmount,
    totalAmount: invoice.totalAmount,
    notes: invoice.notes ?? '',
    lines: invoice.lines.map((line) => ({
      purchaseOrderItemId: line.purchaseOrderLine?.id ?? '',
      description: line.description,
      quantity: formatQuantity(line.quantity),
      unitPrice: line.unitPrice.replace(/(\.\d\d)0+$/, '$1'),
    })),
  };
}

/** `/app/invoices/:id/edit`: drafts only; sends the loaded version so concurrent edits are detected. */
export function InvoiceEditPage() {
  const { id = '' } = useParams();
  const navigate = useNavigate();
  const toast = useToast();
  const invoice = useInvoice(id);
  const update = useUpdateInvoice(id);
  const canManage = useHasRole('AP_CLERK');

  if (invoice.isPending) return <LoadingBlock label="Loading invoice…" />;
  if (invoice.isError) return <ErrorBlock error={invoice.error} />;
  const inv = invoice.data;

  return (
    <div className="max-w-5xl space-y-6">
      <Link
        to={`/app/invoices/${inv.id}`}
        className="text-sm font-medium text-brand-700 hover:underline"
      >
        ← {inv.reference}
      </Link>
      <h1 className="text-2xl font-bold tracking-tight text-slate-900">
        Edit draft {inv.reference}
      </h1>
      {!canManage ? (
        <ClerkOnly />
      ) : inv.status !== 'DRAFT' ? (
        <ReadOnlyNotice>
          This invoice has been submitted and can no longer be edited.
        </ReadOnlyNotice>
      ) : (
        <InvoiceForm
          key={inv.version}
          defaultValues={toFormValues(inv)}
          currentSupplier={inv.supplier}
          currentOrder={inv.purchaseOrder}
          submitLabel="Save changes"
          onCancel={() => navigate(`/app/invoices/${inv.id}`)}
          onReloadLatest={() => void invoice.refetch()}
          onSubmit={async (values) => {
            await update.mutateAsync({ ...toInvoiceRequest(values), version: inv.version });
            toast.success(`${inv.reference} saved.`);
            navigate(`/app/invoices/${inv.id}`);
          }}
        />
      )}
    </div>
  );
}
