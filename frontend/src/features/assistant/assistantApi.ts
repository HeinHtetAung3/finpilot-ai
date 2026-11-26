import { apiPost } from '../../lib/apiClient';

export const MAX_QUESTION = 500;

export type AssistantFallback = 'QUOTA' | 'BUSY' | 'UNAVAILABLE' | 'NOT_UNDERSTOOD';

/** Mirrors backend `AnswerResponse`. The answer always comes from code; `interpretedBy` says who read the question. */
export interface AssistantAnswer {
  outcome: 'ANSWERED' | 'NOT_FOUND' | 'DECLINED';
  answer: string;
  sources: { entityType: string; entityId: string; label: string }[];
  intent: string;
  interpretedBy: 'RULES' | 'AI';
  model: string | null;
  fallback: AssistantFallback | null;
}

/** Any identity; audited (length only), changes nothing. The server gives an AI 20 s before it uses the rules. */
export const askAssistant = (question: string) =>
  apiPost<AssistantAnswer>('/api/v1/assistant/questions', { question }, { timeoutMs: 30_000 });
