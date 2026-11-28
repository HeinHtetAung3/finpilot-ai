import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { mockFetch, requestHeaders } from '../../test/fetchMock';
import { renderApp } from '../../test/renderApp';
import { APPROVER, demoSession } from '../../test/sessionFixtures';
import { page, supplier } from '../../test/supplierFixtures';
import type { Invoice } from '../../types/invoice';
import type {
  ApExceptionSummary,
  Explanation,
  MatchingResult,
  MatchingRunSummary,
} from '../../types/matching';

const HARBOR = supplier();
const SESSION = { 'GET /api/v1/demo/session': { status: 200, body: demoSession() } };
const ID = 'inv-2';

function invoice(overrides: Partial<Invoice> = {}): Invoice {
  return {
    id: ID,
    reference: 'AP-000002',
    supplier: {
      id: HARBOR.id,
      supplierCode: HARBOR.supplierCode,
      name: HARBOR.name,
      status: 'ACTIVE',
    },
    purchaseOrder: { id: 'po-2', poNumber: 'PO-000002' },
    invoiceNumber: 'CF-88231',
    invoiceDate: '2026-01-12',
    dueDate: null,
    currency: 'EUR',
    subtotalAmount: '1800.00',
    taxAmount: '342.00',
    totalAmount: '2142.00',
    linesTotal: '1800.00',
    status: 'DRAFT',
    matchStatus: 'EXCEPTION',
    source: 'MANUAL',
    revision: 1,
    notes: null,
    lines: [
      {
        id: 'l1',
        lineNumber: 1,
        purchaseOrderLine: {
          id: 'pol-1',
          purchaseOrderId: 'po-2',
          lineNumber: 1,
          description: 'Pallets',
        },
        description: 'Pallet transport',
        quantity: '10.000',
        unitPrice: '180.0000',
        lineAmount: '1800.00',
      },
    ],
    possibleDuplicates: [],
    documents: [],
    version: 1,
    paymentReadyAt: null,
    createdAt: '2026-01-12T09:00:00Z',
    updatedAt: '2026-01-12T09:00:00Z',
    ...overrides,
  };
}

const EXCEPTION_RUN: MatchingResult = {
  id: 'run-1',
  invoiceId: ID,
  invoiceReference: 'AP-000002',
  runNumber: 1,
  rulesVersion: 1,
  priceTolerancePercent: '0.00',
  invoiceRevision: 1,
  invoiceVersion: 0,
  trigger: 'MANUAL',
  outcome: 'EXCEPTION',
  checkedAt: '2026-01-12T10:00:00Z',
  checkedBy: { displayName: 'System', title: 'Demo data' },
  lines: [
    {
      invoiceLine: 1,
      poLine: 1,
      invoicedQuantity: '10.000',
      invoiceUnitPrice: '180.0000',
      orderedQuantity: '10.000',
      poUnitPrice: '180.0000',
      receivedQuantity: '6.000',
      previouslyBilledQuantity: '0.000',
      availableQuantity: '6.000',
      outcome: 'DISCREPANCY',
    },
  ],
  discrepancies: [
    {
      code: 'QUANTITY_EXCEEDS_RECEIPTS',
      severity: 'BLOCKING',
      invoiceLine: 1,
      poLine: 1,
      expected: '6.000',
      actual: '10.000',
      tolerancePercent: null,
      message: 'Invoiced 10.000 but only 6.000 received and not yet billed.',
    },
  ],
  exceptionsOpened: null,
  exceptionsResolved: null,
};

const MATCHED_RUN: MatchingResult = {
  ...EXCEPTION_RUN,
  id: 'run-2',
  runNumber: 2,
  outcome: 'MATCHED',
  checkedBy: { displayName: 'Jordan Lee', title: 'AP Clerk' },
  lines: [
    {
      ...EXCEPTION_RUN.lines[0],
      receivedQuantity: '10.000',
      availableQuantity: '10.000',
      outcome: 'MATCHED',
    },
  ],
  discrepancies: [],
  exceptionsOpened: 0,
  exceptionsResolved: 1,
};

const summary = (r: MatchingResult): MatchingRunSummary => ({
  id: r.id,
  runNumber: r.runNumber,
  rulesVersion: r.rulesVersion,
  trigger: r.trigger,
  outcome: r.outcome,
  discrepancyCount: r.discrepancies.length,
  checkedAt: r.checkedAt,
  checkedBy: r.checkedBy,
});

const OPEN_EXCEPTION: ApExceptionSummary = {
  id: 'exc-1',
  code: 'QUANTITY_EXCEEDS_RECEIPTS',
  severity: 'BLOCKING',
  status: 'OPEN',
  invoice: { id: ID, reference: 'AP-000002', status: 'DRAFT' },
  invoiceLine: 1,
  poLine: 1,
  expected: '6.000',
  actual: '10.000',
  message: 'Invoiced 10.000 but only 6.000 received and not yet billed.',
  openedAt: '2026-01-12T10:00:00Z',
  resolvedAt: null,
  noteCount: 2,
};

function routes(inv: Invoice, runs: MatchingResult[], exceptions: ApExceptionSummary[] = []) {
  const r: Record<string, { status: number; body?: unknown; contentType?: string }> = {
    [`GET /api/v1/invoices/${ID}`]: { status: 200, body: inv },
    [`GET /api/v1/invoices/${ID}/history`]: { status: 200, body: [] },
    [`GET /api/v1/invoices/${ID}/matching-results?size=50`]: {
      status: 200,
      body: page([...runs].sort((a, b) => b.runNumber - a.runNumber).map(summary)),
    },
    [`GET /api/v1/exceptions?status=ALL&invoiceId=${ID}&size=50`]: {
      status: 200,
      body: page(exceptions),
    },
  };
  for (const run of runs) r[`GET /api/v1/matching-results/${run.id}`] = { status: 200, body: run };
  return r;
}

afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe('matching on the invoice', () => {
  it('explains the latest result line by line with the reason and the next step', async () => {
    mockFetch({ ...SESSION, ...routes(invoice(), [EXCEPTION_RUN], [OPEN_EXCEPTION]) });
    renderApp(`/app/invoices/${ID}?tab=matching`);

    const result = await screen.findByRole('status', { name: 'Matching result' });
    expect(result).toHaveTextContent('1 discrepancy');
    expect(result).toHaveTextContent('Run 1 · rules v1 · 0 % price tolerance · checked by System');

    const findings = screen.getByRole('list', { name: 'Discrepancies' });
    expect(findings).toHaveTextContent('Billed more than received');
    expect(findings).toHaveTextContent('M7 · QUANTITY_EXCEEDS_RECEIPTS');
    expect(findings).toHaveTextContent('invoice line 1 · PO line 1');
    expect(findings).toHaveTextContent('Expected 6.000 · found 10.000');
    expect(findings).toHaveTextContent('Next step: Record the remaining receipt');

    const table = screen.getByRole('table', { name: 'Three-way comparison per line' });
    const row = within(table).getAllByRole('row')[1];
    const cells = within(row).getAllByRole('cell');
    expect(cells[1]).toHaveTextContent('10'); // invoiced
    expect(cells[1]).toHaveClass('bg-amber-50');
    expect(cells[3]).toHaveTextContent('6'); // received
    expect(cells[5]).toHaveTextContent('6'); // available
    expect(cells[5]).toHaveClass('bg-amber-50');
    expect(cells[7]).toHaveTextContent('€180.00');
    expect(cells[7]).not.toHaveClass('bg-amber-50');

    expect(screen.getByText('Exceptions of this invoice: 1 open, 0 resolved')).toBeInTheDocument();
    expect(screen.getByText('· 2 notes')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Billed more than received' })).toHaveAttribute(
      'href',
      '/app/exceptions/exc-1',
    );
  });

  it('runs matching for a clerk and reports the exceptions it resolved', async () => {
    const fetchMock = mockFetch({
      ...SESSION,
      ...routes(invoice(), [EXCEPTION_RUN], [OPEN_EXCEPTION]),
      [`POST /api/v1/invoices/${ID}/match`]: { status: 200, body: MATCHED_RUN },
      [`GET /api/v1/matching-results/${MATCHED_RUN.id}`]: { status: 200, body: MATCHED_RUN },
    });
    renderApp(`/app/invoices/${ID}?tab=matching`);

    await userEvent.click(await screen.findByRole('button', { name: 'Run matching' }));

    const result = await screen.findByRole('status', { name: 'Matching result' });
    await waitFor(() => expect(result).toHaveTextContent('Matched'));
    expect(result).toHaveTextContent('Run 2');
    expect(result).toHaveTextContent('1 exception resolved by this run.');
    expect(result).toHaveTextContent('Invoice, purchase order and receipts agree on every rule.');
    const post = fetchMock.mock.calls.findIndex(([, init]) => init?.method === 'POST');
    expect(requestHeaders(fetchMock, post)['X-CSRF-Token']).toBe('csrf-clerk');
    // The run list, the exceptions and the invoice (match status) are fetched again.
    await waitFor(() =>
      expect(
        fetchMock.mock.calls.filter(
          ([url]) => url === `/api/v1/invoices/${ID}/matching-results?size=50`,
        ),
      ).toHaveLength(2),
    );
  });

  it('shows earlier runs from the history', async () => {
    mockFetch({
      ...SESSION,
      ...routes(invoice({ matchStatus: 'MATCHED' }), [EXCEPTION_RUN, MATCHED_RUN]),
    });
    renderApp(`/app/invoices/${ID}?tab=matching`);

    const result = await screen.findByRole('status', { name: 'Matching result' });
    await waitFor(() => expect(result).toHaveTextContent('Run 2'));

    await userEvent.click(screen.getByText('Run history (2)'));
    await userEvent.click(screen.getByRole('button', { name: 'View run 1' }));

    // Switching runs remounts the result, so look it up again.
    await waitFor(() =>
      expect(screen.getByRole('status', { name: 'Matching result' })).toHaveTextContent(
        'Run 1 (earlier run)',
      ),
    );
    expect(screen.getByRole('list', { name: 'Discrepancies' })).toBeInTheDocument();
  });

  it('flags an outdated result and explains a run that is not allowed', async () => {
    mockFetch({
      ...SESSION,
      ...routes(invoice({ matchStatus: 'OUTDATED' }), [EXCEPTION_RUN]),
      [`POST /api/v1/invoices/${ID}/match`]: {
        status: 409,
        contentType: 'application/problem+json',
        body: { status: 409, code: 'INVALID_STATE' },
      },
    });
    renderApp(`/app/invoices/${ID}?tab=matching`);

    expect(
      await screen.findByText(/that result is outdated\. Run matching again\./),
    ).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Run matching' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Only draft invoices are matched');
  });

  it('invites the first run and offers no run to the approver', async () => {
    mockFetch({
      'GET /api/v1/demo/session': { status: 200, body: demoSession(APPROVER) },
      ...routes(invoice({ matchStatus: 'NOT_RUN' }), []),
    });
    renderApp(`/app/invoices/${ID}?tab=matching`);

    expect(await screen.findByText(/Matching has not run yet/)).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Run matching' })).not.toBeInTheDocument();
  });
});

describe('explaining a result', () => {
  const PATH = `POST /api/v1/matching-results/${EXCEPTION_RUN.id}/explanation`;
  const EXPLANATION: Explanation = {
    matchingResultId: EXCEPTION_RUN.id,
    source: 'RULES',
    model: null,
    fallback: null,
    summary: 'Matching run 1 of AP-000002 found 1 blocking issue.',
    items: [
      {
        code: 'QUANTITY_EXCEEDS_RECEIPTS',
        invoiceLine: 1,
        cause: 'Only 6 can be billed, so 4 are too many.',
        nextStep: 'Record the receipt of the missing 4.',
      },
    ],
  };
  const explain = async (body: unknown, status = 200) => {
    const fetchMock = mockFetch({
      'GET /api/v1/demo/session': { status: 200, body: demoSession(APPROVER) },
      ...routes(invoice(), [EXCEPTION_RUN]),
      [`GET /api/v1/invoices/${ID}/history`]: {
        status: 200,
        body: [
          {
            action: 'DISCREPANCIES_EXPLAINED',
            actorDisplayName: 'Sam Rivera',
            occurredAt: '2026-01-12T11:00:00Z',
            summary: 'Matching run 1 of AP-000002 explained (fixed wording, no AI)',
            changes: {},
          },
        ],
      },
      [PATH]: {
        status,
        body,
        contentType: status === 200 ? undefined : 'application/problem+json',
      },
    });
    renderApp(`/app/invoices/${ID}?tab=matching`);
    await userEvent.click(await screen.findByRole('button', { name: 'Explain this result' }));
    return fetchMock;
  };

  it('is requested only on click, by any identity, and says that no AI was used', async () => {
    const fetchMock = await explain(EXPLANATION);

    const list = await screen.findByRole('list', { name: 'Explanations' });
    expect(list).toHaveTextContent('Billed more than received · invoice line 1');
    expect(list).toHaveTextContent('Only 6 can be billed, so 4 are too many.');
    expect(list).toHaveTextContent('What you can do: Record the receipt of the missing 4.');
    expect(
      screen.getByText(/with fixed sentences, without AI\. An explanation changes nothing/),
    ).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Explain this result' })).not.toBeInTheDocument();
    // The stored values stay next to it.
    expect(screen.getByRole('list', { name: 'Discrepancies' })).toBeInTheDocument();
    const posts = fetchMock.mock.calls.filter(([, init]) => init?.method === 'POST');
    expect(posts).toHaveLength(1);
    expect(posts[0][0]).toBe(`/api/v1/matching-results/${EXCEPTION_RUN.id}/explanation`);
    // The request is audited: the history is marked stale and, when opened, read again and names it.
    await userEvent.click(screen.getByRole('tab', { name: 'Audit trail' }));
    expect(await screen.findByText('Discrepancies explained')).toBeInTheDocument();
  });

  it('labels AI wording with its model', async () => {
    await explain({ ...EXPLANATION, source: 'AI', model: 'claude-haiku-5-5' });

    expect(await screen.findByText(/Worded by AI \(claude-haiku-5-5\)/)).toHaveTextContent(
      'the result itself is what counts',
    );
  });

  it.each([
    ['QUOTA', 'The AI limit of the demo is used up'],
    ['BUSY', 'The AI is busy right now'],
    ['UNAVAILABLE', 'The AI did not answer'],
    ['NOT_GROUNDED', 'The AI text did not pass the check'],
  ])('says why the fixed wording is shown after %s', async (fallback, text) => {
    await explain({ ...EXPLANATION, fallback });

    const note = await screen.findByText(new RegExp(text));
    expect(note).toHaveTextContent('so this is the fixed wording');
  });

  it('shows AI text as text, never as markup', async () => {
    await explain({ ...EXPLANATION, source: 'AI', model: 'm', summary: '<img src=x alt=evil>' });

    expect(await screen.findByText('<img src=x alt=evil>')).toBeInTheDocument();
    expect(screen.queryByAltText('evil')).not.toBeInTheDocument();
  });

  it('reports a failed request and can be tried again', async () => {
    await explain({ status: 404, code: 'NOT_FOUND' }, 404);

    expect(await screen.findByRole('alert')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Explain this result' })).toBeEnabled();
  });

  it('is not offered for a matched result', async () => {
    mockFetch({ ...SESSION, ...routes(invoice({ matchStatus: 'MATCHED' }), [MATCHED_RUN]) });
    renderApp(`/app/invoices/${ID}?tab=matching`);

    await screen.findByRole('status', { name: 'Matching result' });
    expect(screen.queryByRole('button', { name: 'Explain this result' })).not.toBeInTheDocument();
  });
});
