import { DestroyRef, effect, inject, signal } from '@angular/core';

/** `setTimeout` holds at most 2^31 - 1 ms (about 24.8 days); a later instant waits in steps. */
const MAX_TIMER_MS = 2_147_483_647;
/** Read a little after the instant: some changes are worked out at read time and apply at once. */
export const AFTER_DUE_MS = 2_000;
/**
 * Waits before reading again while the screen still shows an instant that already passed. Other
 * changes are applied by a job of the server (llm-service runs it every 60 s, see
 * `FunctionPolicyActivationWorker`), so the first read may still bring the old one. After the last
 * attempt it stops: a server that keeps reporting the instant never starts a loop.
 */
export const RETRY_AFTER_DUE_MS: readonly number[] = [30_000, 60_000, 120_000];

/**
 * Reads a screen again when a scheduled change it shows comes into force: once the nearest future
 * instant passes, a few more times while the server still reports it (`RETRY_AFTER_DUE_MS`), and
 * when the tab is shown again after one passed while it was hidden (browsers hold back the timers
 * of hidden tabs). Call it in an injection context.
 *
 * @param instants the ISO instants the screen shows as "cambia el …"; empty ones are skipped
 * @param reload what reads the screen again
 */
export function reloadWhenDue(
  instants: () => readonly (string | null | undefined)[],
  reload: () => void,
): void {
  const parsed = (): number[] =>
    instants()
      .map(instant => (instant ? Date.parse(instant) : Number.NaN))
      .filter(time => Number.isFinite(time));
  // Bumped when a capped wait ends without the instant: the effect then waits again.
  const step = signal(0);
  // How many times each instant already past was read again.
  const retries = new Map<number, number>();
  let checkedAt = Date.now();

  effect(onCleanup => {
    step();
    const now = Date.now();
    let wait = Number.POSITIVE_INFINITY;
    let retried: number | null = null;
    for (const time of parsed()) {
      const done = retries.get(time) ?? 0;
      const candidate =
        time > now
          ? time - now + AFTER_DUE_MS
          : (RETRY_AFTER_DUE_MS.at(done) ?? Number.POSITIVE_INFINITY);
      if (candidate < wait) {
        wait = candidate;
        retried = time > now ? null : time;
      }
    }
    if (!Number.isFinite(wait)) return;
    const handle = setTimeout(
      () => {
        if (wait > MAX_TIMER_MS) {
          step.update(value => value + 1);
          return;
        }
        if (retried !== null) retries.set(retried, (retries.get(retried) ?? 0) + 1);
        checkedAt = Date.now();
        reload();
      },
      Math.min(wait, MAX_TIMER_MS),
    );
    onCleanup(() => clearTimeout(handle));
  });

  if (typeof document === 'undefined') return;
  const onVisibilityChange = (): void => {
    if (document.visibilityState !== 'visible') return;
    const now = Date.now();
    const passed = parsed().some(time => time > checkedAt && time <= now);
    checkedAt = now;
    if (passed) reload();
  };
  document.addEventListener('visibilitychange', onVisibilityChange);
  inject(DestroyRef).onDestroy(() =>
    document.removeEventListener('visibilitychange', onVisibilityChange),
  );
}
