import { Link, useNavigate, useParams } from 'react-router';

import { ErrorBlock, LoadingBlock, ReadOnlyNotice } from '../../components/Feedback';
import { formatQuantity } from '../../lib/decimal';
import type { PurchaseOrder } from '../../types/purchaseOrder';
import { useHasRole } from '../session/roles';
import { PurchaseOrderForm } from './PurchaseOrderForm';
import {
  useCreatePurchaseOrder,
  usePurchaseOrder,
  useUpdatePurchaseOrder,
} from './purchaseOrderQueries';
import {
  EMPTY_LINE,
  toPurchaseOrderRequest,
  type PurchaseOrderFormValues,
} from './purchaseOrderSchema';
import { useToast } from '../../components/ui';

/** Today's date in the visitor's time zone as `YYYY-MM-DD`. */
function today(): string {
  const now = new Date();
  const local = new Date(now.getTime() - now.getTimezoneOffset() * 60_000);
  return local.toISOString().slice(0, 10);
}

function ClerkOnly() {
  return (
    <ReadOnlyNotice>
      Only the AP Clerk or Finance Manager can create or change purchase orders. Switch identity in
      the header.
    </ReadOnlyNotice>
  );
}

/** `/app/purchase-orders/new`: creates a draft (numbered by the server, e.g. PO-000006). */
export function PurchaseOrderCreatePage() {
  const navigate = useNavigate();
  const toast = useToast();
  const create = useCreatePurchaseOrder();
  const canManage = useHasRole('AP_CLERK');
  const defaults: PurchaseOrderFormValues = {
    supplierId: '',
    currency: 'EUR',
    orderDate: today(),
    expectedDeliveryDate: '',
    notes: '',
    lines: [{ ...EMPTY_LINE }],
  };

  return (
    <div className="max-w-5xl space-y-6">
      <Link
        to="/app/purchase-orders"
        className="text-sm font-medium text-brand-700 hover:underline"
      >
        ← Purchase orders
      </Link>
      <h1 className="text-2xl font-bold tracking-tight text-slate-900">New purchase order</h1>
      {canManage ? (
        <PurchaseOrderForm
          defaultValues={defaults}
          submitLabel="Save draft"
          onCancel={() => navigate('/app/purchase-orders')}
          onSubmit={async (values) => {
            const created = await create.mutateAsync(toPurchaseOrderRequest(values));
            toast.success(`Purchase order ${created.poNumber} created as a draft.`);
            navigate(`/app/purchase-orders/${created.id}`);
          }}
        />
      ) : (
        <ClerkOnly />
      )}
    </div>
  );
}

function toFormValues(po: PurchaseOrder): PurchaseOrderFormValues {
  return {
    supplierId: po.supplier.id,
    currency: po.currency,
    orderDate: po.orderDate,
    expectedDeliveryDate: po.expectedDeliveryDate ?? '',
    notes: po.notes ?? '',
    lines: po.lines.map((line) => ({
      itemCode: line.itemCode ?? '',
      description: line.description,
      // Drop the fixed-scale padding for editing ("10.000" → "10"); the value is unchanged.
      quantity: formatQuantity(line.quantity),
      unitOfMeasure: line.unitOfMeasure,
      unitPrice: line.unitPrice.replace(/(\.\d\d)0+$/, '$1'),
    })),
  };
}

/** `/app/purchase-orders/:id/edit`: drafts only; sends the loaded version so concurrent edits are detected. */
export function PurchaseOrderEditPage() {
  const { id = '' } = useParams();
  const navigate = useNavigate();
  const toast = useToast();
  const order = usePurchaseOrder(id);
  const update = useUpdatePurchaseOrder(id);
  const canManage = useHasRole('AP_CLERK');

  if (order.isPending) return <LoadingBlock label="Loading purchase order…" />;
  if (order.isError) return <ErrorBlock error={order.error} />;
  const po = order.data;

  return (
    <div className="max-w-5xl space-y-6">
      <Link
        to={`/app/purchase-orders/${po.id}`}
        className="text-sm font-medium text-brand-700 hover:underline"
      >
        ← {po.poNumber}
      </Link>
      <h1 className="text-2xl font-bold tracking-tight text-slate-900">Edit draft {po.poNumber}</h1>
      {!canManage ? (
        <ClerkOnly />
      ) : po.status !== 'DRAFT' ? (
        <ReadOnlyNotice>
          This purchase order has been issued or cancelled and can no longer be edited.
        </ReadOnlyNotice>
      ) : (
        <PurchaseOrderForm
          // Re-mount with fresh values whenever a newer version is loaded (e.g. after "Reload latest").
          key={po.version}
          defaultValues={toFormValues(po)}
          currentSupplier={po.supplier}
          submitLabel="Save changes"
          onCancel={() => navigate(`/app/purchase-orders/${po.id}`)}
          onReloadLatest={() => void order.refetch()}
          onSubmit={async (values) => {
            await update.mutateAsync({ ...toPurchaseOrderRequest(values), version: po.version });
            toast.success(`${po.poNumber} saved.`);
            navigate(`/app/purchase-orders/${po.id}`);
          }}
        />
      )}
    </div>
  );
}
