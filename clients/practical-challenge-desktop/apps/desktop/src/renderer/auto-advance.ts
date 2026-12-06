// The auto-advance of step 1 to step 2 as a small controller: the timer, the "student went on" and
// the "student said do not advance by yourself" flags live here so the rules can be unit tested with
// fake timers. `planAutoAdvance` (flow.ts) decides; this keeps the state and runs the timer.
import type { SessionView } from '../shared/ipc';
import { planAutoAdvance, type ChecksPhase } from './flow';

export interface AutoAdvanceDeps<Handle> {
  readonly setTimer: (callback: () => void, delayMs: number) => Handle;
  readonly clearTimer: (handle: Handle) => void;
  /** Called when the timer fires and the app goes on by itself. */
  readonly onAdvance: () => void;
  /** Called once when the countdown starts (a polite live-region sentence). */
  readonly onWaitStarted: () => void;
}

export interface AutoAdvanceInput {
  readonly checks: ChecksPhase;
  readonly allPassed: boolean;
  readonly session: SessionView;
}

export interface AutoAdvance {
  /** The student (or the timer) went on from the "your computer is ready" card. */
  readonly acknowledged: boolean;
  /** The countdown is running. */
  readonly waiting: boolean;
  /** Re-evaluates the rules for the current state: starts, keeps or clears the countdown. */
  update(input: AutoAdvanceInput): void;
  /** The student pressed "Continuar". */
  acknowledge(): void;
  /** The student asked not to advance by themselves: only the countdown is suppressed. */
  cancel(): void;
  /** The checks run again: everything starts from scratch. */
  reset(): void;
}

export function createAutoAdvance<Handle>(deps: AutoAdvanceDeps<Handle>): AutoAdvance {
  let acknowledged = false;
  let cancelled = false;
  let timer: Handle | undefined;

  const clear = (): void => {
    if (timer !== undefined) deps.clearTimer(timer);
    timer = undefined;
  };

  return {
    get acknowledged() {
      return acknowledged;
    },
    get waiting() {
      return timer !== undefined;
    },
    update(input) {
      const plan = planAutoAdvance({ ...input, acknowledged, cancelled });
      if (plan.kind === 'advance-now') {
        clear();
        acknowledged = true;
      } else if (plan.kind === 'wait') {
        if (timer === undefined) {
          timer = deps.setTimer(() => {
            timer = undefined;
            if (acknowledged) return;
            acknowledged = true;
            deps.onAdvance();
          }, plan.delayMs);
          deps.onWaitStarted();
        }
      } else {
        clear();
      }
    },
    acknowledge() {
      clear();
      acknowledged = true;
    },
    cancel() {
      cancelled = true;
      clear();
    },
    reset() {
      acknowledged = false;
      cancelled = false;
      clear();
    },
  };
}
