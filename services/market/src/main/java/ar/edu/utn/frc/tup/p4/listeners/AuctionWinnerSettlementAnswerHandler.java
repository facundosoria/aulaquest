package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import ar.edu.utn.frc.tup.p4.models.AiCreditCharge;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemCreditFailureReason;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import ar.edu.utn.frc.tup.p4.services.AiCreditOrderService;
import ar.edu.utn.frc.tup.p4.services.AuctionSettlementLedger;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionItemDeliveryDispatcher;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionSettlementCloser;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionSettlementLog;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionSettlementRetryPolicy;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionWinnerSettlementMetrics;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionWinnerSettlementMetrics.AnswerOutcome;
import ar.edu.utn.frc.tup.p4.services.impl.SettlingAuctionCanceller;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Applies the Accounting answers about the winner of an auction to its
 * settlement (US #8397, Task #8418; decision D2), inside the transaction that
 * already deduped the event.
 *
 * <p>Charge first, then deliver: {@code HOLD_CONFIRMED} confirms
 * {@code LEDGER_CONFIRM} and writes the prize; {@code ITEM_CREDITED} confirms
 * {@code ITEM_CREDIT} and moves on to {@code RELEASING_LOSERS}; any failure
 * moves the auction to {@code FAILED_SETTLEMENT}, except a failed charge of an
 * auction marked {@code cancel_pending} by the cohort archive, which cancels
 * it (GitHub #357, Task #14266). Locks go bid, auction, step;
 * a confirmed step is terminal, and bids that are not the winner are ignored.
 * Each state change is flushed before the next, because the entity validates
 * persisted changes against the state it was loaded in.</p>
 */
@Component
@RequiredArgsConstructor
public class AuctionWinnerSettlementAnswerHandler {

    /** Error recorded when the prize cannot be delivered. */
    public static final String ITEM_NOT_DELIVERABLE_ERROR = "ITEM_NOT_DELIVERABLE";

    /** Error recorded when a charge rejection carries no reason. */
    static final String DEFAULT_REJECTION = "HOLD_CONFIRM_REJECTED";

    /** Error recorded when an item credit failure carries no reason. */
    static final String DEFAULT_CREDIT_FAILURE = "ITEM_CREDIT_FAILED";

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AuctionWinnerSettlementAnswerHandler.class);

    /** Bids, to lock the winning one. */
    private final AuctionBidRepository bids;

    /** Auctions, to move the settlement along. */
    private final AuctionRepository auctions;

    /** Settlement step persistence, to find the steps of the winning bid. */
    private final AuctionSettlementStepRepository steps;

    /** Ledger that records the attempt, the confirmation or the failure. */
    private final AuctionSettlementLedger ledger;

    /** Writes the prize delivery once the charge is confirmed. */
    private final AuctionItemDeliveryDispatcher itemDelivery;

    /** Answer metrics. */
    private final AuctionWinnerSettlementMetrics metrics;

    /** Retry wait and attempt budget (decision D3). */
    private final AuctionSettlementRetryPolicy retryPolicy;

    /** Closes the auction when the credited prize leaves nothing to release. */
    private final AuctionSettlementCloser closer;

    /** Application clock. */
    private final Clock clock;

    /** Domain service managing AI credit orders. */
    private final AiCreditOrderService aiCreditOrderService;

    /** Cancels a flagged auction whose charge failed (Task #14266). */
    private final SettlingAuctionCanceller settlingCanceller;

    /**
     * The winning bid, locked, with its auction.
     * @param bid winning bid, locked for the transaction
     * @param auction auction the bid won
     */
    private record Winner(AuctionBidEntity bid, AuctionEntity auction) { }

    /**
     * Confirms the charge because Accounting confirmed the winner's hold, then
     * delivers the prize. Only an answer to a sent charge counts.
     *
     * @param organizationId organization the answer was processed under
     * @param bidId bid whose hold was confirmed
     * @param holdId hold named by the answer, which must be the winner's
     * @param answerEventId event id of the {@code HOLD_CONFIRMED} answer
     * @param correlationId command event id the answer correlates to (the charge)
     */
    public void applyHoldConfirmed(UUID organizationId, Long bidId, String holdId, UUID answerEventId, String correlationId) {
        Winner winner = winnerOf(organizationId, bidId, null);
        AuctionSettlementStepEntity step = winner == null ? null : stepOf(organizationId,
                AuctionSettlementStepType.LEDGER_CONFIRM, bidId);
        if (!isAnswerable(step, AuctionSettlementStepType.LEDGER_CONFIRM)) {
            return;
        }
        if (!Objects.equals(winner.bid().getHoldId(), holdId) || !answersTheCharge(step, correlationId)) {
            AuctionSettlementLog.step(LOGGER, Level.WARN, "settlement.answer.ignored", step, "HOLD_CONFIRMED");
            metrics.recordAnswer(AuctionSettlementStepType.LEDGER_CONFIRM, AnswerOutcome.IGNORED);
            return;
        }
        ledger.markConfirmed(organizationId, step.getId(), answerEventId);
        if (winner.auction().getStatus() != AuctionStatus.CONFIRMING_LEDGER) {
            outOfState(AuctionSettlementStepType.LEDGER_CONFIRM, winner.auction());
            return;
        }
        winner.auction().transitionTo(AuctionStatus.CREDITING_ITEM);
        auctions.saveAndFlush(winner.auction());
        metrics.recordAnswer(AuctionSettlementStepType.LEDGER_CONFIRM, AnswerOutcome.CONFIRMED);
        AuctionSettlementLog.step(LOGGER, Level.INFO, "settlement.charge.confirmed", step, null);
        deliverPrize(winner);
    }

    /**
     * Whether a confirmation answers the canonical charge command. Timeout
     * retries preserve its event identity, so a late success is still valid;
     * expiry-extension replies and unrelated commands remain excluded.
     *
     * @param step ledger confirmation step
     * @param correlationId command event id the answer correlates to
     * @return {@code true} when the answer is to be applied
     */
    private static boolean answersTheCharge(AuctionSettlementStepEntity step, String correlationId) {
        return step.getCommandEventId() != null && step.getCommandEventId().toString().equals(correlationId);
    }

    /**
     * Fails the charge because Accounting rejected our confirm command. A
     * rejection that answers another command is ignored.
     *
     * @param organizationId organization the answer was processed under
     * @param bidId bid whose confirm was rejected
     * @param answerEventId event id of the {@code HOLD_REJECTED} answer
     * @param correlationId command event id the rejection answers
     * @param reason rejection code, or {@code null}
     * @param message rejection detail, or {@code null}
     */
    public void applyConfirmRejected(UUID organizationId, Long bidId, UUID answerEventId, String correlationId, String reason,
            String message) {
        Winner winner = winnerOf(organizationId, bidId, null);
        AuctionSettlementStepEntity step = winner == null ? null : stepOf(organizationId,
                AuctionSettlementStepType.LEDGER_CONFIRM, bidId);
        if (!isAnswerable(step, AuctionSettlementStepType.LEDGER_CONFIRM)) {
            return;
        }
        if (step.getCommandEventId() == null || !step.getCommandEventId().toString().equals(correlationId)) {
            metrics.recordAnswer(AuctionSettlementStepType.LEDGER_CONFIRM, AnswerOutcome.IGNORED);
            return;
        }
        fail(winner, step, errorOf(reason, message, DEFAULT_REJECTION), answerEventId, AuctionStatus.CONFIRMING_LEDGER);
    }

    /**
     * Fails the charge because the winner's hold expired or was released
     * before the charge was confirmed. A hold that ends after the charge was
     * confirmed changes nothing.
     *
     * @param organizationId organization the answer was processed under
     * @param bidId bid whose hold ended
     * @param holdId authoritative hold named by the answer
     * @param answerEventId event id of the expiry or release answer
     * @param cause code recorded as the error, such as {@code HOLD_EXPIRED}
     */
    public void applyHoldEnded(UUID organizationId, Long bidId, String holdId, UUID answerEventId, String cause) {
        Winner winner = winnerOf(organizationId, bidId, null);
        if (winner != null && !Objects.equals(winner.bid().getHoldId(), holdId)) {
            metrics.recordAnswer(AuctionSettlementStepType.LEDGER_CONFIRM, AnswerOutcome.IGNORED);
            return;
        }
        AuctionSettlementStepEntity step = winner == null ? null : stepOf(organizationId,
                AuctionSettlementStepType.LEDGER_CONFIRM, bidId);
        if (!isAnswerable(step, AuctionSettlementStepType.LEDGER_CONFIRM)) {
            return;
        }
        fail(winner, step, cause, answerEventId, AuctionStatus.CONFIRMING_LEDGER);
    }

    /**
     * Confirms the prize delivery because Accounting credited the item, and
     * moves the auction to {@code RELEASING_LOSERS}.
     *
     * @param organizationId organization the answer was processed under
     * @param auctionId auction the item was credited for
     * @param bidId winning bid the item was credited to
     * @param answerEventId event id of the {@code ITEM_CREDITED} answer
     */
    public void applyItemCredited(UUID organizationId, UUID auctionId, Long bidId, UUID answerEventId) {
        Winner winner = winnerOf(organizationId, bidId, auctionId);
        AuctionSettlementStepEntity step = winner == null ? null : stepOf(organizationId,
                AuctionSettlementStepType.ITEM_CREDIT, bidId);
        if (!isAnswerable(step, AuctionSettlementStepType.ITEM_CREDIT)) {
            return;
        }
        ledger.markConfirmed(organizationId, step.getId(), answerEventId);
        if (winner.auction().getStatus() != AuctionStatus.CREDITING_ITEM) {
            outOfState(AuctionSettlementStepType.ITEM_CREDIT, winner.auction());
            return;
        }
        winner.auction().transitionTo(AuctionStatus.RELEASING_LOSERS);
        auctions.saveAndFlush(winner.auction());
        closer.closeIfSettled(winner.auction().getId());
        metrics.recordAnswer(AuctionSettlementStepType.ITEM_CREDIT, AnswerOutcome.CONFIRMED);
        AuctionSettlementLog.step(LOGGER, Level.INFO, "settlement.item.credited", step, null);
    }

    /**
     * Fails the prize delivery because Accounting could not credit the item.
     * A {@code TECHNICAL_FAILURE} is transient (tpi-market#427): with attempts
     * left the step is sent again after the retry wait, as when no answer
     * arrives; once they are spent the auction fails as before.
     *
     * @param organizationId organization the answer was processed under
     * @param auctionId auction the item was credited for
     * @param bidId winning bid the item was credited to
     * @param answerEventId event id of the {@code ITEM_CREDIT_FAILED} answer
     * @param reason failure reason, or {@code null}
     */
    public void applyItemCreditFailed(UUID organizationId, UUID auctionId, Long bidId, UUID answerEventId, String reason) {
        Winner winner = winnerOf(organizationId, bidId, auctionId);
        AuctionSettlementStepEntity step = winner == null ? null : stepOf(organizationId,
                AuctionSettlementStepType.ITEM_CREDIT, bidId);
        if (!isAnswerable(step, AuctionSettlementStepType.ITEM_CREDIT)) {
            return;
        }
        String error = errorOf(reason, null, DEFAULT_CREDIT_FAILURE);
        // tpi-market#427: Accounting credited nothing, so a TECHNICAL_FAILURE is
        // retried like a transient cause (a new ITEM_CONFIRMED with a new event_id).
        boolean transientCause = retryPolicy.isTransient(error)
                || ItemCreditFailureReason.fromWireCode(reason).isRetryable();
        fail(winner, step, error, answerEventId, AuctionStatus.CREDITING_ITEM, transientCause);
    }

    /**
     * Writes the prize delivery after the charge. A prize that cannot be
     * delivered fails the item step and the auction; otherwise the attempt is
     * recorded on the step with the command's event id.
     *
     * @param winner the winning bid and its auction, already in {@code CREDITING_ITEM}
     */
    private void deliverPrize(Winner winner) {
        UUID organizationId = winner.auction().getOrganizationId();
        AuctionSettlementStepEntity itemStep = stepOf(organizationId, AuctionSettlementStepType.ITEM_CREDIT,
                winner.bid().getId());
        if (itemStep == null || itemStep.isResolved()) {
            throw new IllegalStateException("The auction " + winner.auction().getId()
                    + " has no pending item credit step to deliver the prize");
        }
        if (winner.auction().getItemSnapshot() != null
                && winner.auction().getItemSnapshot().getItemType() == ItemType.AI_CREDITS) {
            if (aiCreditOrderService != null) {
                aiCreditOrderService.scheduleDelivery(winner.auction().getId(), winner.bid().getHoldId(),
                        AiCreditCharge.of(winner.bid().getHoldOrderId(), winner.bid().getAmount()));
            }
            ledger.markConfirmed(organizationId, itemStep.getId(), null);
            winner.auction().transitionTo(AuctionStatus.RELEASING_LOSERS);
            auctions.saveAndFlush(winner.auction());
            closer.closeIfSettled(winner.auction().getId());
            metrics.recordAnswer(AuctionSettlementStepType.ITEM_CREDIT, AnswerOutcome.CONFIRMED);
            AuctionSettlementLog.step(LOGGER, Level.INFO, "settlement.item.credited", itemStep, null);
            return;
        }
        Optional<UUID> commandId = itemDelivery.dispatch(winner.auction(), winner.bid());
        if (commandId.isPresent()) {
            ledger.recordAttempt(organizationId, itemStep.getId(), commandId.get(),
                    retryPolicy.nextAttemptAt(LocalDateTime.now(clock)));
            return;
        }
        ledger.markFailed(organizationId, itemStep.getId(), ITEM_NOT_DELIVERABLE_ERROR, null, null);
        AuctionSettlementLog.step(LOGGER, Level.WARN, "settlement.step.failed", itemStep,
                ITEM_NOT_DELIVERABLE_ERROR);
        winner.auction().transitionTo(AuctionStatus.FAILED_SETTLEMENT);
        metrics.recordAnswer(AuctionSettlementStepType.ITEM_CREDIT, AnswerOutcome.NOT_DELIVERABLE);
    }

    /**
     * Fails a step and, when the auction is in the state that step runs in,
     * decides between a retry and a failed settlement (decision D3). An
     * auction marked {@code cancel_pending} is cancelled instead, with no
     * retry (GitHub #357, Task #14266). A
     * transient cause with attempts left keeps the auction where it is and
     * schedules the same command again; a definitive rejection, or a transient
     * one with the attempts spent, moves the auction to
     * {@code FAILED_SETTLEMENT} with no next attempt.
     *
     * @param winner the winning bid and its auction
     * @param step the step that failed
     * @param error code or short reason recorded on the step
     * @param answerEventId event id of the answer, or {@code null}
     * @param runningIn state of the auction while the step is awaited
     */
    private void fail(Winner winner, AuctionSettlementStepEntity step, String error, UUID answerEventId,
            AuctionStatus runningIn) {
        fail(winner, step, error, answerEventId, runningIn, retryPolicy.isTransient(error));
    }

    /**
     * Applies a failed answer with the transient decision already taken by
     * the caller, instead of reading it from the retry policy as the
     * five-argument overload does.
     *
     * @param winner the winning bid and its auction
     * @param step the step that failed
     * @param error code or short reason recorded on the step
     * @param answerEventId event id of the answer, or {@code null}
     * @param runningIn state of the auction while the step is awaited
     * @param transientCause whether another attempt may succeed
     */
    private void fail(Winner winner, AuctionSettlementStepEntity step, String error, UUID answerEventId,
            AuctionStatus runningIn, boolean transientCause) {
        boolean awaited = winner.auction().getStatus() == runningIn;
        UUID organizationId = winner.auction().getOrganizationId();
        if (awaited && runningIn == AuctionStatus.CONFIRMING_LEDGER && winner.auction().isCancelPending()) {
            // Cohort archived while charging: nothing was charged, so
            // cancel. Once the charge won, a later ITEM_CREDIT failure
            // keeps the normal FAILED_SETTLEMENT path.
            ledger.markFailed(organizationId, step.getId(), error, answerEventId, null);
            settlingCanceller.cancel(winner.auction());
            metrics.recordAnswer(step.getStepType(), AnswerOutcome.CANCELLED);
            AuctionSettlementLog.step(LOGGER, Level.INFO, "settlement.step.cancelled_by_archive", step,
                    AuctionSettlementLog.code(error));
        } else if (awaited && transientCause && step.hasAttemptsLeft(retryPolicy.getMaxAttempts())) {
            ledger.markFailed(organizationId, step.getId(), error, answerEventId,
                    retryPolicy.nextAttemptAt(LocalDateTime.now(clock)));
            metrics.recordAnswer(step.getStepType(), AnswerOutcome.RETRY_SCHEDULED);
            LOGGER.warn("Auction {} {} failed by a transient cause, retried later: {}", winner.auction().getId(),
                    step.getStepType(), error);
        } else if (awaited) {
            ledger.markFailed(organizationId, step.getId(), error, answerEventId, null);
            winner.auction().transitionTo(AuctionStatus.FAILED_SETTLEMENT);
            metrics.recordAnswer(step.getStepType(), AnswerOutcome.FAILED);
            AuctionSettlementLog.step(LOGGER, Level.WARN, "settlement.step.failed", step,
                    AuctionSettlementLog.code(error));
        } else {
            metrics.recordAnswer(step.getStepType(), AnswerOutcome.IGNORED);
        }
    }

    /**
     * Counts and logs a positive answer applied to a step while the auction was
     * not in the state that moves on.
     *
     * @param stepType step the answer confirmed
     * @param auction the auction left as it was
     */
    private void outOfState(AuctionSettlementStepType stepType, AuctionEntity auction) {
        metrics.recordAnswer(stepType, AnswerOutcome.CONFIRMED_OUT_OF_STATE);
        AuctionSettlementLog.auction(LOGGER, Level.WARN, "settlement.answer.out_of_state", auction.getId(),
                stepType + "_while_" + auction.getStatus(), 0);
    }

    /**
     * Tells whether an answer may be applied to the step, counting why not:
     * no winner step, already confirmed, or a step that never had a command.
     *
     * @param step the step, or {@code null} when the bid is not a winner
     * @param stepType step type, for the metric
     * @return {@code true} when the step is waiting for this answer
     */
    private boolean isAnswerable(AuctionSettlementStepEntity step, AuctionSettlementStepType stepType) {
        if (step == null) {
            metrics.recordAnswer(stepType, AnswerOutcome.IGNORED);
            return false;
        }
        if (step.isResolved()) {
            metrics.recordAnswer(stepType, AnswerOutcome.DUPLICATE);
            return false;
        }
        if (step.getAttempts() == 0 && step.getCommandEventId() == null) {
            metrics.recordAnswer(stepType, AnswerOutcome.IGNORED);
            return false;
        }
        return true;
    }

    /**
     * Locks the bid and loads its auction, only when the bid is the auction's
     * winner.
     *
     * @param organizationId organization the answer was processed under
     * @param bidId bid the answer is about
     * @param expectedAuctionId auction the answer names, or {@code null} when
     *        it names only the bid
     * @return the winner, or {@code null} when the bid is not the winner of
     *         its auction (or of the named one)
     */
    private Winner winnerOf(UUID organizationId, Long bidId, UUID expectedAuctionId) {
        AuctionBidEntity bid = bids.findByOrganizationIdAndIdForUpdate(organizationId, bidId).orElse(null);
        if (bid == null || expectedAuctionId != null && !expectedAuctionId.equals(bid.getAuctionId())) {
            return null;
        }
        AuctionEntity auction = auctions.findById(bid.getAuctionId()).orElse(null);
        return auction == null || !bidId.equals(auction.getWinnerBidId()) ? null : new Winner(bid, auction);
    }

    /**
     * Finds the winner step of a type for the bid.
     *
     * @param organizationId organization of the bid
     * @param stepType kind of step
     * @param bidId winning bid
     * @return the step, or {@code null}
     */
    private AuctionSettlementStepEntity stepOf(UUID organizationId, AuctionSettlementStepType stepType, Long bidId) {
        return steps.findByOrganizationIdAndStepTypeAndBidId(organizationId, stepType, bidId).orElse(null);
    }

    /**
     * Builds the error stored on the step.
     *
     * @param reason code, or {@code null}
     * @param message detail, or {@code null}
     * @param fallback error used when there is no code
     * @return the code and detail, or the fallback
     */
    private static String errorOf(String reason, String message, String fallback) {
        if (reason == null || reason.isBlank()) {
            return fallback;
        }
        return message == null || message.isBlank() ? reason : reason + ": " + message;
    }
}
