import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { mockFetch } from '../../test/fetchMock';
import { renderApp } from '../../test/renderApp';
import { APPROVER, demoSession } from '../../test/sessionFixtures';
import { page } from '../../test/supplierFixtures';
import type { DashboardSummary } from '../../types/dashboard';
import type { WorkQueue } from '../../types/workQueue';
import type { InvoiceSummary } from '../../types/invoice';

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

const CLERK_QUEUE: WorkQueue = {
  today: '2026-11-28',
  toDo: 5,
  overdue: { count: 1, since: null, totalsByCurrency: [{ currency: 'USD', amount: '820.80' }] },
  dueSoon: { count: 0, since: null, totalsByCurrency: [] },
  withAnotherPerson: {
    count: 2,
    since: '2026-11-20T10:00:00Z',
    totalsByCurrency: [{ currency: 'GBP', amount: '742.80' }],
  },
  stages: [
    {
      key: 'PURCHASE_ORDERS_TO_ISSUE',
      count: 1,
      since: '2026-11-11T09:00:00Z',
      totalsByCurrency: [{ currency: 'GBP', amount: '131.25' }],
    },
    {
      key: 'INVOICES_BLOCKED',
      count: 2,
      since: '2026-10-30T09:00:00Z',
      totalsByCurrency: [
        { currency: 'EUR', amount: '2142.00' },
        { currency: 'USD', amount: '567.00' },
      ],
    },
    { key: 'READINGS_TO_CHECK', count: 1, since: '2026-11-28T08:00:00Z', totalsByCurrency: [] },
  ],
};

const APPROVER_QUEUE: WorkQueue = {
  ...CLERK_QUEUE,
  toDo: 2,
  withAnotherPerson: { count: 0, since: null, totalsByCurrency: [] },
  stages: [
    {
      key: 'APPROVALS_TO_DECIDE',
      count: 2,
      since: '2026-11-20T10:00:00Z',
      totalsByCurrency: [{ currency: 'GBP', amount: '742.80' }],
    },
  ],
};

function setup({
  queue = CLERK_QUEUE,
  invoices = SEEDED,
  approver = false,
  queueStatus = 200,
}: {
  queue?: WorkQueue;
  invoices?: InvoiceSummary[];
  approver?: boolean;
  queueStatus?: number;
} = {}) {
  const fetchMock = mockFetch({
    'GET /api/v1/demo/session': {
      status: 200,
      body: approver ? demoSession(APPROVER) : demoSession(),
    },
    'GET /api/v1/work-queue': { status: queueStatus, body: queue },
    'GET /api/v1/dashboard/summary': { status: 200, body: SUMMARY },
    'GET /api/v1/invoices?size=100': { status: 200, body: page(invoices) },
  });
  renderApp('/app');
  return fetchMock;
}

afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
  vi.useRealTimers();
});

describe('dashboard: your work', () => {
  it('shows the four figures for the clerk, with amounts per currency', async () => {
    setup();

    const figures = await screen.findByRole('region', { name: 'Your figures' });
    const cards = within(figures).getAllByRole('listitem');
    expect(cards.map((c) => c.textContent)).toEqual([
      'To decide or finish53 kinds of work',
      'Overdue1$820.80Open invoices past their due date',
      'Due in 7 days0Open invoices due by next week',
      'With another person2£742.80Approval requests someone else decides',
    ]);
  });

  it('lists what waits by section, with age, totals and one next step each', async () => {
    vi.useFakeTimers({ now: new Date('2026-11-28T12:00:00Z'), shouldAdvanceTime: true });
    setup();

    const table = await screen.findByRole('table', { name: 'Work waiting for you, by stage' });
    const rows = within(table).getAllByRole('row');
    expect(rows.map((r) => r.querySelector('th, td')?.textContent)).toEqual([
      'Stage',
      'Procurement',
      'Purchase orders to issueDrafts not yet sent to the supplier',
      'Payables',
      'Invoices blocked by exceptionsCorrect the data, then match again',
      'Document readings to checkRead, but not yet confirmed or discarded',
    ]);
    expect(rows[2]).toHaveTextContent('17 dayssince Nov 11, 2026');
    expect(rows[2]).toHaveTextContent('£131.25');
    expect(rows[4]).toHaveTextContent('€2,142.00 · $567.00');
    expect(rows[5]).toHaveTextContent('todaysince Nov 28, 2026');
    expect(rows[5]).toHaveTextContent('No amount');
    expect(
      within(table).getByRole('link', { name: 'Issue: Purchase orders to issue' }),
    ).toHaveAttribute('href', '/app/purchase-orders?status=DRAFT');
    expect(
      within(table).getByRole('link', { name: 'Fix: Invoices blocked by exceptions' }),
    ).toHaveAttribute('href', '/app/exceptions');
  });

  it('shows the approver only the requests they may decide', async () => {
    setup({ approver: true, queue: APPROVER_QUEUE });

    const table = await screen.findByRole('table', { name: 'Work waiting for you, by stage' });
    expect(within(table).getByRole('rowheader', { name: 'Approvals' })).toBeInTheDocument();
    expect(within(table).queryByRole('rowheader', { name: 'Payables' })).not.toBeInTheDocument();
    expect(
      within(table).getByRole('link', { name: 'Review: Approval requests to decide' }),
    ).toHaveAttribute('href', '/app/approvals');
  });

  it('says so when nothing waits', async () => {
    setup({ queue: { ...CLERK_QUEUE, toDo: 0, stages: [] } });

    expect(await screen.findByText(/Nothing is waiting for you right now/)).toBeInTheDocument();
    expect(screen.getByRole('region', { name: 'Your figures' })).toHaveTextContent(
      'Nothing waiting for you',
    );
  });

  it('reads the queue again on Refresh', async () => {
    const fetchMock = setup();
    await screen.findByRole('table', { name: 'Work waiting for you, by stage' });
    const loads = () =>
      fetchMock.mock.calls.filter(([url]) => String(url) === '/api/v1/work-queue').length;
    const before = loads();

    await userEvent.click(screen.getByRole('button', { name: 'Refresh' }));
    await waitFor(() => expect(loads()).toBe(before + 1));
  });

  it('shows an error with retry instead of figures when the queue fails', async () => {
    setup({ queueStatus: 500 });

    await waitFor(() => expect(screen.getByRole('alert')).toBeInTheDocument());
    expect(screen.queryByRole('region', { name: 'Your figures' })).not.toBeInTheDocument();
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

  it('is the Dashboard entry of the main navigation', async () => {
    setup();
    expect(await screen.findByRole('link', { name: 'Dashboard' })).toHaveAttribute('href', '/app');
  });
});
