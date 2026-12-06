// The guided flow: which of the five steps the student is on, and when the app moves on by itself.
// Pure, so the rules are unit tested. The step is DERIVED from the state the main process reports
// (checks, session, setup, editor); nothing here stores a "current screen" that could disagree.
import type { SetupView } from '@tpi/core';
import type { IdeStatus, SessionView } from '../shared/ipc';

export type StepId = 1 | 2 | 3 | 4 | 5;
export const STEP_IDS: readonly StepId[] = [1, 2, 3, 4, 5];

/** The checks as the screen knows them. `idle` is before the first run finished. */
export type ChecksPhase = 'running' | 'passed' | 'failed';

export interface FlowInput {
  readonly checks: ChecksPhase;
  /**
   * The student (or the auto-advance timer) went on from the "your computer is ready" card. It is
   * reset whenever the checks run again.
   */
  readonly acknowledged: boolean;
  readonly session: SessionView;
  readonly setup: SetupView | undefined;
  readonly ide: IdeStatus;
}

export interface FlowPosition {
  readonly step: StepId;
  /** Steps shown as completed in the progress indicator. */
  readonly completed: readonly StepId[];
}

function completedBefore(step: StepId): StepId[] {
  return STEP_IDS.filter((id) => id < step);
}

/**
 * Where a session that ended is shown. The student should see the message at the point of the
 * journey they were at: the editor (5), the preparation (4) or, if nothing was ever prepared, the
 * pairing (2).
 */
export function stepOfLostSession(setup: SetupView | undefined, ide: IdeStatus): StepId {
  if (setup?.state === 'ready' || ide.state !== 'idle') return 5;
  if (setup !== undefined && setup.state !== 'idle') return 4;
  return 2;
}

/** The step the student is on, from the state of the app. */
export function deriveFlow(input: FlowInput): FlowPosition {
  const at = (step: StepId): FlowPosition => ({ step, completed: completedBefore(step) });
  if (input.checks !== 'passed' || !input.acknowledged) return at(1);

  const { session } = input;
  switch (session.kind) {
    case 'unpaired':
    case 'blocked':
      return at(2);
    case 'pairing':
      return at(3);
    case 'active':
      return at(input.setup?.state === 'ready' ? 5 : 4);
    case 'lost':
      return at(stepOfLostSession(input.setup, input.ide));
  }
}

// ---------------------------------------------------------------------------------------------
// Auto-advance (step 1 to step 2)
// ---------------------------------------------------------------------------------------------

/** How long the "your computer is ready" card stays before the app goes on by itself. */
export const AUTO_ADVANCE_DELAY_MS = 1500;

export interface AutoAdvanceInput {
  readonly checks: ChecksPhase;
  /** Every check passed or does not apply. A single failure or a skipped check makes it false. */
  readonly allPassed: boolean;
  readonly acknowledged: boolean;
  /** The student pressed "No avanzar solo" while the countdown ran. */
  readonly cancelled: boolean;
  readonly session: SessionView;
}

export type AutoAdvancePlan =
  | { readonly kind: 'none' }
  /** Show the ready card and move on after `delayMs`. */
  | { readonly kind: 'wait'; readonly delayMs: number }
  /** Nothing to read or wait for (a link already arrived, or a session is already running). */
  | { readonly kind: 'advance-now' };

/**
 * When the first step moves on without a click. NEVER with anything failing or not checked. A
 * cancel ("No avanzar solo") only suppresses the countdown: if a pairing link arrives (or a
 * session already runs) the student still goes on to the matching step. The consent, the editor
 * and the submission are not part of this: they always need a click.
 */
export function planAutoAdvance(input: AutoAdvanceInput): AutoAdvancePlan {
  if (input.checks !== 'passed' || !input.allPassed) return { kind: 'none' };
  if (input.acknowledged) return { kind: 'none' };
  if (input.session.kind !== 'unpaired') return { kind: 'advance-now' };
  if (input.cancelled) return { kind: 'none' };
  return { kind: 'wait', delayMs: AUTO_ADVANCE_DELAY_MS };
}

// ---------------------------------------------------------------------------------------------
// Re-check while Docker starts
// ---------------------------------------------------------------------------------------------

export const DOCKER_RECHECK_DELAY_MS = 4000;
export const DOCKER_RECHECK_LIMIT = 30;

/** After how long and whether to run the checks again on its own because Docker is still starting. */
export function planDockerRecheck(
  starting: boolean,
  attemptsSoFar: number,
): { readonly kind: 'none' } | { readonly kind: 'wait'; readonly delayMs: number } {
  if (!starting || attemptsSoFar >= DOCKER_RECHECK_LIMIT) return { kind: 'none' };
  return { kind: 'wait', delayMs: DOCKER_RECHECK_DELAY_MS };
}

// ---------------------------------------------------------------------------------------------
// The progress indicator
// ---------------------------------------------------------------------------------------------

export interface StepperItem {
  readonly id: StepId;
  readonly done: boolean;
  /** The step the student is on (`aria-current="step"`). */
  readonly current: boolean;
}

/**
 * The five steps of the header. `allDone` marks the last one completed too (the attempt was
 * submitted): it stays the current step, so the position is still announced.
 */
export function stepperOf(position: FlowPosition, allDone: boolean): readonly StepperItem[] {
  return STEP_IDS.map((id) => ({
    id,
    done: position.completed.includes(id) || (allDone && id === position.step),
    current: id === position.step,
  }));
}
