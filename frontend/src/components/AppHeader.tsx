import { NavLink } from 'react-router';

import { useSession } from '../features/session/SessionContext';
import { ActorSwitcher } from './ActorSwitcher';
import { ConnectivityIndicator } from './ConnectivityIndicator';

const navClass = ({ isActive }: { isActive: boolean }) =>
  `text-sm font-medium ${isActive ? 'text-teal-800' : 'text-slate-600 hover:text-slate-900'}`;

export function AppHeader() {
  const { state } = useSession();

  return (
    <header className="border-b border-slate-200 bg-white">
      <div className="mx-auto flex max-w-6xl flex-wrap items-center justify-between gap-3 px-4 py-3">
        <NavLink to="/" className="flex items-center gap-2" aria-label="FinPilot AI home">
          <img src="/favicon.svg" alt="" className="h-8 w-8" />
          <span className="text-lg font-bold tracking-tight text-slate-900">
            FinPilot <span className="text-teal-700">AI</span>
          </span>
        </NavLink>
        <nav aria-label="Main" className="flex flex-wrap items-center gap-4">
          {state.status === 'active' && (
            <>
              <NavLink to="/app" end className={navClass}>
                Workspace
              </NavLink>
              <NavLink to="/app/suppliers" className={navClass}>
                Suppliers
              </NavLink>
              <NavLink to="/app/purchase-orders" className={navClass}>
                Purchase orders
              </NavLink>
              <NavLink to="/app/goods-receipts" className={navClass}>
                Receipts
              </NavLink>
              <NavLink to="/app/invoices" className={navClass}>
                Invoices
              </NavLink>
              <NavLink to="/app/exceptions" className={navClass}>
                Exceptions
              </NavLink>
              <NavLink to="/app/workspace" className={navClass}>
                Settings
              </NavLink>
            </>
          )}
          <NavLink to="/system-status" className={navClass}>
            System status
          </NavLink>
          <ActorSwitcher />
          <ConnectivityIndicator />
        </nav>
      </div>
    </header>
  );
}
