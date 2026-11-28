import { QueryClientProvider } from '@tanstack/react-query';
import { renderHook, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { createQueryClient } from '../../lib/queryClient';
import { mockFetch } from '../../test/fetchMock';
import { purchaseOrder } from '../../test/purchaseOrderFixtures';
import { renderApp } from '../../test/renderApp';
import { APPROVER, demoSession } from '../../test/sessionFixtures';
import { page } from '../../test/supplierFixtures';
import type {
  GoodsReceipt,
  OrderReceiving,
  PostGoodsReceiptRequest,
} from '../../types/goodsReceipt';
import { usePostGoodsReceipt } from './goodsReceiptQueries';

const SESSION = { 'GET /api/v1/demo/session': { status: 200, body: demoSession() } };

const PO = purchaseOrder({
  id: '20000000-0000-4000-8000-000000000002',
  poNumber: 'PO-000002',
  status: 'PARTIALLY_RECEIVED',
  currency: 'EUR',
  orderDate: '2026-01-01',
  totalAmount: '1800.00',
  issuedAt: '2026-01-01T09:00:00Z',
  lines: [
    {
      id: 'line-1',
      lineNumber: 1,
      itemCode: 'PLT-TRN',
      description: 'Pallet transport',
      quantity: '10.000',
      unitOfMeasure: 'EA',
      unitPrice: '180.0000',
      lineAmount: '1800.00',
    },
  ],
});

const RECEIVING: OrderReceiving = {
  purchaseOrderId: PO.id,
  poNumber: PO.poNumber,
  status: 'PARTIALLY_RECEIVED',
  lines: [
    {
      purchaseOrderItemId: 'line-1',
      lineNumber: 1,
      description: 'Pallet transport',
      unitOfMeasure: 'EA',
      quantityOrdered: '10.000',
      quantityReceived: '6.000',
      quantityRemaining: '4.000',
    },
  ],
  receipts: [
    {
      id: 'gr-2',
      receiptNumber: 'GR-000002',
      purchaseOrder: { id: PO.id, poNumber: PO.poNumber },
      receivedDate: '2026-01-05',
      lineCount: 1,
      createdAt: '2026-01-05T10:00:00Z',
    },
  ],
};

const RECEIPT: GoodsReceipt = {
  id: 'gr-5',
  receiptNumber: 'GR-000005',
  purchaseOrder: { id: PO.id, poNumber: PO.poNumber },
  receivedDate: '2026-01-20',
  notes: 'Dock 2',
  lines: [
    {
      id: 'gri-1',
      purchaseOrderItemId: 'line-1',
      lineNumber: 1,
      description: 'Pallet transport',
      unitOfMeasure: 'EA',
      quantityReceived: '4.000',
    },
  ],
  createdAt: '2026-01-20T10:00:00Z',
};

const ORDER_ROUTES = {
  [`GET /api/v1/purchase-orders/${PO.id}`]: { status: 200, body: PO },
  [`GET /api/v1/purchase-orders/${PO.id}/receipts`]: { status: 200, body: RECEIVING },
};

const problem = (status: number, body: Record<string, unknown>) => ({
  status,
  contentType: 'application/problem+json',
  body: { status, ...body },
});

const posts = (fetchMock: ReturnType<typeof mockFetch>) =>
  fetchMock.mock.calls.filter(([, init]) => init?.method === 'POST');

afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe('receiving on the purchase order detail', () => {
  it('shows per-line progress, the receipts and the actions for a partly received order', async () => {
    mockFetch({ ...SESSION, ...ORDER_ROUTES });
    renderApp(`/app/purchase-orders/${PO.id}`);

    const bar = await screen.findByRole('progressbar', { name: 'Line 1 received' });
    expect(bar).toHaveAttribute('aria-valuenow', '60');
    expect(screen.getByText(/6 of 10 EA received · 4 open/)).toBeInTheDocument();
    const receipts = await screen.findByRole('list', { name: 'Goods receipts for this order' });
    expect(receipts).toHaveTextContent('GR-000002 · ');
    expect(within(receipts).getByRole('link', { name: 'GR-000002' })).toHaveAttribute(
      'href',
      '/app/goods-receipts/gr-2',
    );
    expect(screen.getByRole('link', { name: 'Receive goods' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Cancel order…' })).not.toBeInTheDocument();
  });

  it('short-closes a partly received order with a reason', async () => {
    const closed = {
      ...PO,
      status: 'CLOSED' as const,
      version: 1,
      closedAt: '2026-01-21T09:00:00Z',
      closeReason: 'Carrier cannot deliver the rest',
    };
    const fetchMock = mockFetch({
      ...SESSION,
      ...ORDER_ROUTES,
      [`POST /api/v1/purchase-orders/${PO.id}/close`]: { status: 200, body: closed },
    });
    renderApp(`/app/purchase-orders/${PO.id}`);

    await userEvent.click(await screen.findByRole('button', { name: 'Close order…' }));
    await userEvent.type(
      screen.getByLabelText(/Reason for closing/),
      'Carrier cannot deliver the rest',
    );
    await userEvent.click(screen.getByRole('button', { name: 'Close purchase order' }));

    expect(await screen.findByText('PO-000002 closed.')).toBeInTheDocument();
    expect(screen.getByText(/Carrier cannot deliver the rest/)).toBeInTheDocument();
    expect(screen.queryByRole('link', { name: 'Receive goods' })).not.toBeInTheDocument();
    expect(screen.getByText(/4 not delivered \(closed\)/)).toBeInTheDocument();
    expect(JSON.parse(posts(fetchMock)[0][1]?.body as string)).toEqual({
      reason: 'Carrier cannot deliver the rest',
    });
  });
});

describe('receive goods form', () => {
  it('flags an over-receipt live and never sends it', async () => {
    const fetchMock = mockFetch({ ...SESSION, ...ORDER_ROUTES });
    renderApp(`/app/purchase-orders/${PO.id}/receive`);

    const line = await screen.findByRole('listitem', { name: 'Line 1' });
    expect(line).toHaveTextContent('Ordered 10 · received 6 · open 4 EA');
    await userEvent.type(within(line).getByLabelText('Receive now (EA)'), '5');
    expect(within(line).getByText('Only 4 EA are still open.')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Post receipt' }));

    expect(posts(fetchMock)).toHaveLength(0);
  });

  it('requires at least one quantity', async () => {
    const fetchMock = mockFetch({ ...SESSION, ...ORDER_ROUTES });
    renderApp(`/app/purchase-orders/${PO.id}/receive`);

    await userEvent.click(await screen.findByRole('button', { name: 'Post receipt' }));

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'Enter the quantity received for at least one line.',
    );
    expect(posts(fetchMock)).toHaveLength(0);
  });

  it('posts decimal strings with an Idempotency-Key and opens the new receipt', async () => {
    const fetchMock = mockFetch({
      ...SESSION,
      ...ORDER_ROUTES,
      [`POST /api/v1/purchase-orders/${PO.id}/receipts`]: { status: 201, body: RECEIPT },
      'GET /api/v1/goods-receipts/gr-5': { status: 200, body: RECEIPT },
    });
    const { router } = renderApp(`/app/purchase-orders/${PO.id}/receive`);

    await userEvent.click(
      await screen.findByRole('button', { name: 'Receive all open on line 1' }),
    );
    await userEvent.type(screen.getByLabelText('Notes (optional)'), 'Dock 2');
    await userEvent.click(screen.getByRole('button', { name: 'Post receipt' }));

    await waitFor(() => expect(router.state.location.pathname).toBe('/app/goods-receipts/gr-5'));
    expect(await screen.findByRole('heading', { name: 'GR-000005' })).toBeInTheDocument();
    expect(screen.getByRole('region', { name: 'Notifications' })).toHaveTextContent(
      'Receipt GR-000005 posted.',
    );
    expect(screen.getByRole('navigation', { name: 'Breadcrumb' })).toHaveTextContent(
      'Goods receipts',
    );
    const [, init] = posts(fetchMock)[0];
    const headers = init?.headers as Record<string, string>;
    expect(headers['Idempotency-Key']).toMatch(/^[0-9a-f-]{36}$/);
    expect(headers['X-CSRF-Token']).toBe('csrf-clerk');
    expect(JSON.parse(init?.body as string)).toMatchObject({
      notes: 'Dock 2',
      lines: [{ purchaseOrderItemId: 'line-1', quantity: '4' }],
    });
  });

  it('retries a failed network request with the same key, so the goods cannot be received twice', async () => {
    const routes: Parameters<typeof mockFetch>[0] = {
      ...SESSION,
      ...ORDER_ROUTES,
      [`POST /api/v1/purchase-orders/${PO.id}/receipts`]: new TypeError('Failed to fetch'),
      'GET /api/v1/goods-receipts/gr-5': { status: 200, body: RECEIPT },
    };
    const fetchMock = mockFetch(routes);
    renderApp(`/app/purchase-orders/${PO.id}/receive`);

    const input = await screen.findByLabelText('Receive now (EA)');
    await userEvent.type(input, '4');
    await userEvent.click(screen.getByRole('button', { name: 'Post receipt' }));
    expect(await screen.findByRole('alert')).toHaveTextContent(/could not be reached/);

    routes[`POST /api/v1/purchase-orders/${PO.id}/receipts`] = { status: 201, body: RECEIPT };
    await userEvent.click(screen.getByRole('button', { name: 'Post receipt' }));
    await screen.findByRole('heading', { name: 'GR-000005' });

    const keys = posts(fetchMock).map(
      ([, init]) => (init?.headers as Record<string, string>)['Idempotency-Key'],
    );
    expect(keys).toHaveLength(2);
    expect(keys[0]).toBe(keys[1]);
  });

  it('explains a concurrent over-receipt from the server and refreshes the open quantities', async () => {
    const fetchMock = mockFetch({
      ...SESSION,
      ...ORDER_ROUTES,
      [`POST /api/v1/purchase-orders/${PO.id}/receipts`]: problem(422, {
        code: 'OVER_RECEIPT',
        errors: [
          {
            field: 'lines[0].quantity',
            message:
              'PO line 1: 9.000 of 10.000 EA already received; at most 1.000 more can be received.',
          },
        ],
      }),
    });
    renderApp(`/app/purchase-orders/${PO.id}/receive`);

    await userEvent.type(await screen.findByLabelText('Receive now (EA)'), '3');
    await userEvent.click(screen.getByRole('button', { name: 'Post receipt' }));

    expect(await screen.findByRole('alert')).toHaveTextContent(/Nothing was posted/);
    expect(screen.getByText(/at most 1.000 more can be received/)).toBeInTheDocument();
    const progressCalls = fetchMock.mock.calls.filter(
      ([url]) => url === `/api/v1/purchase-orders/${PO.id}/receipts`,
    );
    expect(progressCalls.length).toBeGreaterThanOrEqual(2);
  });

  it('is not offered to the approver', async () => {
    mockFetch({
      'GET /api/v1/demo/session': { status: 200, body: demoSession(APPROVER) },
      ...ORDER_ROUTES,
    });
    renderApp(`/app/purchase-orders/${PO.id}/receive`);

    expect(await screen.findByText(/Read-only for your identity/)).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Post receipt' })).not.toBeInTheDocument();
  });
});

describe('goods receipt pages', () => {
  it('lists receipts and filters by received date via the URL', async () => {
    const fetchMock = mockFetch({
      ...SESSION,
      'GET /api/v1/goods-receipts': { status: 200, body: page([RECEIVING.receipts[0]]) },
      'GET /api/v1/goods-receipts?from=2026-01-10': { status: 200, body: page([]) },
    });
    const { router } = renderApp('/app/goods-receipts');

    const table = await screen.findByRole('table', { name: 'Goods receipts' });
    expect(within(table).getAllByRole('row')[1]).toHaveTextContent('GR-000002');
    expect(within(table).getAllByRole('row')[1]).toHaveTextContent('PO-000002');

    await userEvent.type(screen.getByLabelText('Received from'), '2026-01-10');
    await userEvent.click(screen.getByRole('button', { name: 'Filter' }));

    expect(await screen.findByText('No receipts in this date range.')).toBeInTheDocument();
    expect(router.state.location.search).toBe('?from=2026-01-10');
    expect(fetchMock.mock.calls.map(([url]) => url)).toContain(
      '/api/v1/goods-receipts?from=2026-01-10',
    );
  });

  it('shows a receipt with its lines and a not-found page for foreign ids', async () => {
    mockFetch({
      ...SESSION,
      'GET /api/v1/goods-receipts/gr-5': { status: 200, body: RECEIPT },
      'GET /api/v1/goods-receipts/unknown': problem(404, { code: 'NOT_FOUND' }),
    });
    const { router } = renderApp('/app/goods-receipts/gr-5');

    const lines = await screen.findByRole('table', { name: 'Received lines' });
    expect(within(lines).getAllByRole('row')[1]).toHaveTextContent('4 EA');
    expect(screen.getByRole('link', { name: 'PO-000002' })).toHaveAttribute(
      'href',
      `/app/purchase-orders/${PO.id}`,
    );

    await router.navigate('/app/goods-receipts/unknown');
    expect(
      await screen.findByRole('heading', { name: 'Goods receipt not found' }),
    ).toBeInTheDocument();
  });
});

describe('after posting a receipt', () => {
  it('refreshes the invoices, whose matching result the server just marked outdated', async () => {
    mockFetch({
      [`POST /api/v1/purchase-orders/${PO.id}/receipts`]: { status: 201, body: RECEIPT },
    });
    const queryClient = createQueryClient();
    queryClient.setQueryData(['invoices', 'detail', 'inv-2'], { matchStatus: 'EXCEPTION' });
    const { result } = renderHook(() => usePostGoodsReceipt(PO.id), {
      wrapper: ({ children }) => (
        <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
      ),
    });

    await result.current.mutateAsync({
      request: { receivedDate: '2026-11-26', lines: [] } as unknown as PostGoodsReceiptRequest,
      key: 'k-1',
    });

    expect(queryClient.getQueryState(['invoices', 'detail', 'inv-2'])?.isInvalidated).toBe(true);
  });
});
