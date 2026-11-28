import { useNavigate } from 'react-router';

import { useSession } from '../features/session/SessionContext';
import { useConfirm, useToast } from './ui';
import { END_DEMO } from '../features/session/endDemo';

/** Always-visible notice that this is a demonstration with synthetic data (BR-15, ADR-005). */
export function DemoBanner() {
  const { state, end } = useSession();
  const navigate = useNavigate();
  const confirm = useConfirm();
  const toast = useToast();

  const onEnd = async () => {
    if (!(await confirm(END_DEMO))) return;
    try {
      await end();
      navigate('/');
    } catch {
      // A 401 already returns the visitor to the landing page via the session guard.
      toast.error('The demo could not be ended. Please try again.');
    }
  };

  return (
    <div role="note" aria-label="Demo environment" className="bg-amber-400 text-amber-950">
      <div className="mx-auto flex max-w-6xl flex-wrap items-center justify-center gap-x-4 gap-y-1 px-4 py-1.5 text-xs font-medium sm:text-sm">
        <p className="text-center">
          <span className="mr-2 rounded bg-amber-950 px-1.5 py-0.5 text-[10px] font-bold tracking-wider text-amber-300">
            DEMO
          </span>
          Portfolio demonstration using synthetic data only — no real payments, suppliers or
          financial records.
        </p>
        {state.status === 'active' && (
          <p className="flex items-center gap-3">
            <span>
              Workspace expires{' '}
              {new Date(state.session.workspace.expiresAt).toLocaleTimeString([], {
                hour: '2-digit',
                minute: '2-digit',
              })}
            </span>
            <button
              type="button"
              onClick={() => void onEnd()}
              className="rounded border border-amber-950/40 px-2 py-0.5 hover:bg-amber-300 focus-visible:outline-2 focus-visible:outline-amber-950"
            >
              End demo
            </button>
          </p>
        )}
      </div>
    </div>
  );
}
