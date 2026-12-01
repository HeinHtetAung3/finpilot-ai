import { MessageCircleQuestion } from 'lucide-react';
import { useEffect, useId, useRef, useState } from 'react';
import { useLocation } from 'react-router';

import { AssistantChat } from './AssistantChat';

/**
 * The assistant as a slide-over panel on every workspace page (ui-design §10). Once opened, the conversation is kept
 * while the visitor moves around the app and is gone when the page is reloaded (decision D-L1). Escape or the close
 * button closes it and returns focus to the button that opened it.
 */
export function AssistantPanel() {
  const location = useLocation();
  const titleId = useId();
  const [open, setOpen] = useState(false);
  const [used, setUsed] = useState(false);
  const opener = useRef<HTMLButtonElement>(null);
  const panel = useRef<HTMLDivElement>(null);

  const close = () => setOpen(false);

  // Opening moves focus into the question box; closing returns it to the button, which only exists again after the
  // panel has closed, hence after the render.
  useEffect(() => {
    if (!open) {
      if (used) opener.current?.focus();
      return;
    }
    panel.current?.querySelector('textarea')?.focus();
    const onKey = (event: KeyboardEvent) => {
      if (event.key === 'Escape') setOpen(false);
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [open, used]);

  // The assistant page has the full conversation already.
  if (location.pathname.startsWith('/app/assistant')) return null;

  return (
    <>
      {!open && (
        <button
          ref={opener}
          type="button"
          onClick={() => {
            setUsed(true);
            setOpen(true);
          }}
          aria-haspopup="dialog"
          title="Ask the assistant"
          // On phones a round icon, so it covers less of the page while scrolling; the label from `sm` up.
          className="fixed right-4 bottom-4 z-30 flex items-center gap-2 rounded-full bg-brand-700 p-3.5 text-sm font-medium text-white shadow-lg hover:bg-brand-800 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand-600 sm:px-4 sm:py-3"
        >
          <MessageCircleQuestion aria-hidden="true" className="h-5 w-5 shrink-0" />
          <span className="sr-only sm:not-sr-only">Ask the assistant</span>
        </button>
      )}
      {used && (
        <div
          ref={panel}
          role="dialog"
          aria-modal="true"
          aria-labelledby={titleId}
          hidden={!open}
          className="fixed inset-y-0 right-0 z-40 flex w-full flex-col border-l border-slate-200 bg-card shadow-xl sm:w-[28rem]"
        >
          <div className="flex items-center justify-between border-b border-slate-200 px-4 py-3">
            <h2 id={titleId} className="font-semibold text-slate-900">
              Finance assistant
            </h2>
            <button
              type="button"
              onClick={close}
              className="rounded-lg border border-slate-300 px-3 py-1 text-sm font-medium text-slate-700 hover:bg-slate-50"
            >
              Close
            </button>
          </div>
          <div className="flex-1 overflow-y-auto px-4 py-4">
            <p className="mb-4 text-xs text-slate-500">
              Answers are computed from this workspace’s data. It cannot take actions, and the
              conversation is not saved.
            </p>
            <AssistantChat onNavigate={close} />
          </div>
        </div>
      )}
    </>
  );
}
