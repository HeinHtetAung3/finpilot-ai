import { Upload } from 'lucide-react';
import { useId, useState, type FormEvent } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router';

import { EmptyState, ErrorBlock, LoadingBlock, ReadOnlyNotice } from '../../components/Feedback';
import { StatusBadge, type StatusTone } from '../../components/StatusBadge';
import { ApiError } from '../../lib/apiClient';
import { problemCode } from '../../lib/problems';
import type { Extraction, ExtractionOptions } from '../../types/extraction';
import { ACCEPT, fileProblem, uploadErrorMessage } from '../invoices/uploadRules';
import { useHasRole } from '../session/roles';
import {
  useExtractionOptions,
  useExtractions,
  useStartExtraction,
  type ReadingInput,
} from './extractionQueries';

/** Quota and availability errors carry a useful message of their own; the rest are upload errors. */
function readingErrorMessage(error: unknown): string {
  const code = problemCode(error);
  if (
    error instanceof ApiError &&
    (code === 'AI_QUOTA_EXCEEDED' || code === 'AI_UNAVAILABLE' || code === 'AI_BUSY')
  ) {
    return error.message;
  }
  return uploadErrorMessage(error);
}

function readingStatus(e: Extraction): { label: string; tone: StatusTone } {
  if (e.reviewStatus === 'CONFIRMED') return { label: 'Confirmed', tone: 'up' };
  if (e.reviewStatus === 'DISCARDED') return { label: 'Discarded', tone: 'neutral' };
  if (e.status === 'PENDING') return { label: 'Being read', tone: 'pending' };
  if (e.status === 'SUCCEEDED') return { label: 'Waiting for review', tone: 'info' };
  return { label: 'Not read', tone: 'down' };
}

/**
 * `/app/extractions`: upload an invoice (or pick a bundled sample) to have it read, and the readings so far. A reading
 * is only a suggestion; nothing becomes an invoice before a person reviews and confirms it (BR-13).
 */
export function ExtractionsPage() {
  const [params, setParams] = useSearchParams();
  const page = Math.max(0, Number(params.get('page') ?? 0) || 0);
  const options = useExtractionOptions();
  const extractions = useExtractions(page);
  const canManage = useHasRole('AP_CLERK');
  const data = extractions.data;
  const goTo = (next: number) => setParams(next > 0 ? { page: String(next) } : {});

  return (
    <div className="max-w-5xl space-y-6">
      <Link to="/app/invoices" className="text-sm font-medium text-brand-700 hover:underline">
        ← Invoices
      </Link>
      <div>
        <h1 className="text-2xl font-bold tracking-tight text-slate-900">
          Read an invoice document
        </h1>
        <p className="mt-1 text-sm text-slate-600">
          Upload an invoice, check what was read against the document, and confirm it as a draft.
          Nothing becomes an invoice before you confirm it.
        </p>
      </div>

      {!canManage ? (
        <ReadOnlyNotice>
          Switch to the AP Clerk or Finance Manager identity to read documents.
        </ReadOnlyNotice>
      ) : options.isPending ? (
        <LoadingBlock label="Loading…" />
      ) : options.isError ? (
        <ErrorBlock error={options.error} onRetry={() => void options.refetch()} />
      ) : (
        <StartReading options={options.data} />
      )}

      <section aria-labelledby="readings" className="space-y-3">
        <h2 id="readings" className="font-semibold text-slate-900">
          Readings
        </h2>
        {extractions.isPending ? (
          <LoadingBlock label="Loading readings…" />
        ) : extractions.isError ? (
          <ErrorBlock error={extractions.error} onRetry={() => void extractions.refetch()} />
        ) : data && data.items.length === 0 ? (
          <EmptyState title="No documents read yet." />
        ) : (
          data && (
            <>
              <ul
                aria-label="Readings"
                className="divide-y divide-slate-100 rounded-2xl border border-slate-200 bg-white shadow-sm"
              >
                {data.items.map((e) => {
                  const status = readingStatus(e);
                  return (
                    <li
                      key={e.id}
                      className="flex flex-wrap items-center justify-between gap-3 px-4 py-3 text-sm"
                    >
                      <div className="min-w-0">
                        <Link
                          to={`/app/extractions/${e.id}`}
                          className="font-medium break-words text-brand-800 hover:underline"
                        >
                          {e.filename}
                        </Link>
                        <p className="text-xs text-slate-500">
                          {e.requestedBy} · {new Date(e.createdAt).toLocaleString()}
                          {e.invoice && ` · ${e.invoice.reference}`}
                          {e.simulated && ' · demo reader'}
                        </p>
                      </div>
                      <StatusBadge tone={status.tone} label={status.label} />
                    </li>
                  );
                })}
              </ul>
              {data.page.totalPages > 1 && (
                <nav aria-label="Pagination" className="flex justify-end gap-2 text-sm">
                  <button
                    type="button"
                    disabled={page === 0}
                    onClick={() => goTo(page - 1)}
                    className="rounded-lg border border-slate-300 px-3 py-1 disabled:opacity-40"
                  >
                    Previous
                  </button>
                  <button
                    type="button"
                    disabled={page + 1 >= data.page.totalPages}
                    onClick={() => goTo(page + 1)}
                    className="rounded-lg border border-slate-300 px-3 py-1 disabled:opacity-40"
                  >
                    Next
                  </button>
                </nav>
              )}
            </>
          )
        )}
      </section>
    </div>
  );
}

function StartReading({ options }: { options: ExtractionOptions }) {
  const navigate = useNavigate();
  const start = useStartExtraction();
  const [file, setFile] = useState<File>();
  const [error, setError] = useState<string>();
  const inputId = useId();
  const exhausted = options.remaining === 0;

  const read = async (input: ReadingInput) => {
    setError(undefined);
    try {
      const extraction = await start.mutateAsync(input);
      navigate(`/app/extractions/${extraction.id}`);
    } catch (e) {
      setError(readingErrorMessage(e));
    }
  };

  const onUpload = (event: FormEvent) => {
    event.preventDefault();
    const problem = fileProblem(file);
    if (problem) setError(problem);
    else if (file) void read({ file });
  };

  const manual = (
    <Link to="/app/invoices/new" className="font-medium text-brand-700 hover:underline">
      Enter the invoice manually
    </Link>
  );

  if (!options.available) {
    return <EmptyState title="Document reading is not available right now.">{manual}</EmptyState>;
  }

  return (
    <section aria-label="Read a document" className="space-y-4">
      {options.simulated && (
        <p
          role="note"
          className="rounded-lg border border-amber-200 bg-amber-50 p-3 text-sm text-amber-900"
        >
          <span className="font-medium">Demo reader, not AI.</span> It returns fixed results for the
          sample documents below and cannot read other files.
        </p>
      )}
      {error && (
        <p role="alert" className="rounded-lg bg-rose-50 px-4 py-2 text-sm text-rose-800">
          {error}
        </p>
      )}
      {exhausted && (
        <p className="rounded-lg bg-slate-100 px-4 py-2 text-sm text-slate-700">
          This demo has used all its readings. {manual}.
        </p>
      )}

      {options.samples.length > 0 && (
        <ul aria-label="Sample documents" className="grid gap-3 sm:grid-cols-2">
          {options.samples.map((sample) => (
            <li
              key={sample.id}
              className="flex flex-col gap-2 rounded-2xl border border-slate-200 bg-white shadow-sm p-4 text-sm"
            >
              <p className="font-medium text-slate-900">{sample.title}</p>
              <p className="flex-1 text-slate-600">{sample.description}</p>
              <button
                type="button"
                onClick={() => void read({ sampleId: sample.id })}
                disabled={start.isPending || exhausted}
                aria-label={`Read sample: ${sample.title}`}
                className="self-start rounded-lg bg-brand-700 px-4 py-2 font-medium text-white hover:bg-brand-800 disabled:opacity-60"
              >
                Read this sample
              </button>
            </li>
          ))}
        </ul>
      )}

      <form onSubmit={onUpload} className="space-y-3">
        <div
          onDragOver={(event) => event.preventDefault()}
          onDrop={(event) => {
            event.preventDefault();
            setFile(event.dataTransfer.files?.[0]);
            setError(undefined);
          }}
          className="flex flex-col items-center rounded-2xl border-2 border-dashed border-brand-200 bg-brand-50/40 px-6 py-8 text-center focus-within:border-brand-500"
        >
          <span
            aria-hidden="true"
            className="flex h-12 w-12 items-center justify-center rounded-2xl bg-brand-100 text-brand-700"
          >
            <Upload className="h-6 w-6" />
          </span>
          <label htmlFor={inputId} className="mt-3 font-semibold text-slate-900">
            Upload a document
          </label>
          <p className="text-sm text-slate-600">Drop a file here or choose one.</p>
          <input
            id={inputId}
            type="file"
            accept={ACCEPT}
            onChange={(event) => {
              setFile(event.target.files?.[0]);
              setError(undefined);
            }}
            className="mt-3 block max-w-full text-sm file:mr-3 file:rounded-lg file:border-0 file:bg-white file:px-3 file:py-2 file:text-sm file:font-medium file:shadow-sm"
          />
          {file && <p className="mt-2 text-sm text-slate-700">Selected: {file.name}</p>}
          <p className="mt-2 text-xs text-slate-500">
            PDF, PNG or JPEG up to 5 MB. Synthetic files only — never upload a real invoice or
            personal data.
          </p>
        </div>
        <button
          type="submit"
          disabled={start.isPending || exhausted}
          className="rounded-lg bg-brand-700 px-4 py-2 text-sm font-medium text-white shadow-sm hover:bg-brand-800 disabled:opacity-60"
        >
          Upload and read
        </button>
      </form>
      <p role="status" className="text-sm text-slate-600">
        {start.isPending
          ? 'Reading the document… this can take up to 20 seconds.'
          : `${options.remaining} reading${options.remaining === 1 ? '' : 's'} left in this demo.`}
      </p>
    </section>
  );
}
