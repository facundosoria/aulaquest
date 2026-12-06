/**
 * Closing one challenge streams a progress event per student, so a screen that re-reads on each
 * event would ask the same list again and again. Reads wait for the burst to end.
 */
export const EVENT_BURST_MS = 2000;
/** Longest a continuous event burst may postpone a refresh. */
export const EVENT_BURST_MAX_WAIT_MS = 5000;

/** A trailing debounce that can be dropped when the screen goes away. */
export interface BurstDebounce {
  (): void;
  /** Drops the pending run, if any. Call it from the teardown of the subscription. */
  cancel(): void;
}

/** Runs after a quiet interval, with a maximum wait from the first call in a burst. */
export function debounceBurst(
  action: () => void,
  ms: number = EVENT_BURST_MS,
  maxWait: number = EVENT_BURST_MAX_WAIT_MS,
): BurstDebounce {
  let timer: ReturnType<typeof setTimeout> | null = null;
  let maxTimer: ReturnType<typeof setTimeout> | null = null;
  const run = (): void => {
    if (timer !== null) clearTimeout(timer);
    if (maxTimer !== null) clearTimeout(maxTimer);
    timer = null;
    maxTimer = null;
    action();
  };
  const debounced = (() => {
    if (timer !== null) clearTimeout(timer);
    timer = setTimeout(() => {
      run();
    }, ms);
    maxTimer ??= setTimeout(run, maxWait);
  }) as BurstDebounce;
  debounced.cancel = (): void => {
    if (timer !== null) clearTimeout(timer);
    if (maxTimer !== null) clearTimeout(maxTimer);
    timer = null;
    maxTimer = null;
  };
  return debounced;
}
