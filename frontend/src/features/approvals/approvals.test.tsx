import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { mockFetch, requestHeaders } from '../../test/fetchMock';
import { renderApp } from '../../test/renderApp';
import { APPROVER, CLERK, demoSession, MANAGER } from '../../test/sessionFixtures';
import { page, supplier } from '../../test/supplierFixtures';
import type { ApprovalRequest, ApprovalSummary } from '../../types/approval';
import type { Invoice } from '../../types/invoice';
import type { MatchingResult } from '../../types/matching';
import type { DemoActor } from '../../types/session';
import { answerConfirm } from '../../test/confirm';
import { chooseIdentity } from '../../test/profile';

const HARBOR = supplier();
const actorRef = (a: DemoActor) => ({ id: a.id, displayName: a.displayName, title: a.title });
const session = (actor: DemoActor = CLERK) => ({
  'GET /api/v1/demo/session': { status: 200, body: demoSession(actor, 'csrf-1') },
});
const ok = (body: unknown) => ({ status: 200, body });
const problem = (status: number, body: Record<string, unknown>) => ({
  status,
  contentType: 'application/problem+json',
  body: { status, ...body },
});

const EVIDENCE: MatchingResult = {
  id: 'run-9',
  invoiceId: 'inv-4',
  invoiceReference: 'AP-000004',
  runNumber: 1,
  rulesVersion: 1,
  priceTolerancePercent: '0.00',
  invoiceRevision: 1,
  invoiceVersion: 0,
  trigger: 'SUBMIT',
  outcome: 'MATCHED',
  checkedAt: '2026-01-12T10:00:00Z',
  checkedBy: { displayName: 'Jordan Lee', title: 'AP Clerk' },
  lines: [
    {
      invoiceLine: 1,
      poLine: 1,
      invoicedQuantity: '20.000',
      invoiceUnitPrice: '24.5000',
      orderedQuantity: '20.000',
      poUnitPrice: '24.5000',
      receivedQuantity: '20.000',
      previouslyBilledQuantity: '0.000',
      availableQuantity: '20.000',
      outcome: 'MATCHED',
    },
  ],
  discrepancies: [],
  exceptionsOpened: null,
  exceptionsResolved: null,
};

const BLOCKING: MatchingResult = {
  ...EVIDENCE,
  id: 'run-10',
  runNumber: 2,
  outcome: 'EXCEPTION',
  lines: [],
  discrepancies: [
    {
      code: 'QUANTITY_EXCEEDS_RECEIPTS',
      severity: 'BLOCKING',
      invoiceLine: 1,
      poLine: 1,
      expected: '6.000',
      actual: '20.000',
      tolerancePercent: null,
      message: 'Invoiced 20.000 but only 6.000 received and not yet billed.',
    },
  ],
};

const PENDING: ApprovalSummary = {
  id: 'req-4',
  status: 'PENDING',
  invoice: {
    id: 'inv-4',
    reference: 'AP-000004',
    status: 'PENDING_APPROVAL',
    revision: 1,
    supplierName: 'Harbor Lane Supplies',
    supplierInvoiceNumber: 'HS-55102',
    currency: 'GBP',
    totalAmount: '588.00',
    invoiceDate: '2026-01-10',
    dueDate: '2026-02-09',
  },
  invoiceRevision: 1,
  matchingRunId: 'run-9',
  submittedBy: actorRef(CLERK),
  assignedApprover: null,
  submittedAt: '2026-01-12T10:00:00Z',
  decidedAt: null,
  decision: null,
  canDecide: true,
  blockedReason: null,
};

function detail(overrides: Partial<ApprovalRequest> = {}): ApprovalRequest {
  return { ...PENDING, evidence: EVIDENCE, ...overrides };
}

const APPROVED_DETAIL = detail({
  status: 'APPROVED',
  decidedAt: '2026-01-13T09:00:00Z',
  decision: {
    decision: 'APPROVED',
    decidedBy: actorRef(APPROVER),
    reason: 'Checked against the delivery note.',
    decidedAt: '2026-01-13T09:00:00Z',
  },
  canDecide: false,
  blockedReason: 'DECIDED',
});

function invoice(overrides: Partial<Invoice> = {}): Invoice {
  return {
    id: 'inv-4',
    reference: 'AP-000004',
    supplier: {
      id: HARBOR.id,
      supplierCode: HARBOR.supplierCode,
      name: HARBOR.name,
      status: 'ACTIVE',
    },
    purchaseOrder: { id: 'po-1', poNumber: 'PO-000001' },
    invoiceNumber: 'HS-55102',
    invoiceDate: '2026-01-10',
    dueDate: null,
    currency: 'GBP',
    subtotalAmount: '490.00',
    taxAmount: '98.00',
    totalAmount: '588.00',
    linesTotal: '490.00',
    status: 'DRAFT',
    matchStatus: 'MATCHED',
    source: 'MANUAL',
    revision: 1,
    notes: null,
    lines: [],
    possibleDuplicates: [],
    documents: [],
    version: 1,
    paymentReadyAt: null,
    createdAt: '2026-01-12T09:00:00Z',
    updatedAt: '2026-01-12T09:00:00Z',
    ...overrides,
  };
}

const HISTORY_URL = 'GET /api/v1/approval-requests?status=ALL&invoiceId=inv-4&size=50';

function invoiceRoutes(inv: Invoice, history: ApprovalSummary[] = []) {
  return {
    'GET /api/v1/invoices/inv-4': ok(inv),
    'GET /api/v1/invoices/inv-4/history': ok([]),
    'GET /api/v1/invoices/inv-4/matching-results?size=50': ok(page([])),
    'GET /api/v1/exceptions?status=ALL&invoiceId=inv-4&size=50': ok(page([])),
    [HISTORY_URL]: ok(page(history)),
  };
}

const posts = (fetchMock: ReturnType<typeof mockFetch>) =>
  fetchMock.mock.calls
    .filter(([, init]) => init?.method === 'POST')
    .map(([url, init]) => ({
      url: url as string,
      body: init?.body ? (JSON.parse(init.body as string) as unknown) : undefined,
    }));

afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe('approval queue', () => {
  it('lists pending requests with who may decide, and filters through the URL', async () => {
    const own: ApprovalSummary = {
      ...PENDING,
      id: 'req-5',
      invoice: { ...PENDING.invoice, id: 'inv-5', reference: 'AP-000005' },
      submittedBy: actorRef(MANAGER),
      canDecide: false,
      blockedReason: 'OWN_SUBMISSION',
    };
    mockFetch({
      ...session(MANAGER),
      'GET /api/v1/approval-requests': ok(page([PENDING, own])),
      'GET /api/v1/approval-requests?status=APPROVED': ok(page([])),
    });
    const { router } = renderApp('/app/approvals');

    const table = await screen.findByRole('table', { name: 'Approvals' });
    const items = within(table).getAllByRole('row').slice(1);
    expect(items[0]).toHaveTextContent('£588.00');
    expect(items[0]).toHaveTextContent('Submitted by Jordan Lee (AP Clerk)');
    expect(items[0]).toHaveTextContent('You can decide this request');
    expect(items[1]).toHaveTextContent('You submitted this; another approver must decide');
    expect(within(items[0]).getByRole('link')).toHaveAttribute('href', '/app/approvals/req-4');
    // The pending tab says how many wait, for every identity.
    expect(await screen.findByRole('tab', { name: 'Pending, 2 pending' })).toHaveAttribute(
      'aria-selected',
      'true',
    );
    // The navigation badge counts pending requests for identities that can approve.
    expect(await screen.findByRole('link', { name: 'Approvals, 2 pending' })).toBeInTheDocument();

    await userEvent.click(screen.getByRole('tab', { name: 'Approved' }));
    expect(await screen.findByText('No requests match your filter.')).toBeInTheDocument();
    expect(router.state.location.search).toBe('?status=APPROVED');
  });

  it('says what to do when nothing is pending and shows no badge', async () => {
    mockFetch({ ...session(APPROVER), 'GET /api/v1/approval-requests': ok(page([])) });
    renderApp('/app/approvals');

    expect(await screen.findByText('No pending approvals.')).toBeInTheDocument();
    expect(screen.queryByRole('link', { name: /Approvals, / })).not.toBeInTheDocument();
  });

  it('does not load the badge for an identity that cannot approve', async () => {
    const fetchMock = mockFetch({ ...session(CLERK) });
    renderApp('/app');

    await screen.findByText(/What is waiting for Jordan Lee /);
    expect(fetchMock.mock.calls.some(([url]) => String(url).includes('approval-requests'))).toBe(
      false,
    );
  });
});

describe('approval request', () => {
  const URL = 'GET /api/v1/approval-requests/req-4';

  it('shows the evidence run and approves with a trimmed comment and the CSRF token', async () => {
    const routes: Record<string, { status: number; body?: unknown }> = {
      ...session(APPROVER),
      [URL]: ok(detail()),
      'POST /api/v1/approval-requests/req-4/approve': ok(APPROVED_DETAIL),
    };
    const fetchMock = mockFetch(routes);
    renderApp('/app/approvals/req-4');

    expect(
      await screen.findByRole('heading', { name: /Approval of AP-000004/ }),
    ).toBeInTheDocument();
    expect(screen.getByRole('status', { name: 'Matching result' })).toHaveTextContent('Matched');
    expect(
      screen.getByRole('table', { name: 'Three-way comparison per line' }),
    ).toBeInTheDocument();

    await userEvent.type(
      screen.getByLabelText('Comment or reason'),
      '  Checked against the delivery note. ',
    );
    routes[URL] = ok(APPROVED_DETAIL);
    await userEvent.click(screen.getByRole('button', { name: 'Approve' }));
    expect(posts(fetchMock)).toHaveLength(0);
    expect(await answerConfirm(true)).toContain('Approve AP-000004 for £588.00?');

    expect(await screen.findByText(/Decisions are final\./)).toHaveTextContent(
      'Approved by Sam Rivera (Approver)',
    );
    expect(screen.getByRole('region', { name: 'Notifications' })).toHaveTextContent(
      'AP-000004 approved.',
    );
    expect(screen.queryByRole('button', { name: 'Approve' })).not.toBeInTheDocument();
    expect(posts(fetchMock)).toEqual([
      {
        url: '/api/v1/approval-requests/req-4/approve',
        body: { comment: 'Checked against the delivery note.' },
      },
    ]);
    const post = fetchMock.mock.calls.findIndex(([, init]) => init?.method === 'POST');
    expect(requestHeaders(fetchMock, post)['X-CSRF-Token']).toBe('csrf-1');
  });

  it('approves without a comment', async () => {
    const fetchMock = mockFetch({
      ...session(APPROVER),
      [URL]: ok(detail()),
      'POST /api/v1/approval-requests/req-4/approve': ok(APPROVED_DETAIL),
    });
    renderApp('/app/approvals/req-4');

    await userEvent.click(await screen.findByRole('button', { name: 'Approve' }));
    await answerConfirm(true);
    await waitFor(() => expect(posts(fetchMock)).toHaveLength(1));
    expect(posts(fetchMock)[0].body).toBeUndefined();
  });

  it('decides nothing when the confirmation is cancelled', async () => {
    const fetchMock = mockFetch({
      ...session(APPROVER),
      [URL]: ok(detail()),
      'POST /api/v1/approval-requests/req-4/approve': ok(APPROVED_DETAIL),
    });
    renderApp('/app/approvals/req-4');

    await userEvent.click(await screen.findByRole('button', { name: 'Approve' }));
    await answerConfirm(false);
    expect(posts(fetchMock)).toHaveLength(0);
    expect(screen.getByRole('button', { name: 'Approve' })).toBeEnabled();
  });

  it('needs a real reason to reject', async () => {
    const fetchMock = mockFetch({
      ...session(APPROVER),
      [URL]: ok(detail()),
      'POST /api/v1/approval-requests/req-4/reject': ok(detail({ status: 'REJECTED' })),
    });
    renderApp('/app/approvals/req-4');

    await userEvent.type(await screen.findByLabelText('Comment or reason'), 'no          ');
    await userEvent.click(screen.getByRole('button', { name: 'Reject' }));
    expect(screen.getByRole('alert')).toHaveTextContent('10 to 500 characters');
    expect(posts(fetchMock)).toHaveLength(0);

    await userEvent.clear(screen.getByLabelText('Comment or reason'));
    await userEvent.type(screen.getByLabelText('Comment or reason'), 'Price was not agreed.');
    await userEvent.click(screen.getByRole('button', { name: 'Reject' }));
    expect(await answerConfirm(true)).toContain('Reason: “Price was not agreed.”');
    await waitFor(() =>
      expect(posts(fetchMock)).toEqual([
        {
          url: '/api/v1/approval-requests/req-4/reject',
          body: { reason: 'Price was not agreed.' },
        },
      ]),
    );
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('explains the maker-checker refusal of the server', async () => {
    mockFetch({
      ...session(MANAGER),
      [URL]: ok(
        detail({
          submittedBy: actorRef(MANAGER),
          canDecide: false,
          blockedReason: 'OWN_SUBMISSION',
        }),
      ),
      'POST /api/v1/approval-requests/req-4/approve': problem(409, {
        code: 'SELF_APPROVAL_NOT_ALLOWED',
      }),
    });
    renderApp('/app/approvals/req-4');

    expect(await screen.findByText(/the server refuses your decision/)).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Approve' }));
    await answerConfirm(true);
    expect(await screen.findByRole('alert')).toHaveTextContent(
      'Maker-checker: you submitted this invoice. Another approver must decide.',
    );
  });

  it('refetches for the new identity after a switch and drops the old message', async () => {
    const own = detail({
      submittedBy: actorRef(MANAGER),
      canDecide: false,
      blockedReason: 'OWN_SUBMISSION',
    });
    const routes: Record<string, { status: number; body?: unknown; contentType?: string }> = {
      ...session(MANAGER),
      [URL]: ok(own),
      'POST /api/v1/approval-requests/req-4/approve': problem(409, {
        code: 'SELF_APPROVAL_NOT_ALLOWED',
      }),
      'PUT /api/v1/demo/session/actor': ok(demoSession(APPROVER, 'csrf-2')),
    };
    mockFetch(routes);
    renderApp('/app/approvals/req-4');

    await userEvent.click(await screen.findByRole('button', { name: 'Approve' }));
    await answerConfirm(true);
    await screen.findByRole('alert');
    routes[URL] = ok(detail({ submittedBy: actorRef(MANAGER) }));
    await chooseIdentity(APPROVER.displayName);
    await answerConfirm(true);

    await waitFor(() =>
      expect(screen.queryByText(/the server refuses your decision/)).not.toBeInTheDocument(),
    );
    expect(await screen.findByRole('button', { name: 'Approve' })).toBeInTheDocument();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('shows the decision of someone else after a conflict', async () => {
    const routes: Record<string, { status: number; body?: unknown; contentType?: string }> = {
      ...session(APPROVER),
      [URL]: ok(detail()),
      'POST /api/v1/approval-requests/req-4/approve': problem(409, { code: 'INVALID_STATE' }),
    };
    mockFetch(routes);
    renderApp('/app/approvals/req-4');

    const approve = await screen.findByRole('button', { name: 'Approve' });
    routes[URL] = ok({
      ...APPROVED_DETAIL,
      decision: { ...APPROVED_DETAIL.decision!, decidedBy: actorRef(MANAGER) },
    });
    await userEvent.click(approve);
    await answerConfirm(true);

    expect(await screen.findByText(/Decisions are final\./)).toHaveTextContent('Morgan Diaz');
    expect(screen.getByRole('alert')).toHaveTextContent('already changed by someone else');
  });

  it('says when the invoice was revised after this request', async () => {
    mockFetch({
      ...session(APPROVER),
      [URL]: ok({ ...APPROVED_DETAIL, invoice: { ...PENDING.invoice, revision: 2 } }),
    });
    renderApp('/app/approvals/req-4');

    expect(await screen.findByText(/This request was for revision 1/)).toHaveTextContent(
      'now at revision 2',
    );
  });

  it('disables the decision for a clerk or another approver than the assigned one, saying why', async () => {
    mockFetch({
      ...session(CLERK),
      [URL]: ok(detail({ canDecide: false, blockedReason: 'NOT_APPROVER' })),
      'GET /api/v1/approval-requests/req-6': ok(
        detail({
          id: 'req-6',
          assignedApprover: actorRef(APPROVER),
          canDecide: false,
          blockedReason: 'ASSIGNED_TO_OTHER',
        }),
      ),
      'GET /api/v1/approval-requests/unknown': problem(404, { code: 'NOT_FOUND' }),
    });
    const { router } = renderApp('/app/approvals/req-4');

    expect(await screen.findByText(/Switch to the Approver or Finance Manager/)).toBeVisible();
    expect(screen.getByRole('button', { name: 'Approve' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Reject' })).toHaveAccessibleDescription(
      /Switch to the Approver or Finance Manager identity to decide/,
    );
    expect(screen.queryByLabelText('Comment or reason')).not.toBeInTheDocument();

    await router.navigate('/app/approvals/req-6');
    expect(await screen.findByText(/assigned to Sam Rivera/)).toBeVisible();
    expect(screen.getByRole('button', { name: 'Approve' })).toBeDisabled();

    await router.navigate('/app/approvals/unknown');
    expect(
      await screen.findByRole('heading', { name: 'Approval request not found' }),
    ).toBeInTheDocument();
  });
});

describe('approval on the invoice', () => {
  it('submits a draft to a chosen approver and shows the pending request', async () => {
    const routes: Record<string, { status: number; body?: unknown }> = {
      ...session(),
      ...invoiceRoutes(invoice()),
      'POST /api/v1/invoices/inv-4/submit': { status: 201, body: detail() },
    };
    const fetchMock = mockFetch(routes);
    renderApp('/app/invoices/inv-4');

    const select = await screen.findByLabelText('Approver');
    expect(within(select).getAllByRole('option')).toHaveLength(3); // any, Sam, Morgan
    await userEvent.selectOptions(select, APPROVER.id);
    const pending = { ...PENDING, canDecide: false, blockedReason: 'NOT_APPROVER' as const };
    Object.assign(routes, invoiceRoutes(invoice({ status: 'PENDING_APPROVAL' }), [pending]));
    await userEvent.click(screen.getByRole('button', { name: 'Submit for approval' }));

    const history = await screen.findByRole('list', { name: 'Approval history' });
    expect(history).toHaveTextContent('Revision 1');
    expect(within(history).getByRole('link')).toHaveAttribute('href', '/app/approvals/req-4');
    expect(screen.queryByRole('button', { name: 'Submit for approval' })).not.toBeInTheDocument();
    expect(posts(fetchMock)).toEqual([
      { url: '/api/v1/invoices/inv-4/submit', body: { assignedApproverId: APPROVER.id } },
    ]);
  });

  it('never offers the manager themselves as approver', async () => {
    mockFetch({ ...session(MANAGER), ...invoiceRoutes(invoice()) });
    renderApp('/app/invoices/inv-4');

    const options = within(await screen.findByLabelText('Approver')).getAllByRole('option');
    expect(options.map((o) => o.textContent)).toEqual([
      'Any other approver',
      'Sam Rivera — Approver',
    ]);
  });

  it('explains a blocked submission and shows the run that blocked it', async () => {
    const routes: Record<string, { status: number; body?: unknown; contentType?: string }> = {
      ...session(),
      ...invoiceRoutes(invoice()),
      'GET /api/v1/matching-results/run-10': ok(BLOCKING),
      'POST /api/v1/invoices/inv-4/submit': problem(422, {
        code: 'MATCHING_FAILED',
        matchingResult: BLOCKING,
      }),
    };
    mockFetch(routes);
    renderApp('/app/invoices/inv-4');

    const submit = await screen.findByRole('button', { name: 'Submit for approval' });
    routes['GET /api/v1/invoices/inv-4/matching-results?size=50'] = ok(
      page([{ ...BLOCKING, discrepancyCount: 1 }]),
    );
    await userEvent.click(submit);

    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent('Not submitted: matching run 2 found a blocking issue.');
    expect(alert).toHaveTextContent('Billed more than received (line 1)');
    expect(await screen.findByRole('status', { name: 'Matching result' })).toHaveTextContent(
      '1 discrepancy',
    );
  });

  it('shows the rejection reason and revises the invoice', async () => {
    const rejected: ApprovalSummary = {
      ...PENDING,
      status: 'REJECTED',
      canDecide: false,
      blockedReason: 'DECIDED',
      decidedAt: '2026-01-13T09:00:00Z',
      decision: {
        decision: 'REJECTED',
        decidedBy: actorRef(APPROVER),
        reason: 'Price was not agreed.',
        decidedAt: '2026-01-13T09:00:00Z',
      },
    };
    const revised = invoice({ revision: 2, matchStatus: 'OUTDATED' });
    const routes: Record<string, { status: number; body?: unknown }> = {
      ...session(),
      ...invoiceRoutes(invoice({ status: 'REJECTED' }), [rejected]),
      'POST /api/v1/invoices/inv-4/revise': ok(revised),
    };
    const fetchMock = mockFetch(routes);
    renderApp('/app/invoices/inv-4');

    expect(await screen.findByRole('list', { name: 'Approval history' })).toHaveTextContent(
      'Rejected by Sam Rivera (Approver)',
    );
    expect(screen.getByText(/“Price was not agreed.”/)).toBeInTheDocument();
    Object.assign(routes, invoiceRoutes(revised, [rejected]));
    await userEvent.click(screen.getByRole('button', { name: 'Revise invoice' }));

    expect(await screen.findByRole('button', { name: 'Submit for approval' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Discard draft' })).not.toBeInTheDocument();
    expect(screen.getByText(/keeps its approval history/)).toBeInTheDocument();
    expect(screen.getByRole('list', { name: 'Approval history' })).toBeInTheDocument();
    expect(posts(fetchMock).map((p) => p.url)).toEqual(['/api/v1/invoices/inv-4/revise']);
  });

  it('marks an approved invoice payment-ready only after confirmation', async () => {
    const approved = { ...PENDING, ...APPROVED_DETAIL, matchingRunId: 'run-9' };
    const ready = invoice({ status: 'PAYMENT_READY', paymentReadyAt: '2026-01-14T09:00:00Z' });
    const routes: Record<string, { status: number; body?: unknown }> = {
      ...session(),
      ...invoiceRoutes(invoice({ status: 'APPROVED' }), [approved]),
      'POST /api/v1/invoices/inv-4/payment-ready': ok(ready),
    };
    const fetchMock = mockFetch(routes);
    renderApp('/app/invoices/inv-4');

    await userEvent.click(await screen.findByRole('button', { name: 'Mark payment-ready' }));
    expect(await answerConfirm(false)).toContain('cannot be undone');
    expect(posts(fetchMock)).toHaveLength(0);

    Object.assign(routes, invoiceRoutes(ready, [approved]));
    await userEvent.click(screen.getByRole('button', { name: 'Mark payment-ready' }));
    await answerConfirm(true);
    expect(await screen.findByText(/Payment-ready since/)).toHaveTextContent(
      'FinPilot never creates a payment',
    );
    expect(posts(fetchMock)).toHaveLength(1);
  });

  it('gives an approver no workflow actions on the invoice, only the link to decide', async () => {
    mockFetch({
      ...session(APPROVER),
      ...invoiceRoutes(invoice({ status: 'PENDING_APPROVAL' }), [PENDING]),
    });
    renderApp('/app/invoices/inv-4');

    const history = await screen.findByRole('list', { name: 'Approval history' });
    expect(history).toHaveTextContent('Review and decide');
    for (const name of ['Submit for approval', 'Revise invoice', 'Mark payment-ready']) {
      expect(screen.queryByRole('button', { name })).not.toBeInTheDocument();
    }
  });
});
