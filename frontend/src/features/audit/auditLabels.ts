import type { AuditEvent } from '../../types/audit';

/** Every audited action, grouped by the kind of record (the order of the filter). */
export const ACTION_LABELS: Record<string, string> = {
  SUPPLIER_CREATED: 'Supplier created',
  SUPPLIER_UPDATED: 'Supplier updated',
  SUPPLIER_DEACTIVATED: 'Supplier deactivated',
  SUPPLIER_REACTIVATED: 'Supplier reactivated',
  PO_CREATED: 'Purchase order created',
  PO_UPDATED: 'Purchase order updated',
  PO_DRAFT_DISCARDED: 'Purchase order draft discarded',
  PO_ISSUED: 'Purchase order issued',
  PO_CANCELLED: 'Purchase order cancelled',
  PO_CLOSED: 'Purchase order closed',
  GOODS_RECEIVED: 'Goods received',
  INVOICE_CREATED: 'Invoice created',
  INVOICE_UPDATED: 'Invoice updated',
  INVOICE_DRAFT_DISCARDED: 'Invoice draft discarded',
  INVOICE_DOCUMENT_ATTACHED: 'Document attached',
  INVOICE_DOCUMENT_REMOVED: 'Document removed',
  INVOICE_MATCHED: 'Matching run',
  DISCREPANCIES_EXPLAINED: 'Discrepancies explained',
  ASSISTANT_QUESTION_ANSWERED: 'Assistant question answered',
  INVOICE_SUBMITTED: 'Invoice submitted',
  INVOICE_SUBMISSION_BLOCKED: 'Submission blocked',
  INVOICE_APPROVED: 'Invoice approved',
  INVOICE_REJECTED: 'Invoice rejected',
  INVOICE_REVISED: 'Invoice revised',
  INVOICE_PAYMENT_READY: 'Invoice payment-ready',
  EXCEPTION_NOTE_ADDED: 'Exception note added',
  AI_EXTRACTION_REQUESTED: 'Document reading requested',
  AI_EXTRACTION_CONFIRMED: 'Document reading confirmed',
  AI_EXTRACTION_DISCARDED: 'Document reading discarded',
  SESSION_STARTED: 'Demo started',
  ACTOR_SWITCHED: 'Identity switched',
  SESSION_ENDED: 'Demo ended',
  WORKSPACE_SEEDED: 'Demo data created',
  WORKSPACE_RESET: 'Workspace reset',
};

export const ENTITY_LABELS: Record<string, string> = {
  SUPPLIER: 'Suppliers',
  PURCHASE_ORDER: 'Purchase orders',
  GOODS_RECEIPT: 'Goods receipts',
  INVOICE: 'Invoices',
  AP_EXCEPTION: 'Exceptions',
  AI_EXTRACTION: 'Document readings',
  DEMO_SESSION: 'Demo session',
  DEMO_WORKSPACE: 'Workspace',
};

const ENTITY_PATHS: Record<string, string> = {
  SUPPLIER: '/app/suppliers',
  PURCHASE_ORDER: '/app/purchase-orders',
  GOODS_RECEIPT: '/app/goods-receipts',
  INVOICE: '/app/invoices',
  AP_EXCEPTION: '/app/exceptions',
  AI_EXTRACTION: '/app/extractions',
};

/** The record's page, or undefined when there is none (session events) or the event itself says it is gone. */
export function entityPath(
  entityType: string,
  entityId: string | null,
  action: string,
): string | undefined {
  const base = ENTITY_PATHS[entityType];
  if (!base || !entityId || action.endsWith('_DRAFT_DISCARDED')) return undefined;
  return `${base}/${entityId}`;
}

export function entityLink(event: AuditEvent): string | undefined {
  return entityPath(event.entityType, event.entityId, event.action);
}

const ROLE_LABELS: Record<string, string> = { AP_CLERK: 'AP Clerk', APPROVER: 'Approver' };

/** "Morgan Diaz (AP Clerk, Approver)": the roles held at the time of the event. */
export function actorText(actor: AuditEvent['actor']): string {
  if (actor.id === null) return 'System (demo data)';
  return `${actor.displayName} (${actor.roles.map((r) => ROLE_LABELS[r] ?? r).join(', ')})`;
}
