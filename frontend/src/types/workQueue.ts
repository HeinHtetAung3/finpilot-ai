/** Mirrors backend `WorkQueueService.WorkQueue` (api-design §3.14): for the identity the visitor is acting as. */
export type StageKey =
  | 'PURCHASE_ORDERS_TO_ISSUE'
  | 'READINGS_TO_CHECK'
  | 'INVOICES_TO_MATCH'
  | 'INVOICES_BLOCKED'
  | 'INVOICES_TO_SUBMIT'
  | 'INVOICES_TO_REVISE'
  | 'INVOICES_TO_HAND_OVER'
  | 'APPROVALS_TO_DECIDE';

export interface CurrencyAmount {
  currency: string;
  amount: string;
}

export interface WorkSummary {
  count: number;
  /** ISO instant of the oldest item, or null. */
  since: string | null;
  totalsByCurrency: CurrencyAmount[];
}

export interface WorkStage extends WorkSummary {
  key: StageKey;
}

export interface WorkQueue {
  /** ISO date (UTC) the due dates were compared with. */
  today: string;
  toDo: number;
  overdue: WorkSummary;
  dueSoon: WorkSummary;
  withAnotherPerson: WorkSummary;
  /** Only stages with something waiting, in workflow order. */
  stages: WorkStage[];
}
