import type { DemoRole } from '../../types/session';
import { useSession } from './SessionContext';

/**
 * Whether the current identity holds `role`. Used only to show or hide controls: the server enforces every rule
 * regardless of what the UI shows.
 */
export function useHasRole(role: DemoRole): boolean {
  const { state } = useSession();
  return state.status === 'active' && state.session.actor.roles.includes(role);
}
