import { PublishPreview } from './grading-plan-draft';
import { GradingPlanDocument, GradingPlanItem, GradingPlanState } from './grading-plan.models';

/**
 * A saved version whose AI prompts may already be approved: the candidate (except the criteria the
 * backend lists as pending) and the active version (every AI criterion of an active version was
 * approved, or it would not be active).
 */
export interface ApprovedSource {
  readonly document: GradingPlanDocument;
  /** AI criteria of this version whose prompt is not approved. */
  readonly pendingItemIds: readonly string[];
}

/**
 * Whether the rules every AI criterion is approved with are the same in two documents: the teacher's
 * prompt instructions and the private instruction sections. Changing either resets the approval of
 * every AI criterion (the backend binds each criterion to a prompt made of its own text plus both).
 */
export function sameAiRules(
  draft: GradingPlanDocument,
  saved: GradingPlanDocument | null | undefined,
): boolean {
  if (!saved) return false;
  return (
    (draft.promptInstructions ?? null) === (saved.promptInstructions ?? null) &&
    JSON.stringify(draft.instructionSections) === JSON.stringify(saved.instructionSections)
  );
}

/**
 * The versions the screen knows whose approvals the backend can reuse: the candidate and, when it is
 * another version, the active one. Older versions are not read by the tab.
 */
export function approvedSources(state: GradingPlanState | null | undefined): ApprovedSource[] {
  const sources: ApprovedSource[] = [];
  if (state?.candidate) {
    sources.push({
      document: state.candidate.document,
      pendingItemIds: state.pendingPromptItemIds,
    });
  }
  if (state?.active && state.active.planVersionId !== state.candidate?.planVersionId) {
    sources.push({ document: state.active.document, pendingItemIds: [] });
  }
  return sources;
}

/**
 * Whether an approval the backend holds still covers an AI criterion of the draft. The backend reuses
 * the approval of identical prompt content on the same challenge, so it holds when some known version
 * has the criterion with the same name and description, the same rules, and not pending. Weight,
 * priority, minimum, threshold and other items never matter.
 */
export function approvalCarriesOver(
  item: GradingPlanItem,
  draft: GradingPlanDocument,
  sources: readonly ApprovedSource[],
): boolean {
  if (item.source !== 'NON_DETERMINISTIC') return true;
  return sources.some(source => {
    const saved = source.document.items.find(
      entry => entry.itemId === item.itemId && entry.source === 'NON_DETERMINISTIC',
    );
    return (
      !!saved &&
      sameAiRules(draft, source.document) &&
      saved.configuration.label === item.configuration.label &&
      saved.configuration.description === item.configuration.description &&
      !source.pendingItemIds.includes(item.itemId)
    );
  });
}

/**
 * What saving the draft will do, as the backend decides it: the new version is active at once
 * unless an AI criterion needs a prompt approval that no known version already carries. Content
 * approved only in an older version (neither candidate nor active) is not visible here: the
 * prediction then says it waits, and the backend may still activate it.
 * @param draft the plan on screen
 * @param sources the candidate and the active version (see {@link approvedSources})
 * @returns whether it activates now and which AI criteria wait for an approval
 */
export function predictPublish(
  draft: GradingPlanDocument,
  sources: readonly ApprovedSource[],
): PublishPreview {
  const aiItemIds = draft.items
    .filter(item => !approvalCarriesOver(item, draft, sources))
    .map(item => item.itemId);
  return { activatesNow: aiItemIds.length === 0, aiItemIds };
}
