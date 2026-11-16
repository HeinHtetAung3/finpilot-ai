import { screen, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { mockFetch } from '../test/fetchMock';
import { renderApp } from '../test/renderApp';
import { NO_SESSION } from '../test/sessionFixtures';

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

    expect(screen.getByRole('banner')).toHaveTextContent('FinPilot AI');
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
