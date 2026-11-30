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

/** Mirrors backend `WorkTaskService.Task`: one record behind a stage of the queue. */
export interface WorkTask {
  kind: StageKey;
  /** The purchase order, reading, invoice or approval request the task is about. */
  recordId: string;
  /** Its number; the file name for a reading. */
  reference: string;
  supplier: string | null;
  /** ISO date, invoices and approval requests only. */
  dueDate: string | null;
  amount: CurrencyAmount | null;
  /** ISO instant it has waited since. */
  since: string | null;
}

export interface WorkTaskList {
  /** ISO date (UTC) due dates are compared with. */
  today: string;
  /** Oldest first. */
  tasks: WorkTask[];
  /** True when a kind had more rows than the server lists (200 per kind). */
  truncated: boolean;
}
