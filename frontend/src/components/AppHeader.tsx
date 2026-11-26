import { NavLink } from 'react-router';

import { useSession } from '../features/session/SessionContext';
import { ActorSwitcher } from './ActorSwitcher';
import { ConnectivityIndicator } from './ConnectivityIndicator';

const navClass = ({ isActive }: { isActive: boolean }) =>
  `text-sm font-medium ${isActive ? 'text-teal-800' : 'text-slate-600 hover:text-slate-900'}`;

/**
 * Brand, identity and connectivity. The workspace navigation lives in the sidebar (`AppNav`); on phones the menu
 * button here opens it as a drawer.
 */
export function AppHeader({
  menuOpen,
  onToggleMenu,
}: {
  menuOpen?: boolean;
  onToggleMenu?: () => void;
}) {
  const { state } = useSession();

  return (
    <header className="border-b border-slate-200 bg-white">
      <div className="flex flex-wrap items-center justify-between gap-3 px-4 py-3">
        <div className="flex items-center gap-3">
          {state.status === 'active' && onToggleMenu && (
            <button
              type="button"
              onClick={onToggleMenu}
              aria-expanded={menuOpen}
              aria-controls="app-drawer"
              className="rounded-lg border border-slate-300 px-3 py-1.5 text-sm font-medium text-slate-700 hover:bg-slate-50 md:hidden"
            >
              {menuOpen ? 'Close menu' : 'Menu'}
            </button>
          )}
          <NavLink to="/" className="flex items-center gap-2" aria-label="FinPilot AI home">
            <img src="/favicon.svg" alt="" className="h-8 w-8" />
            <span className="text-lg font-bold tracking-tight text-slate-900">
              FinPilot <span className="text-teal-700">AI</span>
            </span>
          </NavLink>
        </div>
        <div className="flex flex-wrap items-center gap-4">
          <ActorSwitcher />
          <NavLink to="/system-status" className={navClass}>
            System status
          </NavLink>
          <ConnectivityIndicator />
        </div>
      </div>
    </header>
  );
}
