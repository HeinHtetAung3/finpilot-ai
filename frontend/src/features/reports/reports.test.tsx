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

/** The cell texts of a report table, row by row (header row left out, totals row included). */
function rowsOf(caption: string): string[][] {
  const table = screen.getByRole('table', { name: caption });
  return within(table)
    .getAllByRole('row')
    .slice(1)
    .map((row) =>
      within(row)
        .getAllByRole('cell')
        .map((cell) => cell.textContent ?? ''),
    );
}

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
    // The headline: four counts first, never an amount added across currencies.
    const headline = within(screen.getByRole('list', { name: 'Headline figures' })).getAllByRole(
      'listitem',
    );
    expect(headline.map((tile) => tile.textContent)).toEqual([
      'Invoices3In 2 currencies, any status',
      'Matched71%5 of the 7 invoices matching has judged',
      'Open exceptions2Of 3 exceptions raised',
      'Average approval time2 h 5 min2 decided, 2 waiting',
    ]);
    expect(rowsOf('Totals per currency')).toEqual([
      ['EUR', '1', '€2,142.00'],
      ['GBP', '2', '£742.80'],
    ]);
    // Seven invoices: each status with its count and share of them.
    expect(screen.getByText('Current status of the 7 invoices')).toBeInTheDocument();
    expect(rowsOf('Invoice status')).toEqual([
      ['Draft', '3', '43%'],
      ['Waiting for approval', '2', '29%'],
      ['Approved', '0', '0%'],
      ['Payment-ready', '1', '14%'],
      ['Rejected', '1', '14%'],
      ['Total', '7', '100%'],
    ]);
    expect(screen.getByText('71% matched of the invoices matching has judged')).toBeInTheDocument();
    expect(rowsOf('Three-way matching')).toEqual([
      ['Matched', '5', '71%'],
      ['With exceptions', '2', '29%'],
      ['Not yet matched', '0', '0%'],
      ['Total', '7', '100%'],
    ]);
    expect(rowsOf('Exceptions by reason')).toEqual([
      ['Billed more than received', '2', '1', '1'],
      [expect.any(String), '1', '1', '0'],
      ['Total', '3', '2', '1'],
    ]);
    expect(rowsOf('Approval time')).toEqual([
      ['Decided', '2'],
      ['Waiting', '2'],
      ['Average time', '2 h 5 min'],
      ['Longest time', '2 days 2 h'],
    ]);
    // Each status is a labelled pill, never colour alone.
    const rejected = within(screen.getByRole('table', { name: 'Invoice status' })).getByText(
      'Rejected',
    );
    expect(rejected.closest('span')).toHaveClass('bg-rose-50');
    // A report of figures, not charts.
    expect(screen.queryByRole('img')).not.toBeInTheDocument();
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
    await screen.findByRole('table', { name: 'Totals per currency' });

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
    expect(await screen.findByRole('table', { name: 'Totals per currency' })).toBeInTheDocument();
  });
});

describe('reports: weekly volume', () => {
  it('lists the invoices per week of the period', async () => {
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

    const weeks = await screen.findByRole('list', { name: 'Invoices per week' });
    expect(
      screen.getByText('4 invoices by invoice date, any status; weeks start on Monday'),
    ).toBeInTheDocument();
    expect(
      within(weeks)
        .getAllByRole('listitem')
        .map((week) => week.getAttribute('aria-label')),
    ).toEqual([
      'Week of Nov 2, 2026: 0 invoices',
      'Week of Nov 9, 2026: 0 invoices',
      'Week of Nov 16, 2026: 3 invoices',
      'Week of Nov 23, 2026: 1 invoice',
    ]);
    expect(within(weeks).getAllByRole('listitem')[2]).toHaveTextContent('Nov 163');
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
