import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { mockFetch } from '../../test/fetchMock';
import { purchaseOrder, summaryOf } from '../../test/purchaseOrderFixtures';
import { renderApp } from '../../test/renderApp';
import { APPROVER, demoSession } from '../../test/sessionFixtures';
import { page, supplier } from '../../test/supplierFixtures';
import type { Invoice, InvoiceSummary } from '../../types/invoice';
import { answerConfirm } from '../../test/confirm';

const HARBOR = supplier(); // GBP
const SESSION = { 'GET /api/v1/demo/session': { status: 200, body: demoSession() } };

const PO = purchaseOrder({
  id: '20000000-0000-4000-8000-000000000009',
  poNumber: 'PO-000009',
  status: 'ISSUED',
  currency: 'USD',
});
const DRAFT_PO = purchaseOrder(); // PO-000005, a draft: never offered for billing

const INVOICE: Invoice = {
  id: '30000000-0000-4000-8000-000000000002',
  reference: 'AP-000002',
  supplier: {
    id: HARBOR.id,
    supplierCode: HARBOR.supplierCode,
    name: HARBOR.name,
    status: 'ACTIVE',
  },
  purchaseOrder: { id: PO.id, poNumber: PO.poNumber },
  invoiceNumber: 'HL-4411',
  invoiceDate: '2026-01-12',
  dueDate: '2026-02-11',
  currency: 'GBP',
  subtotalAmount: '120.00',
  taxAmount: '24.00',
  totalAmount: '150.00',
  linesTotal: '125.00',
  status: 'DRAFT',
  matchStatus: 'NOT_RUN',
  source: 'MANUAL',
  revision: 1,
  notes: null,
  lines: [
    {
      id: '31000000-0000-4000-8000-000000000001',
      lineNumber: 1,
      purchaseOrderLine: {
        id: 'other-po-line',
        purchaseOrderId: 'some-other-po',
        lineNumber: 3,
        description: 'Elsewhere',
      },
      description: 'A4 copy paper',
      quantity: '10.000',
      unitPrice: '12.5000',
      lineAmount: '125.00',
    },
  ],
  possibleDuplicates: [{ id: 'dup-1', reference: 'AP-000001', status: 'DRAFT' }],
  documents: [],
  version: 2,
  paymentReadyAt: null,
  createdAt: '2026-01-12T09:00:00Z',
  updatedAt: '2026-01-12T09:00:00Z',
};

const SUMMARY: InvoiceSummary = {
  id: INVOICE.id,
  reference: INVOICE.reference,
  supplier: INVOICE.supplier,
  purchaseOrder: INVOICE.purchaseOrder,
  invoiceNumber: INVOICE.invoiceNumber,
  invoiceDate: INVOICE.invoiceDate,
  dueDate: INVOICE.dueDate,
  currency: INVOICE.currency,
  totalAmount: INVOICE.totalAmount,
  status: INVOICE.status,
  matchStatus: INVOICE.matchStatus,
  lineCount: 1,
  createdAt: INVOICE.createdAt,
};

const DETAIL_ROUTES = {
  [`GET /api/v1/invoices/${INVOICE.id}`]: { status: 200, body: INVOICE },
  [`GET /api/v1/invoices/${INVOICE.id}/matching-results?size=50`]: { status: 200, body: page([]) },
  [`GET /api/v1/exceptions?status=ALL&invoiceId=${INVOICE.id}&size=50`]: {
    status: 200,
    body: page([]),
  },
  [`GET /api/v1/invoices/${INVOICE.id}/history`]: {
    status: 200,
    body: [
      {
        occurredAt: '2026-01-12T10:00:00Z',
        action: 'INVOICE_UPDATED',
        summary: 'Invoice AP-000002 updated (totalAmount)',
        actorDisplayName: 'Jordan Lee',
        actorRoles: 'AP_CLERK',
        changes: { totalAmount: { from: '144.00', to: '150.00' } },
      },
    ],
  },
};

const FORM_ROUTES = {
  'GET /api/v1/suppliers?status=ACTIVE&size=100&sort=name': { status: 200, body: page([HARBOR]) },
  [`GET /api/v1/purchase-orders?supplierId=${HARBOR.id}`]: {
    status: 200,
    body: page([summaryOf(PO), summaryOf(DRAFT_PO)]),
  },
  [`GET /api/v1/purchase-orders/${PO.id}`]: { status: 200, body: PO },
};

const problem = (status: number, body: Record<string, unknown>) => ({
  status,
  contentType: 'application/problem+json',
  body: { status, ...body },
});

const bodyOf = (fetchMock: ReturnType<typeof mockFetch>, method: string) => {
  const call = fetchMock.mock.calls.find(([, init]) => init?.method === method);
  return JSON.parse(call?.[1]?.body as string) as Record<string, unknown>;
};

afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe('invoice list', () => {
  it('shows stated totals with workflow and matching status, and filters through the URL', async () => {
    const fetchMock = mockFetch({
      ...SESSION,
      'GET /api/v1/suppliers?size=100&sort=name': { status: 200, body: page([HARBOR]) },
      'GET /api/v1/invoices': { status: 200, body: page([SUMMARY]) },
      'GET /api/v1/invoices?matchStatus=EXCEPTION': { status: 200, body: page([]) },
    });
    const { router } = renderApp('/app/invoices');

    const table = await screen.findByRole('table', { name: 'Invoices' });
    const row = within(table).getAllByRole('row')[1];
    expect(row).toHaveTextContent('AP-000002');
    expect(row).toHaveTextContent('HL-4411');
    expect(row).toHaveTextContent('PO-000009');
    expect(row).toHaveTextContent('£150.00');
    expect(row).toHaveTextContent('Draft');
    expect(row).toHaveTextContent('Not matched yet');
    expect(screen.getByRole('link', { name: 'New invoice' })).toBeInTheDocument();

    await userEvent.selectOptions(screen.getByLabelText('Matching'), 'EXCEPTION');
    expect(await screen.findByText('No invoices match your filters.')).toBeInTheDocument();
    expect(router.state.location.search).toBe('?matchStatus=EXCEPTION');
    expect(fetchMock.mock.calls.map(([url]) => url)).toContain(
      '/api/v1/invoices?matchStatus=EXCEPTION',
    );
  });
});

describe('invoice detail', () => {
  it('compares computed and stated totals, flags duplicates and lines of another order, and shows history', async () => {
    mockFetch({ ...SESSION, ...DETAIL_ROUTES });
    renderApp(`/app/invoices/${INVOICE.id}`);

    const duplicate = await screen.findByRole('alert');
    expect(duplicate).toHaveTextContent('Possible duplicate');
    expect(within(duplicate).getByRole('link', { name: 'AP-000001' })).toHaveAttribute(
      'href',
      '/app/invoices/dup-1',
    );
    // The tabs keep each part in its own panel: overview first, then line items and the audit trail.
    expect(screen.getByRole('tab', { name: 'Overview' })).toHaveAttribute('aria-selected', 'true');
    expect(screen.getByRole('heading', { name: 'Invoice information' })).toBeInTheDocument();
    await userEvent.click(screen.getByRole('tab', { name: 'Line items' }));
    const lines = screen.getByRole('table', { name: 'Invoice lines' });
    expect(within(lines).getAllByRole('row')[1]).toHaveTextContent('Line 3of another order');
    expect(screen.getByText(/The lines do not add up to the stated subtotal/)).toBeInTheDocument();
    expect(screen.getByText(/Subtotal \+ tax does not equal the stated total/)).toBeInTheDocument();
    await userEvent.click(screen.getByRole('tab', { name: 'Audit trail' }));
    expect(await screen.findByText(/Updated/)).toBeInTheDocument();
    expect(screen.getByText(/144\.00 → 150\.00/)).toHaveTextContent('totalAmount: 144.00 → 150.00');
    expect(screen.getByRole('link', { name: 'Edit' })).toHaveAttribute(
      'href',
      `/app/invoices/${INVOICE.id}/edit`,
    );
  });

  it('moves between tabs with the arrow keys and keeps the tab in the URL', async () => {
    mockFetch({ ...SESSION, ...DETAIL_ROUTES });
    const { router } = renderApp(`/app/invoices/${INVOICE.id}`);

    const overview = await screen.findByRole('tab', { name: 'Overview' });
    overview.focus();
    await userEvent.keyboard('{ArrowRight}');

    const lines = screen.getByRole('tab', { name: 'Line items' });
    expect(lines).toHaveAttribute('aria-selected', 'true');
    expect(lines).toHaveFocus();
    expect(router.state.location.search).toBe('?tab=lines');
    expect(screen.getByRole('tabpanel')).toHaveAccessibleName('Line items');

    await userEvent.keyboard('{End}');
    expect(screen.getByRole('tab', { name: 'Audit trail' })).toHaveAttribute(
      'aria-selected',
      'true',
    );
    await userEvent.keyboard('{Home}');
    expect(router.state.location.search).toBe('');
  });

  it('discards a draft after confirmation', async () => {
    mockFetch({
      ...SESSION,
      ...DETAIL_ROUTES,
      [`DELETE /api/v1/invoices/${INVOICE.id}`]: { status: 204 },
      'GET /api/v1/suppliers?size=100&sort=name': { status: 200, body: page([HARBOR]) },
      'GET /api/v1/invoices': { status: 200, body: page([]) },
    });
    const { router } = renderApp(`/app/invoices/${INVOICE.id}`);

    await userEvent.click(await screen.findByRole('button', { name: 'Discard draft' }));
    await answerConfirm(true);

    await waitFor(() => expect(router.state.location.pathname).toBe('/app/invoices'));
    expect(await screen.findByText('No invoices yet.')).toBeInTheDocument();
    expect(screen.getByRole('region', { name: 'Notifications' })).toHaveTextContent(
      `Draft ${INVOICE.reference} discarded.`,
    );
  });

  it('lists the invoice’s exceptions, open first, and points to matching to clear them', async () => {
    const exception = (id: string, status: 'OPEN' | 'RESOLVED', code: string, line: number) => ({
      id,
      code,
      severity: 'BLOCKING',
      status,
      invoice: { id: INVOICE.id, reference: INVOICE.reference, status: 'DRAFT' },
      invoiceLine: line,
      poLine: line,
      expected: '6',
      actual: '10',
      message: `Finding ${id}`,
      openedAt: '2026-01-12T10:00:00Z',
      resolvedAt: status === 'RESOLVED' ? '2026-01-13T10:00:00Z' : null,
      noteCount: id === 'exc-open' ? 2 : 0,
    });
    mockFetch({
      ...SESSION,
      ...DETAIL_ROUTES,
      [`GET /api/v1/exceptions?status=ALL&invoiceId=${INVOICE.id}&size=50`]: {
        status: 200,
        body: page([
          exception('exc-old', 'RESOLVED', 'UNIT_PRICE_MISMATCH', 2),
          exception('exc-open', 'OPEN', 'QUANTITY_EXCEEDS_RECEIPTS', 1),
        ]),
      },
    });
    const { router } = renderApp(`/app/invoices/${INVOICE.id}`);

    const tab = await screen.findByRole('tab', { name: /^Exceptions/ });
    // The count arrives with the exceptions, after the invoice itself.
    await waitFor(() => expect(tab).toHaveAccessibleName('Exceptions, 1 open'));
    await userEvent.click(tab);
    expect(router.state.location.search).toBe('?tab=exceptions');
    const table = screen.getByRole('table', { name: 'Exceptions of this invoice' });
    const rows = within(table).getAllByRole('row');
    expect(rows[1]).toHaveTextContent('Billed more than received');
    expect(rows[1]).toHaveTextContent('Open');
    expect(within(rows[1]).getByRole('link')).toHaveAttribute('href', '/app/exceptions/exc-open');
    expect(rows[2]).toHaveTextContent('Resolved');
    expect(
      screen.getByText(/1 open exception blocks submission\./).closest('[role="note"]'),
    ).toHaveTextContent('run matching again');

    await userEvent.click(screen.getByRole('button', { name: 'Go to matching' }));
    expect(screen.getByRole('tab', { name: 'Matching' })).toHaveAttribute('aria-selected', 'true');
  });

  it('opens the audit trail from an old ?tab=history link', async () => {
    mockFetch({ ...SESSION, ...DETAIL_ROUTES });
    renderApp(`/app/invoices/${INVOICE.id}?tab=history`);

    expect(await screen.findByRole('tab', { name: 'Audit trail' })).toHaveAttribute(
      'aria-selected',
      'true',
    );
    const trail = await screen.findByRole('list', { name: 'Audit trail' });
    expect(trail).toHaveTextContent('UpdatedJordan Lee');
    expect(screen.getByRole('link', { name: 'Open in the audit history' })).toHaveAttribute(
      'href',
      `/app/audit?entityType=INVOICE&entityId=${INVOICE.id}`,
    );
  });

  it('is read-only for the approver and shows a not-found page for foreign ids', async () => {
    mockFetch({
      'GET /api/v1/demo/session': { status: 200, body: demoSession(APPROVER) },
      ...DETAIL_ROUTES,
      'GET /api/v1/invoices/unknown': problem(404, { code: 'NOT_FOUND' }),
    });
    const { router } = renderApp(`/app/invoices/${INVOICE.id}?tab=lines`);

    await screen.findByRole('table', { name: 'Invoice lines' });
    expect(screen.queryByRole('link', { name: 'Edit' })).not.toBeInTheDocument();
    expect(screen.getByText(/Read-only for your identity/)).toBeInTheDocument();

    await router.navigate('/app/invoices/unknown');
    expect(await screen.findByRole('heading', { name: 'Invoice not found' })).toBeInTheDocument();
  });
});

describe('invoice form', () => {
  it('validates shape on the client before calling the API', async () => {
    const fetchMock = mockFetch({ ...SESSION, ...FORM_ROUTES });
    renderApp('/app/invoices/new');

    await userEvent.type(await screen.findByLabelText('Subtotal (net)'), '12.345');
    await userEvent.click(screen.getByRole('button', { name: 'Save draft' }));

    expect(await screen.findByText('Choose a supplier.')).toBeInTheDocument();
    expect(screen.getByText('Enter the number printed on the invoice.')).toBeInTheDocument();
    expect(screen.getAllByText(/up to 2 decimals/).length).toBeGreaterThan(0);
    expect(fetchMock.mock.calls.some(([, init]) => init?.method === 'POST')).toBe(false);
  });

  it('offers only billable orders, prefills from the PO line and saves amounts as printed', async () => {
    const created = { ...INVOICE, id: 'new-invoice', reference: 'AP-000004' };
    const fetchMock = mockFetch({
      ...SESSION,
      ...FORM_ROUTES,
      'POST /api/v1/invoices': { status: 201, body: created },
      'GET /api/v1/invoices/new-invoice': { status: 200, body: created },
      'GET /api/v1/invoices/new-invoice/history': { status: 200, body: [] },
    });
    const { router } = renderApp('/app/invoices/new');

    await screen.findByRole('option', { name: /Harbor Lane/ });
    await userEvent.selectOptions(screen.getByLabelText('Supplier'), HARBOR.id);
    expect(screen.getByLabelText('Currency')).toHaveValue('GBP');

    const poSelect = screen.getByLabelText('Purchase order (optional)');
    await within(poSelect).findByRole('option', { name: /PO-000009/ });
    expect(within(poSelect).queryByRole('option', { name: /PO-000005/ })).not.toBeInTheDocument();
    await userEvent.selectOptions(poSelect, PO.id);
    expect(screen.getByLabelText('Currency')).toHaveValue('USD');

    const line = screen.getByRole('listitem', { name: 'Line 1' });
    const poLine = within(line).getByLabelText('PO line');
    await within(poLine).findByRole('option', { name: /A4 copy paper/ });
    await userEvent.selectOptions(poLine, '21000000-0000-4000-8000-000000000001');
    expect(within(line).getByLabelText('Line 1 description')).toHaveValue(
      'A4 copy paper, 500 sheets',
    );
    expect(within(line).getByLabelText('Unit price')).toHaveValue('12.50');
    await userEvent.type(within(line).getByLabelText('Quantity'), '3');

    await userEvent.type(screen.getByLabelText('Supplier invoice number'), 'HL-4411');
    await userEvent.type(screen.getByLabelText('Subtotal (net)'), '37.00');
    await userEvent.clear(screen.getByLabelText('Tax'));
    await userEvent.type(screen.getByLabelText('Tax'), '7.50');
    await userEvent.type(screen.getByLabelText('Total'), '45.00');
    const check = screen.getByRole('status', { name: 'Totals check' });
    expect(check).toHaveTextContent('Lines add up to $37.50, but the stated subtotal differs.');
    expect(check).toHaveTextContent('Subtotal + tax is $44.50, but the stated total differs.');

    await userEvent.click(screen.getByRole('button', { name: 'Save draft' }));

    await waitFor(() => expect(router.state.location.pathname).toBe('/app/invoices/new-invoice'));
    expect(bodyOf(fetchMock, 'POST')).toMatchObject({
      supplierId: HARBOR.id,
      purchaseOrderId: PO.id,
      invoiceNumber: 'HL-4411',
      currency: 'USD',
      subtotalAmount: '37.00',
      taxAmount: '7.50',
      totalAmount: '45.00',
      dueDate: null,
      notes: null,
      lines: [
        {
          purchaseOrderItemId: '21000000-0000-4000-8000-000000000001',
          description: 'A4 copy paper, 500 sheets',
          quantity: '3',
          unitPrice: '12.50',
        },
      ],
    });
  });

  it('warns when the invoice currency differs from the order', async () => {
    mockFetch({ ...SESSION, ...FORM_ROUTES });
    renderApp('/app/invoices/new');

    await screen.findByRole('option', { name: /Harbor Lane/ });
    await userEvent.selectOptions(screen.getByLabelText('Supplier'), HARBOR.id);
    const poSelect = screen.getByLabelText('Purchase order (optional)');
    await within(poSelect).findByRole('option', { name: /PO-000009/ });
    await userEvent.selectOptions(poSelect, PO.id);
    await userEvent.selectOptions(screen.getByLabelText('Currency'), 'GBP');

    expect(
      await screen.findByText(
        /The purchase order is in USD; matching will report a currency mismatch/,
      ),
    ).toBeInTheDocument();
  });

  it('shows server reference errors on the matching line field', async () => {
    mockFetch({
      ...SESSION,
      ...FORM_ROUTES,
      'POST /api/v1/invoices': problem(422, {
        code: 'REFERENCE_NOT_FOUND',
        errors: [{ field: 'lines[0].purchaseOrderItemId', message: 'does not exist' }],
      }),
    });
    renderApp('/app/invoices/new');

    await screen.findByRole('option', { name: /Harbor Lane/ });
    await userEvent.selectOptions(screen.getByLabelText('Supplier'), HARBOR.id);
    await userEvent.type(screen.getByLabelText('Supplier invoice number'), 'X-1');
    const line = screen.getByRole('listitem', { name: 'Line 1' });
    await userEvent.type(within(line).getByLabelText('Line 1 description'), 'Item');
    await userEvent.type(within(line).getByLabelText('Quantity'), '1');
    await userEvent.type(within(line).getByLabelText('Unit price'), '1');
    await userEvent.type(screen.getByLabelText('Subtotal (net)'), '1.00');
    await userEvent.type(screen.getByLabelText('Total'), '1.00');
    await userEvent.click(screen.getByRole('button', { name: 'Save draft' }));

    expect(
      await within(line).findByText('This record does not exist in your workspace any more.'),
    ).toBeInTheDocument();
  });

  it('edits a draft with its loaded version and explains a version conflict', async () => {
    const fetchMock = mockFetch({
      ...SESSION,
      ...FORM_ROUTES,
      [`GET /api/v1/invoices/${INVOICE.id}`]: { status: 200, body: INVOICE },
      [`PUT /api/v1/invoices/${INVOICE.id}`]: problem(409, { code: 'VERSION_CONFLICT' }),
    });
    renderApp(`/app/invoices/${INVOICE.id}/edit`);

    const line = await screen.findByRole('listitem', { name: 'Line 1' });
    expect(within(line).getByLabelText('Quantity')).toHaveValue('10');
    expect(within(line).getByLabelText('Unit price')).toHaveValue('12.50');
    expect(within(line).getByText(/billed against a line of another order/)).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Save changes' }));

    expect(await screen.findByRole('alert')).toHaveTextContent(/Someone changed this draft/);
    expect(screen.getByRole('button', { name: 'Reload latest version' })).toBeInTheDocument();
    expect(bodyOf(fetchMock, 'PUT')).toMatchObject({
      version: 2,
      subtotalAmount: '120.00',
      totalAmount: '150.00',
      lines: [{ purchaseOrderItemId: 'other-po-line', quantity: '10' }],
    });
  });
});
