import { apiGet } from '../../lib/apiClient';
import type { PageResponse } from '../../types/api';
import type { AuditEvent, AuditListParams } from '../../types/audit';

/** Midnight at the start of a local day (plus `addDays`) as an instant; undefined for anything that is not a date. */
export function localDayStart(day: string | undefined, addDays = 0): string | undefined {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(day ?? '');
  if (!match) return undefined;
  const date = new Date(Number(match[1]), Number(match[2]) - 1, Number(match[3]) + addDays);
  return Number.isNaN(date.getTime()) ? undefined : date.toISOString();
}

/** The API takes instants (`from` inclusive, `to` exclusive); the screen works with whole local days. */
export function listAuditEvents(params: AuditListParams, signal?: AbortSignal) {
  const query = new URLSearchParams();
  if (params.entityType) query.set('entityType', params.entityType);
  if (params.entityId) query.set('entityId', params.entityId);
  if (params.action) query.set('action', params.action);
  if (params.actorId) query.set('actorId', params.actorId);
  const from = localDayStart(params.fromDay);
  const to = localDayStart(params.toDay, 1);
  if (from) query.set('from', from);
  if (to) query.set('to', to);
  if (params.page) query.set('page', String(params.page));
  const suffix = query.size > 0 ? `?${query}` : '';
  return apiGet<PageResponse<AuditEvent>>(`/api/v1/audit-events${suffix}`, { signal });
}
