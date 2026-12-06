/** Who may start a theoretical challenge: every student, or only the groups and students picked. */
export type ChallengeAudienceMode = 'ALL' | 'RESTRICTED';

/** A cohort group named by the audience of a challenge. */
export interface ChallengeAudienceGroup {
  id: string;
  name: string;
}

/** A student named by the audience of a challenge. */
export interface ChallengeAudienceStudent {
  id: string;
}

/** The audience of a challenge as the backend stores it. */
export interface ChallengeAudience {
  mode: ChallengeAudienceMode;
  groups: ChallengeAudienceGroup[];
  students: ChallengeAudienceStudent[];
  /** Name of the professor who last changed it, when the backend knows it. */
  updatedBy: string | null;
  /** ISO instant of the last change, or null when it was never changed. */
  updatedAt: string | null;
  /**
   * The students who may start it, loose or through a group (QA H-07). Null when it is for everyone
   * or when the course could not say who is in each group: null is "unknown", never "nobody".
   */
  admittedStudentIds?: string[] | null;
}

/**
 * The audience the professor picks. The mode is explicit: `RESTRICTED` with nobody picked is an
 * invalid selection (the service refuses it), never a silent "everyone". This is the value the
 * picker emits and the value sent to the backend.
 */
export interface ChallengeAudienceSelection {
  mode: ChallengeAudienceMode;
  groups: string[];
  students: string[];
}

/**
 * Body of `PUT .../audience`. `ALL` goes with empty lists; `RESTRICTED` needs at least one group or
 * student, or the backend refuses it.
 */
export interface SaveChallengeAudienceRequest {
  mode: ChallengeAudienceMode;
  groups: string[];
  students: string[];
}

/** Why a student may or may not start a challenge; null when they may. */
export type ChallengeEligibilityReason = 'NOT_IN_AUDIENCE';

/** Answer of `GET .../eligibility` for the student asking. */
export interface ChallengeEligibility {
  eligible: boolean;
  reason: ChallengeEligibilityReason | null;
}

/** Body of the batch eligibility read: the challenges of one screen. */
export interface ChallengeEligibilityBatchRequest {
  challengeIds: string[];
}

/** One answer of the batch eligibility read, for the challenge it names. */
export interface ChallengeEligibilityItem {
  challengeId: string;
  eligible: boolean;
  reason: ChallengeEligibilityReason | null;
}

/** Answer of `POST .../eligibility`: one item per challenge asked. */
export interface ChallengeEligibilityBatch {
  items: ChallengeEligibilityItem[];
}

/**
 * Empty audience: every student of the cohort may start the challenge. Frozen, so a consumer that
 * tries to push into it fails loudly instead of polluting every other use.
 */
export const EVERYONE_AUDIENCE: ChallengeAudienceSelection = Object.freeze({
  mode: 'ALL',
  groups: Object.freeze([] as string[]) as string[],
  students: Object.freeze([] as string[]) as string[],
});

/**
 * Maps the backend audience to the selection the picker edits.
 * @param audience the audience the backend answered
 * @returns the mode stored, with the groups and students chosen
 */
export const audienceToSelection = (audience: ChallengeAudience): ChallengeAudienceSelection =>
  audience.mode === 'RESTRICTED'
    ? {
        mode: 'RESTRICTED',
        groups: audience.groups.map(group => group.id),
        students: audience.students.map(student => student.id),
      }
    : EVERYONE_AUDIENCE;

/**
 * Whether the selection restricts the challenge, by its explicit mode.
 * @param selection the picker's value
 * @returns true when the mode is RESTRICTED (even if nobody is picked yet)
 */
export const isRestricted = (selection: ChallengeAudienceSelection): boolean =>
  selection.mode === 'RESTRICTED';

/**
 * Whether a restricted selection names at least one group or student.
 * @param selection the picker's value
 * @returns true when a group or a student is picked
 */
export const hasPicks = (selection: ChallengeAudienceSelection): boolean =>
  selection.groups.length > 0 || selection.students.length > 0;

/**
 * Whether two selections name the same audience: the same mode and, when restricted, the same groups
 * and students (in any order). Two "everyone" selections are the same whatever their lists hold.
 * @param a one selection
 * @param b the other one
 * @returns true when a save of one would store the same as the other
 */
export const sameAudience = (
  a: ChallengeAudienceSelection,
  b: ChallengeAudienceSelection,
): boolean => {
  if (a.mode !== b.mode) return false;
  if (!isRestricted(a)) return true;
  const same = (x: readonly string[], y: readonly string[]): boolean =>
    x.length === y.length && [...x].sort().join('|') === [...y].sort().join('|');
  return same(a.groups, b.groups) && same(a.students, b.students);
};
