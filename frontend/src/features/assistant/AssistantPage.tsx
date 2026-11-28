import { Bot } from 'lucide-react';
import { AssistantChat } from './AssistantChat';

/** `/app/assistant`: the assistant on its own page (it is also available as a panel on every page). */
export function AssistantPage() {
  return (
    <div className="mx-auto max-w-3xl space-y-6">
      <div>
        <h1 className="flex items-center gap-3 text-2xl font-bold text-slate-900">
          <span
            aria-hidden="true"
            className="flex h-10 w-10 items-center justify-center rounded-xl bg-brand-100 text-brand-700"
          >
            <Bot className="h-5 w-5" />
          </span>
          Finance assistant
        </h1>
        <p className="mt-1 text-sm text-slate-600">
          Ask about the invoices, purchase orders, suppliers, exceptions and approvals of this demo
          workspace. Answers are computed from its data and link to the records used. The assistant
          cannot take actions or recommend decisions, and the conversation is not saved.
        </p>
      </div>
      <AssistantChat />
    </div>
  );
}
