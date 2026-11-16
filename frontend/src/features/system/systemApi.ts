import { apiGet, type RequestOptions } from '../../lib/apiClient';
import type { HealthResponse, PingResponse } from '../../types/system';

export const fetchPing = (options?: RequestOptions) =>
  apiGet<PingResponse>('/api/v1/system/ping', options);

/** Health includes the database check on the backend, so UP also means PostgreSQL is reachable. */
export const fetchHealth = (options?: RequestOptions) =>
  apiGet<HealthResponse>('/actuator/health', options);
