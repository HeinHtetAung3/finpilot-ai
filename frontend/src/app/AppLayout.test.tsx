import { render, screen, within } from '@testing-library/react';
import { createMemoryRouter } from 'react-router';
import { RouterProvider } from 'react-router/dom';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { mockFetch } from '../test/fetchMock';
import { routes } from './routes';

function renderAt(path: string) {
  const router = createMemoryRouter(routes, { initialEntries: [path] });
  return render(<RouterProvider router={router} />);
}

afterEach(() => {
  vi.unstubAllGlobals();
});

describe('application shell', () => {
  it('shows the FinPilot AI header and the DEMO banner on every page', async () => {
    mockFetch({});
    renderAt('/');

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
      '/api/v1/system/ping': {
        status: 200,
        body: { status: 'ok', service: 'finpilot-api', time: '2026-01-15T10:00:00Z' },
      },
      '/actuator/health': { status: 200, body: { status: 'UP' } },
    });
    renderAt('/');

    const indicator = screen.getByRole('status');
    expect(await within(indicator).findByText('API connected')).toBeInTheDocument();
  });

  it('shows "API offline" in the header when the backend is unreachable', async () => {
    mockFetch({
      '/api/v1/system/ping': new TypeError('Failed to fetch'),
      '/actuator/health': new TypeError('Failed to fetch'),
    });
    renderAt('/');

    const indicator = screen.getByRole('status');
    expect(await within(indicator).findByText('API offline')).toBeInTheDocument();
  });

  it('renders a not-found page for unknown routes', () => {
    mockFetch({});
    renderAt('/does-not-exist');

    expect(screen.getByRole('heading', { name: 'Page not found' })).toBeInTheDocument();
    expect(screen.getByRole('note', { name: 'Demo environment' })).toBeInTheDocument();
  });
});
