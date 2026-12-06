import { ChallengeType } from './practical-challenges.models';

/**
 * Challenge types that have a mandatory condition no weight can disable: bug fixing (fix the original
 * failures without breaking what already passed) and refactoring (preserve behavior and meet the frozen
 * policy). Every other type has none, so nothing on the rubric screen changes for it.
 */
export type MandatoryConditionKind = 'BUG_FIXING' | 'REFACTORING';

/**
 * Reads the kind from the persisted challenge type. Only the two exact catalog values match: a missing,
 * unknown or differently spelled type has no mandatory condition, so the screen never specializes by
 * guessing.
 * @param type the challenge type as the API sent it
 * @returns the kind, or null when the type has no mandatory condition
 */
export function mandatoryConditionKind(
  type: string | null | undefined,
): MandatoryConditionKind | null {
  if (type === ChallengeType.BugFixing) return 'BUG_FIXING';
  if (type === ChallengeType.Refactoring) return 'REFACTORING';
  return null;
}

/**
 * What the screen can say, in words, about the reference run of the starter code that the mandatory
 * condition is measured against. A technical failure (`failed`) is a different state from a pedagogical
 * one (`invalid`), so a teacher is never told that their code is wrong when the service was unavailable.
 */
export type ReferenceRunState =
  'unknown' | 'ready' | 'pending' | 'notRun' | 'stale' | 'invalid' | 'failed';

/** The facts the authoring page already holds about the reference run of the starter code. */
export interface ReferenceRunFacts {
  /** Status of the saved run, or null when there is none. */
  readonly status: 'PENDING' | 'READY' | 'INVALID' | 'FAILED' | null;
  /** The run is still being requested or read. */
  readonly loading: boolean;
  /** The template was never saved, so the starter was never run. */
  readonly notRun: boolean;
  /** The reading itself failed: the service, not the code, is the problem. */
  readonly loadFailed: boolean;
  /** The run belongs to another saved starter than the one on screen. */
  readonly stale: boolean;
}

/**
 * Summarizes the reference run in one state. Loading and failed readings win over any stored status,
 * because a status read before the failure may no longer describe the code.
 * @param facts what the authoring page knows
 * @returns the state to show
 */
export function referenceRunState(facts: ReferenceRunFacts): ReferenceRunState {
  if (facts.loadFailed) return 'failed';
  if (facts.loading) return 'pending';
  if (facts.notRun) return 'notRun';
  if (facts.status === null) return 'unknown';
  if (facts.status === 'PENDING') return 'pending';
  if (facts.stale) return 'stale';
  if (facts.status === 'READY') return 'ready';
  // INVALID means the starter or its tests are wrong; FAILED means the run itself could not be completed.
  return facts.status === 'INVALID' ? 'invalid' : 'failed';
}
