import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { mockFetch } from '../../test/fetchMock';
import { renderApp } from '../../test/renderApp';
import { APPROVER, CLERK, demoSession } from '../../test/sessionFixtures';
import { page } from '../../test/supplierFixtures';
import type { AuditEvent } from '../../types/audit';
import { localDayStart } from './auditApi';

const SESSION = { 'GET /api/v1/demo/session': { status: 200, body: demoSession() } };
const URL = 'GET /api/v1/audit-events';
const ok = (body: unknown) => ({ status: 200, body });

const APPROVED: AuditEvent = {
  id: 'e3',
  occurredAt: '2026-01-13T09:00:00Z',
  actor: { id: APPROVER.id, displayName: 'Sam Rivera', roles: ['APPROVER'] },
  action: 'INVOICE_APPROVED',
  entityType: 'INVOICE',
  entityId: 'inv-4',
  entityLabel: 'AP-000004',
  summary: 'Invoice AP-000004 (revision 1) approved',
  changes: { status: { from: 'PENDING_APPROVAL', to: 'APPROVED' } },
};
const DISCARDED: AuditEvent = {
  ...APPROVED,
  id: 'e2',
  actor: { id: CLERK.id, displayName: 'Jordan Lee', roles: ['AP_CLERK'] },
  action: 'INVOICE_DRAFT_DISCARDED',
  entityId: 'inv-9',
  entityLabel: 'AP-000009',
  summary: 'Draft invoice AP-000009 discarded',
  changes: {},
};
const SEEDED: AuditEvent = {
  ...DISCARDED,
  id: 'e1',
  actor: { id: null, displayName: 'SYSTEM', roles: [] },
  action: 'WORKSPACE_SEEDED',
  entityType: 'DEMO_WORKSPACE',
  entityId: null,
  entityLabel: 'seed v7',
  summary: 'Synthetic demo data created (seed version 7)',
};

afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe('audit history', () => {
  it('shows action, actor with roles, changes and a link to the record that still exists', async () => {
    mockFetch({ ...SESSION, [URL]: ok(page([APPROVED, DISCARDED, SEEDED])) });
    renderApp('/app/audit');

    const list = await screen.findByRole('list', { name: 'Audit events' });
    const items = within(list)
      .getAllByRole('listitem')
      .filter((item) => item.parentElement === list);
    expect(items).toHaveLength(3);
    expect(items[0]).toHaveTextContent('Invoice approved');
    expect(items[0]).toHaveTextContent('Sam Rivera (Approver)');
    expect(within(items[0]).getByRole('list', { name: 'Changes' })).toHaveTextContent(
      'status: PENDING_APPROVAL → APPROVED',
    );
    expect(within(items[0]).getByRole('link', { name: 'AP-000004' })).toHaveAttribute(
      'href',
      '/app/invoices/inv-4',
    );
    // A discarded draft and workspace events have no page to open.
    expect(within(items[1]).queryByRole('link')).not.toBeInTheDocument();
    expect(items[2]).toHaveTextContent('System (demo data)');
    expect(within(items[2]).queryByRole('link')).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /delete|edit/i })).not.toBeInTheDocument();
  });

  it('shows the same events as a table, kept in the URL and through clearing the filters', async () => {
    mockFetch({
      ...SESSION,
      [URL]: ok(page([APPROVED, SEEDED])),
      'GET /api/v1/audit-events?entityType=INVOICE': ok(page([APPROVED])),
    });
    const { router } = renderApp('/app/audit?entityType=INVOICE');
    await screen.findByRole('list', { name: 'Audit events' });
    expect(screen.getByRole('button', { name: 'Timeline' })).toHaveAttribute(
      'aria-pressed',
      'true',
    );

    await userEvent.click(screen.getByRole('button', { name: 'Table' }));
    const table = screen.getByRole('table', { name: 'Audit events' });
    expect(
      within(table)
        .getAllByRole('columnheader')
        .map((h) => h.textContent),
    ).toEqual(['When', 'Action', 'Record', 'Identity', 'Summary']);
    expect(within(table).getAllByRole('row')[1]).toHaveTextContent('Invoice approved');
    expect(router.state.location.search).toBe('?entityType=INVOICE&view=table');

    await userEvent.click(screen.getByRole('button', { name: 'Clear filters' }));
    await waitFor(() =>
      expect(screen.getByRole('table', { name: 'Audit events' })).toHaveTextContent(
        'Demo data created',
      ),
    );
    expect(router.state.location.search).toBe('?view=table');
  });

  it('filters through the URL, returns to page 1 and can be cleared', async () => {
    const fetchMock = mockFetch({
      ...SESSION,
      'GET /api/v1/audit-events?page=1': ok(page([SEEDED])),
      'GET /api/v1/audit-events?entityType=INVOICE': ok(page([APPROVED])),
      [`GET /api/v1/audit-events?entityType=INVOICE&actorId=${CLERK.id}`]: ok(page([])),
      [URL]: ok(page([APPROVED, SEEDED])),
    });
    const { router } = renderApp('/app/audit?page=1');
    await screen.findByText('Demo data created', { selector: 'span' });

    await userEvent.selectOptions(screen.getByLabelText('Record'), 'INVOICE');
    expect(await screen.findByText('Invoice approved', { selector: 'span' })).toBeInTheDocument();
    expect(router.state.location.search).toBe('?entityType=INVOICE');

    await userEvent.selectOptions(screen.getByLabelText('Identity'), CLERK.id);
    expect(await screen.findByText('No events match your filters.')).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'Clear filters' }));
    expect(await screen.findByRole('list', { name: 'Audit events' })).toBeInTheDocument();
    expect(router.state.location.search).toBe('');
    expect(fetchMock.mock.calls.map(([url]) => url)).toContain('/api/v1/audit-events');
  });

  it('sends whole local days: the start of the first and the end of the last day', async () => {
    const fetchMock = mockFetch({ ...SESSION });
    renderApp('/app/audit?from=2026-01-12&to=2026-01-13&action=GOODS_RECEIVED');

    const auditUrl = () =>
      fetchMock.mock.calls
        .map(([input]) => String(input))
        .find((input) => input.startsWith('/api/v1/audit-events'));
    await vi.waitFor(() => expect(auditUrl()).toBeDefined());
    const url = auditUrl();
    const query = new URLSearchParams(url?.split('?')[1]);
    expect(query.get('action')).toBe('GOODS_RECEIVED');
    expect(query.get('from')).toBe(new Date(2026, 0, 12).toISOString());
    expect(query.get('to')).toBe(new Date(2026, 0, 14).toISOString());
  });

  it('ignores dates that are not dates', () => {
    expect(localDayStart('soon')).toBeUndefined();
    expect(localDayStart(undefined)).toBeUndefined();
    expect(localDayStart('2026-01-31', 1)).toBe(new Date(2026, 1, 1).toISOString());
  });

  it('shows server filter errors and is reachable from the navigation for an approver', async () => {
    mockFetch({
      'GET /api/v1/demo/session': ok(demoSession(APPROVER)),
      [URL]: {
        status: 400,
        contentType: 'application/problem+json',
        body: { status: 400, code: 'INVALID_FILTER', detail: 'from must be before to.' },
      },
    });
    renderApp('/app');

    await userEvent.click(await screen.findByRole('link', { name: 'Audit' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('from must be before to.');
  });

  it('reloads every time it is opened, because any change adds events', async () => {
    const fetchMock = mockFetch({ ...SESSION, [URL]: ok(page([SEEDED])) });
    const { router } = renderApp('/app/audit');
    await screen.findByRole('list', { name: 'Audit events' });
    const loads = () =>
      fetchMock.mock.calls.filter(([url]) => String(url).startsWith('/api/v1/audit-events')).length;
    expect(loads()).toBe(1);

    await router.navigate('/app');
    await screen.findByText(/What is waiting for Jordan Lee /);
    await router.navigate('/app/audit');
    await screen.findByRole('list', { name: 'Audit events' });
    await vi.waitFor(() => expect(loads()).toBe(2));
  });
});
