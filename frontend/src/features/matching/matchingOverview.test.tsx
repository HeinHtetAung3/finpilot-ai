import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { mockFetch } from '../../test/fetchMock';
import { renderApp } from '../../test/renderApp';
import { demoSession } from '../../test/sessionFixtures';
import { page } from '../../test/supplierFixtures';
import type { InvoiceSummary } from '../../types/invoice';
import type { ApExceptionSummary } from '../../types/matching';

const invoice = (reference: string, overrides: Partial<InvoiceSummary>) =>
  ({
    id: `id-${reference}`,
    reference,
    supplier: { id: 's', supplierCode: 'BLUEPEAK-03', name: 'Bluepeak IT Services Inc.' },
    purchaseOrder: { id: 'po', poNumber: 'PO-000003' },
    status: 'DRAFT',
    matchStatus: 'NOT_RUN',
    ...overrides,
  }) as InvoiceSummary;

const INVOICES = [
  invoice('AP-000001', { matchStatus: 'MATCHED' }),
  invoice('AP-000002', { matchStatus: 'EXCEPTION' }),
  invoice('AP-000003', { matchStatus: 'EXCEPTION' }),
  invoice('AP-000008', { matchStatus: 'NOT_RUN', purchaseOrder: null }),
  invoice('AP-000009', { matchStatus: 'OUTDATED' }),
];

const exception = (invoiceRef: string, code: ApExceptionSummary['code'], status = 'OPEN') =>
  ({
    id: `exc-${invoiceRef}-${code}`,
    code,
    status,
    invoice: { id: `id-${invoiceRef}`, reference: invoiceRef, status: 'DRAFT' },
    invoiceLine: 1,
  }) as ApExceptionSummary;

function setup() {
  mockFetch({
    'GET /api/v1/demo/session': { status: 200, body: demoSession() },
    'GET /api/v1/invoices?size=100': { status: 200, body: page(INVOICES) },
    'GET /api/v1/exceptions?size=100': {
      status: 200,
      body: page([
        exception('AP-000002', 'QUANTITY_EXCEEDS_RECEIPTS'),
        exception('AP-000003', 'UNIT_PRICE_MISMATCH'),
        exception('AP-000001', 'MISSING_GOODS_RECEIPT', 'RESOLVED'),
      ]),
    },
  });
  renderApp('/app/matching');
}

afterEach(() => {
  vi.unstubAllGlobals();
});

describe('matching overview', () => {
  it('counts the results and names the open findings per invoice', async () => {
    setup();

    const figures = await screen.findByRole('list', { name: 'Matching figures' });
    expect(
      within(figures)
        .getAllByRole('listitem')
        .map((li) => li.textContent),
    ).toEqual(['Invoices5', 'Matched1', 'With exceptions2', 'Not yet matched2']);
    const table = screen.getByRole('table', { name: 'Matching result per invoice' });
    const rows = within(table).getAllByRole('row');
    expect(rows[1]).toHaveTextContent('All rules agree');
    expect(rows[1]).not.toHaveTextContent('Nothing received yet');
    expect(rows[2]).toHaveTextContent('Billed more than received (line 1)');
    expect(rows[4]).toHaveTextContent('Not run yet');
    expect(rows[5]).toHaveTextContent('The data changed after the last run');
    expect(within(rows[2]).getByRole('link', { name: 'AP-000002' })).toHaveAttribute(
      'href',
      '/app/invoices/id-AP-000002?tab=matching',
    );
  });

  it('filters by result', async () => {
    setup();
    await screen.findByRole('table', { name: 'Matching result per invoice' });

    await userEvent.click(screen.getByRole('button', { name: 'Exceptions' }));
    expect(screen.getByRole('button', { name: 'Exceptions' })).toHaveAttribute(
      'aria-pressed',
      'true',
    );
    const table = screen.getByRole('table', { name: 'Matching result per invoice' });
    expect(within(table).getAllByRole('row')).toHaveLength(3);

    await userEvent.click(screen.getByRole('button', { name: 'Not yet matched' }));
    expect(
      within(screen.getByRole('table', { name: 'Matching result per invoice' }))
        .getAllByRole('link')
        .map((l) => l.textContent),
    ).toEqual(['AP-000008', 'AP-000009']);
  });

  it('is reachable from the main navigation and names itself', async () => {
    setup();
    expect(
      await screen.findByRole('heading', { name: 'Three-way matching', level: 1 }),
    ).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Matching' })).toHaveAttribute('aria-current', 'page');
  });
});
