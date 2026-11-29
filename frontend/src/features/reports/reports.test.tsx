import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { mockFetch } from '../../test/fetchMock';
import { renderApp } from '../../test/renderApp';
import { APPROVER, demoSession } from '../../test/sessionFixtures';
import type { Report } from '../../types/report';
import { periodQuery } from '../dashboard/period';
import { formatMinutes } from './formatMinutes';

const REPORT: Report = {
  from: '2026-10-05',
  to: '2026-11-28',
  totalsByCurrency: [
    { currency: 'EUR', invoices: 1, totalAmount: '2142.00' },
    { currency: 'GBP', invoices: 2, totalAmount: '742.80' },
  ],
  status: { draft: 3, pendingApproval: 2, approved: 0, rejected: 1, paymentReady: 1 },
  matching: { matched: 5, exception: 2, notMatched: 0 },
  exceptionsByReason: [
    { code: 'QUANTITY_EXCEEDS_RECEIPTS', raised: 2, open: 1 },
    { code: 'UNIT_PRICE_MISMATCH', raised: 1, open: 1 },
  ],
  suppliers: [
    {
      supplierId: 'sup-2',
      supplierCode: 'COPPER-02',
      supplierName: 'Copperfield Logistics GmbH',
      currency: 'EUR',
      invoices: 1,
      totalAmount: '2142.00',
    },
  ],
  approvals: { decided: 2, pending: 2, averageMinutes: 125, longestMinutes: 3000 },
};

const SESSION = { 'GET /api/v1/demo/session': { status: 200, body: demoSession() } };

afterEach(() => {
  vi.unstubAllGlobals();
});

describe('reports', () => {
  it('shows totals per currency, status, matching, exceptions, approval time and suppliers', async () => {
    mockFetch({ ...SESSION, 'GET /api/v1/reports': { status: 200, body: REPORT } });
    renderApp('/app/reports');

    expect(
      await screen.findByRole('heading', { level: 1, name: 'Reports & analytics' }),
    ).toBeInTheDocument();
    expect(await screen.findByTestId('report-range')).toHaveTextContent(
      'Oct 5, 2026 – Nov 28, 2026',
    );
    const totals = within(screen.getByRole('list', { name: 'Totals per currency' })).getAllByRole(
      'listitem',
    );
    expect(totals.map((t) => t.textContent)).toEqual([
      'Invoiced in EUR€2,142.001 invoice, any status',
      'Invoiced in GBP£742.802 invoices, any status',
    ]);
    expect(screen.getByRole('list', { name: 'Invoice status' })).toHaveTextContent(
      'Waiting for approval2',
    );
    expect(screen.getByText('71% matched of the invoices matching has judged')).toBeInTheDocument();
    expect(screen.getByRole('list', { name: 'Exceptions by reason' })).toHaveTextContent(
      'Billed more than received2· 1 still open',
    );
    const approval = screen.getByLabelText('Approval time figures');
    expect(approval).toHaveTextContent('Average2 h 5 min');
    expect(approval).toHaveTextContent('Longest2 days 2 h');
    const suppliers = screen.getByRole('table', { name: 'Amount invoiced per supplier' });
    expect(
      within(suppliers).getByRole('link', { name: 'Copperfield Logistics GmbH' }),
    ).toHaveAttribute('href', '/app/suppliers/sup-2');
    expect(suppliers).toHaveTextContent('€2,142.00');
  });

  it('asks for another period and says when nothing is dated in it', async () => {
    const query = periodQuery('4w', new Date());
    const fetchMock = mockFetch({
      ...SESSION,
      'GET /api/v1/reports': { status: 200, body: REPORT },
      [`GET /api/v1/reports${query}`]: {
        status: 200,
        body: {
          ...REPORT,
          totalsByCurrency: [],
          suppliers: [],
          exceptionsByReason: [],
          approvals: { decided: 0, pending: 0, averageMinutes: null, longestMinutes: null },
        },
      },
    });
    const { router } = renderApp('/app/reports');
    await screen.findByRole('list', { name: 'Totals per currency' });

    await userEvent.click(screen.getByRole('button', { name: '4 weeks' }));

    expect(await screen.findByText('No invoices are dated in this period.')).toBeInTheDocument();
    expect(router.state.location.search).toBe('?period=4w');
    await waitFor(() =>
      expect(fetchMock.mock.calls.map(([url]) => url)).toContain(`/api/v1/reports${query}`),
    );
  });

  it('is open to every identity from the main navigation', async () => {
    mockFetch({
      'GET /api/v1/demo/session': { status: 200, body: demoSession(APPROVER) },
      'GET /api/v1/reports': { status: 200, body: REPORT },
    });
    renderApp('/app');

    await userEvent.click(await screen.findByRole('link', { name: 'Reports' }));
    expect(await screen.findByRole('list', { name: 'Totals per currency' })).toBeInTheDocument();
  });
});

describe('reports: weekly volume', () => {
  it('draws the invoices per week of the period, readable without seeing the chart', async () => {
    mockFetch({
      ...SESSION,
      'GET /api/v1/reports': { status: 200, body: REPORT },
      'GET /api/v1/dashboard/summary': {
        status: 200,
        body: {
          period: { from: '2026-11-02', to: '2026-11-28', invoiceCount: 4, totalsByCurrency: [] },
          invoiceVolume: [
            { weekStart: '2026-11-02', invoices: 0 },
            { weekStart: '2026-11-09', invoices: 0 },
            { weekStart: '2026-11-16', invoices: 3 },
            { weekStart: '2026-11-23', invoices: 1 },
          ],
          recentActivity: [],
        },
      },
    });
    renderApp('/app/reports');

    const chart = await screen.findByRole('img', { name: /^4 invoices dated/ });
    expect(chart).toHaveAccessibleName(
      '4 invoices dated Nov 2, 2026 – Nov 28, 2026, weeks of 2 Nov to 23 Nov.',
    );
    expect(screen.getByText('Week of 2026-11-16: 3')).toBeInTheDocument();
  });
});

describe('formatMinutes', () => {
  it('reads as minutes, hours or days', () => {
    expect(formatMinutes(0)).toBe('0 min');
    expect(formatMinutes(45)).toBe('45 min');
    expect(formatMinutes(120)).toBe('2 h');
    expect(formatMinutes(125)).toBe('2 h 5 min');
    expect(formatMinutes(2880)).toBe('2 days');
    expect(formatMinutes(3000)).toBe('2 days 2 h');
  });
});
