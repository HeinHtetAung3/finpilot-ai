import { NavLink } from 'react-router';

import { ConnectivityIndicator } from './ConnectivityIndicator';

export function AppHeader() {
  return (
    <header className="border-b border-slate-200 bg-white">
      <div className="mx-auto flex max-w-6xl flex-wrap items-center justify-between gap-3 px-4 py-3">
        <NavLink to="/" className="flex items-center gap-2" aria-label="FinPilot AI home">
          <img src="/favicon.svg" alt="" className="h-8 w-8" />
          <span className="text-lg font-bold tracking-tight text-slate-900">
            FinPilot <span className="text-teal-700">AI</span>
          </span>
        </NavLink>
        <nav aria-label="Main" className="flex items-center gap-4">
          <NavLink
            to="/"
            end
            className={({ isActive }) =>
              `text-sm font-medium ${isActive ? 'text-teal-800' : 'text-slate-600 hover:text-slate-900'}`
            }
          >
            System status
          </NavLink>
          <ConnectivityIndicator />
        </nav>
      </div>
    </header>
  );
}
