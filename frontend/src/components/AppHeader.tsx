import { Menu, X } from 'lucide-react';
import { NavLink } from 'react-router';

import { useSession } from '../features/session/SessionContext';
import { ActorSwitcher } from './ActorSwitcher';
import { Brand } from './Brand';
import { ConnectivityIndicator } from './ConnectivityIndicator';
import { ThemeToggle } from './ThemeToggle';
import { WorkspaceIndicator } from './WorkspaceIndicator';

const navClass = ({ isActive }: { isActive: boolean }) =>
  `text-sm font-medium ${isActive ? 'text-link' : 'text-slate-600 hover:text-slate-900'}`;

/**
 * The top bar: identity, system status and connectivity. Inside a demo the brand sits in the navy sidebar on wide
 * screens, so here it shows only on phones (next to the menu button) and before a demo starts.
 */
export function AppHeader({
  menuOpen,
  onToggleMenu,
}: {
  menuOpen?: boolean;
  onToggleMenu?: () => void;
}) {
  const { state } = useSession();
  const inDemo = state.status === 'active';

  return (
    <header className="border-b border-line bg-card">
      <div className="flex flex-wrap items-center justify-between gap-3 px-4 py-3 md:px-6">
        <div className="flex items-center gap-3">
          {inDemo && onToggleMenu && (
            <button
              type="button"
              onClick={onToggleMenu}
              aria-expanded={menuOpen}
              aria-controls="app-drawer"
              className="inline-flex items-center gap-1.5 rounded-lg border border-slate-300 px-3 py-1.5 text-sm font-medium text-slate-700 hover:bg-slate-50 md:hidden"
            >
              {menuOpen ? (
                <X aria-hidden="true" className="h-4 w-4" />
              ) : (
                <Menu aria-hidden="true" className="h-4 w-4" />
              )}
              {menuOpen ? 'Close menu' : 'Menu'}
            </button>
          )}
          <div className={inDemo ? 'md:hidden' : undefined}>
            <Brand />
          </div>
          {inDemo && (
            <div className="hidden md:block">
              <WorkspaceIndicator />
            </div>
          )}
        </div>
        <div className="flex min-w-0 max-w-full flex-wrap items-center gap-4">
          <ActorSwitcher />
          <NavLink to="/system-status" className={navClass}>
            System status
          </NavLink>
          <ConnectivityIndicator />
          <ThemeToggle />
        </div>
      </div>
    </header>
  );
}
