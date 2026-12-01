import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { mockFetch, requestHeaders } from '../../test/fetchMock';
import { renderApp } from '../../test/renderApp';
import { APPROVER, demoSession } from '../../test/sessionFixtures';
import { ORBIT, page, supplier } from '../../test/supplierFixtures';
import { answerConfirm } from '../../test/confirm';
import { chooseIdentity } from '../../test/profile';

const HARBOR = supplier();
const SESSION = { 'GET /api/v1/demo/session': { status: 200, body: demoSession() } };

const problem = (status: number, body: Record<string, unknown>) => ({
  status,
  contentType: 'application/problem+json',
  body: { status, ...body },
});

afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe('supplier list', () => {
  it('shows suppliers with their status and offers creation to the clerk', async () => {
    mockFetch({
      ...SESSION,
      'GET /api/v1/suppliers': { status: 200, body: page([HARBOR, ORBIT]) },
    });
    renderApp('/app/suppliers');

    const table = await screen.findByRole('table', { name: 'Suppliers' });
    const rows = within(table).getAllByRole('row');
    expect(rows[1]).toHaveTextContent('HARBOR-01');
    expect(rows[1]).toHaveTextContent('Active');
    expect(rows[2]).toHaveTextContent('Inactive');
    expect(screen.getByRole('link', { name: 'New supplier' })).toBeInTheDocument();
    expect(screen.getByText(/2 suppliers · page 1 of 1/)).toBeInTheDocument();
  });

  it('searches and filters through the URL and the API query', async () => {
    const fetchMock = mockFetch({
      ...SESSION,
      'GET /api/v1/suppliers': { status: 200, body: page([HARBOR, ORBIT]) },
      'GET /api/v1/suppliers?q=harbor': { status: 200, body: page([HARBOR]) },
      'GET /api/v1/suppliers?q=harbor&status=INACTIVE': { status: 200, body: page([]) },
    });
    renderApp('/app/suppliers');
    await screen.findByRole('table', { name: 'Suppliers' });

    await userEvent.type(screen.getByLabelText('Search code or name'), 'harbor');
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));
    await waitFor(() => expect(screen.queryByText('ORBIT-04')).not.toBeInTheDocument());

    await userEvent.selectOptions(screen.getByLabelText('Status'), 'INACTIVE');
    expect(await screen.findByText('No suppliers match your filters.')).toBeInTheDocument();
    expect(fetchMock.mock.calls.map(([url]) => url)).toContain(
      '/api/v1/suppliers?q=harbor&status=INACTIVE',
    );

    await userEvent.click(screen.getByRole('button', { name: 'Clear filters' }));
    expect(await screen.findByText('ORBIT-04')).toBeInTheDocument();
  });

  it('filters by default currency', async () => {
    const fetchMock = mockFetch({
      ...SESSION,
      'GET /api/v1/suppliers': { status: 200, body: page([HARBOR, ORBIT]) },
      'GET /api/v1/suppliers?currency=GBP': { status: 200, body: page([HARBOR]) },
    });
    const { router } = renderApp('/app/suppliers');
    await screen.findByRole('table', { name: 'Suppliers' });

    await userEvent.selectOptions(screen.getByLabelText('Currency'), 'GBP');

    await waitFor(() => expect(screen.queryByText('ORBIT-04')).not.toBeInTheDocument());
    expect(screen.getByText('HARBOR-01')).toBeInTheDocument();
    expect(router.state.location.search).toBe('?currency=GBP');
    expect(fetchMock.mock.calls.map(([url]) => url)).toContain('/api/v1/suppliers?currency=GBP');
  });

  it('ignores an unknown currency in the address', async () => {
    const fetchMock = mockFetch({
      ...SESSION,
      'GET /api/v1/suppliers': { status: 200, body: page([HARBOR, ORBIT]) },
    });
    renderApp('/app/suppliers?currency=JPY');

    await screen.findByRole('table', { name: 'Suppliers' });
    expect(fetchMock.mock.calls.map(([url]) => url)).toContain('/api/v1/suppliers');
    expect(screen.getByLabelText('Currency')).toHaveValue('');
  });

  it('is read-only for the approver', async () => {
    mockFetch({
      'GET /api/v1/demo/session': { status: 200, body: demoSession(APPROVER) },
      'GET /api/v1/suppliers': { status: 200, body: page([HARBOR]) },
    });
    renderApp('/app/suppliers');

    await screen.findByRole('table', { name: 'Suppliers' });
    expect(screen.queryByRole('link', { name: 'New supplier' })).not.toBeInTheDocument();
    expect(screen.getByText(/Read-only for your identity/)).toBeInTheDocument();
  });

  it('refetches after an identity switch, so no data is shown from the previous identity', async () => {
    const fetchMock = mockFetch({
      ...SESSION,
      'GET /api/v1/suppliers': { status: 200, body: page([HARBOR]) },
      'PUT /api/v1/demo/session/actor': { status: 200, body: demoSession(APPROVER, 'csrf-2') },
    });
    renderApp('/app/suppliers');
    await screen.findByRole('table', { name: 'Suppliers' });
    expect(screen.getByRole('link', { name: 'New supplier' })).toBeInTheDocument();

    await chooseIdentity(APPROVER.displayName);
    await answerConfirm(true);

    await waitFor(() =>
      expect(screen.queryByRole('link', { name: 'New supplier' })).not.toBeInTheDocument(),
    );
    await screen.findByRole('table', { name: 'Suppliers' });
    const listCalls = fetchMock.mock.calls.filter(([url]) => url === '/api/v1/suppliers');
    expect(listCalls).toHaveLength(2);
  });

  it('shows a retryable error when the list cannot be loaded', async () => {
    mockFetch({ ...SESSION, 'GET /api/v1/suppliers': problem(500, { code: 'INTERNAL_ERROR' }) });
    renderApp('/app/suppliers');

    expect(await screen.findByRole('alert')).toHaveTextContent(/went wrong on the server/);
    expect(screen.getByRole('button', { name: 'Try again' })).toBeInTheDocument();
  });
});

describe('create supplier', () => {
  it('validates on the client before calling the API', async () => {
    const fetchMock = mockFetch(SESSION);
    renderApp('/app/suppliers/new');

    const name = await screen.findByLabelText('Name');
    await userEvent.type(screen.getByLabelText('Contact e-mail (optional)'), 'jane@gmail.com');
    await userEvent.click(screen.getByRole('button', { name: 'Create supplier' }));

    expect(await screen.findByText(/Use 3–20 characters/)).toBeInTheDocument();
    expect(screen.getByText(/Use a reserved example address/)).toBeInTheDocument();
    expect(name).toHaveAttribute('aria-invalid', 'true');
    expect(fetchMock.mock.calls.some(([, init]) => init?.method === 'POST')).toBe(false);
  });

  it('uppercases the code, sends the CSRF token and opens the new supplier', async () => {
    const created = supplier({
      id: '10000000-0000-4000-8000-0000000000aa',
      supplierCode: 'ACME-77',
    });
    const fetchMock = mockFetch({
      ...SESSION,
      'POST /api/v1/suppliers': { status: 201, body: created },
      [`GET /api/v1/suppliers/${created.id}`]: { status: 200, body: created },
    });
    const { router } = renderApp('/app/suppliers/new');

    await userEvent.type(await screen.findByLabelText('Supplier code'), 'acme-77');
    await userEvent.type(screen.getByLabelText('Name'), 'Acme Fictional Components');
    await userEvent.click(screen.getByRole('button', { name: 'Create supplier' }));

    await waitFor(() =>
      expect(router.state.location.pathname).toBe(`/app/suppliers/${created.id}`),
    );
    expect(screen.getByRole('region', { name: 'Notifications' })).toHaveTextContent(
      'Supplier ACME-77 created.',
    );
    const post = fetchMock.mock.calls.findIndex(([, init]) => init?.method === 'POST');
    expect(requestHeaders(fetchMock, post)['X-CSRF-Token']).toBe('csrf-clerk');
    expect(JSON.parse(fetchMock.mock.calls[post][1]?.body as string)).toEqual({
      supplierCode: 'ACME-77',
      name: 'Acme Fictional Components',
      contactName: null,
      contactEmail: null,
      defaultCurrency: 'EUR',
      paymentTermsDays: 30,
    });
  });

  it('shows a duplicate code from the server on the code field', async () => {
    mockFetch({
      ...SESSION,
      'POST /api/v1/suppliers': problem(409, { code: 'DUPLICATE_SUPPLIER_CODE' }),
    });
    renderApp('/app/suppliers/new');

    await userEvent.type(await screen.findByLabelText('Supplier code'), 'HARBOR-01');
    await userEvent.type(screen.getByLabelText('Name'), 'Duplicate');
    await userEvent.click(screen.getByRole('button', { name: 'Create supplier' }));

    expect(
      await screen.findByText('This code is already used in your workspace.'),
    ).toBeInTheDocument();
    expect(screen.getByLabelText('Supplier code')).toHaveAttribute('aria-invalid', 'true');
  });
});

describe('supplier detail and edit', () => {
  it('deactivates after confirmation and shows the new status', async () => {
    const fetchMock = mockFetch({
      ...SESSION,
      [`GET /api/v1/suppliers/${HARBOR.id}`]: { status: 200, body: HARBOR },
      [`POST /api/v1/suppliers/${HARBOR.id}/deactivate`]: {
        status: 200,
        body: { ...HARBOR, status: 'INACTIVE', version: 1, deactivatedAt: '2026-01-15T11:00:00Z' },
      },
    });
    renderApp(`/app/suppliers/${HARBOR.id}`);

    await userEvent.click(await screen.findByRole('button', { name: 'Deactivate' }));
    await answerConfirm(true);

    expect(await screen.findByText('HARBOR-01 deactivated.')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Reactivate' })).toBeInTheDocument();
    const post = fetchMock.mock.calls.findIndex(([, init]) => init?.method === 'POST');
    expect(requestHeaders(fetchMock, post)['X-CSRF-Token']).toBe('csrf-clerk');
  });

  it('does nothing when the deactivation is not confirmed', async () => {
    const fetchMock = mockFetch({
      ...SESSION,
      [`GET /api/v1/suppliers/${HARBOR.id}`]: { status: 200, body: HARBOR },
    });
    renderApp(`/app/suppliers/${HARBOR.id}`);

    await userEvent.click(await screen.findByRole('button', { name: 'Deactivate' }));
    await answerConfirm(false);

    expect(fetchMock.mock.calls.some(([, init]) => init?.method === 'POST')).toBe(false);
  });

  it('shows a clear not-found page for unknown or foreign ids', async () => {
    mockFetch({
      ...SESSION,
      'GET /api/v1/suppliers/unknown-id': problem(404, { code: 'NOT_FOUND' }),
    });
    renderApp('/app/suppliers/unknown-id');

    expect(await screen.findByRole('heading', { name: 'Supplier not found' })).toBeInTheDocument();
  });

  it('sends the loaded version and explains a version conflict with a reload option', async () => {
    const fetchMock = mockFetch({
      ...SESSION,
      [`GET /api/v1/suppliers/${HARBOR.id}`]: { status: 200, body: { ...HARBOR, version: 3 } },
      [`PUT /api/v1/suppliers/${HARBOR.id}`]: problem(409, { code: 'VERSION_CONFLICT' }),
    });
    renderApp(`/app/suppliers/${HARBOR.id}/edit`);

    const terms = await screen.findByLabelText('Payment terms (days)');
    expect(screen.getByLabelText('Supplier code')).toHaveAttribute('readonly');
    await userEvent.clear(terms);
    await userEvent.type(terms, '45');
    await userEvent.click(screen.getByRole('button', { name: 'Save changes' }));

    expect(await screen.findByRole('alert')).toHaveTextContent(/Someone changed this supplier/);
    expect(screen.getByRole('button', { name: 'Reload latest version' })).toBeInTheDocument();
    const put = fetchMock.mock.calls.findIndex(([, init]) => init?.method === 'PUT');
    const body = JSON.parse(fetchMock.mock.calls[put][1]?.body as string) as Record<
      string,
      unknown
    >;
    expect(body).toMatchObject({ paymentTermsDays: 45, version: 3 });
    expect(body).not.toHaveProperty('supplierCode');
  });
});
