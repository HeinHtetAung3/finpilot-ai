import type { InvoiceSummary } from '../../types/invoice';

export interface Scenario {
  id: string;
  title: string;
  description: string;
  /** Where to start; undefined when the seeded record no longer exists (discarded). */
  to?: string;
  /** Derived from the current data, never stored: true once the workspace shows the outcome. */
  done?: boolean;
  /** Who can do it. */
  as: 'AP Clerk' | 'Approver' | 'Anyone';
}

/**
 * The "Try these scenarios" checklist (ui-design §4, BRD §8) on the seeded records of seed version 7. Whether a
 * scenario is done is read from the data itself, so the list is honest after a reset and needs no storage.
 */
export function scenarios(invoices: InvoiceSummary[]): Scenario[] {
  const byRef = new Map(invoices.map((i) => [i.reference, i]));
  const link = (ref: string) => {
    const invoice = byRef.get(ref);
    return invoice ? `/app/invoices/${invoice.id}` : undefined;
  };
  const cleared = (ref: string) => {
    const invoice = byRef.get(ref);
    return (
      invoice !== undefined && (invoice.matchStatus === 'MATCHED' || invoice.status !== 'DRAFT')
    );
  };
  const pendingSeeded = ['AP-000004', 'AP-000005'].filter(
    (ref) => byRef.get(ref)?.status === 'PENDING_APPROVAL',
  );

  return [
    {
      id: 'clean',
      title: 'Submit a clean invoice',
      description: 'AP-000001 matches its order and receipt. Submit it for approval.',
      to: link('AP-000001'),
      done: byRef.has('AP-000001') && byRef.get('AP-000001')?.status !== 'DRAFT',
      as: 'AP Clerk',
    },
    {
      id: 'partial-receipt',
      title: 'Clear a partial receipt',
      description:
        'AP-000002 bills 10 but only 6 were received. Receive the other 4 on PO-000002, then run matching again.',
      to: link('AP-000002'),
      done: cleared('AP-000002'),
      as: 'AP Clerk',
    },
    {
      id: 'price',
      title: 'Clear a price mismatch',
      description:
        'AP-000003 charges 105.00 per unit against 100.00 ordered. Correct it and match again.',
      to: link('AP-000003'),
      done: cleared('AP-000003'),
      as: 'AP Clerk',
    },
    {
      id: 'approve',
      title: 'Decide as an approver',
      description:
        'AP-000004 and AP-000005 wait for a decision. Switch to Sam Rivera; the person who submitted cannot approve.',
      to: '/app/approvals',
      done: byRef.has('AP-000004') && pendingSeeded.length === 0,
      as: 'Approver',
    },
    {
      id: 'revise',
      title: 'Revise a rejected invoice',
      description:
        'Sam rejected AP-000007 with a reason. Revise it, match it again and resubmit. AP-000006 shows the end of the road: approved and payment-ready.',
      to: link('AP-000007'),
      done: byRef.has('AP-000007') && byRef.get('AP-000007')?.status !== 'REJECTED',
      as: 'AP Clerk',
    },
    {
      id: 'reading',
      title: 'Let a reader fill an invoice',
      description: 'Pick a sample document, check what was read and confirm it as a draft.',
      to: '/app/extractions',
      as: 'AP Clerk',
    },
    {
      id: 'assistant',
      title: 'Ask the assistant',
      description:
        '“Which invoices are blocked and why?”, answered from this workspace with links.',
      to: '/app/assistant',
      as: 'Anyone',
    },
    {
      id: 'audit',
      title: 'Follow the audit trail',
      description: 'Every change above is recorded with who did it, when and what changed.',
      to: '/app/audit',
      as: 'Anyone',
    },
  ];
}
