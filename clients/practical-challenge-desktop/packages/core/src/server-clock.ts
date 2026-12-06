import type { Clock } from './ports/clock';

/**
 * Estimate of the server's clock, taken from the HTTP `Date` header of the session API responses.
 *
 * INTERIM: the contract's source of truth for the offset is the `skewMs` of the batch receipt
 * (CON-203, DSK-006), which does not exist yet. Until receipts arrive this estimate lets the app
 * sign renewals inside the server's +-2 minute window (SES-006) and stamp the consent acceptance
 * even when the student's clock is wrong.
 *
 * Accuracy: `Date` has one second resolution, so the true instant lies in `[date, date + 1 s)` and
 * the estimate adds 500 ms; network latency adds the rest. That is a few hundred milliseconds,
 * against a two minute tolerance. The estimate is anchored to the MONOTONIC clock, so a later jump
 * of the PC's wall clock does not move it.
 *
 * UNTRUSTED: the `Date` header is not authenticated (a proxy, a captive portal or a hostile network
 * can rewrite it), so the estimate is only a hint for choosing a timestamp to sign or stamp. The
 * server stays the judge of every timestamp. Two guards limit what a bad header can do:
 * - callers feed it only from answers that are evidence of the server's clock: successful (2xx)
 *   responses and the refusals that exist to correct the clock (`signature-invalid` of a renewal or
 *   a submit, `consent-required` of an exchange), never from gateway or proxy error pages;
 * - `observe` ignores a `Date` that is more than {@link MAX_PLAUSIBLE_SKEW_MS} away from the PC
 *   clock. Trade-off: a PC whose clock is off by more than a day (a dead CMOS battery) cannot be
 *   corrected by the app and the student has to fix the PC clock.
 */
export interface ServerClock {
  /** Best estimate of the server's current time, epoch ms. Falls back to the wall clock until a response was seen. */
  nowMs(): number;
  /**
   * Records the `Date` header of a response that just arrived. Non-finite values and a `Date` more
   * than {@link MAX_PLAUSIBLE_SKEW_MS} away from the PC clock are ignored. Returns whether the
   * observation was adopted.
   */
  observe(serverDateMs: number): boolean;
  /** Estimated `server - local` difference in ms (0 until a response was seen). */
  skewMs(): number;
}

/** Half of the one second resolution of the HTTP `Date` header. */
const DATE_RESOLUTION_CENTER_MS = 500;

/** A `Date` further than this from the PC clock is treated as bogus (24 hours). */
export const MAX_PLAUSIBLE_SKEW_MS = 24 * 60 * 60_000;

export function createServerClock(clock: Clock): ServerClock {
  let anchor: { readonly serverMs: number; readonly monotonicMs: number } | undefined;

  const nowMs = (): number =>
    anchor === undefined
      ? clock.nowMs()
      : anchor.serverMs + (clock.monotonicMs() - anchor.monotonicMs);

  return {
    nowMs,
    observe(serverDateMs) {
      if (!Number.isFinite(serverDateMs)) {
        return false;
      }
      if (Math.abs(serverDateMs - clock.nowMs()) > MAX_PLAUSIBLE_SKEW_MS) {
        return false;
      }
      anchor = {
        serverMs: serverDateMs + DATE_RESOLUTION_CENTER_MS,
        monotonicMs: clock.monotonicMs(),
      };
      return true;
    },
    skewMs: () => Math.round(nowMs() - clock.nowMs()),
  };
}
