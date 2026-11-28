/** Mirrors backend `AiUsageView.Summary` (api-design §3.12): this workspace only, no cost or budget. */
export type AiMode = 'AI' | 'DEMO' | 'RULES' | 'OFF';

export interface AiFeatureUsage {
  mode: AiMode;
  /** Null when no quota applies (fixed rules answer, or the feature is off). */
  limit: number | null;
  remaining: number | null;
}

export interface AiUsage {
  documentReading: AiFeatureUsage;
  explanations: AiFeatureUsage;
  assistant: AiFeatureUsage;
}
