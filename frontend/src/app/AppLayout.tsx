import { useEffect, useState } from 'react';
import { Outlet, useLocation, useMatches } from 'react-router';

import { AppHeader } from '../components/AppHeader';
import { AppNav } from '../components/AppNav';
import { Brand } from '../components/Brand';
import { DemoBanner } from '../components/DemoBanner';
import { AssistantPanel } from '../features/assistant/AssistantPanel';
import { useSession } from '../features/session/SessionContext';

/**
 * Shell shared by every route (ui-design §3): demo notice, header, and inside a demo the workspace navigation as a
 * sidebar (wide screens) or a drawer (phones), then the page and a footer.
 */
export function AppLayout() {
  const { state } = useSession();
  const inDemo = state.status === 'active';
  const location = useLocation();
  // The drawer belongs to the page it was opened on, so any navigation closes it; so does Escape.
  const [openOn, setOpenOn] = useState<string | null>(null);
  const menuOpen = openOn === location.pathname;
  const setMenuOpen = (open: boolean) => setOpenOn(open ? location.pathname : null);
  useEffect(() => {
    if (!menuOpen) return;
    const onKey = (event: KeyboardEvent) => {
      if (event.key === 'Escape') setOpenOn(null);
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [menuOpen]);

  return (
    <div className="flex min-h-screen flex-col bg-slate-50 text-slate-900">
      <DocumentTitle />
      <a
        href="#main"
        className="sr-only focus:not-sr-only focus:absolute focus:top-2 focus:left-2 focus:z-50 focus:rounded-lg focus:bg-white focus:px-4 focus:py-2 focus:text-sm focus:font-medium focus:text-brand-800 focus:shadow"
      >
        Skip to main content
      </a>
      <DemoBanner />
      <div className="flex flex-1">
        {inDemo && (
          <aside className="hidden w-60 shrink-0 flex-col bg-sidebar px-3 py-5 md:flex">
            <div className="mb-6 px-2">
              <Brand dark />
            </div>
            <AppNav />
            <p className="mt-auto px-2 pt-6 text-xs leading-relaxed text-slate-400">
              Synthetic data only. No real payments.
            </p>
          </aside>
        )}
        <div className="flex min-w-0 flex-1 flex-col">
          <AppHeader menuOpen={menuOpen} onToggleMenu={() => setMenuOpen(!menuOpen)} />
          {inDemo && menuOpen && (
            <div id="app-drawer" className="bg-sidebar px-4 py-3 md:hidden">
              <AppNav onNavigate={() => setMenuOpen(false)} />
            </div>
          )}
          {/* Bottom room so the floating assistant button never covers the end of a page. */}
          <main
            id="main"
            tabIndex={-1}
            className={`mx-auto w-full max-w-7xl min-w-0 flex-1 px-4 pt-8 md:px-8 ${
              inDemo ? 'pb-24' : 'pb-8'
            }`}
          >
            <Outlet />
          </main>
          <footer className="border-t border-slate-200 py-4 text-center text-xs text-slate-500">
            FinPilot AI — a software-engineering portfolio project. Synthetic data only; every demo
            workspace is temporary.
          </footer>
        </div>
      </div>
      {inDemo && <AssistantPanel />}
    </div>
  );
}

/** Each page names itself in the browser tab and to screen readers (WCAG 2.4.2), from its route's `handle.title`. */
function DocumentTitle() {
  const matches = useMatches();
  const title = [...matches]
    .reverse()
    .map((match) => (match.handle as { title?: string } | undefined)?.title)
    .find(Boolean);
  useEffect(() => {
    document.title = title ? `${title} · FinPilot AI (Demo)` : 'FinPilot AI (Demo)';
  }, [title]);
  return null;
}
