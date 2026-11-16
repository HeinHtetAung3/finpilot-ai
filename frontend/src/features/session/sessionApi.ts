import { apiDelete, apiGet, apiPost, apiPut } from '../../lib/apiClient';
import type { DemoSession } from '../../types/session';

export const startDemo = () => apiPost<DemoSession>('/api/v1/demo/sessions');

export const fetchSession = (signal?: AbortSignal) =>
  apiGet<DemoSession>('/api/v1/demo/session', { signal });

export const switchActor = (actorId: string) =>
  apiPut<DemoSession>('/api/v1/demo/session/actor', { actorId });

export const endDemo = () => apiDelete('/api/v1/demo/session');

/** Replaces the workspace with fresh demo data; the server requires the literal confirmation word. */
export const resetWorkspace = () =>
  apiPost<DemoSession>('/api/v1/demo/workspace/reset', { confirmation: 'RESET' });
