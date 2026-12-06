package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionSettlementLedger;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionLoserChargeMetrics;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionLoserChargeMetrics.AnswerOutcome;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionSettlementCloser;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionSettlementLog;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.UUID;

/**
 * Applies the Accounting answers about a losing bid's charge to the bid's
 * {@code LOSER_CHARGE} settlement step (DEC-048, design D5). It is called by
 * {@link AccountingHoldEventHandler} inside the transaction that already
 * deduped the event: for a {@code HOLD_CONFIRMED} or the {@code HOLD_REJECTED}
 * of a confirm command, and for every {@code HOLD_EXPIRED} or
 * {@code HOLD_RELEASED} of an {@code AUCTION_BID}.
 *
 * <p>Only an answer to the step's own command counts, as for the winner's
 * charge. A confirmation confirms the step, even after it failed, because the
 * coins were taken. A rejection or the end of the hold fails it for good: the
 * student keeps the coins and the failed charge counts as settled. Either way
 * the auction is closed when nothing else is left. The bid row is locked
 * before the step is read, the order every loser path uses; the bid status
 * itself belongs to {@link AuctionBidHoldEventHandler}.</p>
 */
@Component
@RequiredArgsConstructor
public class AuctionLoserChargeAnswerHandler {

    /** Error recorded when a rejection carries no reason. */
    static final String DEFAULT_REJECTION = "HOLD_CONFIRM_REJECTED";

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AuctionLoserChargeAnswerHandler.class);

    /** Bids, to lock the one the answer is about. */
    private final AuctionBidRepository bids;

    /** Settlement step persistence, to find the charge of a bid. */
    private final AuctionSettlementStepRepository steps;

    /** Ledger that records the confirmation or the failure. */
    private final AuctionSettlementLedger ledger;

    /** Closes the auction when the answered charge was the last step. */
    private final AuctionSettlementCloser closer;

    /** Answer metrics. */
    private final AuctionLoserChargeMetrics metrics;

    /**
     * Confirms the charge because Accounting confirmed the loser's hold.
     *
     * @param organizationId organization the answer was processed under
     * @param bidId bid whose hold was confirmed
     * @param holdId hold named by the answer, or {@code null}
     * @param answerEventId event id of the {@code HOLD_CONFIRMED} answer
     * @param correlationId command event id the answer correlates to
     */
    public void applyHoldConfirmed(UUID organizationId, Long bidId, String holdId, UUID answerEventId,
            String correlationId) {
        AuctionSettlementStepEntity step = lockedChargeOf(organizationId, bidId);
        if (step == null) {
            metrics.recordAnswer(AnswerOutcome.IGNORED);
            return;
        }
        if (step.isResolved()) {
            metrics.recordAnswer(AnswerOutcome.DUPLICATE);
            return;
        }
        if (!answersTheCharge(step, correlationId) || !isItsHold(step, holdId)) {
            ignore(step, "HOLD_CONFIRMED");
            return;
        }
        boolean late = step.getStatus() == AuctionSettlementStepStatus.FAILED;
        ledger.markConfirmed(organizationId, step.getId(), answerEventId);
        closer.closeIfSettled(step.getAuctionId());
        metrics.recordAnswer(late ? AnswerOutcome.CONFIRMED_LATE : AnswerOutcome.CONFIRMED);
        AuctionSettlementLog.step(LOGGER, late ? Level.WARN : Level.INFO, "settlement.charge.confirmed", step,
                late ? "AFTER_FAILURE" : null);
    }

    /**
     * Fails the charge for good because Accounting rejected our confirm
     * command. A rejection of another command is ignored.
     *
     * @param organizationId organization the answer was processed under
     * @param bidId bid whose charge was rejected
     * @param answerEventId event id of the {@code HOLD_REJECTED} answer
     * @param correlationId command event id the rejection answers
     * @param reason rejection code, or {@code null}
     * @param message rejection detail, or {@code null}
     */
    public void applyConfirmRejected(UUID organizationId, Long bidId, UUID answerEventId, String correlationId,
            String reason, String message) {
        AuctionSettlementStepEntity step = lockedChargeOf(organizationId, bidId);
        if (isAnswered(step)) {
            return;
        }
        if (!answersTheCharge(step, correlationId)) {
            ignore(step, "HOLD_REJECTED");
            return;
        }
        fail(step, errorOf(reason, message), answerEventId, AnswerOutcome.REJECTED);
    }

    /**
     * Fails the charge for good because the loser's hold expired or was
     * released before it was charged, whether the command was sent or not.
     * The caller already locked the bid and stored the observation.
     *
     * @param organizationId organization the answer was processed under
     * @param bidId bid whose hold ended
     * @param holdId hold named by the answer
     * @param answerEventId event id of the expiry or release answer
     * @param cause code recorded as the error, such as {@code HOLD_EXPIRED}
     */
    public void applyHoldEnded(UUID organizationId, Long bidId, String holdId, UUID answerEventId, String cause) {
        AuctionSettlementStepEntity step = lockedChargeOf(organizationId, bidId);
        if (isAnswered(step)) {
            return;
        }
        if (!isItsHold(step, holdId)) {
            ignore(step, cause);
            return;
        }
        fail(step, cause, answerEventId, AnswerOutcome.HOLD_ENDED);
    }

    /**
     * Records the final failure, tries to close the auction and reports it.
     *
     * @param step charge still waiting for its answer
     * @param error code or short reason recorded on the step
     * @param answerEventId event id of the answer
     * @param outcome metric outcome
     */
    private void fail(AuctionSettlementStepEntity step, String error, UUID answerEventId, AnswerOutcome outcome) {
        ledger.markFailed(step.getOrganizationId(), step.getId(), error, answerEventId, null);
        closer.closeIfSettled(step.getAuctionId());
        metrics.recordAnswer(outcome);
        AuctionSettlementLog.step(LOGGER, Level.WARN, "settlement.charge.failed", step,
                AuctionSettlementLog.code(error));
    }

    /**
     * Tells whether a failing answer has nothing left to do, counting why:
     * the bid has no charge, or the charge is already confirmed or failed.
     *
     * @param step the charge, or {@code null}
     * @return {@code true} when the answer must change nothing
     */
    private boolean isAnswered(AuctionSettlementStepEntity step) {
        if (step == null) {
            metrics.recordAnswer(AnswerOutcome.IGNORED);
            return true;
        }
        if (step.isResolved() || step.getStatus() == AuctionSettlementStepStatus.FAILED) {
            metrics.recordAnswer(AnswerOutcome.DUPLICATE);
            return true;
        }
        return false;
    }

    /**
     * Counts and logs an answer that belongs to another command or hold.
     *
     * @param step the charge left as it was
     * @param answer kind of answer
     */
    private void ignore(AuctionSettlementStepEntity step, String answer) {
        metrics.recordAnswer(AnswerOutcome.IGNORED);
        AuctionSettlementLog.step(LOGGER, Level.WARN, "settlement.answer.ignored", step, answer);
    }

    /**
     * Locks the bid, then finds its charge.
     *
     * @param organizationId organization of the bid
     * @param bidId bid identifier
     * @return its charge, or {@code null} when the bid is not a charged loser
     */
    private AuctionSettlementStepEntity lockedChargeOf(UUID organizationId, Long bidId) {
        bids.findByOrganizationIdAndIdForUpdate(organizationId, bidId);
        return steps.findByOrganizationIdAndStepTypeAndBidId(organizationId,
                AuctionSettlementStepType.LOSER_CHARGE, bidId).orElse(null);
    }

    /**
     * Whether the answer correlates to the command sent for the charge.
     * Replays keep the command id, so a late answer still counts.
     *
     * @param step loser charge step
     * @param correlationId command event id the answer correlates to
     * @return {@code true} when the answer is to be applied
     */
    private static boolean answersTheCharge(AuctionSettlementStepEntity step, String correlationId) {
        return step.getCommandEventId() != null && step.getCommandEventId().toString().equals(correlationId);
    }

    /**
     * Whether the answer names the charged hold; an answer without a hold
     * id is taken by its correlation alone.
     *
     * @param step loser charge step
     * @param holdId hold named by the answer, or {@code null}
     * @return {@code true} unless both holds are known and differ
     */
    private static boolean isItsHold(AuctionSettlementStepEntity step, String holdId) {
        return holdId == null || step.getHoldId() == null || Objects.equals(step.getHoldId(), holdId);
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
