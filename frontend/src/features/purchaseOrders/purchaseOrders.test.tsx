import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { mockFetch, requestHeaders } from '../../test/fetchMock';
import { ISSUED_PO, purchaseOrder, summaryOf } from '../../test/purchaseOrderFixtures';
import { renderApp } from '../../test/renderApp';
import { APPROVER, demoSession } from '../../test/sessionFixtures';
import { page, supplier } from '../../test/supplierFixtures';
import { answerConfirm } from '../../test/confirm';

const HARBOR = supplier();
const DRAFT = purchaseOrder();
const SESSION = { 'GET /api/v1/demo/session': { status: 200, body: demoSession() } };
const ACTIVE_SUPPLIERS = {
  'GET /api/v1/suppliers?status=ACTIVE&size=100&sort=name': { status: 200, body: page([HARBOR]) },
};
const ALL_SUPPLIERS = {
  'GET /api/v1/suppliers?size=100&sort=name': { status: 200, body: page([HARBOR]) },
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

describe('purchase order list', () => {
  it('shows orders with server totals and status labels, and filters by status via the URL', async () => {
    const fetchMock = mockFetch({
      ...SESSION,
      ...ALL_SUPPLIERS,
      'GET /api/v1/purchase-orders': {
        status: 200,
        body: page([summaryOf(ISSUED_PO), summaryOf(DRAFT)]),
      },
      'GET /api/v1/purchase-orders?status=ISSUED': {
        status: 200,
        body: page([summaryOf(ISSUED_PO)]),
      },
    });
    const { router } = renderApp('/app/purchase-orders');

    const table = await screen.findByRole('table', { name: 'Purchase orders' });
    const rows = within(table).getAllByRole('row');
    expect(rows[1]).toHaveTextContent('PO-000001');
    expect(rows[1]).toHaveTextContent('$1,250.00');
    expect(rows[1]).toHaveTextContent('Issued');
    expect(rows[2]).toHaveTextContent('£137.50');
    expect(rows[2]).toHaveTextContent('Draft');
    expect(screen.getByRole('link', { name: 'New purchase order' })).toBeInTheDocument();

    await userEvent.selectOptions(screen.getByLabelText('Status'), 'ISSUED');
    await waitFor(() => expect(screen.queryByText('PO-000005')).not.toBeInTheDocument());
    expect(router.state.location.search).toBe('?status=ISSUED');
    expect(fetchMock.mock.calls.map(([url]) => url)).toContain(
      '/api/v1/purchase-orders?status=ISSUED',
    );
  });

  it('is read-only for the approver', async () => {
    mockFetch({
      'GET /api/v1/demo/session': { status: 200, body: demoSession(APPROVER) },
      ...ALL_SUPPLIERS,
      'GET /api/v1/purchase-orders': { status: 200, body: page([summaryOf(DRAFT)]) },
    });
    renderApp('/app/purchase-orders');

    await screen.findByRole('table', { name: 'Purchase orders' });
    expect(screen.queryByRole('link', { name: 'New purchase order' })).not.toBeInTheDocument();
    expect(screen.getByText(/Read-only for your identity/)).toBeInTheDocument();
  });
});

describe('purchase order detail', () => {
  it('shows lines with fixed-scale values formatted for reading', async () => {
    mockFetch({
      ...SESSION,
      [`GET /api/v1/purchase-orders/${DRAFT.id}`]: { status: 200, body: DRAFT },
    });
    renderApp(`/app/purchase-orders/${DRAFT.id}`);

    const table = await screen.findByRole('table', { name: 'Purchase order lines' });
    const rows = within(table).getAllByRole('row');
    expect(rows[1]).toHaveTextContent('10 BOX');
    expect(rows[1]).toHaveTextContent('£12.50');
    expect(rows[1]).toHaveTextContent('£125.00');
    expect(
      within(table).getByRole('rowheader', { name: 'Total (net of tax)' }),
    ).toBeInTheDocument();
    expect(rows[rows.length - 1]).toHaveTextContent('£137.50');
  });

  it('issues a draft after confirmation, with the CSRF token, and freezes it', async () => {
    const issued = {
      ...DRAFT,
      status: 'ISSUED' as const,
      version: 1,
      issuedAt: '2026-01-12T09:00:00Z',
    };
    const fetchMock = mockFetch({
      ...SESSION,
      [`GET /api/v1/purchase-orders/${DRAFT.id}`]: { status: 200, body: DRAFT },
      [`POST /api/v1/purchase-orders/${DRAFT.id}/issue`]: { status: 200, body: issued },
    });
    renderApp(`/app/purchase-orders/${DRAFT.id}`);

    await userEvent.click(await screen.findByRole('button', { name: 'Issue' }));
    await answerConfirm(true);

    expect(await screen.findByText('PO-000005 issued.')).toBeInTheDocument();
    expect(screen.queryByRole('link', { name: 'Edit' })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Cancel order…' })).toBeInTheDocument();
    const post = fetchMock.mock.calls.findIndex(([, init]) => init?.method === 'POST');
    expect(requestHeaders(fetchMock, post)['X-CSRF-Token']).toBe('csrf-clerk');
  });

  it('requires a cancellation reason of at least 10 characters', async () => {
    const cancelled = {
      ...ISSUED_PO,
      status: 'CANCELLED' as const,
      version: 1,
      cancelledAt: '2026-01-12T09:00:00Z',
      cancelReason: 'Supplier closed the account',
    };
    const fetchMock = mockFetch({
      ...SESSION,
      [`GET /api/v1/purchase-orders/${ISSUED_PO.id}`]: { status: 200, body: ISSUED_PO },
      [`POST /api/v1/purchase-orders/${ISSUED_PO.id}/cancel`]: { status: 200, body: cancelled },
    });
    renderApp(`/app/purchase-orders/${ISSUED_PO.id}`);

    await userEvent.click(await screen.findByRole('button', { name: 'Cancel order…' }));
    await userEvent.type(screen.getByLabelText('Reason for cancelling'), 'too short');
    await userEvent.click(screen.getByRole('button', { name: 'Cancel purchase order' }));
    expect(screen.getByText('Give a reason of 10 to 500 characters.')).toBeInTheDocument();
    expect(fetchMock.mock.calls.some(([, init]) => init?.method === 'POST')).toBe(false);

    await userEvent.clear(screen.getByLabelText('Reason for cancelling'));
    await userEvent.type(
      screen.getByLabelText('Reason for cancelling'),
      'Supplier closed the account',
    );
    await userEvent.click(screen.getByRole('button', { name: 'Cancel purchase order' }));

    expect(await screen.findByText('PO-000001 cancelled.')).toBeInTheDocument();
    expect(bodyOf(fetchMock, 'POST')).toEqual({ reason: 'Supplier closed the account' });
  });

  it('discards a draft after confirmation and returns to the list', async () => {
    mockFetch({
      ...SESSION,
      ...ALL_SUPPLIERS,
      [`GET /api/v1/purchase-orders/${DRAFT.id}`]: { status: 200, body: DRAFT },
      [`DELETE /api/v1/purchase-orders/${DRAFT.id}`]: { status: 204 },
      'GET /api/v1/purchase-orders': { status: 200, body: page([]) },
    });
    const { router } = renderApp(`/app/purchase-orders/${DRAFT.id}`);

    await userEvent.click(await screen.findByRole('button', { name: 'Discard draft' }));
    await answerConfirm(true);

    await waitFor(() => expect(router.state.location.pathname).toBe('/app/purchase-orders'));
    expect(await screen.findByText('No purchase orders yet.')).toBeInTheDocument();
  });

  it('offers no actions to the approver', async () => {
    mockFetch({
      'GET /api/v1/demo/session': { status: 200, body: demoSession(APPROVER) },
      [`GET /api/v1/purchase-orders/${DRAFT.id}`]: { status: 200, body: DRAFT },
    });
    renderApp(`/app/purchase-orders/${DRAFT.id}`);

    await screen.findByRole('table', { name: 'Purchase order lines' });
    expect(screen.queryByRole('button', { name: 'Issue' })).not.toBeInTheDocument();
    expect(screen.getByText(/Read-only for your identity/)).toBeInTheDocument();
  });

  it('shows a clear not-found page for unknown or foreign ids', async () => {
    mockFetch({
      ...SESSION,
      'GET /api/v1/purchase-orders/unknown-id': problem(404, { code: 'NOT_FOUND' }),
    });
    renderApp('/app/purchase-orders/unknown-id');

    expect(
      await screen.findByRole('heading', { name: 'Purchase order not found' }),
    ).toBeInTheDocument();
  });
});

describe('purchase order form', () => {
  it('validates on the client before calling the API', async () => {
    const fetchMock = mockFetch({ ...SESSION, ...ACTIVE_SUPPLIERS });
    renderApp('/app/purchase-orders/new');

    const line = await screen.findByRole('listitem', { name: 'Line 1' });
    await userEvent.type(within(line).getByLabelText('Quantity'), '1.2345');
    await userEvent.click(screen.getByRole('button', { name: 'Save draft' }));

    expect(await screen.findByText('Choose a supplier.')).toBeInTheDocument();
    expect(within(line).getByText('Describe the item.')).toBeInTheDocument();
    expect(within(line).getByText(/up to 3 decimals/)).toBeInTheDocument();
    expect(within(line).getByLabelText('Quantity')).toHaveAttribute('aria-invalid', 'true');
    expect(fetchMock.mock.calls.some(([, init]) => init?.method === 'POST')).toBe(false);
  });

  it("previews exact amounts, takes the supplier's currency and sends decimal strings", async () => {
    const created = purchaseOrder({
      id: '20000000-0000-4000-8000-000000000006',
      poNumber: 'PO-000006',
    });
    const fetchMock = mockFetch({
      ...SESSION,
      ...ACTIVE_SUPPLIERS,
      'POST /api/v1/purchase-orders': { status: 201, body: created },
      [`GET /api/v1/purchase-orders/${created.id}`]: { status: 200, body: created },
    });
    const { router } = renderApp('/app/purchase-orders/new');

    await screen.findByRole('option', { name: /Harbor Lane/ });
    await userEvent.selectOptions(screen.getByLabelText('Supplier'), HARBOR.id);
    expect(screen.getByLabelText('Currency')).toHaveValue('GBP');

    const line1 = screen.getByRole('listitem', { name: 'Line 1' });
    await userEvent.type(within(line1).getByLabelText('Line 1 description'), 'Shipping boxes');
    await userEvent.type(within(line1).getByLabelText('Quantity'), '3');
    await userEvent.type(within(line1).getByLabelText('Unit price'), '0.1');
    expect(within(line1).getByRole('status')).toHaveTextContent('£0.30');

    await userEvent.click(screen.getByRole('button', { name: 'Add line' }));
    const line2 = screen.getByRole('listitem', { name: 'Line 2' });
    await userEvent.type(within(line2).getByLabelText('Line 2 description'), 'Packing tape');
    await userEvent.type(within(line2).getByLabelText('Quantity'), '2.5');
    await userEvent.clear(within(line2).getByLabelText('Unit'));
    await userEvent.type(within(line2).getByLabelText('Unit'), 'roll');
    await userEvent.type(within(line2).getByLabelText('Unit price'), '4.10');
    expect(screen.getByRole('status', { name: 'Order total' })).toHaveTextContent('£10.55');

    await userEvent.click(screen.getByRole('button', { name: 'Save draft' }));

    await waitFor(() =>
      expect(router.state.location.pathname).toBe(`/app/purchase-orders/${created.id}`),
    );
    expect(bodyOf(fetchMock, 'POST')).toMatchObject({
      supplierId: HARBOR.id,
      currency: 'GBP',
      expectedDeliveryDate: null,
      notes: null,
      lines: [
        {
          itemCode: null,
          description: 'Shipping boxes',
          quantity: '3',
          unitOfMeasure: 'EA',
          unitPrice: '0.1',
        },
        {
          itemCode: null,
          description: 'Packing tape',
          quantity: '2.5',
          unitOfMeasure: 'ROLL',
          unitPrice: '4.10',
        },
      ],
    });
    expect(bodyOf(fetchMock, 'POST')).not.toHaveProperty('version');
  });

  it('shows server field errors on the matching line field', async () => {
    mockFetch({
      ...SESSION,
      ...ACTIVE_SUPPLIERS,
      'POST /api/v1/purchase-orders': problem(400, {
        code: 'VALIDATION_FAILED',
        errors: [{ field: 'lines[0].quantity', message: 'must be less than or equal to 1000000' }],
      }),
    });
    renderApp('/app/purchase-orders/new');

    await screen.findByRole('option', { name: /Harbor Lane/ });
    await userEvent.selectOptions(screen.getByLabelText('Supplier'), HARBOR.id);
    const line = screen.getByRole('listitem', { name: 'Line 1' });
    await userEvent.type(within(line).getByLabelText('Line 1 description'), 'Boxes');
    await userEvent.type(within(line).getByLabelText('Quantity'), '5');
    await userEvent.type(within(line).getByLabelText('Unit price'), '1');
    await userEvent.click(screen.getByRole('button', { name: 'Save draft' }));

    expect(
      await within(line).findByText('must be less than or equal to 1000000'),
    ).toBeInTheDocument();
    expect(within(line).getByLabelText('Quantity')).toHaveAttribute('aria-invalid', 'true');
  });

  it('edits a draft with its loaded version and explains a version conflict', async () => {
    const fetchMock = mockFetch({
      ...SESSION,
      ...ACTIVE_SUPPLIERS,
      [`GET /api/v1/purchase-orders/${DRAFT.id}`]: { status: 200, body: { ...DRAFT, version: 2 } },
      [`PUT /api/v1/purchase-orders/${DRAFT.id}`]: problem(409, { code: 'VERSION_CONFLICT' }),
    });
    renderApp(`/app/purchase-orders/${DRAFT.id}/edit`);

    const line1 = await screen.findByRole('listitem', { name: 'Line 1' });
    expect(within(line1).getByLabelText('Quantity')).toHaveValue('10');
    expect(within(line1).getByLabelText('Unit price')).toHaveValue('12.50');
    await userEvent.click(screen.getByRole('button', { name: 'Remove line 2' }));
    await userEvent.click(screen.getByRole('button', { name: 'Save changes' }));

    expect(await screen.findByRole('alert')).toHaveTextContent(/Someone changed this draft/);
    expect(screen.getByRole('button', { name: 'Reload latest version' })).toBeInTheDocument();
    const body = bodyOf(fetchMock, 'PUT');
    expect(body).toMatchObject({ version: 2, supplierId: DRAFT.supplier.id });
    expect(body.lines).toHaveLength(1);
  });

  it('does not offer editing for an issued order', async () => {
    mockFetch({
      ...SESSION,
      [`GET /api/v1/purchase-orders/${ISSUED_PO.id}`]: { status: 200, body: ISSUED_PO },
    });
    renderApp(`/app/purchase-orders/${ISSUED_PO.id}/edit`);

    expect(await screen.findByText(/can no longer be edited/)).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Save changes' })).not.toBeInTheDocument();
  });
});
