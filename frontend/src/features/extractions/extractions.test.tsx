import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { mockFetch, requestHeaders } from '../../test/fetchMock';
import { purchaseOrder, summaryOf } from '../../test/purchaseOrderFixtures';
import { renderApp } from '../../test/renderApp';
import { APPROVER, demoSession } from '../../test/sessionFixtures';
import { page, supplier } from '../../test/supplierFixtures';
import type { ConfidenceLevel, ExtractedField, Extraction } from '../../types/extraction';
import { findOrder, findSupplier, toFormValues } from './extractionPrefill';
import { answerConfirm } from '../../test/confirm';

type Routes = Record<string, { status: number; body?: unknown; contentType?: string } | Error>;

const HARBOR = supplier();
const PO = purchaseOrder({ poNumber: 'PO-000001', status: 'RECEIVED' });
const SESSION = { 'GET /api/v1/demo/session': { status: 200, body: demoSession() } };
const ok = (body: unknown) => ({ status: 200, body });
const problem = (status: number, body: Record<string, unknown>) => ({
  status,
  contentType: 'application/problem+json',
  body: { status, ...body },
});

const field = (
  path: string,
  value: string | null,
  confidenceLevel: ConfidenceLevel = 'HIGH',
): ExtractedField => ({
  path,
  value,
  confidence: value === null ? null : 0.95,
  confidenceLevel,
  reviewState: 'UNREVIEWED',
  correctedValue: null,
});

const FIELDS = [
  field('supplierName', 'HARBOR LANE office supplies ltd.'),
  field('purchaseOrderNumber', 'PO-000001'),
  field('invoiceNumber', 'HL-9001', 'MEDIUM'),
  field('invoiceDate', '2026-01-20'),
  field('dueDate', null, 'UNKNOWN'),
  field('currency', 'GBP'),
  field('subtotalAmount', '125.00'),
  field('taxAmount', '25.00'),
  field('totalAmount', '150.00'),
  field('lines[0].description', 'A4 copy paper, 500 sheets'),
  field('lines[0].quantity', '16', 'LOW'),
  field('lines[0].unitPrice', '12.50'),
];

function reading(overrides: Partial<Extraction> = {}): Extraction {
  return {
    id: 'ext-1',
    filename: 'paper.pdf',
    mediaType: 'application/pdf',
    sizeBytes: 1400,
    provider: 'demo',
    model: 'fixed-samples-v1',
    simulated: true,
    status: 'SUCCEEDED',
    reviewStatus: 'NOT_REVIEWED',
    errorCode: null,
    errorMessage: null,
    requestedBy: 'Jordan Lee',
    reviewedBy: null,
    createdAt: '2026-01-21T10:00:00Z',
    reviewedAt: null,
    documentAvailable: true,
    invoice: null,
    fields: FIELDS,
    ...overrides,
  };
}

const FAILED = reading({
  status: 'FAILED',
  errorCode: 'NOT_A_SAMPLE',
  errorMessage: 'The demo reader only knows the sample documents. Enter this invoice manually.',
  documentAvailable: false,
  fields: [],
});

const OPTIONS = {
  available: true,
  simulated: true,
  remaining: 10,
  samples: [{ id: 'paper', title: 'Copy paper', description: 'Every field is readable.' }],
};

const LIST: Routes = {
  ...SESSION,
  'GET /api/v1/extractions/options': ok(OPTIONS),
  'GET /api/v1/extractions': ok(page([])),
};

const DETAIL: Routes = {
  ...SESSION,
  'GET /api/v1/extractions/ext-1': ok(reading()),
  'GET /api/v1/suppliers?status=ACTIVE&size=100&sort=name': ok(page([HARBOR])),
  'GET /api/v1/purchase-orders': ok(page([])),
  [`GET /api/v1/purchase-orders?supplierId=${HARBOR.id}`]: ok(page([summaryOf(PO)])),
  [`GET /api/v1/purchase-orders/${PO.id}`]: ok(PO),
};

const posts = (fetchMock: ReturnType<typeof mockFetch>) =>
  fetchMock.mock.calls.filter(([, init]) => init?.method === 'POST');

afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe('reading a document', () => {
  it('labels the demo reader as not AI and reads a sample with the CSRF token', async () => {
    const fetchMock = mockFetch({
      ...LIST,
      ...DETAIL,
      'POST /api/v1/extractions/samples/paper': { status: 201, body: reading() },
    });
    const { router } = renderApp('/app/extractions');

    expect(await screen.findByText('Demo reader, not AI.')).toBeInTheDocument();
    expect(screen.getByText('10 readings left in this demo.')).toBeInTheDocument();
    const steps = screen.getByRole('list', { name: 'Reading steps' });
    expect(within(steps).getAllByRole('listitem')[0]).toHaveAttribute('aria-current', 'step');
    await userEvent.click(screen.getByRole('button', { name: 'Read sample: Copy paper' }));

    await waitFor(() => expect(router.state.location.pathname).toBe('/app/extractions/ext-1'));
    const call = fetchMock.mock.calls.findIndex(([, init]) => init?.method === 'POST');
    expect(requestHeaders(fetchMock, call)['X-CSRF-Token']).toBe('csrf-clerk');
  });

  it('uploads a file and shows why it was not read, with the way to manual entry', async () => {
    const fetchMock = mockFetch({
      ...LIST,
      'POST /api/v1/extractions': { status: 201, body: FAILED },
    });
    renderApp('/app/extractions');

    const input = await screen.findByLabelText('Upload a document');
    await userEvent.click(screen.getByRole('button', { name: 'Upload and read' }));
    expect(screen.getByRole('alert')).toHaveTextContent('Choose a file to upload.');
    expect(posts(fetchMock)).toHaveLength(0);

    await userEvent.upload(input, new File(['%PDF-'], 'own.pdf', { type: 'application/pdf' }));
    await userEvent.click(screen.getByRole('button', { name: 'Upload and read' }));

    expect(await screen.findByText('The document was not read.')).toBeInTheDocument();
    expect(screen.getByText(/only knows the sample documents/)).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Enter the invoice manually' })).toHaveAttribute(
      'href',
      '/app/invoices/new',
    );
    expect(posts(fetchMock)[0][1]?.body).toBeInstanceOf(FormData);
  });

  it.each([
    [429, 'AI_QUOTA_EXCEEDED', 'The demo’s readings for today are used up.'],
    [503, 'AI_BUSY', 'Too many documents are being read right now.'],
    [415, 'UNSUPPORTED_FILE_TYPE', 'Only PDF, PNG or JPEG files are accepted.'],
  ])('explains a refused attempt (%i %s)', async (status, code, detail) => {
    mockFetch({
      ...LIST,
      'POST /api/v1/extractions/samples/paper': problem(status, { code, detail }),
    });
    renderApp('/app/extractions');

    await userEvent.click(await screen.findByRole('button', { name: 'Read sample: Copy paper' }));
    expect(await screen.findByRole('alert')).toHaveTextContent(detail);
  });

  it('stops at the quota and offers manual entry', async () => {
    mockFetch({
      ...LIST,
      'GET /api/v1/extractions/options': ok({ ...OPTIONS, remaining: 0 }),
    });
    renderApp('/app/extractions');

    expect(await screen.findByText(/has used all its readings/)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Read sample: Copy paper' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Upload and read' })).toBeDisabled();
    expect(screen.getByRole('link', { name: 'Enter the invoice manually' })).toBeInTheDocument();
  });

  it('falls back to manual entry when reading is off, and does not call a real reader a demo', async () => {
    const routes: Routes = {
      ...LIST,
      'GET /api/v1/extractions/options': ok({ ...OPTIONS, available: false, samples: [] }),
    };
    mockFetch(routes);
    const first = renderApp('/app/extractions');
    expect(await screen.findByText(/not available right now/)).toBeInTheDocument();
    expect(screen.queryByLabelText('Upload a document')).not.toBeInTheDocument();
    first.unmount();

    routes['GET /api/v1/extractions/options'] = ok({ ...OPTIONS, simulated: false, samples: [] });
    renderApp('/app/extractions');
    expect(await screen.findByLabelText('Upload a document')).toBeInTheDocument();
    expect(screen.queryByText(/not AI/)).not.toBeInTheDocument();
  });

  it('lists readings with their state and is read-only for the approver', async () => {
    mockFetch({
      'GET /api/v1/demo/session': ok(demoSession(APPROVER)),
      'GET /api/v1/extractions': ok(
        page([
          reading(),
          reading({
            id: 'ext-2',
            filename: 'done.pdf',
            reviewStatus: 'CONFIRMED',
            invoice: { id: 'inv-6', reference: 'AP-000006' },
          }),
          { ...FAILED, id: 'ext-3', filename: 'own.pdf' },
        ]),
      ),
    });
    renderApp('/app/extractions');

    const items = within(await screen.findByRole('list', { name: 'Readings' })).getAllByRole(
      'listitem',
    );
    expect(items[0]).toHaveTextContent('Waiting for review');
    expect(items[1]).toHaveTextContent('Confirmed');
    expect(items[1]).toHaveTextContent('AP-000006');
    expect(items[2]).toHaveTextContent('Not read');
    expect(screen.getByText(/Read-only for your identity/)).toBeInTheDocument();
    expect(screen.queryByLabelText('Upload a document')).not.toBeInTheDocument();
  });
});

describe('reviewing a reading', () => {
  it('fills the form next to the document, linking only exact matches', async () => {
    mockFetch(DETAIL);
    renderApp('/app/extractions/ext-1');

    expect(await screen.findByLabelText('Supplier')).toHaveValue(HARBOR.id);
    const steps = within(screen.getByRole('list', { name: 'Reading steps' })).getAllByRole(
      'listitem',
    );
    expect(steps.map((s) => s.textContent)).toEqual([
      'Choose a document (done)',
      'Read it (done)',
      '3Check the fields',
      '4Confirm as a draft',
    ]);
    expect(steps[2]).toHaveAttribute('aria-current', 'step');
    expect(screen.getByRole('navigation', { name: 'Breadcrumb' })).toHaveTextContent(
      'Document readings',
    );
    expect(screen.getByLabelText('Purchase order (optional)')).toHaveValue(PO.id);
    expect(screen.getByLabelText('PO line')).toHaveValue(PO.lines[0].id);
    expect(screen.getByLabelText('Supplier invoice number')).toHaveValue('HL-9001');
    expect(screen.getByLabelText('Quantity')).toHaveValue('16');
    expect(screen.getByLabelText('Due date (optional)')).toHaveValue('');
    expect(screen.getByLabelText('Quantity')).toHaveAccessibleDescription(
      'Read: 16 · Low confidence',
    );
    expect(screen.getByLabelText('Due date (optional)')).toHaveAccessibleDescription(
      'Not found in the document.',
    );
    expect(screen.getByTitle('Preview of paper.pdf')).toHaveAttribute(
      'src',
      '/api/v1/extractions/ext-1/preview#navpanes=0&view=FitH',
    );
    expect(screen.getByText(/you are responsible for the values you confirm/)).toHaveTextContent(
      'Example suggestions',
    );
  });

  it('keeps Confirm disabled until every unsure value is ticked, then sends what the human entered', async () => {
    const confirmed = reading({
      reviewStatus: 'CONFIRMED',
      invoice: { id: 'inv-6', reference: 'AP-000006' },
    });
    const fetchMock = mockFetch({
      ...DETAIL,
      'POST /api/v1/extractions/ext-1/confirm': ok(confirmed),
    });
    const { router } = renderApp('/app/extractions/ext-1');

    const confirm = await screen.findByRole('button', { name: 'Confirm as draft' });
    expect(confirm).toBeDisabled();
    const checks = within(
      screen.getByRole('group', { name: 'Check these against the document' }),
    ).getAllByRole('checkbox');
    expect(checks).toHaveLength(2); // due date (unknown) and quantity (low), not the medium one

    await userEvent.click(checks[0]);
    expect(screen.getByText('1 of 2 still to check before you can confirm.')).toBeInTheDocument();
    expect(confirm).toBeDisabled();
    await userEvent.click(checks[1]);
    expect(confirm).toBeEnabled();
    await userEvent.click(checks[1]); // unticking takes it back
    expect(confirm).toBeDisabled();
    await userEvent.click(checks[1]);

    await userEvent.clear(screen.getByLabelText('Quantity'));
    await userEvent.type(screen.getByLabelText('Quantity'), '10');
    await userEvent.click(confirm);

    await waitFor(() => expect(router.state.location.pathname).toBe('/app/invoices/inv-6'));
    expect(JSON.parse(posts(fetchMock)[0][1]?.body as string)).toMatchObject({
      supplierId: HARBOR.id,
      purchaseOrderId: PO.id,
      invoiceNumber: 'HL-9001',
      dueDate: null,
      lines: [{ purchaseOrderItemId: PO.lines[0].id, quantity: '10', unitPrice: '12.50' }],
    });
  });

  it('validates like manual entry and shows server field errors on the form', async () => {
    const allSure = reading({
      fields: FIELDS.map((f) => ({ ...f, confidenceLevel: 'HIGH' as const })),
    });
    const fetchMock = mockFetch({
      ...DETAIL,
      'GET /api/v1/extractions/ext-1': ok(allSure),
      'POST /api/v1/extractions/ext-1/confirm': problem(422, {
        code: 'SUPPLIER_INACTIVE',
        errors: [{ field: 'supplierId', message: 'is inactive' }],
      }),
    });
    renderApp('/app/extractions/ext-1');

    const confirm = await screen.findByRole('button', { name: 'Confirm as draft' });
    expect(confirm).toBeEnabled(); // nothing unsure, nothing to tick
    await userEvent.clear(screen.getByLabelText('Total'));
    await userEvent.click(confirm);
    expect(await screen.findByText(/up to 2 decimals/)).toBeInTheDocument();
    expect(posts(fetchMock)).toHaveLength(0);

    await userEvent.type(screen.getByLabelText('Total'), '150.00');
    await userEvent.click(confirm);
    expect(await screen.findByText(/This supplier is inactive/)).toBeInTheDocument();
  });

  it('shows the current state when someone else reviewed it first', async () => {
    const routes: Routes = {
      ...DETAIL,
      'GET /api/v1/extractions/ext-1': ok(reading({ fields: [FIELDS[0], ...FIELDS.slice(5, 10)] })),
      'POST /api/v1/extractions/ext-1/discard': problem(409, { code: 'INVALID_STATE' }),
    };
    mockFetch(routes);
    renderApp('/app/extractions/ext-1');

    const discard = await screen.findByRole('button', { name: 'Discard reading' });
    routes['GET /api/v1/extractions/ext-1'] = ok(
      reading({
        reviewStatus: 'CONFIRMED',
        reviewedBy: 'Morgan Diaz',
        invoice: { id: 'inv-6', reference: 'AP-000006' },
        documentAvailable: false,
      }),
    );
    await userEvent.click(discard);
    await answerConfirm(true);

    expect(await screen.findByText(/Confirmed by Morgan Diaz/)).toBeInTheDocument();
    expect(screen.getByRole('alert')).toHaveTextContent('already reviewed');
    expect(screen.queryByRole('button', { name: 'Confirm as draft' })).not.toBeInTheDocument();
  });

  it('discards only after confirmation', async () => {
    const fetchMock = mockFetch({
      ...LIST,
      ...DETAIL,
      'POST /api/v1/extractions/ext-1/discard': ok(reading({ reviewStatus: 'DISCARDED' })),
    });
    const { router } = renderApp('/app/extractions/ext-1');

    await userEvent.click(await screen.findByRole('button', { name: 'Discard reading' }));
    await answerConfirm(false);
    expect(posts(fetchMock)).toHaveLength(0);

    await userEvent.click(screen.getByRole('button', { name: 'Discard reading' }));
    await answerConfirm(true);
    await waitFor(() => expect(router.state.location.pathname).toBe('/app/extractions'));
  });

  it('drops the notes of a line position once a line was removed', async () => {
    const twoLines = reading({
      fields: [
        ...FIELDS,
        field('lines[1].description', 'Desk organiser'),
        field('lines[1].quantity', '1'),
        field('lines[1].unitPrice', '12.50'),
      ],
    });
    mockFetch({ ...DETAIL, 'GET /api/v1/extractions/ext-1': ok(twoLines) });
    renderApp('/app/extractions/ext-1');

    expect(await screen.findByText('Read: 16 · Low confidence')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Remove line 1' }));
    expect(screen.queryByText('Read: 16 · Low confidence')).not.toBeInTheDocument();
    expect(screen.getByText('Read: HL-9001 · Medium confidence')).toBeInTheDocument();
  });

  it('shows an approver the values without a form', async () => {
    mockFetch({ ...DETAIL, 'GET /api/v1/demo/session': ok(demoSession(APPROVER)) });
    renderApp('/app/extractions/ext-1');

    const table = await screen.findByRole('table', { name: 'Values read from the document' });
    expect(table).toHaveTextContent('Line 1 quantity16Low confidence');
    expect(table).toHaveTextContent('Due datenot foundUnknown');
    expect(screen.queryByRole('button', { name: 'Confirm as draft' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Discard reading' })).not.toBeInTheDocument();
  });

  it('keeps what was read and what was corrected after confirmation', async () => {
    mockFetch({
      ...DETAIL,
      'GET /api/v1/extractions/ext-1': ok(
        reading({
          reviewStatus: 'CONFIRMED',
          reviewedBy: 'Jordan Lee',
          invoice: { id: 'inv-6', reference: 'AP-000006' },
          documentAvailable: false,
          fields: FIELDS.map((f) =>
            f.path === 'lines[0].quantity'
              ? { ...f, reviewState: 'CORRECTED' as const, correctedValue: '10' }
              : { ...f, reviewState: 'ACCEPTED' as const },
          ),
        }),
      ),
      'GET /api/v1/extractions/unknown': problem(404, { code: 'NOT_FOUND' }),
    });
    const { router } = renderApp('/app/extractions/ext-1');

    expect(await screen.findByRole('link', { name: 'AP-000006' })).toHaveAttribute(
      'href',
      '/app/invoices/inv-6',
    );
    expect(screen.getByRole('row', { name: /Line 1 quantity/ })).toHaveTextContent(
      'Corrected to “10”',
    );

    await router.navigate('/app/extractions/unknown');
    expect(await screen.findByRole('heading', { name: 'Reading not found' })).toBeInTheDocument();
  });
});

describe('linking read names to records', () => {
  it('links exact names only, never a similar one', () => {
    expect(findSupplier([HARBOR], 'harbor lane office supplies ltd. ')).toBe(HARBOR);
    expect(findSupplier([HARBOR], 'Harbor Lane')).toBeUndefined();
    expect(findSupplier([HARBOR], null)).toBeUndefined();
    expect(findOrder([summaryOf(PO)], 'po-000001')?.id).toBe(PO.id);
    expect(findOrder([summaryOf(PO)], 'PO-00001')).toBeUndefined();
    expect(findOrder([summaryOf({ ...PO, status: 'CANCELLED' })], 'PO-000001')).toBeUndefined();
  });

  it('leaves unknown values empty and always offers a line', () => {
    const empty = reading({ fields: FIELDS.slice(0, 9).map((f) => ({ ...f, value: null })) });
    expect(toFormValues(empty, undefined, undefined)).toEqual({
      supplierId: '',
      purchaseOrderId: '',
      invoiceNumber: '',
      invoiceDate: '',
      dueDate: '',
      currency: 'EUR',
      subtotalAmount: '',
      taxAmount: '',
      totalAmount: '',
      notes: '',
      lines: [{ purchaseOrderItemId: '', description: '', quantity: '', unitPrice: '' }],
    });
    expect(toFormValues(empty, HARBOR, undefined).currency).toBe('GBP');
  });
});
