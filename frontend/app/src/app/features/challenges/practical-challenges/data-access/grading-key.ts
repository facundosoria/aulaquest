import { PersonalKeyActivation } from '../../../admin/slices/10-llm-models/data-access/function-models.models';

/** Why the key of the teacher is not the one grading, when they have activated one. */
export type GradingKeyIssue = 'suspended' | 'unavailable' | 'notAllowed';

/** Who grades the AI criteria of the plan in the course, as the editor tells the teacher. */
export interface GradingKeyView {
  /** `personal` is the key of this teacher, `other` the one of another teacher of the course. */
  readonly kind: 'personal' | 'other' | 'organization';
  /** Model of the personal key, only when it is theirs and it answers. */
  readonly model: string | null;
  /** Set when the teacher has a key that does not answer, so the organization one grades. */
  readonly issue: GradingKeyIssue | null;
}

/**
 * @param activations the personal keys activated in the course
 * @returns the key that grades the AI criteria now: the teacher key first, else the organization one
 */
export function gradingKeyOf(activations: readonly PersonalKeyActivation[]): GradingKeyView {
  const activation = activations.find(item => item.function === 'practical_grader');
  if (!activation) {
    return { kind: 'organization', model: null, issue: null };
  }
  if (!activation.mine) {
    return activation.status === 'ACTIVE'
      ? { kind: 'other', model: null, issue: null }
      : { kind: 'organization', model: null, issue: null };
  }
  if (activation.status === 'SUSPENDED') {
    return { kind: 'organization', model: null, issue: 'suspended' };
  }
  if (activation.allowed === false) {
    return { kind: 'organization', model: null, issue: 'notAllowed' };
  }
  if (activation.status !== 'ACTIVE' || !activation.model) {
    return { kind: 'organization', model: null, issue: 'unavailable' };
  }
  return { kind: 'personal', model: activation.model.modelId, issue: null };
}
