/** HU116: what the professor decides about one integrity alert. */
export type IntegrityResolutionAction = 'DISMISS' | 'ANNUL_ITEM' | 'ANNUL_ATTEMPT';

/** HU113/HU116: the state of one integrity alert as the back persists it. */
export type IntegrityFlagStatus = 'OPEN' | 'CONTACTED' | 'DISMISSED' | 'CONFIRMED';

/**
 * The part of an integrity alert this action needs. The review detail (HU115) passes its full flag, which
 * carries more fields; only the id and the state matter here.
 */
export interface IntegrityFlagTarget {
  /** The alert id, as the review detail lists it. */
  readonly flagId: string;
  /** The alert state. Only `OPEN` and `CONTACTED` can still be resolved. */
  readonly status: IntegrityFlagStatus;
}

/** Body of `PATCH /corrections/integrity/{evaluationId}/flags/{flagId}` (HU116). */
export interface IntegrityResolutionRequest {
  /** The decision taken. */
  readonly action: IntegrityResolutionAction;
  /** Required to annul (10 to 500 characters); optional to dismiss. */
  readonly reason?: string;
}

/** What the back answers after resolving the alert (HU116). */
export interface IntegrityResolution {
  /** The alert that was resolved. */
  readonly flagId: string;
  /** Its new state: `DISMISSED` or `CONFIRMED`. */
  readonly status: IntegrityFlagStatus;
  /** The grade before the decision; `null` while the engine had no grade. */
  readonly gradeBefore: number | null;
  /** The grade after the decision. */
  readonly gradeAfter: number | null;
  /** Every alert that changed state with this decision. */
  readonly resolvedFlags: readonly string[];
}

/** The shortest reason that can annul (HU116, the back's rule). */
export const MIN_ANNUL_REASON_LENGTH = 10;

/** The longest reason the back accepts (HU116). */
export const MAX_RESOLUTION_REASON_LENGTH = 500;

/**
 * Whether the decision is an annulment, which needs a reason.
 * @param action the decision
 * @returns `true` for `ANNUL_ITEM` and `ANNUL_ATTEMPT`
 */
export const annulsGrade = (action: IntegrityResolutionAction): boolean => action !== 'DISMISS';

/**
 * Whether the alert still accepts a decision. The back answers 409 for the other two states.
 * @param status the alert state
 * @returns `true` while the alert is `OPEN` or `CONTACTED`
 */
export const isResolvable = (status: IntegrityFlagStatus): boolean =>
  status === 'OPEN' || status === 'CONTACTED';
