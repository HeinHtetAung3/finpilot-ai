/** Mirrors backend `AuditEventResponse`: what was written at the time, never recomputed. */
export interface AuditEvent {
  id: string;
  occurredAt: string;
  /** Snapshot of the identity; `id` is null for SYSTEM (seed data). */
  actor: { id: string | null; displayName: string; roles: string[] };
  action: string;
  entityType: string;
  /** Only for business records; session and workspace events have none. */
  entityId: string | null;
  entityLabel: string | null;
  summary: string;
  changes: Record<string, { from: string | null; to: string | null }>;
}

export interface AuditListParams {
  entityType?: string;
  entityId?: string;
  action?: string;
  actorId?: string;
  /** Local calendar days (`YYYY-MM-DD`), both inclusive. */
  fromDay?: string;
  toDay?: string;
  page?: number;
}
