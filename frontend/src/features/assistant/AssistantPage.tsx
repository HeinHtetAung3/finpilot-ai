import { useMutation } from '@tanstack/react-query';
import { useState, type FormEvent } from 'react';
import { Link } from 'react-router';

import { describeApiError } from '../../lib/problems';
import {
  askAssistant,
  MAX_QUESTION,
  type AssistantAnswer,
  type AssistantFallback,
} from './assistantApi';

const EXAMPLES = [
  'Which invoices are blocked and why?',
  'What is waiting for approval?',
  'What is due soon?',
  'What is the status of AP-000002?',
];

const SOURCE_PATHS: Record<string, string> = {
  INVOICE: '/app/invoices',
  PURCHASE_ORDER: '/app/purchase-orders',
  SUPPLIER: '/app/suppliers',
};

const FALLBACK_REASON: Record<AssistantFallback, string> = {
  QUOTA: 'the AI limit of the demo is used up',
  BUSY: 'the AI is busy right now',
  UNAVAILABLE: 'the AI did not answer',
  NOT_UNDERSTOOD: 'the AI gave no usable reading of the question',
};

interface Turn {
  id: number;
  question: string;
  answer?: AssistantAnswer;
  error?: string;
}

/**
 * `/app/assistant` (ui-design §10): questions about this demo workspace, answered by code from its data with links to
 * the records used. It cannot act and keeps the conversation only on this page (decision D-L1).
 */
export function AssistantPage() {
  const [question, setQuestion] = useState('');
  const [turns, setTurns] = useState<Turn[]>([]);
  const ask = useMutation({ mutationFn: askAssistant });

  const send = async (text: string) => {
    const q = text.trim();
    if (!q || ask.isPending) return;
    const id = Date.now();
    setTurns((t) => [...t, { id, question: q }]);
    setQuestion('');
    try {
      const answer = await ask.mutateAsync(q);
      setTurns((t) => t.map((turn) => (turn.id === id ? { ...turn, answer } : turn)));
    } catch (e) {
      setTurns((t) =>
        t.map((turn) => (turn.id === id ? { ...turn, error: describeApiError(e) } : turn)),
      );
    }
  };

  const onSubmit = (e: FormEvent) => {
    e.preventDefault();
    void send(question);
  };

  return (
    <div className="mx-auto max-w-3xl space-y-6">
      <div>
        <h1 className="text-2xl font-bold text-slate-900">Finance assistant</h1>
        <p className="mt-1 text-sm text-slate-600">
          Ask about the invoices, purchase orders, suppliers, exceptions and approvals of this demo
          workspace. Answers are computed from its data and link to the records used. The assistant
          cannot take actions or recommend decisions, and the conversation is not saved.
        </p>
      </div>

      <div className="flex flex-wrap gap-2" aria-label="Example questions">
        {EXAMPLES.map((example) => (
          <button
            key={example}
            type="button"
            onClick={() => void send(example)}
            disabled={ask.isPending}
            className="rounded-full border border-slate-300 bg-white px-3 py-1 text-sm text-slate-700 hover:bg-slate-50 disabled:opacity-60"
          >
            {example}
          </button>
        ))}
      </div>

      {turns.length > 0 && (
        <ol className="space-y-4" aria-label="Conversation" aria-live="polite">
          {turns.map((turn) => (
            <li key={turn.id} className="space-y-2">
              <p className="ml-auto w-fit max-w-[85%] rounded-xl bg-teal-700 px-4 py-2 text-sm whitespace-pre-wrap text-white">
                <span className="sr-only">You asked: </span>
                {turn.question}
              </p>
              {turn.answer ? (
                <AnswerBubble answer={turn.answer} />
              ) : turn.error ? (
                <p role="alert" className="rounded-xl bg-rose-50 px-4 py-2 text-sm text-rose-800">
                  {turn.error}
                </p>
              ) : (
                <p role="status" className="text-sm text-slate-500">
                  Looking it up…
                </p>
              )}
            </li>
          ))}
        </ol>
      )}

      <form onSubmit={onSubmit} className="space-y-2">
        <label htmlFor="assistant-question" className="block text-sm font-medium text-slate-900">
          Your question
        </label>
        <textarea
          id="assistant-question"
          value={question}
          onChange={(e) => setQuestion(e.target.value)}
          onKeyDown={(e) => {
            if (e.key === 'Enter' && !e.shiftKey) {
              e.preventDefault();
              void send(question);
            }
          }}
          maxLength={MAX_QUESTION}
          rows={2}
          aria-describedby="assistant-question-count"
          className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm focus:border-teal-600 focus:outline-none"
        />
        <div className="flex items-center justify-between gap-3">
          <span id="assistant-question-count" className="text-xs text-slate-500">
            {question.length} / {MAX_QUESTION} characters
          </span>
          <div className="flex gap-2">
            {turns.length > 0 && (
              <button
                type="button"
                onClick={() => setTurns([])}
                disabled={ask.isPending}
                className="rounded-lg border border-slate-300 px-3 py-2 text-sm font-medium text-slate-700 hover:bg-slate-50 disabled:opacity-60"
              >
                Clear
              </button>
            )}
            <button
              type="submit"
              disabled={ask.isPending || question.trim() === ''}
              className="rounded-lg bg-teal-700 px-4 py-2 text-sm font-medium text-white hover:bg-teal-800 disabled:opacity-60"
            >
              {ask.isPending ? 'Asking…' : 'Ask'}
            </button>
          </div>
        </div>
      </form>
    </div>
  );
}

function AnswerBubble({ answer: a }: { answer: AssistantAnswer }) {
  const declined = a.outcome === 'DECLINED';
  return (
    <div
      className={`max-w-[85%] rounded-xl border px-4 py-3 text-sm ${
        declined ? 'border-amber-200 bg-amber-50' : 'border-slate-200 bg-white'
      }`}
    >
      <p className="text-slate-800">
        <span className="sr-only">Answer: </span>
        {a.answer}
      </p>
      {a.sources.length > 0 && (
        <ul className="mt-2 flex flex-wrap gap-2" aria-label="Sources">
          {a.sources.map((s) => {
            const base = SOURCE_PATHS[s.entityType];
            return (
              <li key={s.entityId}>
                {base ? (
                  <Link
                    to={`${base}/${s.entityId}`}
                    className="rounded bg-slate-100 px-2 py-0.5 text-xs font-medium text-teal-800 hover:underline"
                  >
                    {s.label}
                  </Link>
                ) : (
                  <span className="rounded bg-slate-100 px-2 py-0.5 text-xs">{s.label}</span>
                )}
              </li>
            );
          })}
        </ul>
      )}
      <p className="mt-2 text-xs text-slate-500">
        {declined ? 'Not answered. ' : 'Computed from the workspace data. '}
        {a.interpretedBy === 'AI'
          ? `Question understood by AI (${a.model}); it does not see your data.`
          : `Question understood by keyword rules, without AI${
              a.fallback ? ` because ${FALLBACK_REASON[a.fallback]}` : ''
            }.`}
      </p>
    </div>
  );
}
