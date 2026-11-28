import { useId, useRef, useState, type FormEvent } from 'react';

import { DocumentPreview } from '../../components/DocumentPreview';
import type { Invoice, InvoiceDocument } from '../../types/invoice';
import { documentContentUrl, documentPreviewUrl } from './invoiceApi';
import { useRemoveInvoiceDocument, useUploadInvoiceDocument } from './invoiceQueries';
import { ACCEPT, fileProblem, MAX_DOCUMENTS, uploadErrorMessage } from './uploadRules';
import { useConfirm } from '../../components/ui';

const TYPE_LABELS: Record<InvoiceDocument['mediaType'], string> = {
  'application/pdf': 'PDF',
  'image/png': 'PNG',
  'image/jpeg': 'JPEG',
};

function formatSize(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${Math.round(bytes / 1024)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

interface InvoiceDocumentsProps {
  invoice: Invoice;
  canManage: boolean;
}

/**
 * Documents of an invoice (BR-06): list, preview, download for everyone; upload and remove for clerks on drafts.
 * Files are served only by the scoped API (download = attachment, preview = sandboxed inline). Client checks are
 * hints for quick feedback; the server decides the type by content and enforces every limit.
 */
export function InvoiceDocuments({ invoice, canManage }: InvoiceDocumentsProps) {
  const upload = useUploadInvoiceDocument(invoice.id);
  const remove = useRemoveInvoiceDocument(invoice.id);
  const confirm = useConfirm();
  const [file, setFile] = useState<File>();
  const [error, setError] = useState<string>();
  const [notice, setNotice] = useState<string>();
  const [previewId, setPreviewId] = useState<string>();
  const inputRef = useRef<HTMLInputElement>(null);
  const inputId = useId();

  const editable = canManage && invoice.status === 'DRAFT';
  const full = invoice.documents.length >= MAX_DOCUMENTS;
  const previewed = invoice.documents.find((d) => d.id === previewId);

  const onUpload = async (event: FormEvent) => {
    event.preventDefault();
    setError(undefined);
    setNotice(undefined);
    const problem = fileProblem(file);
    if (problem || !file) {
      setError(problem);
      return;
    }
    try {
      const document = await upload.mutateAsync(file);
      setNotice(`“${document.filename}” attached.`);
      setFile(undefined);
      if (inputRef.current) inputRef.current.value = '';
    } catch (e) {
      setError(uploadErrorMessage(e));
    }
  };

  const onRemove = async (document: InvoiceDocument) => {
    const ok = await confirm({
      title: `Remove “${document.filename}”?`,
      message: `The document is deleted from ${invoice.reference}.`,
      confirmLabel: 'Remove document',
      tone: 'danger',
    });
    if (!ok) return;
    setError(undefined);
    setNotice(undefined);
    try {
      await remove.mutateAsync(document.id);
      if (previewId === document.id) setPreviewId(undefined);
      setNotice(`“${document.filename}” removed.`);
    } catch (e) {
      setError(uploadErrorMessage(e));
    }
  };

  return (
    <section aria-labelledby="invoice-documents" className="space-y-3">
      <div className="flex flex-wrap items-baseline justify-between gap-2">
        <h2 id="invoice-documents" className="font-semibold text-slate-900">
          Documents
        </h2>
        <p className="text-xs text-slate-500">
          {invoice.documents.length} of {MAX_DOCUMENTS} · PDF, PNG or JPEG up to 5 MB
        </p>
      </div>

      {error && (
        <p role="alert" className="rounded-lg bg-rose-50 px-4 py-2 text-sm text-rose-800">
          {error}
        </p>
      )}
      {notice && (
        <p role="status" className="rounded-lg bg-emerald-50 px-4 py-2 text-sm text-emerald-800">
          {notice}
        </p>
      )}

      {invoice.documents.length === 0 ? (
        <p className="text-sm text-slate-600">No documents attached.</p>
      ) : (
        <ul className="divide-y divide-slate-100 rounded-2xl border border-slate-200 bg-white shadow-sm">
          {invoice.documents.map((document) => (
            <li
              key={document.id}
              className="flex flex-wrap items-center justify-between gap-3 px-4 py-3 text-sm"
            >
              <div className="min-w-0">
                <p className="truncate font-medium text-slate-900" title={document.filename}>
                  {document.filename}
                </p>
                <p className="text-xs text-slate-500">
                  {TYPE_LABELS[document.mediaType]} · {formatSize(document.sizeBytes)} · uploaded{' '}
                  {new Date(document.uploadedAt).toLocaleString()}
                </p>
              </div>
              <div className="flex flex-wrap gap-2">
                <button
                  type="button"
                  onClick={() => setPreviewId(previewId === document.id ? undefined : document.id)}
                  aria-pressed={previewId === document.id}
                  className="rounded-lg border border-slate-300 px-3 py-1 font-medium text-slate-800 hover:bg-slate-50"
                >
                  {previewId === document.id ? 'Hide preview' : 'Preview'}
                </button>
                <a
                  href={documentContentUrl(invoice.id, document.id)}
                  className="rounded-lg border border-slate-300 px-3 py-1 font-medium text-slate-800 hover:bg-slate-50"
                >
                  Download
                </a>
                {editable && (
                  <button
                    type="button"
                    onClick={() => void onRemove(document)}
                    disabled={remove.isPending}
                    className="rounded-lg border border-rose-300 px-3 py-1 font-medium text-rose-800 hover:bg-rose-50 disabled:opacity-60"
                  >
                    Remove
                  </button>
                )}
              </div>
            </li>
          ))}
        </ul>
      )}

      {previewed && (
        <DocumentPreview
          filename={previewed.filename}
          mediaType={previewed.mediaType}
          url={documentPreviewUrl(invoice.id, previewed.id)}
        />
      )}

      {editable && !full && (
        <form
          onSubmit={(event) => void onUpload(event)}
          className="flex flex-wrap items-end gap-3 rounded-xl border border-dashed border-slate-300 p-4"
        >
          <div className="min-w-60 flex-1">
            <label htmlFor={inputId} className="block text-sm font-medium text-slate-800">
              Attach a document
            </label>
            <input
              ref={inputRef}
              id={inputId}
              type="file"
              accept={ACCEPT}
              onChange={(event) => {
                setFile(event.target.files?.[0]);
                setError(undefined);
              }}
              className="mt-1 block w-full text-sm file:mr-3 file:rounded-lg file:border-0 file:bg-slate-100 file:px-3 file:py-2 file:text-sm file:font-medium"
            />
            <p className="mt-1 text-xs text-slate-500">
              Synthetic demo files only — never upload a real invoice or personal data.
            </p>
          </div>
          <button
            type="submit"
            disabled={upload.isPending}
            className="rounded-lg bg-brand-700 px-4 py-2 text-sm font-medium text-white hover:bg-brand-800 disabled:opacity-60"
          >
            {upload.isPending ? 'Uploading…' : 'Upload'}
          </button>
        </form>
      )}
      {editable && full && (
        <p className="text-xs text-slate-500">
          The limit of {MAX_DOCUMENTS} documents is reached; remove one to attach another.
        </p>
      )}
    </section>
  );
}
