import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { mockFetch } from '../test/fetchMock';
import { renderApp } from '../test/renderApp';
import { APPROVER, demoSession, NO_SESSION } from '../test/sessionFixtures';
import { page } from '../test/supplierFixtures';

afterEach(() => {
  vi.unstubAllGlobals();
});

const PING_OK = {
  status: 200,
  body: { status: 'ok', service: 'finpilot-api', time: '2026-01-15T10:00:00Z' },
};

describe('application shell', () => {
  it('shows the FinPilot AI header and the DEMO banner on every page', async () => {
    mockFetch({ '/api/v1/demo/session': NO_SESSION });
    renderApp('/system-status');

    // The page is loaded on demand, so the shell appears once its chunk is there.
    expect(await screen.findByRole('banner')).toHaveTextContent('FinPilot AI');
    const banner = screen.getByRole('note', { name: 'Demo environment' });
    expect(within(banner).getByText('DEMO')).toBeInTheDocument();
    expect(banner).toHaveTextContent(/synthetic data only/i);
    expect(
      await screen.findByRole('heading', { name: 'System status', level: 1 }),
    ).toBeInTheDocument();
  });

  it('shows "API connected" in the header when ping succeeds', async () => {
    mockFetch({
      '/api/v1/demo/session': NO_SESSION,
      '/api/v1/system/ping': PING_OK,
      '/actuator/health': { status: 200, body: { status: 'UP' } },
    });
    renderApp('/system-status');

    expect(await screen.findByText('API connected')).toBeInTheDocument();
  });

  it('shows "API offline" in the header when the backend is unreachable', async () => {
    mockFetch({
      '/api/v1/demo/session': new TypeError('Failed to fetch'),
      '/api/v1/system/ping': new TypeError('Failed to fetch'),
      '/actuator/health': new TypeError('Failed to fetch'),
    });
    renderApp('/system-status');

    expect(await screen.findByText('API offline')).toBeInTheDocument();
  });

  it('renders a not-found page for unknown routes', () => {
    mockFetch({ '/api/v1/demo/session': NO_SESSION });
    renderApp('/does-not-exist');

    expect(screen.getByRole('heading', { name: 'Page not found' })).toBeInTheDocument();
    expect(screen.getByRole('note', { name: 'Demo environment' })).toBeInTheDocument();
  });
});

describe('workspace navigation', () => {
  const open = (n: number) => page(Array.from({ length: n }, (_, i) => ({ id: `x-${i}` })));

  it('lists every area, marks the current one and shows open exceptions and pending approvals', async () => {
    mockFetch({
      '/api/v1/demo/session': { status: 200, body: demoSession(APPROVER) },
      '/api/v1/exceptions': { status: 200, body: open(2) },
      '/api/v1/approval-requests': { status: 200, body: open(1) },
    });
    renderApp('/app/audit');

    const nav = await screen.findByRole('navigation', { name: 'Main' });
    expect(
      within(nav)
        .getAllByRole('link')
        .map((l) => l.textContent?.replace(/\d+$/, '')),
    ).toEqual([
      'Dashboard',
      'Task list',
      'Suppliers',
      'Purchase orders',
      'Receipts',
      'Invoices',
      'Document readings',
      'Matching',
      'Exceptions',
      'Approvals',
      'Reports',
      'Assistant',
      'Audit',
      'Settings',
    ]);
    // Dashboard, Task list and Settings at the top level; the work areas as named groups (ui-design §12.5).
    expect(within(nav).getByRole('list', { name: 'Accounts Payable' })).toHaveTextContent(
      /^SuppliersPurchase ordersReceiptsInvoicesDocument readingsMatchingExceptions\d*Approvals\d*$/,
    );
    expect(within(nav).getByRole('list', { name: 'Insight' })).toHaveTextContent(
      'ReportsAssistantAudit',
    );
    expect(within(nav).queryByRole('list', { name: 'Procurement' })).not.toBeInTheDocument();
    expect(
      await within(nav).findByRole('link', { name: 'Exceptions, 2 open' }),
    ).toBeInTheDocument();
    expect(
      await within(nav).findByRole('link', { name: 'Approvals, 1 pending' }),
    ).toBeInTheDocument();
    expect(within(nav).getByRole('link', { name: 'Audit' })).toHaveAttribute(
      'aria-current',
      'page',
    );
  });

  it('opens as a drawer from the menu button and closes on Escape or navigation', async () => {
    mockFetch({ '/api/v1/demo/session': { status: 200, body: demoSession() } });
    renderApp('/app/audit');

    const menu = await screen.findByRole('button', { name: 'Menu' });
    expect(menu).toHaveAttribute('aria-expanded', 'false');
    await userEvent.click(menu);
    expect(screen.getByRole('button', { name: 'Close menu' })).toHaveAttribute(
      'aria-expanded',
      'true',
    );
    const drawer = document.getElementById('app-drawer');
    expect(drawer).not.toBeNull();

    await userEvent.keyboard('{Escape}');
    expect(document.getElementById('app-drawer')).toBeNull();

    await userEvent.click(screen.getByRole('button', { name: 'Menu' }));
    await userEvent.click(
      within(document.getElementById('app-drawer') as HTMLElement).getByRole('link', {
        name: 'Suppliers',
      }),
    );
    expect(document.getElementById('app-drawer')).toBeNull();
  });

  it('is not shown before a demo starts', () => {
    mockFetch({ '/api/v1/demo/session': NO_SESSION });
    renderApp('/system-status');

    expect(screen.queryByRole('navigation', { name: 'Main' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Menu' })).not.toBeInTheDocument();
  });
});

describe('menu groups and filter', () => {
  afterEach(() => {
    window.localStorage.clear();
  });

  const mainNav = () => screen.getByRole('navigation', { name: 'Main' });

  it('closes and opens a group, remembers it, and keeps the current page’s group open', async () => {
    mockFetch({ '/api/v1/demo/session': { status: 200, body: demoSession() } });
    const first = renderApp('/app/audit');

    const procurement = await within(
      await screen.findByRole('navigation', { name: 'Main' }),
    ).findByRole('button', { name: 'Accounts Payable' });
    expect(procurement).toHaveAttribute('aria-expanded', 'true');
    await userEvent.click(procurement);
    expect(procurement).toHaveAttribute('aria-expanded', 'false');
    // Hidden where labels show (from lg up, CSS); the tablet icon rail keeps every icon.
    expect(document.getElementById(procurement.getAttribute('aria-controls') ?? '')).toHaveClass(
      'lg:hidden',
    );

    // The Insight group holds the current page (Audit), so it stays open.
    await userEvent.click(within(mainNav()).getByRole('button', { name: 'Insight' }));
    expect(within(mainNav()).getByRole('button', { name: 'Insight' })).toHaveAttribute(
      'aria-expanded',
      'true',
    );

    first.unmount();
    renderApp('/app/audit');
    expect(
      await within(await screen.findByRole('navigation', { name: 'Main' })).findByRole('button', {
        name: 'Accounts Payable',
      }),
    ).toHaveAttribute('aria-expanded', 'false');
  });

  it('shows the total of the counts it hides on a closed group', async () => {
    mockFetch({
      '/api/v1/demo/session': { status: 200, body: demoSession(APPROVER) },
      '/api/v1/exceptions': {
        status: 200,
        body: page(Array.from({ length: 2 }, (_, i) => ({ id: `e-${i}` }))),
      },
      '/api/v1/approval-requests': {
        status: 200,
        body: page(Array.from({ length: 3 }, (_, i) => ({ id: `a-${i}` }))),
      },
    });
    renderApp('/app/audit');

    const nav = await screen.findByRole('navigation', { name: 'Main' });
    await within(nav).findByRole('link', { name: 'Approvals, 3 pending' });
    const payables = within(nav).getByRole('button', { name: 'Accounts Payable' });
    expect(payables).not.toHaveTextContent('5');
    await userEvent.click(payables);
    expect(payables).toHaveAttribute('aria-expanded', 'false');
    expect(payables).toHaveTextContent('Accounts Payable5');
  });

  it('filters the menu by name', async () => {
    mockFetch({ '/api/v1/demo/session': { status: 200, body: demoSession() } });
    renderApp('/app/audit');

    const nav = await screen.findByRole('navigation', { name: 'Main' });
    await userEvent.type(within(nav).getByLabelText('Filter menu'), 'rec');

    expect(
      within(nav)
        .getAllByRole('link')
        .map((l) => l.textContent),
    ).toEqual(['Receipts']);
    // A group's own name keeps all its pages.
    await userEvent.clear(within(nav).getByLabelText('Filter menu'));
    await userEvent.type(within(nav).getByLabelText('Filter menu'), 'insight');
    expect(
      within(nav)
        .getAllByRole('link')
        .map((l) => l.textContent),
    ).toEqual(['Reports', 'Assistant', 'Audit']);

    await userEvent.clear(within(nav).getByLabelText('Filter menu'));
    await userEvent.type(within(nav).getByLabelText('Filter menu'), 'zzz');
    expect(within(nav).getByText('No menu item matches “zzz”.')).toBeInTheDocument();
  });
});

describe('sidebar and workspace', () => {
  afterEach(() => {
    window.localStorage.clear();
  });

  it('collapses to an icon rail that keeps every link name, and remembers it', async () => {
    mockFetch({ '/api/v1/demo/session': { status: 200, body: demoSession() } });
    const first = renderApp('/app/audit');

    const toggle = await screen.findByRole('button', { name: 'Collapse sidebar' });
    expect(toggle).toHaveAttribute('aria-expanded', 'true');
    await userEvent.click(toggle);

    expect(screen.getByRole('button', { name: 'Expand sidebar' })).toHaveAttribute(
      'aria-expanded',
      'false',
    );
    const audit = within(screen.getByRole('navigation', { name: 'Main' })).getByRole('link', {
      name: 'Audit',
    });
    expect(audit).toHaveAttribute('title', 'Audit');
    expect(within(audit).getByText('Audit')).toHaveClass('sr-only');
    expect(window.localStorage.getItem('finpilot.sidebarCollapsed')).toBe('true');

    first.unmount();
    renderApp('/app/audit');
    expect(await screen.findByRole('button', { name: 'Expand sidebar' })).toBeInTheDocument();
  });

  it('shows the workspace the visitor is in and links to its settings', async () => {
    vi.useFakeTimers({ now: new Date('2026-01-15T12:30:00Z'), shouldAdvanceTime: true });
    try {
      mockFetch({ '/api/v1/demo/session': { status: 200, body: demoSession() } });
      renderApp('/app/audit');

      const indicator = await screen.findByRole('link', { name: /Your demo workspace/ });
      // The clock keeps running during the test, so the minutes may have moved on by one.
      expect(indicator).toHaveAccessibleName(
        /^Your demo workspace, seed version 1, 1 h (30|29) min left\. Open workspace settings$/,
      );
      expect(indicator).toHaveAttribute('href', '/app/workspace');
    } finally {
      vi.useRealTimers();
    }
  });
});

describe('scroll position', () => {
  it('opens a new page at its top, but leaves Back and the first load alone', async () => {
    mockFetch({ '/api/v1/demo/session': { status: 200, body: demoSession() } });
    const scrollTo = vi.mocked(window.scrollTo);
    const { router } = renderApp('/app/audit');
    const nav = await screen.findByRole('navigation', { name: 'Main' });
    scrollTo.mockClear();

    await userEvent.click(within(nav).getByRole('link', { name: 'Suppliers' }));
    // The router's address changes a moment before the new page renders; the scroll happens on render.
    await screen.findByRole('heading', { level: 1, name: 'Suppliers' });
    expect(scrollTo).toHaveBeenCalledWith(0, 0);

    scrollTo.mockClear();
    await router.navigate(-1);
    await screen.findByRole('heading', { level: 1, name: 'Audit history' });
    expect(scrollTo).not.toHaveBeenCalled();
  });
});

describe('accessibility basics', () => {
  it('names each page in the browser title', async () => {
    mockFetch({ '/api/v1/demo/session': NO_SESSION });
    renderApp('/system-status');

    await screen.findByRole('heading', { name: 'System status', level: 1 });
    // Set in an effect after the page renders.
    await waitFor(() => expect(document.title).toBe('System status · FinPilot AI (Demo)'));
  });

  it('offers a skip link to the page content as the first stop', async () => {
    mockFetch({ '/api/v1/demo/session': { status: 200, body: demoSession() } });
    renderApp('/app/audit');
    await screen.findByRole('navigation', { name: 'Main' });

    await userEvent.tab();

    const skip = screen.getByRole('link', { name: 'Skip to main content' });
    expect(skip).toHaveFocus();
    expect(skip).toHaveAttribute('href', '#main');
    expect(document.getElementById('main')?.tagName).toBe('MAIN');
  });
});
