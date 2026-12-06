import { buildAppQuitEvent, type AppEventSink } from '@tpi/core';

/** How long the quit waits for the event to be accepted before it goes on with the release. */
export const QUIT_EVENT_TIMEOUT_MS = 2_000;

export interface QuitEventDeps {
  readonly sink: AppEventSink | undefined;
  readonly now: () => number;
  readonly schedule: (callback: () => void, delayMs: number) => () => void;
  readonly onError?: (error: unknown) => void;
}

/**
 * Records that the student quit during an attempt or the setup, BEFORE the release removes the
 * containers (review F11): the teacher then sees why the evidence stops, instead of an unexplained
 * gap. Never rejects and never waits longer than `QUIT_EVENT_TIMEOUT_MS`: the 15 s quit deadline is
 * for the release, and a stuck sink must not eat it.
 */
export async function announceQuit(
  during: 'attempt' | 'setup' | undefined,
  deps: QuitEventDeps,
): Promise<void> {
  if (during === undefined || deps.sink === undefined) return;
  const event = buildAppQuitEvent({ quitAtMs: deps.now(), during });
  let cancelTimer: (() => void) | undefined;
  const timeout = new Promise<void>((resolve) => {
    cancelTimer = deps.schedule(resolve, QUIT_EVENT_TIMEOUT_MS);
  });
  try {
    await Promise.race([deps.sink.append(event).then(() => undefined), timeout]);
  } catch (error) {
    deps.onError?.(error);
  } finally {
    cancelTimer?.();
  }
}

/** What the quit interrupted: the attempt, else the setup, else nothing worth an event. */
export function quitDuring(situation: {
  readonly sessionActive: boolean;
  readonly setupRunning: boolean;
}): 'attempt' | 'setup' | undefined {
  if (situation.sessionActive) return 'attempt';
  return situation.setupRunning ? 'setup' : undefined;
}
