import {
  DISABLED_EVALUATOR_STATE,
  EVALUATOR_CANDIDATE_SLOTS,
  EvaluatorDeployment,
} from './function-models.models';

/**
 * What a model is in the three evaluator places: the one in use (the principal), a candidate that
 * waits for a calibration, or (teacher only) the model assigned to the course that is neither.
 */
export type EvaluatorSlotRole = 'inUse' | 'candidate' | 'course';

/** One row of the "Candidatos (N de 3)" block. */
export interface EvaluatorSlot {
  readonly id: string;
  /** "model · credential", as the rest of the evaluator card reads. */
  readonly label: string;
  readonly role: EvaluatorSlotRole;
  /** The place (1..3) it holds; null for a model that holds none. */
  readonly slot: number | null;
  /** A test chat with it succeeded, so it may be activated. */
  readonly chatVerified: boolean;
  /** It is the candidate the next calibration starts on (`calibration-target`). */
  readonly chosen: boolean;
}

/** The places the evaluator has: the principal and its candidates share them. */
export const MAX_EVALUATOR_PLACES = EVALUATOR_CANDIDATE_SLOTS.length;

/** The `calibration-models` items the teacher's read-only block is built from. */
export interface CourseModelItem {
  readonly id: string;
  readonly provider_key?: string | null;
  readonly credential_name?: string | null;
  readonly model_id?: string | null;
  readonly candidate_slot?: number | null;
  readonly source?: 'COURSE_ASSIGNED' | 'PLATFORM_ACTIVE' | 'CANDIDATE' | null;
}

const ROLE_ORDER: Record<EvaluatorSlotRole, number> = { inUse: 0, candidate: 1, course: 2 };

function placeOf(slot: EvaluatorSlot): number {
  return slot.slot ?? MAX_EVALUATOR_PLACES + 1;
}

function sorted(slots: readonly EvaluatorSlot[]): EvaluatorSlot[] {
  return [...slots].sort(
    (a, b) => ROLE_ORDER[a.role] - ROLE_ORDER[b.role] || placeOf(a) - placeOf(b),
  );
}

/**
 * The administrator's block: the evaluator in use first, then the candidates that hold a place.
 *
 * @param candidates `GET /llm/admin/evaluator-models` (the one in use included)
 * @param active the evaluator in use, if any
 * @param chosenId the candidate the calibration starts on, if the platform names one
 * @returns the rows, the principal first and a model once even if both reads list it
 */
export function evaluatorSlotsOf(
  candidates: readonly EvaluatorDeployment[],
  active: EvaluatorDeployment | null,
  chosenId: string | null,
): EvaluatorSlot[] {
  const row = (item: EvaluatorDeployment, role: EvaluatorSlotRole): EvaluatorSlot => ({
    id: item.id,
    label: `${item.modelId} · ${item.credentialName}`,
    role,
    slot: item.candidateSlot ?? null,
    chatVerified: !!item.chatVerifiedAt,
    chosen: role === 'candidate' && item.id === chosenId,
  });
  const rows: EvaluatorSlot[] = active ? [row(active, 'inUse')] : [];
  for (const item of candidates) {
    const holdsPlace = item.candidateSlot !== null && item.candidateSlot !== undefined;
    if (holdsPlace && item.state !== DISABLED_EVALUATOR_STATE && item.id !== active?.id) {
      rows.push(row(item, 'candidate'));
    }
  }
  return sorted(rows);
}

/**
 * The teacher's read-only block, from what a course can calibrate with.
 *
 * @param items `GET /llm/courses/{courseId}/calibration-models`
 * @returns the principal (when the server says which, by `source`), the candidates, and the model
 *   assigned to the course when it is none of them
 */
export function courseSlotsOf(items: readonly CourseModelItem[]): EvaluatorSlot[] {
  const rows: EvaluatorSlot[] = [];
  for (const item of items) {
    const slot = item.candidate_slot ?? null;
    // The back lists a model once, under the first source that claims it (course, then in use, then
    // candidate). A model assigned to the course that also holds a place may be the one in use, and
    // the wire cannot tell: it is shown as the course's, never as a candidate waiting for a calibration.
    const role: EvaluatorSlotRole | null =
      item.source === 'PLATFORM_ACTIVE'
        ? 'inUse'
        : item.source === 'COURSE_ASSIGNED'
          ? 'course'
          : slot !== null
            ? 'candidate'
            : null;
    if (role) {
      const name = [item.provider_key, item.credential_name].find(part => !!part);
      rows.push({
        id: item.id,
        label: [item.model_id, name].filter(part => !!part).join(' · ') || item.id,
        role,
        slot,
        chatVerified: false,
        chosen: false,
      });
    }
  }
  return sorted(rows);
}

/**
 * @param slots the rows of the block
 * @returns how many of the three places are taken; a model that holds none is not counted
 */
export function placesTaken(slots: readonly EvaluatorSlot[]): number {
  return slots.filter(item => item.slot !== null).length;
}

/**
 * @param slots the rows of the block
 * @returns whether no place is left to propose another model
 */
export function placesFull(slots: readonly EvaluatorSlot[]): boolean {
  return placesTaken(slots) >= MAX_EVALUATOR_PLACES;
}
