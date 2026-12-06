import { AiUsageFeedback } from './ai-usage-feedback.models';

/** How the student used the AI, in one word for the result summary. */
export type AiUsageVerdict = 'none' | 'good' | 'improve';

/**
 * One verdict derived on the client from the formative feedback the student already loads:
 * no AI at all, more things done well than to improve, or the rest. Null while there is no
 * feedback or none of it is evaluable (only neutral items), so the summary shows nothing instead
 * of guessing.
 */
export function aiUsageVerdictOf(
  feedback: AiUsageFeedback | null | undefined,
): AiUsageVerdict | null {
  if (!feedback) return null;
  const items = feedback.feedback ?? [];
  if (items.some(item => item.code === 'NO_AI_USED')) return 'none';
  if (feedback.available === false) return null;
  const strengths = items.filter(item => item.kind === 'STRENGTH').length;
  const improvements = items.filter(item => item.kind === 'IMPROVE').length;
  // Sin fortalezas ni mejoras evaluables no hay nada que valorar: no se emite veredicto
  if (strengths + improvements === 0) return null;
  return strengths > improvements ? 'good' : 'improve';
}
