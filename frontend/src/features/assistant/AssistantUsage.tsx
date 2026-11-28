import { useAiUsage } from './aiUsageQueries';

/**
 * One line under the question box: who understands questions here and, with AI, how many are left for this workspace
 * (ui-design §12.6 D4). Says nothing while loading or on an error; the answers carry their own labels anyway.
 */
export function AssistantUsage() {
  const usage = useAiUsage();
  const a = usage.data?.assistant;
  if (!a) return null;

  const text =
    a.mode === 'AI' && a.limit !== null && a.remaining !== null
      ? a.remaining > 0
        ? `AI understands questions here: ${a.remaining} of ${a.limit} left in this demo workspace. After that, keyword rules answer.`
        : 'The AI questions of this demo workspace are used up. Keyword rules answer instead.'
      : 'AI is switched off in this demo. Keyword rules understand every question, without a limit.';

  return (
    <p data-testid="assistant-usage" className="text-xs text-ink-muted">
      {text}
    </p>
  );
}
