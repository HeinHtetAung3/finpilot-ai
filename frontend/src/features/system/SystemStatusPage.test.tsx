import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { mockFetch } from '../../test/fetchMock';
import { SystemStatusPage } from './SystemStatusPage';

const PING_OK = {
  status: 200,
  body: { status: 'ok', service: 'finpilot-api', time: '2026-01-15T10:00:00Z' },
};

function card(name: RegExp) {
  return screen.getByRole('region', { name });
}

afterEach(() => {
  vi.unstubAllGlobals();
});

describe('SystemStatusPage', () => {
  it('shows backend and database as healthy when both checks succeed', async () => {
    mockFetch({
      '/api/v1/system/ping': PING_OK,
      '/actuator/health': {
        status: 200,
        body: { status: 'UP', groups: ['liveness', 'readiness'] },
      },
    });

    render(<SystemStatusPage />);

    expect(await within(card(/backend api/i)).findByText('Connected')).toBeInTheDocument();
    expect(within(card(/backend api/i)).getByText('finpilot-api')).toBeInTheDocument();
    expect(await within(card(/health/i)).findByText('UP')).toBeInTheDocument();
    expect(card(/health/i)).toHaveTextContent(/including its PostgreSQL connection/);
  });

  it('reports the API as unavailable when ping fails, independently of health', async () => {
    mockFetch({
      '/api/v1/system/ping': new TypeError('Failed to fetch'),
      '/actuator/health': { status: 503, body: { status: 'DOWN' } },
    });

    render(<SystemStatusPage />);

    expect(await within(card(/backend api/i)).findByText('Unavailable')).toBeInTheDocument();
    expect(await within(card(/health/i)).findByText(/HTTP 503/)).toBeInTheDocument();
  });

  it('re-runs the checks when "Re-check" is clicked', async () => {
    const fetchMock = mockFetch({
      '/api/v1/system/ping': PING_OK,
      '/actuator/health': { status: 200, body: { status: 'UP' } },
    });
    render(<SystemStatusPage />);
    await within(card(/backend api/i)).findByText('Connected');
    const callsAfterFirstCheck = fetchMock.mock.calls.length;

    await userEvent.click(screen.getByRole('button', { name: 'Re-check' }));

    await vi.waitFor(() => expect(fetchMock.mock.calls.length).toBe(callsAfterFirstCheck + 2));
  });
});
