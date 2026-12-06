package ar.edu.utn.frc.tup.p4.shared.integration.market.client;

import ar.edu.utn.frc.tup.p4.shared.error.AccountingReservationException;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;

/** Reserves the applicable items and optionally a life before an attempt starts. */
@SuppressWarnings("PMD.CommentSize")
public interface ChallengeReservationClient {

    /** Reserves resources before activating an attempt.
     * @param input immutable reservation identity and rules
     * @return reservation outcome with optional life-hold ID and reserved items
     */
    ReservationOutcome reserve(ReservationInput input);

    /** Reserves exactly the pinned items when the caller captured them early.
     * @param input immutable reservation identity and rules
     * @param pinnedItemInstanceIds exact item instances, empty for none, or null for legacy selection
     * @return reservation outcome with optional life-hold ID and reserved items
     */
    default ReservationOutcome reserve(ReservationInput input, List<UUID> pinnedItemInstanceIds) {
        return reserve(input);
    }

    /** Reserves one fenced round, optionally pinning the exact items.
     * @param input immutable reservation identity and rules
     * @param pinnedItemInstanceIds exact item instances, empty for none, or null for legacy selection
     * @param reservationGeneration positive round, or null on the legacy path
     * @return reservation outcome with optional life-hold ID and reserved items
     */
    default ReservationOutcome reserve(ReservationInput input, List<UUID> pinnedItemInstanceIds,
            Integer reservationGeneration) {
        return reserve(input, pinnedItemInstanceIds);
    }

    /** Releases the open round of an attempt after an explicit activation refusal.
     * @param input immutable reservation identity and rules
     * @param reservationGeneration round being released
     * @param releaseKey identity of the release decision, reused by every retry
     * @return Accounting acknowledgement of the release
     */
    default ReservationRelease release(ReservationInput input, int reservationGeneration, UUID releaseKey) {
        throw new AccountingReservationException("ACCOUNTING_RELEASE_UNSUPPORTED",
                HttpStatus.SERVICE_UNAVAILABLE, "This adapter does not support reservation release");
    }

    /** Accounting acknowledgement of one release decision.
     * @param attemptId attempt whose round was released
     * @param reservationGeneration round echoed by Accounting
     * @param alreadyReleased true when no open round matched the request
     */
    record ReservationRelease(UUID attemptId, int reservationGeneration, boolean alreadyReleased) {
    }
}
