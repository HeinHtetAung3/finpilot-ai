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
      'Invoices',
      'Purchase orders',
      'Receipts',
      'Suppliers',
      'Matching',
      'Exceptions',
      'Approvals',
      'Document readings',
      'Assistant',
      'Audit',
      'Settings',
    ]);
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
