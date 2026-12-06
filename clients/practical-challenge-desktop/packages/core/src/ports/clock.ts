/**
 * Time source. Wall time can jump; monotonic time only moves forward and is the right tool
 * for durations, timeouts and backoff.
 *
 * Serves: IDE-012 (heartbeat), IDE-019 (backoff), DSK-014 (auto-push cadence).
 */
export interface Clock {
  /** Wall-clock time in milliseconds since the Unix epoch. */
  nowMs(): number;
  /** Monotonic milliseconds from an arbitrary origin. */
  monotonicMs(): number;
}
