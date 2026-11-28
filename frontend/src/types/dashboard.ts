/** Mirrors backend `DashboardService.Summary` (api-design §3.2). Amounts are fixed-scale strings per currency. */
export interface DashboardSummary {
  invoices: {
    draft: number;
    pendingApproval: number;
    approved: number;
    rejected: number;
    paymentReady: number;
  };
  openExceptions: number;
  /** `open`: issued or partially received. */
  purchaseOrders: { draft: number; open: number; received: number };
  totalsByCurrency: {
    currency: string;
    pendingApprovalAmount: string;
    paymentReadyAmount: string;
  }[];
  /**
   * Invoices dated in `from`..`to` (ISO dates, inclusive), whatever their status: how many and their totals per
   * currency. Everything above is "as of now"; only this and `invoiceVolume` follow the period.
   */
  period: {
    from: string;
    to: string;
    invoiceCount: number;
    totalsByCurrency: { currency: string; amount: string }[];
  };
  /** The weeks of the period, oldest first; `weekStart` is a Monday (ISO date). Weeks without invoices count 0. */
  invoiceVolume: { weekStart: string; invoices: number }[];
  /** Newest first; `entityId` is null for session and workspace events. */
  recentActivity: {
    occurredAt: string;
    action: string;
    actorDisplayName: string;
    summary: string;
    entityType: string;
    entityId: string | null;
    entityLabel: string | null;
  }[];
}
