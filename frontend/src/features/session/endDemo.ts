import { useNavigate } from 'react-router';

import { useConfirm } from '../../components/ui';
import type { ConfirmOptions } from '../../components/ui/confirmContext';
import { useSession } from './SessionContext';

/** The same question wherever the visitor can end the demo (banner, profile menu and workspace settings). */
export const END_DEMO: ConfirmOptions = {
  title: 'End the demo?',
  message: 'Your workspace and its data will be discarded.',
  confirmLabel: 'End demo',
  tone: 'danger',
};

/** Asks, ends the demo on the server and returns to the landing page; `onError` reports a failure its own way. */
export function useEndDemo(onError: () => void): () => Promise<void> {
  const { end } = useSession();
  const confirm = useConfirm();
  const navigate = useNavigate();
  return async () => {
    if (!(await confirm(END_DEMO))) return;
    try {
      await end();
      navigate('/');
    } catch {
      // A 401 already returns the visitor to the landing page via the session guard.
      onError();
    }
  };
}
