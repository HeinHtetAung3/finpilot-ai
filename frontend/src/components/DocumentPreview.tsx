interface DocumentPreviewProps {
  filename: string;
  mediaType: 'application/pdf' | 'image/png' | 'image/jpeg';
  /** Same-origin scoped preview URL; the server sends it inline with a sandbox policy. */
  url: string;
}

/** Viewer hints (ignored where unsupported): no thumbnail sidebar, whole page width visible. */
const PDF_VIEW = '#navpanes=0&view=FitH';

/** An uploaded document shown inline (PDF in a frame, images directly). */
export function DocumentPreview({ filename, mediaType, url }: DocumentPreviewProps) {
  return (
    <figure className="space-y-2 rounded-2xl border border-slate-200 bg-white shadow-sm p-3">
      {mediaType === 'application/pdf' ? (
        <iframe
          title={`Preview of ${filename}`}
          src={`${url}${PDF_VIEW}`}
          className="h-[32rem] w-full rounded border border-slate-100"
          referrerPolicy="no-referrer"
        />
      ) : (
        <img src={url} alt={`Preview of ${filename}`} className="mx-auto max-h-[32rem] rounded" />
      )}
      <figcaption className="text-xs break-words text-slate-500">
        {filename} · served by FinPilot with a sandbox policy (no scripts).{' '}
        <a
          href={url}
          target="_blank"
          rel="noopener noreferrer"
          className="font-medium text-brand-700 underline"
        >
          Open in a new tab
        </a>
      </figcaption>
    </figure>
  );
}
