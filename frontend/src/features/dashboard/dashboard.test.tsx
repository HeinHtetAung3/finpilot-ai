import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { mockFetch } from '../../test/fetchMock';
import { renderApp } from '../../test/renderApp';
import { APPROVER, demoSession } from '../../test/sessionFixtures';
import { page } from '../../test/supplierFixtures';
import type { DashboardSummary } from '../../types/dashboard';
import type { InvoiceSummary } from '../../types/invoice';
import { periodQuery } from './period';

const SUMMARY: DashboardSummary = {
  invoices: { draft: 3, pendingApproval: 2, approved: 1, rejected: 0, paymentReady: 1 },
  openExceptions: 2,
  purchaseOrders: { draft: 1, open: 2, received: 2 },
  period: {
    from: '2026-10-05',
    to: '2026-11-28',
    invoiceCount: 7,
    totalsByCurrency: [
      { currency: 'EUR', amount: '2142.00' },
      { currency: 'GBP', amount: '1330.80' },
    ],
  },
  invoiceVolume: [
    { weekStart: '2026-10-05', invoices: 0 },
    { weekStart: '2026-10-12', invoices: 1 },
    { weekStart: '2026-10-19', invoices: 0 },
    { weekStart: '2026-10-26', invoices: 2 },
    { weekStart: '2026-11-02', invoices: 0 },
    { weekStart: '2026-11-09', invoices: 0 },
    { weekStart: '2026-11-16', invoices: 3 },
    { weekStart: '2026-11-23', invoices: 1 },
  ],
  totalsByCurrency: [
    { currency: 'EUR', pendingApprovalAmount: '0.00', paymentReadyAmount: '2142.00' },
    { currency: 'GBP', pendingApprovalAmount: '742.80', paymentReadyAmount: '0.00' },
  ],
  recentActivity: [
    {
      occurredAt: '2026-11-26T10:00:00Z',
      action: 'INVOICE_APPROVED',
      actorDisplayName: 'Sam Rivera',
      summary: 'Approved',
      entityType: 'INVOICE',
      entityId: 'inv-4',
      entityLabel: 'AP-000004',
    },
    {
      occurredAt: '2026-11-26T09:00:00Z',
      action: 'SESSION_STARTED',
      actorDisplayName: 'Jordan Lee',
      summary: 'Demo started',
      entityType: 'DEMO_SESSION',
      entityId: null,
      entityLabel: null,
    },
  ],
};

const invoice = (reference: string, overrides: Partial<InvoiceSummary> = {}) =>
  ({
    id: `id-${reference}`,
    reference,
    status: 'DRAFT',
    matchStatus: 'EXCEPTION',
    ...overrides,
  }) as InvoiceSummary;

const SEEDED = [
  invoice('AP-000001', { matchStatus: 'MATCHED' }),
  invoice('AP-000002'),
  invoice('AP-000003'),
  invoice('AP-000004', { status: 'PENDING_APPROVAL', matchStatus: 'MATCHED' }),
  invoice('AP-000005', { status: 'PENDING_APPROVAL', matchStatus: 'MATCHED' }),
];

function setup({
  summary = SUMMARY,
  invoices = SEEDED,
  approver = false,
  summaryStatus = 200,
}: {
  summary?: DashboardSummary;
  invoices?: InvoiceSummary[];
  approver?: boolean;
  summaryStatus?: number;
} = {}) {
  const fetchMock = mockFetch({
    'GET /api/v1/demo/session': {
      status: 200,
      body: approver ? demoSession(APPROVER) : demoSession(),
    },
    'GET /api/v1/dashboard/summary': { status: summaryStatus, body: summary },
    'GET /api/v1/invoices?size=100': { status: 200, body: page(invoices) },
  });
  renderApp('/app');
  return fetchMock;
}

afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe('dashboard', () => {
  it('shows the live figures with totals per currency, each linking to its list', async () => {
    setup();

    const figures = await screen.findByRole('region', { name: 'Figures' });
    const waiting = within(figures).getByRole('link', { name: /Waiting for approval/ });
    expect(waiting).toHaveTextContent('2');
    expect(waiting).toHaveTextContent('£742.80');
    expect(waiting).not.toHaveTextContent('€');
    expect(waiting).toHaveAttribute('href', '/app/approvals');
    const ready = within(figures).getByRole('link', { name: /Payment-ready/ });
    expect(ready).toHaveTextContent('€2,142.00');
    expect(ready).not.toHaveTextContent('£');
    expect(ready).toHaveAttribute('href', '/app/invoices?status=PAYMENT_READY');
    expect(within(figures).getByRole('link', { name: /Open exceptions/ })).toHaveTextContent(
      '2Blocking submission',
    );
    expect(within(figures).getByRole('link', { name: /^Invoices/ })).toHaveTextContent(
      '3 draft · 1 approved · 0 rejected',
    );
    expect(figures).toHaveTextContent('Purchase orders: 2 open, 2 received, 1 draft');
  });

  it('offers the clerk a new invoice and the approver the approvals with their count', async () => {
    setup();
    expect(await screen.findByRole('link', { name: 'New invoice' })).toHaveAttribute(
      'href',
      '/app/invoices/new',
    );
    expect(screen.queryByRole('link', { name: /Review approvals/ })).not.toBeInTheDocument();
    const actions = screen.getByRole('list', { name: 'Quick actions' });
    // Links are named by their action; the hint underneath is decoration.
    for (const name of [
      'New invoice',
      'Read a document',
      'New purchase order',
      'Fix exceptions (2)',
      'Open the assistant',
      'Audit history',
    ]) {
      expect(await within(actions).findByRole('link', { name })).toBeInTheDocument();
    }
    expect(within(actions).getAllByRole('link')).toHaveLength(6);
  });

  it('gives the approver the review button instead', async () => {
    setup({ approver: true });
    expect(await screen.findByRole('link', { name: 'Review approvals (2)' })).toHaveAttribute(
      'href',
      '/app/approvals',
    );
    expect(screen.queryByRole('link', { name: 'New invoice' })).not.toBeInTheDocument();
  });

  it('links the scenarios to the seeded records and marks what the data shows as done', async () => {
    setup({
      invoices: [
        invoice('AP-000001', { status: 'PENDING_APPROVAL', matchStatus: 'MATCHED' }),
        invoice('AP-000002', { matchStatus: 'MATCHED' }),
        invoice('AP-000003'),
        invoice('AP-000004', { status: 'APPROVED' }),
        invoice('AP-000005', { status: 'PENDING_APPROVAL' }),
      ],
    });

    const list = await screen.findByRole('list', { name: 'Scenarios' });
    const items = within(list).getAllByRole('listitem');
    expect(items[0]).toHaveTextContent('Submit a clean invoiceDone');
    expect(within(items[0]).getByRole('link')).toHaveAttribute(
      'href',
      '/app/invoices/id-AP-000001',
    );
    expect(items[1]).toHaveTextContent('Clear a partial receiptDone');
    expect(items[2]).not.toHaveTextContent('Done');
    expect(items[3]).not.toHaveTextContent('Done'); // AP-000005 still waits
    expect(screen.getByText('2 of 5 done')).toBeInTheDocument();
  });

  it('says when a scenario’s record was discarded', async () => {
    setup({ invoices: SEEDED.filter((i) => i.reference !== 'AP-000001') });

    const list = await screen.findByRole('list', { name: 'Scenarios' });
    const first = within(list).getAllByRole('listitem')[0];
    expect(within(first).queryByRole('link')).not.toBeInTheDocument();
    expect(first).toHaveTextContent('Reset the workspace in Settings to try it again.');
  });

  it('lists recent activity with links to business records only', async () => {
    setup();

    const activity = await screen.findByRole('list', { name: 'Recent activity' });
    expect(within(activity).getByRole('link', { name: 'AP-000004' })).toHaveAttribute(
      'href',
      '/app/invoices/inv-4',
    );
    expect(activity).toHaveTextContent('Invoice approved');
    expect(activity).toHaveTextContent('Demo started');
    expect(within(activity).getAllByRole('link')).toHaveLength(1);
    expect(screen.getByRole('link', { name: 'Full audit history' })).toHaveAttribute(
      'href',
      '/app/audit',
    );
  });

  it('shows an error with retry instead of numbers when the summary fails', async () => {
    setup({ summaryStatus: 500 });

    await waitFor(() => expect(screen.getByRole('alert')).toBeInTheDocument());
    expect(screen.queryByRole('region', { name: 'Figures' })).not.toBeInTheDocument();
  });

  it('is the Dashboard entry of the main navigation', async () => {
    setup();
    expect(await screen.findByRole('link', { name: 'Dashboard' })).toHaveAttribute('href', '/app');
  });
});

describe('dashboard period', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('shows the figures of the default period and asks for another one with from and to', async () => {
    // Which dates "4 weeks" means is worked out in period.test.ts; here only that they are asked for.
    const fourWeeksQuery = periodQuery('4w', new Date());
    const fourWeeks: DashboardSummary = {
      ...SUMMARY,
      period: { from: '2026-11-02', to: '2026-11-28', invoiceCount: 4, totalsByCurrency: [] },
      invoiceVolume: SUMMARY.invoiceVolume.slice(4),
    };
    const fetchMock = mockFetch({
      'GET /api/v1/demo/session': { status: 200, body: demoSession() },
      'GET /api/v1/dashboard/summary': { status: 200, body: SUMMARY },
      [`GET /api/v1/dashboard/summary${fourWeeksQuery}`]: { status: 200, body: fourWeeks },
      'GET /api/v1/invoices?size=100': { status: 200, body: page(SEEDED) },
    });
    const { router } = renderApp('/app');

    const period = await screen.findByLabelText('This period');
    expect(period).toHaveTextContent('Invoices dated in the period7');
    expect(period).toHaveTextContent('€2,142.00 · £1,330.80');
    expect(screen.getByRole('button', { name: '8 weeks' })).toHaveAttribute('aria-pressed', 'true');

    await userEvent.click(screen.getByRole('button', { name: '4 weeks' }));

    await waitFor(() =>
      expect(screen.getByLabelText('This period')).toHaveTextContent(
        'Invoices dated in the period4',
      ),
    );
    expect(screen.getByLabelText('This period')).toHaveTextContent('None');
    expect(screen.getByTestId('period-range')).toHaveTextContent('Nov 2, 2026 – Nov 28, 2026');
    expect(router.state.location.search).toBe('?period=4w');
    expect(fetchMock.mock.calls.map(([url]) => url)).toContain(
      `/api/v1/dashboard/summary${fourWeeksQuery}`,
    );
    // Status figures stay "as of now".
    expect(screen.getByRole('region', { name: 'Figures' })).toHaveTextContent('Status right now');
  });
});

describe('dashboard charts', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('draws the weekly volume and the status split from the summary, readable without seeing them', async () => {
    mockFetch({
      'GET /api/v1/demo/session': { status: 200, body: demoSession() },
      'GET /api/v1/dashboard/summary': { status: 200, body: SUMMARY },
      'GET /api/v1/invoices?size=100': { status: 200, body: page(SEEDED) },
    });
    renderApp('/app');

    const volume = await screen.findByRole('img', { name: /^7 invoices dated/ });
    expect(volume).toHaveAccessibleName(
      '7 invoices dated Oct 5, 2026 – Nov 28, 2026, weeks of 5 Oct to 23 Nov.',
    );
    expect(screen.getByText('Week of 2026-11-16: 3')).toBeInTheDocument();

    const donut = screen.getByRole('img', { name: /invoices: 3 draft/ });
    expect(donut).toHaveAccessibleName(
      '7 invoices: 3 draft, 2 waiting for approval, 1 approved, 1 payment-ready, 0 rejected.',
    );
    const legend = screen.getByRole('list', { name: 'Legend' });
    expect(within(legend).getByText('Draft').closest('li')).toHaveTextContent('Draft3(43%)');
  });
});
