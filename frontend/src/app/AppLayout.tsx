import { Outlet } from 'react-router';

import { AppHeader } from '../components/AppHeader';
import { DemoBanner } from '../components/DemoBanner';

/** Shell shared by every route: demo notice, header, page content, footer. */
export function AppLayout() {
  return (
    <div className="flex min-h-screen flex-col bg-slate-50 text-slate-900">
      <DemoBanner />
      <AppHeader />
      <main className="mx-auto w-full max-w-6xl flex-1 px-4 py-8">
        <Outlet />
      </main>
      <footer className="border-t border-slate-200 py-4 text-center text-xs text-slate-500">
        FinPilot AI — software-engineering portfolio project. Phase 1: foundation.
      </footer>
    </div>
  );
}
