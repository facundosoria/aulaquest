package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Persistent record of the settlement progress of auctions, per step and per
 * bid (US #8397, Task #12132).
 *
 * <p>It exposes primitives only: registering the step set, recording an
 *     attempt,
 * a failure or a confirmation, and the queries an operator or a retry job
 * needs. It encodes neither the order of the steps nor the retry policy,
 * which are not ratified: the caller supplies every next attempt moment.
 * Each change joins the caller's transaction, so it can commit together with
 * the outbox command it records. A confirmed step is terminal: a change on it
 * is ignored and reported as not applied.</p>
 */
public interface AuctionSettlementLedger {

    /**
     * Registers the whole settlement step set of a resolved auction in one
     * transaction: the item credit and the ledger confirmation for the
     * stored winner, and one release per losing bid. The winner resolution
     * row is locked for the duration, so registrations of one auction run
     * one at a time, and the resolution is marked as registered with the
     * steps. Call the winner resolver before, outside this lock.
     * @param organizationId organization of the auction
     * @param auctionId resolved auction
     * @param losingBidIds bids to release, chosen by the caller; each must be
     *                     a bid of the auction other than the winner
     * @return the registered steps: winner steps first, then releases by bid id
     * @throws IllegalStateException when the auction has no resolution, or
     *         was already registered with other losing bids
     * @throws IllegalArgumentException when a losing bid is repeated, is the
     *         winner, or is not a bid of the auction
     */
    List<AuctionSettlementStepEntity> registerSettlement(UUID organizationId, UUID auctionId,
            Collection<Long> losingBidIds);

    /**
     * Records a command sent for the step.
     * @param organizationId organization of the auction
     * @param stepId step identifier
     * @param commandEventId event id of the command
     * @param nextAttemptAt when to retry without an answer, or {@code null}
     * @return {@code false} when the step is confirmed and nothing changed
     */
    boolean recordAttempt(UUID organizationId, Long stepId, UUID commandEventId, LocalDateTime nextAttemptAt);

    /**
     * Records a rejection or a failed attempt; it never confirms the step.
     * @param organizationId organization of the auction
     * @param stepId step identifier
     * @param error error code or short reason, never a secret
     * @param answerEventId event id of the rejection, or {@code null}
     * @param nextAttemptAt when to retry, or {@code null} for no retry
     * @return {@code false} when the step is confirmed and nothing changed
     */
    boolean markFailed(UUID organizationId, Long stepId, String error, UUID answerEventId, LocalDateTime nextAttemptAt);

    /**
     * Records the positive answer of the step.
     * @param organizationId organization of the auction
     * @param stepId step identifier
     * @param answerEventId event id of the answer
     * @return {@code false} when it was already confirmed
     */
    boolean markConfirmed(UUID organizationId, Long stepId, UUID answerEventId);

    /**
     * Lists the unresolved steps of an auction.
     * @param organizationId organization of the auction
     * @param auctionId auction identifier
     * @return its steps not confirmed yet, in registration order
     */
    List<AuctionSettlementStepEntity> findUnresolved(UUID organizationId, UUID auctionId);

    /**
     * Lists the unresolved steps due now ({@code next_attempt_at <= now}).
     * @param limit maximum number of steps
     * @return due steps, the longest overdue first
     */
    List<AuctionSettlementStepEntity> findDue(int limit);

    /**
     * Lists the unresolved steps registered before a cutoff, for operation.
     * @param cutoff registration moment the steps must precede
     * @param limit maximum number of steps
     * @return the oldest unresolved steps first
     */
    List<AuctionSettlementStepEntity> findPendingOlderThan(LocalDateTime cutoff, int limit);

    /**
     * Whether the settlement of the auction is complete: it has a winner
     * resolution, its full step set was registered and every step is
     * confirmed, except a loser charge, which may also have failed for good
     * (decision D3). It fails closed otherwise. This is the guard for declaring
     * the auction {@code CLOSED} (CA6).
     * @param organizationId organization of the auction
     * @param auctionId auction identifier
     * @return {@code true} only when nothing is left to settle
     */
    boolean allResolved(UUID organizationId, UUID auctionId);

    /**
     * Whether every loser step of the auction is settled: its step set was
     * registered, no {@code LOSER_RELEASE} step is left unconfirmed and no
     * {@code LOSER_CHARGE} step is left neither confirmed nor failed. It is
     * the guard for declaring a cancelled auction {@code CANCELLED}, when the
     * winner's own steps are no longer going to be confirmed. It fails closed
     * like {@link #allResolved}.
     * @param organizationId organization of the auction
     * @param auctionId auction identifier
     * @return {@code true} only when no release is left
     */
    boolean allReleasesResolved(UUID organizationId, UUID auctionId);
}
