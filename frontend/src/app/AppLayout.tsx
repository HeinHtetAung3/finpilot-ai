import { PanelLeftClose, PanelLeftOpen } from 'lucide-react';
import { useEffect, useLayoutEffect, useState } from 'react';
import { Outlet, useLocation, useMatches, useNavigationType } from 'react-router';

import { AppHeader } from '../components/AppHeader';
import { AppNav } from '../components/AppNav';
import { Brand } from '../components/Brand';
import { DemoBanner } from '../components/DemoBanner';
import { ConfirmProvider, ToastProvider } from '../components/ui';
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
  const [collapsed, setCollapsed] = useStoredFlag(SIDEBAR_KEY);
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
    <ToastProvider>
      <ConfirmProvider>
        <div className="flex min-h-screen flex-col bg-page text-ink">
          <DocumentTitle />
          <ScrollToTop />
          <a
            href="#main"
            className="sr-only focus:not-sr-only focus:absolute focus:top-2 focus:left-2 focus:z-50 focus:rounded-lg focus:bg-card focus:px-4 focus:py-2 focus:text-sm focus:font-medium focus:text-link focus:shadow"
          >
            Skip to main content
          </a>
          <DemoBanner />
          <div className="flex flex-1">
            {inDemo && (
              <aside
                className={`sticky top-0 hidden h-screen shrink-0 flex-col overflow-y-auto bg-sidebar py-5 md:flex ${
                  collapsed ? 'w-[76px] px-3' : 'w-[76px] px-3 lg:w-68 lg:px-4'
                }`}
              >
                <div className={`mb-6 ${collapsed ? 'flex justify-center' : 'px-1'}`}>
                  <Brand dark compact={collapsed ? 'always' : 'below-lg'} />
                </div>
                <div id="app-sidebar-nav">
                  <AppNav variant={collapsed ? 'rail' : 'sidebar'} />
                </div>
                <div className="mt-auto space-y-3 pt-6">
                  {!collapsed && (
                    <p className="hidden px-2 text-xs leading-relaxed text-sidebar-muted lg:block">
                      Synthetic data only. No real payments.
                    </p>
                  )}
                  <button
                    type="button"
                    onClick={() => setCollapsed(!collapsed)}
                    aria-expanded={!collapsed}
                    aria-controls="app-sidebar-nav"
                    title={collapsed ? 'Expand sidebar' : 'Collapse sidebar'}
                    className={`hidden w-full items-center gap-3 rounded-lg px-3 py-2 text-sm font-medium text-sidebar-text hover:bg-sidebar-hover hover:text-white focus-visible:outline-2 focus-visible:outline-brand-300 lg:flex ${
                      collapsed ? 'justify-center px-2' : ''
                    }`}
                  >
                    {collapsed ? (
                      <PanelLeftOpen aria-hidden="true" className="h-[18px] w-[18px]" />
                    ) : (
                      <PanelLeftClose aria-hidden="true" className="h-[18px] w-[18px]" />
                    )}
                    <span className={collapsed ? 'sr-only' : ''}>
                      {collapsed ? 'Expand sidebar' : 'Collapse sidebar'}
                    </span>
                  </button>
                </div>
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
              <footer className="border-t border-line py-4 text-center text-xs text-ink-muted">
                FinPilot AI — a software-engineering portfolio project. Synthetic data only; every
                demo workspace is temporary.
              </footer>
            </div>
          </div>
          {inDemo && <AssistantPanel />}
        </div>
      </ConfirmProvider>
    </ToastProvider>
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

/**
 * A new page starts at the top. Only a change of page counts (not filters or paging in the address, which keep their
 * place), and Back/Forward are left to the browser, which returns to where the visitor was.
 */
function ScrollToTop() {
  const { pathname } = useLocation();
  const navigationType = useNavigationType();
  useLayoutEffect(() => {
    if (navigationType !== 'POP') window.scrollTo(0, 0);
    // Only a new page counts, not a new navigation type on the same page.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [pathname]);
  return null;
}

const SIDEBAR_KEY = 'finpilot.sidebarCollapsed';

/** A per-browser preference; storage may be unavailable (private windows), which just means "not remembered". */
function useStoredFlag(key: string): [boolean, (value: boolean) => void] {
  const [value, setValue] = useState(() => {
    try {
      return window.localStorage.getItem(key) === 'true';
    } catch {
      return false;
    }
  });
  const update = (next: boolean) => {
    setValue(next);
    try {
      window.localStorage.setItem(key, String(next));
    } catch {
      // Not remembered; the choice still applies to this page view.
    }
  };
  return [value, update];
}
