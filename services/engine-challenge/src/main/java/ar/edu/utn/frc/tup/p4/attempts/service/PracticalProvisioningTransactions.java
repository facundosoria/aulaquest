package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProvisioningException;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.ReservationOutcome;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Short, locked checkpoints for asynchronous practical provisioning. */
@Component
@SuppressWarnings("PMD.CommentSize")
public class PracticalProvisioningTransactions {
    /** Storage length of the frozen technical abort reason. */
    private static final int ABORT_REASON_LENGTH = 64;

    /** Attempt persistence and row locks. */
    private final AttemptRepository attempts;
    /** Application time source for persisted checkpoints. */
    private final Clock clock;

    /** Creates the durable provisioning checkpoints.
     * @param repository attempt persistence
     * @param timeSource application clock
     */
    public PracticalProvisioningTransactions(AttemptRepository repository, Clock timeSource) {
        attempts = repository;
        clock = timeSource;
    }

    /** Reads the latest lifecycle state without holding a lock during HTTP.
     * @param attemptId attempt identity
     * @return saved attempt
     */
    @Transactional(readOnly = true)
    public AttemptEntity find(UUID attemptId) {
        return attempts.findById(attemptId).orElseThrow(() -> new AttemptNotFoundException(attemptId));
    }

    /** Freezes the deadline before any workspace creation request.
     * @param attemptId attempt identity
     * @param workspaceDeadline stable deadline sent to Tema 05
     * @return latest attempt, possibly already activated or cancelled
     */
    @Transactional
    public AttemptEntity saveWorkspaceDeadline(UUID attemptId, Instant workspaceDeadline) {
        AttemptEntity current = locked(attemptId);
        if (pending(current) && current.getWorkspaceDeadline() == null) {
            current.setWorkspaceDeadline(workspaceDeadline);
            current.setUpdatedAt(LocalDateTime.now(clock));
            return attempts.saveAndFlush(current);
        }
        return current;
    }

    /** Records the first authoritative READY observation; from then on the preparation limit never applies.
     * @param attemptId attempt identity
     * @return latest attempt
     */
    @Transactional
    public AttemptEntity recordWorkspaceReady(UUID attemptId) {
        AttemptEntity current = locked(attemptId);
        if (pending(current) && current.getWorkspaceReadyAt() == null) {
            current.setWorkspaceReadyAt(LocalDateTime.now(clock));
            current.setUpdatedAt(LocalDateTime.now(clock));
            return attempts.saveAndFlush(current);
        }
        return current;
    }

    /** Records that Tema 05 authoritatively recognizes the saved identity.
     * @param attemptId attempt identity
     * @return latest attempt
     */
    @Transactional
    public AttemptEntity acknowledgeProvisioning(UUID attemptId) {
        AttemptEntity current = locked(attemptId);
        if (pending(current) && current.getProvisioningRequestedAt() == null) {
            current.setProvisioningRequestedAt(LocalDateTime.now(clock));
            current.setUpdatedAt(LocalDateTime.now(clock));
            return attempts.saveAndFlush(current);
        }
        return current;
    }

    /** Durably records the reservation intent before the remote call.
     * Only attempts with a persisted generation can continue the old round protocol.
     * @param attemptId attempt identity
     * @param accountingReservation true when the caller will call Accounting's reservation route
     * @return latest attempt; the caller reserves only while {@code reservationConfirmedAt} is null
     */
    @Transactional
    public AttemptEntity beginReservation(UUID attemptId, boolean accountingReservation) {
        AttemptEntity current = locked(attemptId);
        if (!pending(current) || current.isReleaseReconciliationRequired() || current.getPracticalAbortRequestedAt() != null
                || current.getReservationConfirmedAt() != null) {
            return current;
        }
        if (current.getReleaseRequestedAt() != null && current.getReleaseConfirmedAt() == null) {
            // The previous round is still being released: reserving now could skip that release.
            return current;
        }
        if (current.getReleaseConfirmedAt() != null) {
            current.setReservationGeneration(nextGeneration(current.getReservationGeneration()));
            current.setReleaseKey(null);
            current.setReleaseRequestedAt(null);
            current.setReleaseConfirmedAt(null);
        }
        if (accountingReservation && current.getReservationRequestedAt() == null) {
            current.setReservationRequestedAt(LocalDateTime.now(clock));
        }
        current.setUpdatedAt(LocalDateTime.now(clock));
        return attempts.saveAndFlush(current);
    }

    /** Records the reservation returned by Accounting, or the empty decision of a RECOVERY attempt.
     * @param attemptId attempt identity
     * @param reservation remote reservation outcome
     * @param category attempt category
     * @param expectedGeneration round the caller reserved, or null outside the round protocol
     * @return latest attempt
     */
    @Transactional
    public AttemptEntity confirmReservation(UUID attemptId, ReservationOutcome reservation,
            ChallengeCategory category, Integer expectedGeneration) {
        AttemptEntity current = locked(attemptId);
        if (pending(current) && current.getReservationConfirmedAt() == null
                && (category == ChallengeCategory.RECOVERY || current.getReservationRequestedAt() != null)
                && current.getReleaseRequestedAt() == null && canSettleReservation(current, expectedGeneration)
                && !current.isReleaseReconciliationRequired()
                && Objects.equals(expectedGeneration, current.getReservationGeneration())) {
            AttemptOpeningTransactions.applyReservedItems(current, reservation.reservedItems());
            current.setLifeHoldId(reservation.lifeHoldId());
            current.setReservationConfirmedAt(LocalDateTime.now(clock));
            current.setUpdatedAt(LocalDateTime.now(clock));
            return attempts.saveAndFlush(current);
        }
        return current;
    }

    /** Persists the release decision before the remote call, reusing a previously saved key.
     * @param attemptId attempt identity
     * @param releaseKey new key offered by the caller; ignored when a key is already persisted
     * @return latest attempt; the caller releases only when an open confirmed round owes it
     */
    @Transactional
    public AttemptEntity beginRelease(UUID attemptId, UUID releaseKey) {
        AttemptEntity current = locked(attemptId);
        if (!pending(current) || current.isReleaseReconciliationRequired() || current.getActivationStartedAt() != null
                || current.getReservationGeneration() == null || current.getReleaseConfirmedAt() != null
                || (current.getReservationConfirmedAt() == null
                        && current.getReservationRequestedAt() == null)) {
            return current;
        }
        if (current.getReleaseKey() == null) {
            current.setReleaseKey(releaseKey);
        }
        if (current.getReleaseRequestedAt() == null) {
            current.setReleaseRequestedAt(LocalDateTime.now(clock));
        }
        current.setUpdatedAt(LocalDateTime.now(clock));
        return attempts.saveAndFlush(current);
    }

    /** Atomically fences a rejection against concurrent reservations and records compensation.
     * @param attemptId attempt identity
     * @param generation generation of the rejected request
     * @param reconciliation whether Accounting requires manual reconciliation
     * @param releaseKey identity for the release fence
     * @return the updated attempt, or null if the response is stale
     */
    @Transactional
    public AttemptEntity rejectReservation(UUID attemptId, Integer generation, boolean reconciliation, UUID releaseKey) {
        AttemptEntity current = locked(attemptId);
        if (!pending(current) || !Objects.equals(generation, current.getReservationGeneration())
                || current.getReservationRequestedAt() == null || current.getReservationConfirmedAt() != null
                || current.getReleaseRequestedAt() != null || current.getActivationStartedAt() != null
                || !canSettleReservation(current, generation) || current.isReleaseReconciliationRequired()) {
            return null;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        if (generation != null) {
            current.setReleaseKey(releaseKey);
            current.setReleaseRequestedAt(now);
        } else if (!reconciliation) {
            current.setReservationRequestedAt(null);
        }
        if (reconciliation) {
            current.setReleaseReconciliationRequired(true);
        } else if (current.getPracticalAbortRequestedAt() == null) {
            current.setPracticalAbortRequestedAt(now);
            current.setPracticalAbortReason("ACTIVATION_REFUSED");
        }
        current.setUpdatedAt(now);
        return attempts.saveAndFlush(current);
    }

    private static boolean canSettleReservation(AttemptEntity current, Integer generation) {
        return current.getPracticalAbortRequestedAt() == null
                || (generation == null && current.getPracticalAbortConfirmedAt() != null);
    }

    /** Records a permanent reconciliation requirement without confirming the release.
     * @param attemptId attempt identity
     * @param generation generation of the release request
     * @param releaseKey release identity
     */
    @Transactional
    public void requireReleaseReconciliation(UUID attemptId, Integer generation, UUID releaseKey) {
        AttemptEntity current = locked(attemptId);
        if (sameRelease(current, generation, releaseKey) && current.getReleaseConfirmedAt() == null) {
            current.setReleaseReconciliationRequired(true);
            current.setUpdatedAt(LocalDateTime.now(clock));
            attempts.saveAndFlush(current);
        }
    }

    /** Records Accounting's release acknowledgement and clears the compensated round.
     * @param attemptId attempt identity
     * @param generation generation of the release request
     * @param releaseKey release identity
     * @return latest attempt
     */
    @Transactional
    public AttemptEntity confirmRelease(UUID attemptId, Integer generation, UUID releaseKey) {
        AttemptEntity current = locked(attemptId);
        if (sameRelease(current, generation, releaseKey) && current.getReleaseConfirmedAt() == null
                && !current.isReleaseReconciliationRequired()) {
            current.setReleaseConfirmedAt(LocalDateTime.now(clock));
            current.setReservationRequestedAt(null);
            current.setReservationConfirmedAt(null);
            current.setLifeHoldId(null);
            AttemptOpeningTransactions.applyReservedItems(current, List.of());
            current.setUpdatedAt(LocalDateTime.now(clock));
            return attempts.saveAndFlush(current);
        }
        return current;
    }

    private static boolean sameRelease(AttemptEntity current, Integer generation, UUID releaseKey) {
        return generation != null && releaseKey != null && current.getReleaseRequestedAt() != null
                && Objects.equals(generation, current.getReservationGeneration())
                && Objects.equals(releaseKey, current.getReleaseKey());
    }

    /** Persists the single activation intent before calling Tema 05.
     * @param attemptId attempt identity
     * @param activationKey immutable activation identity
     * @param startedAt decided academic start
     * @param deadline decided academic deadline, or null when unlimited
     * @return latest attempt
     */
    @Transactional
    public AttemptEntity saveActivationIntent(UUID attemptId, UUID activationKey,
            LocalDateTime startedAt, LocalDateTime deadline) {
        AttemptEntity current = locked(attemptId);
        if (!pending(current)) {
            return current;
        }
        if (current.getActivationKey() != null && !current.getActivationKey().equals(activationKey)) {
            throw new PracticalAttemptProvisioningException("PRACTICAL_ACTIVATION_CONFLICT",
                    HttpStatus.CONFLICT, "The practical attempt already has another activation identity");
        }
        if (current.getReservationConfirmedAt() == null || current.getReleaseRequestedAt() != null
                || current.getPracticalAbortRequestedAt() != null || current.isReleaseReconciliationRequired()) {
            return current;
        }
        if (current.getActivationKey() == null) {
            current.setActivationKey(activationKey);
            current.setActivationStartedAt(startedAt);
            current.setActivationDeadline(deadline);
            current.setUpdatedAt(LocalDateTime.now(clock));
            return attempts.saveAndFlush(current);
        }
        return current;
    }

    /** Discards an activation intent that Tema 05 explicitly did not apply.
     * The next decision gets a fresh key and start; an applied/unknown activation is never cleared.
     * @param attemptId attempt identity
     * @param expectedKey key of the rejected intent
     * @return latest attempt
     */
    @Transactional
    public AttemptEntity clearActivationIntent(UUID attemptId, UUID expectedKey) {
        AttemptEntity current = locked(attemptId);
        if (pending(current) && expectedKey != null && expectedKey.equals(current.getActivationKey())) {
            current.setActivationKey(null);
            current.setActivationStartedAt(null);
            current.setActivationDeadline(null);
            current.setUpdatedAt(LocalDateTime.now(clock));
            return attempts.saveAndFlush(current);
        }
        return current;
    }

    /** Marks the durable technical-abort delivery as owed and freezes its reason.
     * @param attemptId attempt identity
     * @param reason stable technical reason code
     */
    @Transactional
    public void markAbortRequested(UUID attemptId, String reason) {
        AttemptEntity current = locked(attemptId);
        if (current.getPracticalAbortRequestedAt() == null) {
            current.setPracticalAbortRequestedAt(LocalDateTime.now(clock));
        }
        if (reason != null && !reason.isBlank() && current.getPracticalAbortReason() == null) {
            // The abort command must be retried with the exact frozen reason after a restart.
            current.setPracticalAbortReason(reason.length() > ABORT_REASON_LENGTH ? reason.substring(0, ABORT_REASON_LENGTH) : reason);
        }
        current.setUpdatedAt(LocalDateTime.now(clock));
        attempts.saveAndFlush(current);
    }

    /** Records Tema 05's abort acknowledgement.
     * @param attemptId attempt identity
     */
    @Transactional
    public void confirmAbort(UUID attemptId) {
        AttemptEntity current = locked(attemptId);
        if (current.getPracticalAbortConfirmedAt() == null) {
            current.setPracticalAbortConfirmedAt(LocalDateTime.now(clock));
            current.setUpdatedAt(LocalDateTime.now(clock));
            attempts.saveAndFlush(current);
        }
    }

    private static int nextGeneration(Integer current) {
        return current == null ? 1 : current + 1;
    }

    private AttemptEntity locked(UUID attemptId) {
        return attempts.findByIdForUpdate(attemptId).orElseThrow(() -> new AttemptNotFoundException(attemptId));
    }

    static boolean pending(AttemptEntity attempt) {
        return attempt.getStatus() == AttemptStatus.PROVISIONING
                && Boolean.FALSE.equals(attempt.getCountsTowardBudget());
    }
}
