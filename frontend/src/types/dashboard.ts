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
  /** The last 8 weeks, oldest first; `weekStart` is a Monday (ISO date). Weeks without invoices count 0. */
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
