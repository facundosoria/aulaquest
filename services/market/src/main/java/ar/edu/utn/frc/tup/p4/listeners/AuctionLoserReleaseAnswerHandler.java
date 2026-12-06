package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.entities.AuctionHoldReleaseObservationEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionHoldReleaseObservationRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionSettlementLedger;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionSettlementCloser;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionSettlementRetryPolicy;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionLoserReleaseMetrics;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionLoserReleaseMetrics.AnswerOutcome;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionSettlementLog;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

/**
 * Applies the Accounting answers about a bid's hold release to the bid's
 * {@code LOSER_RELEASE} settlement step (US #8397, Task #8419). It is called
 * by {@link AccountingHoldEventHandler} inside the transaction that already
 * deduped the event, for every {@code HOLD_RELEASED} or {@code HOLD_EXPIRED}
 * of an {@code AUCTION_BID} (correlated to a release command, or resolved by
 * {@code hold_id}) and for the rejection of a release command.
 *
 * <p>It only moves the step: it never changes the bid or the auction, so an
 * answer that arrives after the auction was cancelled or closed is recorded
 * without reopening anything. A step already confirmed is terminal, which
 * makes a repeated answer harmless. Whether the bid itself is marked released
 * belongs to the bidding task (#8412), through
 * {@link AuctionBidHoldEventHandler}.</p>
 */
@Component
@RequiredArgsConstructor
public class AuctionLoserReleaseAnswerHandler {

    /** Error recorded when a rejection carries no reason. */
    static final String DEFAULT_REJECTION = "HOLD_RELEASE_REJECTED";

    /** Length of the stored reason. */
    private static final int REASON_LENGTH = 100;

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AuctionLoserReleaseAnswerHandler.class);

    /** Settlement step persistence, to find the release of a bid. */
    private final AuctionSettlementStepRepository steps;

    /** Ledger that records the confirmation or the failure. */
    private final AuctionSettlementLedger ledger;

    /** Answer metrics. */
    private final AuctionLoserReleaseMetrics metrics;

    /** Releases seen for a hold, kept even when the step does not exist yet. */
    private final AuctionHoldReleaseObservationRepository observations;

    /** Bids, to lock the one whose release is observed. */
    private final AuctionBidRepository bids;

    /** Retry wait and transient causes (decision D3). */
    private final AuctionSettlementRetryPolicy retryPolicy;

    /** Closes the auction when the confirmed release was the last step. */
    private final AuctionSettlementCloser closer;

    /** Application clock. */
    private final Clock clock;

    /**
     * Confirms the loser release of the bid because its hold was released.
     * When no command was sent for the step, Accounting released the hold on
     * its own: the step records that answer as its only attempt (a synthetic
     * one, {@code attempts = 1} and {@code command_event_id = answer_event_id},
     * since V18 requires {@code attempts > 0} to confirm) and is confirmed.
     *
     * <p>The bid row is locked first and held until the transaction ends; the
     * dispatcher takes the same lock, so an observation and a dispatch for
     * one bid never interleave. The release is stored as an observation by
     * hold even when the step does not exist yet, so the dispatcher confirms
     * the step from it later instead of sending a second release. The first
     * observation of a hold is kept.</p>
     *
     * @param organizationId organization the answer is processed under; the bid and
     *     its step are read only inside it
     * @param bidId bid whose hold was released
     * @param holdId released hold
     * @param answerEventId event id of the {@code HOLD_RELEASED} answer
     * @param reason release reason carried by the answer, or {@code null}
     */
    public void applyReleased(UUID organizationId, Long bidId, String holdId, UUID answerEventId, String reason) {
        confirmFromHoldEnd(organizationId, bidId, holdId, answerEventId, reason);
    }

    /**
     * Confirms the loser release of the bid because its hold expired: for a
     * losing bid an expiry counts as the hold being released, so it is
     * recorded exactly like {@link #applyReleased}, with
     * {@link AuctionHoldReleaseObservationEntity#EXPIRED_REASON} as the
     * observation reason, and no release command is ever sent for it. A step
     * already failed as {@code BID_ALREADY_RELEASED} is confirmed too.
     *
     * <p>Only the {@code LOSER_RELEASE} step is touched. An expired hold of
     * the winning bid is a separate pending decision and is not handled here:
     * the {@code ITEM_CREDIT} and {@code LEDGER_CONFIRM} steps are never
     * moved by it.</p>
     *
     * @param organizationId organization the answer is processed under
     * @param bidId bid whose hold expired
     * @param holdId expired hold
     * @param answerEventId event id of the {@code HOLD_EXPIRED} answer
     */
    public void applyExpired(UUID organizationId, Long bidId, String holdId, UUID answerEventId) {
        confirmFromHoldEnd(organizationId, bidId, holdId, answerEventId,
                AuctionHoldReleaseObservationEntity.EXPIRED_REASON);
    }

    /**
     * Records the end of a bid's hold as an observation and confirms the
     * bid's loser release step from it.
     *
     * @param organizationId organization the answer is processed under
     * @param bidId bid whose hold ended
     * @param holdId ended hold
     * @param answerEventId event id of the answer
     * @param reason release reason, or the expiry reason, or {@code null}
     */
    private void confirmFromHoldEnd(UUID organizationId, Long bidId, String holdId, UUID answerEventId,
            String reason) {
        bids.findByOrganizationIdAndIdForUpdate(organizationId, bidId);
        observe(organizationId, bidId, holdId, answerEventId, reason);
        Optional<AuctionSettlementStepEntity> found = releaseOf(organizationId, bidId);
        if (found.isEmpty()) {
            metrics.recordAnswer(AnswerOutcome.IGNORED);
            return;
        }
        AuctionSettlementStepEntity step = found.get();
        if (step.isResolved()) {
            metrics.recordAnswer(AnswerOutcome.DUPLICATE);
            return;
        }
        boolean byAccounting = step.getAttempts() == 0 && step.getCommandEventId() == null;
        if (byAccounting) {
            ledger.recordAttempt(organizationId, step.getId(), answerEventId, null);
        }
        ledger.markConfirmed(organizationId, step.getId(), answerEventId);
        closer.closeIfSettled(step.getAuctionId());
        metrics.recordAnswer(byAccounting ? AnswerOutcome.CONFIRMED_BY_ACCOUNTING : AnswerOutcome.CONFIRMED);
        AuctionSettlementLog.step(LOGGER, Level.INFO, "settlement.release.confirmed", step,
                byAccounting ? "BY_ACCOUNTING" : null);
    }

    /**
     * Persists the release seen for the hold unless one is already kept. The
     * insert is atomic in the database, so the first observation wins.
     *
     * @param organizationId organization of the bid
     * @param bidId bid that held it
     * @param holdId released hold, ignored when {@code null}
     * @param answerEventId event id of the answer
     * @param reason release reason, or {@code null}
     */
    private void observe(UUID organizationId, Long bidId, String holdId, UUID answerEventId, String reason) {
        if (holdId != null) {
            observations.insertIfAbsent(organizationId, holdId, bidId, answerEventId, truncated(reason),
                    LocalDateTime.now(clock));
        }
    }

    /**
     * Fits the reason to its column.
     *
     * @param reason release reason, or {@code null}
     * @return the reason cut to the column length
     */
    private static String truncated(String reason) {
        return reason == null || reason.length() <= REASON_LENGTH ? reason : reason.substring(0, REASON_LENGTH);
    }

    /**
     * Fails the loser release of the bid because Accounting rejected our
     * release command. A transient cause schedules the same release again
     * (decision D3); a definitive one leaves the step failed. A rejection
     * that answers another command is ignored.
     *
     * @param organizationId organization the answer is processed under
     * @param bidId bid whose release was rejected
     * @param answerEventId event id of the {@code HOLD_REJECTED} answer
     * @param correlationId command event id the rejection answers
     * @param reason rejection code, or {@code null}
     * @param message rejection detail, or {@code null}
     */
    public void applyRejected(UUID organizationId, Long bidId, UUID answerEventId, String correlationId,
            String reason, String message) {
        Optional<AuctionSettlementStepEntity> found = releaseOf(organizationId, bidId);
        if (found.isEmpty()) {
            metrics.recordAnswer(AnswerOutcome.IGNORED);
            return;
        }
        AuctionSettlementStepEntity step = found.get();
        if (step.isResolved()) {
            metrics.recordAnswer(AnswerOutcome.DUPLICATE);
            return;
        }
        if (step.getCommandEventId() == null || !step.getCommandEventId().toString().equals(correlationId)) {
            metrics.recordAnswer(AnswerOutcome.IGNORED);
            return;
        }
        String error = errorOf(reason, message);
        boolean retry = retryPolicy.isTransient(error);
        ledger.markFailed(organizationId, step.getId(), error, answerEventId,
                retry ? retryPolicy.nextAttemptAt(LocalDateTime.now(clock)) : null);
        metrics.recordAnswer(AnswerOutcome.REJECTED);
        AuctionSettlementLog.step(LOGGER, Level.WARN, "settlement.release.rejected", step,
                AuctionSettlementLog.code(reason));
    }

    /**
     * Finds the loser release step of a bid.
     *
     * @param organizationId organization of the bid
     * @param bidId bid identifier
     * @return its step, or empty when the bid is not a settled loser
     */
    private Optional<AuctionSettlementStepEntity> releaseOf(UUID organizationId, Long bidId) {
        return steps.findByOrganizationIdAndStepTypeAndBidId(organizationId,
                AuctionSettlementStepType.LOSER_RELEASE, bidId);
    }

    /**
     * Builds the error stored on the step from the rejection.
     *
     * @param reason rejection code, or {@code null}
     * @param message rejection detail, or {@code null}
     * @return the code and detail, or a default when there is no code
     */
    private static String errorOf(String reason, String message) {
        if (reason == null || reason.isBlank()) {
            return DEFAULT_REJECTION;
        }
        return message == null || message.isBlank() ? reason : reason + ": " + message;
    }
}
