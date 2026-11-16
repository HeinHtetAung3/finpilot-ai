import type { PurchaseOrder, PurchaseOrderSummary } from '../types/purchaseOrder';
import { ORBIT, supplier } from './supplierFixtures';

const HARBOR = supplier();

export const HARBOR_REF = {
  id: HARBOR.id,
  supplierCode: HARBOR.supplierCode,
  name: HARBOR.name,
  status: HARBOR.status,
};

export function purchaseOrder(overrides: Partial<PurchaseOrder> = {}): PurchaseOrder {
  return {
    id: '20000000-0000-4000-8000-000000000005',
    poNumber: 'PO-000005',
    supplier: HARBOR_REF,
    currency: 'GBP',
    orderDate: '2026-01-10',
    expectedDeliveryDate: '2026-01-20',
    status: 'DRAFT',
    notes: null,
    totalAmount: '137.50',
    lines: [
      {
        id: '21000000-0000-4000-8000-000000000001',
        lineNumber: 1,
        itemCode: 'PAPER-A4',
        description: 'A4 copy paper, 500 sheets',
        quantity: '10.000',
        unitOfMeasure: 'BOX',
        unitPrice: '12.5000',
        lineAmount: '125.00',
      },
      {
        id: '21000000-0000-4000-8000-000000000002',
        lineNumber: 2,
        itemCode: null,
        description: 'Desk organiser',
        quantity: '1.000',
        unitOfMeasure: 'EA',
        unitPrice: '12.5000',
        lineAmount: '12.50',
      },
    ],
    version: 0,
    issuedAt: null,
    cancelledAt: null,
    cancelReason: null,
    closedAt: null,
    closeReason: null,
    createdAt: '2026-01-10T09:00:00Z',
    updatedAt: '2026-01-10T09:00:00Z',
    ...overrides,
  };
}

export function summaryOf(po: PurchaseOrder): PurchaseOrderSummary {
  return {
    id: po.id,
    poNumber: po.poNumber,
    supplier: po.supplier,
    currency: po.currency,
    orderDate: po.orderDate,
    expectedDeliveryDate: po.expectedDeliveryDate,
    status: po.status,
    totalAmount: po.totalAmount,
    lineCount: po.lines.length,
    createdAt: po.createdAt,
  };
}

export const ISSUED_PO = purchaseOrder({
  id: '20000000-0000-4000-8000-000000000001',
  poNumber: 'PO-000001',
  status: 'ISSUED',
  currency: 'USD',
  totalAmount: '1250.00',
  issuedAt: '2026-01-11T09:00:00Z',
  supplier: {
    id: ORBIT.id,
    supplierCode: ORBIT.supplierCode,
    name: ORBIT.name,
    status: 'INACTIVE',
  },
});
