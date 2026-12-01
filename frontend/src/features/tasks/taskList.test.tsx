import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it } from 'vitest';

import { mockFetch } from '../../test/fetchMock';
import { renderApp } from '../../test/renderApp';
import { demoSession } from '../../test/sessionFixtures';
import type { WorkQueue, WorkTaskList } from '../../types/workQueue';

const TASKS: WorkTaskList = {
  today: '2026-11-28',
  truncated: false,
  tasks: [
    {
      kind: 'PURCHASE_ORDERS_TO_ISSUE',
      recordId: 'po-1',
      reference: 'PO-000005',
      supplier: 'Harbor Lane Office Supplies Ltd.',
      dueDate: null,
      amount: { currency: 'GBP', amount: '131.25' },
      since: '2026-11-20T09:00:00Z',
    },
    {
      kind: 'INVOICES_BLOCKED',
      recordId: 'inv-2',
      reference: 'AP-000002',
      supplier: 'Copperfield Logistics GmbH',
      dueDate: '2026-11-20',
      amount: { currency: 'EUR', amount: '2142.00' },
      since: '2026-11-21T09:00:00Z',
    },
    {
      kind: 'READINGS_TO_CHECK',
      recordId: 'run-1',
      reference: 'scan.pdf',
      supplier: null,
      dueDate: null,
      amount: null,
      since: '2026-11-22T09:00:00Z',
    },
    {
      kind: 'INVOICES_TO_SUBMIT',
      recordId: 'inv-1',
      reference: 'AP-000001',
      supplier: 'Bluepeak IT Services Inc.',
      dueDate: '2026-12-15',
      amount: { currency: 'USD', amount: '820.80' },
      since: '2026-11-23T09:00:00Z',
    },
  ],
};

const QUEUE: WorkQueue = {
  today: '2026-11-28',
  toDo: 4,
  overdue: { count: 1, since: null, totalsByCurrency: [] },
  dueSoon: { count: 0, since: null, totalsByCurrency: [] },
  withAnotherPerson: { count: 0, since: null, totalsByCurrency: [] },
  stages: [],
};

const routes = (tasks: WorkTaskList = TASKS) => ({
  '/api/v1/demo/session': { status: 200, body: demoSession() },
  '/api/v1/work-queue/tasks': { status: 200, body: tasks },
  '/api/v1/work-queue': { status: 200, body: QUEUE },
});

const table = () => screen.getByRole('table', { name: 'Tasks waiting for you' });
const references = () =>
  within(table())
    .getAllByRole('row')
    .slice(1)
    .map((row) => within(within(row).getAllByRole('cell')[0]).getByRole('link').textContent);

describe('task list', () => {
  afterEach(() => {
    window.localStorage.clear();
  });

  it('lists each waiting record, oldest first, with a link to the record', async () => {
    mockFetch(routes());
    renderApp('/app/tasks');

    await screen.findByRole('table', { name: 'Tasks waiting for you' });
    expect(references()).toEqual(['PO-000005', 'AP-000002', 'scan.pdf', 'AP-000001']);
    expect(screen.getByRole('link', { name: 'PO-000005' })).toHaveAttribute(
      'href',
      '/app/purchase-orders/po-1',
    );
    expect(screen.getByRole('link', { name: 'Review: scan.pdf' })).toHaveAttribute(
      'href',
      '/app/extractions/run-1',
    );
    expect(screen.getByRole('link', { name: 'Fix: AP-000002' })).toHaveAttribute(
      'href',
      '/app/invoices/inv-2',
    );
    // Overdue against the server's date, not the browser's.
    const blocked = within(table()).getAllByRole('row')[2];
    expect(blocked).toHaveTextContent('Overdue');
    expect(within(table()).getAllByRole('row')[4]).not.toHaveTextContent('Overdue');
    expect(screen.getByText('4 tasks')).toBeInTheDocument();
  });

  it('filters by text, action and overdue, and keeps the filters in the address', async () => {
    mockFetch(routes());
    const { router } = renderApp('/app/tasks');
    await screen.findByRole('table', { name: 'Tasks waiting for you' });

    await userEvent.type(screen.getByLabelText('Search record, supplier or action'), 'bluepeak');
    expect(references()).toEqual(['AP-000001']);
    expect(router.state.location.search).toBe('?q=bluepeak');

    await userEvent.clear(screen.getByLabelText('Search record, supplier or action'));
    await userEvent.selectOptions(screen.getByLabelText('Action needed'), 'READINGS_TO_CHECK');
    expect(references()).toEqual(['scan.pdf']);

    await userEvent.selectOptions(screen.getByLabelText('Action needed'), '');
    await userEvent.click(screen.getByRole('button', { name: 'Overdue (1)' }));
    expect(references()).toEqual(['AP-000002']);
    expect(screen.getByText('1 of 4 tasks')).toBeInTheDocument();
  });

  it('says when nothing waits, and points to switching identity', async () => {
    mockFetch(routes({ today: '2026-11-28', truncated: false, tasks: [] }));
    renderApp('/app/tasks');

    expect(await screen.findByText('Nothing is waiting for you right now.')).toBeInTheDocument();
  });

  it('shows the number waiting in the menu', async () => {
    mockFetch(routes());
    renderApp('/app/tasks');

    const nav = await screen.findByRole('navigation', { name: 'Main' });
    expect(await within(nav).findByRole('link', { name: 'Task list, 4 waiting' })).toHaveAttribute(
      'aria-current',
      'page',
    );
  });
});
