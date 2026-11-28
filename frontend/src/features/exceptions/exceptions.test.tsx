import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { mockFetch, requestHeaders } from '../../test/fetchMock';
import { renderApp } from '../../test/renderApp';
import { APPROVER, demoSession } from '../../test/sessionFixtures';
import { page } from '../../test/supplierFixtures';
import type { ApException, ApExceptionSummary } from '../../types/matching';

const SESSION = { 'GET /api/v1/demo/session': { status: 200, body: demoSession() } };

const QUANTITY: ApExceptionSummary = {
  id: 'exc-qty',
  code: 'QUANTITY_EXCEEDS_RECEIPTS',
  severity: 'BLOCKING',
  status: 'OPEN',
  invoice: { id: 'inv-2', reference: 'AP-000002', status: 'DRAFT' },
  invoiceLine: 1,
  poLine: 1,
  expected: '6.000',
  actual: '10.000',
  message: 'Invoiced 10.000 but only 6.000 received and not yet billed.',
  openedAt: '2026-01-12T10:00:00Z',
  resolvedAt: null,
  noteCount: 1,
};

const PRICE: ApExceptionSummary = {
  ...QUANTITY,
  id: 'exc-price',
  code: 'UNIT_PRICE_MISMATCH',
  invoice: { id: 'inv-3', reference: 'AP-000003', status: 'DRAFT' },
  expected: '100.0000',
  actual: '105.0000',
  message: 'Unit price 105.0000 differs from the ordered 100.0000 (no tolerance).',
  noteCount: 0,
};

const DETAIL: ApException = {
  ...QUANTITY,
  openedByRun: 1,
  lastSeenRun: 2,
  resolvedByRun: null,
  resolutionType: null,
  previousExceptionId: null,
  events: [
    {
      type: 'OPENED',
      occurredAt: '2026-01-12T10:00:00Z',
      actor: 'Matching',
      actorTitle: null,
      note: null,
      runNumber: 1,
    },
    {
      type: 'NOTE_ADDED',
      occurredAt: '2026-01-12T11:00:00Z',
      actor: 'Jordan Lee',
      actorTitle: 'AP Clerk',
      note: 'Asked the carrier.',
      runNumber: null,
    },
  ],
};

const problem = (status: number, body: Record<string, unknown>) => ({
  status,
  contentType: 'application/problem+json',
  body: { status, ...body },
});

afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe('exception queue', () => {
  it('lists open exceptions with their explanation and invoice, and filters through the URL', async () => {
    const fetchMock = mockFetch({
      ...SESSION,
      'GET /api/v1/exceptions': { status: 200, body: page([PRICE, QUANTITY]) },
      'GET /api/v1/exceptions?status=RESOLVED': { status: 200, body: page([]) },
      'GET /api/v1/exceptions?code=UNIT_PRICE_MISMATCH': { status: 200, body: page([PRICE]) },
    });
    const { router } = renderApp('/app/exceptions');

    const table = await screen.findByRole('table', { name: 'Exceptions' });
    const items = within(table).getAllByRole('row').slice(1);
    expect(items[0]).toHaveTextContent('Price differs from the order');
    expect(items[0]).toHaveTextContent('Unit price 105.0000 differs');
    expect(within(items[1]).getByRole('link', { name: 'AP-000002' })).toHaveAttribute(
      'href',
      '/app/invoices/inv-2',
    );
    expect(items[1]).toHaveTextContent('1 note');
    expect(
      within(items[1]).getByRole('link', { name: 'Billed more than received' }),
    ).toHaveAttribute('href', '/app/exceptions/exc-qty');

    await userEvent.selectOptions(screen.getByLabelText('Reason'), 'UNIT_PRICE_MISMATCH');
    await waitFor(() =>
      expect(
        within(screen.getByRole('table', { name: 'Exceptions' })).getAllByRole('row'),
      ).toHaveLength(2),
    );
    expect(router.state.location.search).toBe('?code=UNIT_PRICE_MISMATCH');

    await userEvent.selectOptions(screen.getByLabelText('Reason'), '');
    await userEvent.selectOptions(screen.getByLabelText('Status'), 'RESOLVED');
    expect(await screen.findByText('No exceptions match your filters.')).toBeInTheDocument();
    expect(fetchMock.mock.calls.map(([url]) => url)).toContain(
      '/api/v1/exceptions?status=RESOLVED',
    );
  });

  it('says so when nothing is open', async () => {
    mockFetch({ ...SESSION, 'GET /api/v1/exceptions': { status: 200, body: page([]) } });
    renderApp('/app/exceptions');

    expect(await screen.findByText(/No open exceptions/)).toBeInTheDocument();
  });
});

describe('exception detail', () => {
  it('explains the issue, the next step and the history, without any way to close it by hand', async () => {
    mockFetch({ ...SESSION, 'GET /api/v1/exceptions/exc-qty': { status: 200, body: DETAIL } });
    renderApp('/app/exceptions/exc-qty');

    expect(
      await screen.findByRole('heading', { name: /Billed more than received/ }),
    ).toBeInTheDocument();
    expect(screen.getByText(/M7 · QUANTITY_EXCEEDS_RECEIPTS/)).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'AP-000002' })).toHaveAttribute(
      'href',
      '/app/invoices/inv-2',
    );
    expect(screen.getByText(/Expected/)).toHaveTextContent('Expected 6.000 · found 10.000');
    expect(screen.getByRole('region', { name: 'How to clear it' })).toHaveTextContent(
      'resolves this exception by itself when it no longer finds the issue',
    );
    expect(screen.getByRole('heading', { name: 'Timeline' })).toBeInTheDocument();
    const timeline = screen.getByRole('list', { name: 'Timeline' });
    expect(timeline).toHaveTextContent('Opened · run 1Matching');
    // The way out: correct the data, then match again, both on the invoice.
    const fix = screen.getByRole('region', { name: 'How to clear it' });
    expect(within(fix).getByRole('link', { name: 'Open the invoice' })).toHaveAttribute(
      'href',
      '/app/invoices/inv-2',
    );
    expect(within(fix).getByRole('link', { name: 'Go to the invoice’s matching' })).toHaveAttribute(
      'href',
      '/app/invoices/inv-2?tab=matching',
    );
    expect(screen.getByRole('navigation', { name: 'Breadcrumb' })).toHaveTextContent('Exceptions');
    expect(screen.getByText('Asked the carrier.')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /resolve/i })).not.toBeInTheDocument();
  });

  it('adds a trimmed investigation note with the CSRF token', async () => {
    const withNote: ApException = {
      ...DETAIL,
      noteCount: 2,
      events: [
        ...DETAIL.events,
        {
          type: 'NOTE_ADDED',
          occurredAt: '2026-01-12T12:00:00Z',
          actor: 'Jordan Lee',
          actorTitle: 'AP Clerk',
          note: 'Receipt for the remaining 4 expected Friday.',
          runNumber: null,
        },
      ],
    };
    const fetchMock = mockFetch({
      ...SESSION,
      'GET /api/v1/exceptions/exc-qty': { status: 200, body: DETAIL },
      'POST /api/v1/exceptions/exc-qty/notes': { status: 200, body: withNote },
    });
    renderApp('/app/exceptions/exc-qty');

    const textarea = await screen.findByLabelText('Add an investigation note');
    await userEvent.type(textarea, 'ok');
    await userEvent.click(screen.getByRole('button', { name: 'Add note' }));
    expect(screen.getByRole('alert')).toHaveTextContent('Write a note of 3 to 1000 characters.');
    expect(fetchMock.mock.calls.some(([, init]) => init?.method === 'POST')).toBe(false);

    await userEvent.clear(textarea);
    await userEvent.type(textarea, '  Receipt for the remaining 4 expected Friday.  ');
    await userEvent.click(screen.getByRole('button', { name: 'Add note' }));

    expect(
      await screen.findByText('Receipt for the remaining 4 expected Friday.'),
    ).toBeInTheDocument();
    const post = fetchMock.mock.calls.findIndex(([, init]) => init?.method === 'POST');
    expect(JSON.parse(fetchMock.mock.calls[post][1]?.body as string)).toEqual({
      note: 'Receipt for the remaining 4 expected Friday.',
    });
    expect(requestHeaders(fetchMock, post)['X-CSRF-Token']).toBe('csrf-clerk');
    expect(screen.getByLabelText('Add an investigation note')).toHaveValue('');
    expect(screen.getByRole('region', { name: 'Notifications' })).toHaveTextContent('Note added.');
  });

  it('shows how a resolved exception was resolved and links an earlier occurrence', async () => {
    const resolved: ApException = {
      ...DETAIL,
      status: 'RESOLVED',
      resolvedAt: '2026-01-13T09:00:00Z',
      resolvedByRun: 3,
      resolutionType: 'DATA_CORRECTED',
      previousExceptionId: 'exc-old',
    };
    mockFetch({ ...SESSION, 'GET /api/v1/exceptions/exc-qty': { status: 200, body: resolved } });
    renderApp('/app/exceptions/exc-qty');

    expect(await screen.findByText(/matching run 3 no longer found the issue/)).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'earlier exception' })).toHaveAttribute(
      'href',
      '/app/exceptions/exc-old',
    );
    expect(screen.queryByRole('region', { name: 'How to clear it' })).not.toBeInTheDocument();
  });

  it('is read-only for the approver and shows a not-found page for foreign ids', async () => {
    mockFetch({
      'GET /api/v1/demo/session': { status: 200, body: demoSession(APPROVER) },
      'GET /api/v1/exceptions/exc-qty': { status: 200, body: DETAIL },
      'GET /api/v1/exceptions/unknown': problem(404, { code: 'NOT_FOUND' }),
    });
    const { router } = renderApp('/app/exceptions/exc-qty');

    expect(await screen.findByText(/Read-only for your identity/)).toBeInTheDocument();
    expect(screen.queryByLabelText('Add an investigation note')).not.toBeInTheDocument();

    await router.navigate('/app/exceptions/unknown');
    expect(await screen.findByRole('heading', { name: 'Exception not found' })).toBeInTheDocument();
  });
});
