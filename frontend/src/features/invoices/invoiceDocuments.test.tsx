import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { mockFetch, requestHeaders } from '../../test/fetchMock';
import { renderApp } from '../../test/renderApp';
import { APPROVER, demoSession } from '../../test/sessionFixtures';
import { page, supplier } from '../../test/supplierFixtures';
import type { Invoice, InvoiceDocument } from '../../types/invoice';
import { answerConfirm } from '../../test/confirm';

const HARBOR = supplier();
const SESSION = { 'GET /api/v1/demo/session': { status: 200, body: demoSession() } };

const PDF_DOC: InvoiceDocument = {
  id: 'doc-pdf',
  filename: 'HL-4411.pdf',
  mediaType: 'application/pdf',
  sizeBytes: 48_213,
  uploadedAt: '2026-01-12T10:00:00Z',
};
const PNG_DOC: InvoiceDocument = {
  id: 'doc-png',
  filename: 'delivery-note.png',
  mediaType: 'image/png',
  sizeBytes: 1_572_864,
  uploadedAt: '2026-01-12T10:05:00Z',
};

function invoice(overrides: Partial<Invoice> = {}): Invoice {
  return {
    id: 'inv-1',
    reference: 'AP-000004',
    supplier: {
      id: HARBOR.id,
      supplierCode: HARBOR.supplierCode,
      name: HARBOR.name,
      status: 'ACTIVE',
    },
    purchaseOrder: null,
    invoiceNumber: 'HL-4411',
    invoiceDate: '2026-01-12',
    dueDate: null,
    currency: 'GBP',
    subtotalAmount: '10.00',
    taxAmount: '0.00',
    totalAmount: '10.00',
    linesTotal: '10.00',
    status: 'DRAFT',
    matchStatus: 'NOT_RUN',
    source: 'MANUAL',
    revision: 1,
    notes: null,
    lines: [
      {
        id: 'l1',
        lineNumber: 1,
        purchaseOrderLine: null,
        description: 'Paper',
        quantity: '1.000',
        unitPrice: '10.0000',
        lineAmount: '10.00',
      },
    ],
    possibleDuplicates: [],
    documents: [PDF_DOC, PNG_DOC],
    version: 0,
    paymentReadyAt: null,
    createdAt: '2026-01-12T09:00:00Z',
    updatedAt: '2026-01-12T09:00:00Z',
    ...overrides,
  };
}

const routes = (inv: Invoice) => ({
  [`GET /api/v1/invoices/${inv.id}`]: { status: 200, body: inv },
  [`GET /api/v1/invoices/${inv.id}/matching-results?size=50`]: { status: 200, body: page([]) },
  [`GET /api/v1/exceptions?status=ALL&invoiceId=${inv.id}&size=50`]: {
    status: 200,
    body: page([]),
  },
  [`GET /api/v1/invoices/${inv.id}/history`]: { status: 200, body: [] },
});

const problem = (status: number, body: Record<string, unknown>) => ({
  status,
  contentType: 'application/problem+json',
  body: { status, ...body },
});

afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe('invoice documents', () => {
  it('lists documents and previews PDFs in a frame and images inline, from the scoped URLs', async () => {
    mockFetch({ ...SESSION, ...routes(invoice()) });
    renderApp('/app/invoices/inv-1?tab=documents');

    const section = await screen.findByRole('region', { name: 'Documents' });
    expect(within(section).getByText('2 of 3 · PDF, PNG or JPEG up to 5 MB')).toBeInTheDocument();
    expect(within(section).getByText(/PDF · 47 KB/)).toBeInTheDocument();
    expect(within(section).getByText(/PNG · 1.5 MB/)).toBeInTheDocument();
    expect(within(section).getAllByRole('link', { name: 'Download' })[0]).toHaveAttribute(
      'href',
      '/api/v1/invoices/inv-1/documents/doc-pdf/content',
    );

    await userEvent.click(within(section).getAllByRole('button', { name: 'Preview' })[0]);
    expect(within(section).getByTitle('Preview of HL-4411.pdf')).toHaveAttribute(
      'src',
      '/api/v1/invoices/inv-1/documents/doc-pdf/preview#navpanes=0&view=FitH',
    );

    await userEvent.click(within(section).getAllByRole('button', { name: 'Preview' })[0]);
    expect(
      within(section).getByRole('img', { name: 'Preview of delivery-note.png' }),
    ).toHaveAttribute('src', '/api/v1/invoices/inv-1/documents/doc-png/preview');
    expect(within(section).queryByTitle('Preview of HL-4411.pdf')).not.toBeInTheDocument();
  });

  it('uploads the chosen file as multipart form data with the CSRF token', async () => {
    const withOne = invoice({ documents: [PDF_DOC] });
    const uploaded: InvoiceDocument = { ...PNG_DOC, id: 'doc-new', filename: 'scan.png' };
    const fetchMock = mockFetch({
      ...SESSION,
      ...routes(withOne),
      'POST /api/v1/invoices/inv-1/documents': { status: 201, body: uploaded },
    });
    renderApp('/app/invoices/inv-1?tab=documents');

    const file = new File([new Uint8Array([0x89, 0x50, 0x4e, 0x47])], 'scan.png', {
      type: 'image/png',
    });
    await userEvent.upload(await screen.findByLabelText('Attach a document'), file);
    await userEvent.click(screen.getByRole('button', { name: 'Upload' }));

    expect(await screen.findByText('“scan.png” attached.')).toBeInTheDocument();
    const post = fetchMock.mock.calls.findIndex(([, init]) => init?.method === 'POST');
    const body = fetchMock.mock.calls[post][1]?.body;
    expect(body).toBeInstanceOf(FormData);
    expect((body as FormData).get('file')).toBe(file);
    expect(requestHeaders(fetchMock, post)['X-CSRF-Token']).toBe('csrf-clerk');
    expect(requestHeaders(fetchMock, post)['Content-Type']).toBeUndefined();
    // The detail (document list) is fetched again after the upload.
    await waitFor(() =>
      expect(
        fetchMock.mock.calls.filter(
          ([url, init]) => url === '/api/v1/invoices/inv-1' && init?.method === 'GET',
        ),
      ).toHaveLength(2),
    );
  });

  it('checks size on the client and shows the server verdict on the file type', async () => {
    const fetchMock = mockFetch({
      ...SESSION,
      ...routes(invoice({ documents: [] })),
      'POST /api/v1/invoices/inv-1/documents': problem(415, { code: 'UNSUPPORTED_FILE_TYPE' }),
    });
    renderApp('/app/invoices/inv-1?tab=documents');
    const input = await screen.findByLabelText('Attach a document');

    const big = new File([new Uint8Array(5 * 1024 * 1024 + 1)], 'big.pdf', {
      type: 'application/pdf',
    });
    await userEvent.upload(input, big);
    await userEvent.click(screen.getByRole('button', { name: 'Upload' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('The file is larger than 5 MB.');
    expect(fetchMock.mock.calls.some(([, init]) => init?.method === 'POST')).toBe(false);

    const fake = new File(['<html>not a pdf</html>'], 'fake.pdf', { type: 'application/pdf' });
    await userEvent.upload(input, fake);
    await userEvent.click(screen.getByRole('button', { name: 'Upload' }));
    expect(await screen.findByRole('alert')).toHaveTextContent(
      'Only PDF, PNG or JPEG files are accepted. The server checks the file content, not its name.',
    );
  });

  it('removes a document after confirmation', async () => {
    const fetchMock = mockFetch({
      ...SESSION,
      ...routes(invoice()),
      'DELETE /api/v1/invoices/inv-1/documents/doc-pdf': { status: 204 },
    });
    renderApp('/app/invoices/inv-1?tab=documents');

    const section = await screen.findByRole('region', { name: 'Documents' });
    await userEvent.click(within(section).getAllByRole('button', { name: 'Remove' })[0]);
    await answerConfirm(true);

    expect(await screen.findByText('“HL-4411.pdf” removed.')).toBeInTheDocument();
    expect(
      fetchMock.mock.calls.some(
        ([url, init]) =>
          init?.method === 'DELETE' && url === '/api/v1/invoices/inv-1/documents/doc-pdf',
      ),
    ).toBe(true);
  });

  it('hides the upload once three documents are attached', async () => {
    mockFetch({
      ...SESSION,
      ...routes(
        invoice({ documents: [PDF_DOC, PNG_DOC, { ...PDF_DOC, id: 'doc-3', filename: '3.pdf' }] }),
      ),
    });
    renderApp('/app/invoices/inv-1?tab=documents');

    expect(await screen.findByText(/limit of 3 documents is reached/)).toBeInTheDocument();
    expect(screen.queryByLabelText('Attach a document')).not.toBeInTheDocument();
  });

  it('lets the approver and submitted invoices only view and download', async () => {
    mockFetch({
      'GET /api/v1/demo/session': { status: 200, body: demoSession(APPROVER) },
      ...routes(invoice()),
    });
    renderApp('/app/invoices/inv-1?tab=documents');

    const section = await screen.findByRole('region', { name: 'Documents' });
    expect(within(section).getAllByRole('link', { name: 'Download' })).toHaveLength(2);
    expect(within(section).queryByRole('button', { name: 'Remove' })).not.toBeInTheDocument();
    expect(within(section).queryByLabelText('Attach a document')).not.toBeInTheDocument();
  });

  it('offers no changes on a submitted invoice even to the clerk', async () => {
    mockFetch({ ...SESSION, ...routes(invoice({ status: 'PENDING_APPROVAL' })) });
    renderApp('/app/invoices/inv-1?tab=documents');

    const section = await screen.findByRole('region', { name: 'Documents' });
    expect(within(section).queryByRole('button', { name: 'Remove' })).not.toBeInTheDocument();
    expect(within(section).queryByLabelText('Attach a document')).not.toBeInTheDocument();
  });
});
