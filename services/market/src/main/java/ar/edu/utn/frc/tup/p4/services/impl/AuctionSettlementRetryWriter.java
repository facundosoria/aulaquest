package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldConfirmRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldExpiryExtendRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.AiCreditOrderEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.listeners.AuctionWinnerSettlementAnswerHandler;
import ar.edu.utn.frc.tup.p4.models.AiCreditCharge;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.services.AiCreditOrderService;
import ar.edu.utn.frc.tup.p4.services.AuctionBidReleaser;
import ar.edu.utn.frc.tup.p4.services.AuctionSettlementLedger;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionSettlementRetryMetrics.RetryOutcome;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Persistent winner-step recovery (US #8397, Task #8419; decision D3).
 * Hold timeouts retain the canonical event id so Accounting replays its stored
 * answer. Item retries use a new event id and the same frozen order/snapshot:
 * Accounting locks account/order and answers with the existing item.
 * The attempt and transport row are persisted in one transaction.
 *
 * <p>The winning bid is locked before reading the auction and step, matching
 * answer handlers and serializing with administration's bidder locks. The
 * step must still be due and the auction must await it. Confirmed steps are
 * terminal, and no hold is created. Exhaustion records
 * {@value #EXHAUSTED_ERROR} and fails settlement, preserving pending holds
 * for an audited administrator decision (D2.4).</p>
 */
@Component
@RequiredArgsConstructor
public class AuctionSettlementRetryWriter {

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AuctionSettlementRetryWriter.class);

    /** Error recorded when the attempts of a step ran out. */
    public static final String EXHAUSTED_ERROR = "RETRIES_EXHAUSTED";

    /** Error recorded when a step in flight got no answer. */
    public static final String NO_ANSWER_ERROR = "NO_ANSWER";

    /** Statuses a step can be retried from. */
    private static final Set<AuctionSettlementStepStatus> RETRYABLE =
            EnumSet.of(AuctionSettlementStepStatus.PENDING, AuctionSettlementStepStatus.IN_FLIGHT, AuctionSettlementStepStatus.FAILED);

    /** Auction aggregate persistence. */
    private final AuctionRepository auctions;

    /** Stored bids, to lock the winning one and read its hold. */
    private final AuctionBidRepository bids;

    /** Settlement step persistence. */
    private final AuctionSettlementStepRepository steps;

    /** Ledger that records the attempt or the exhaustion on the step. */
    private final AuctionSettlementLedger ledger;

    /** Port that writes the bank commands to the outbox. */
    private final BankHoldClient bankHoldClient;

    /** Writes the prize delivery to the outbox. */
    private final AuctionItemDeliveryDispatcher itemDelivery;

    /** Lifetime of the winner's hold after the extension. */
    private final AuctionHoldTtlPolicy holdTtlPolicy;

    /** Retry wait and attempt budget. */
    private final AuctionSettlementRetryPolicy retryPolicy;

    /** Application clock. */
    private final Clock clock;

    /** Replays a hold command's identity when its outcome is unknown. */
    private final AuctionSettlementCommandReplay commandReplay;
    /** Domain service managing the AI credit lifecycle. */
    private final AiCreditOrderService aiCreditOrderService;
    /** Course catalog offer persistence to resolve capacity pools. */
    private final CourseCatalogOfferRepository offerRepository;
    /** Releaser to release bid holds without debit. */
    private final AuctionBidReleaser releaser;
    /** Closer to close the auction when settlement is complete. */
    private final AuctionSettlementCloser closer;

    /**
     * Sends the step's command again when it is still a due retry, or fails the
     * auction when the attempts ran out.
     *
     * @param organizationId organization of the step's auction; the step, its bid and
     *     its auction are read only inside it
     * @param stepId winner step to retry
     * @return what the transaction did
     */
    @Transactional
    public RetryOutcome retry(UUID organizationId, Long stepId) {
        Long bidId = steps.findBidIdByOrganizationIdAndId(organizationId, stepId).orElse(null);
        AuctionBidEntity bid = bidId == null ? null
                : bids.findByOrganizationIdAndIdForUpdate(organizationId, bidId).orElse(null);
        AuctionSettlementStepEntity step = bid == null ? null
                : steps.findByOrganizationIdAndId(organizationId, stepId).orElse(null);
        AuctionEntity auction = step == null ? null
                : auctions.findByOrganizationIdAndId(organizationId, step.getAuctionId()).orElse(null);
        LocalDateTime now = LocalDateTime.now(clock);
        if (auction == null || !isDue(step, now) || auction.getStatus() != awaitedState(step)
                || !bid.getId().equals(auction.getWinnerBidId())) {
            return RetryOutcome.SKIPPED;
        }
        if (!step.hasAttemptsLeft(retryPolicy.getMaxAttempts())) {
            exhaust(auction, step);
            return RetryOutcome.EXHAUSTED;
        }
        if (step.getStepType() == AuctionSettlementStepType.LEDGER_CONFIRM
                && step.getCommandEventId() != null && step.getAnswerEventId() == null) {
            commandReplay.replay(step.getCommandEventId());
            ledger.recordAttempt(organizationId, step.getId(), step.getCommandEventId(),
                    retryPolicy.nextAttemptAt(now));
            return RetryOutcome.RETRIED;
        }
        if (step.getStepType() == AuctionSettlementStepType.LEDGER_CONFIRM) {
            return resendCharge(auction, bid, step, now);
        }
        return resendDelivery(auction, bid, step, now);
    }

    /**
     * Extends the pending holds of the auction: always the request of the
     * auction id, which also reaches every first-entry hold, and a second one
     * with the winner's own order id when its hold was requested with another.
     *
     * @param routing winner's routing
     * @param auction auction being settled
     * @param bid winning bid
     * @param expiry new expiry
     */
    private void extendHolds(SagaRouting routing, AuctionEntity auction, AuctionBidEntity bid,
            Instant expiry) {
        bankHoldClient.extendHoldsExpiry(routing, new HoldExpiryExtendRequestDto(
                auction.getId().toString(), bid.getCourseId(), expiry), UUID.randomUUID());
        if (!auction.getId().equals(bid.getHoldOrderId())) {
            bankHoldClient.extendHoldsExpiry(routing, new HoldExpiryExtendRequestDto(
                    bid.getHoldOrderId().toString(), bid.getCourseId(), expiry), UUID.randomUUID());
        }
    }

    /**
     * Sends the extension and the charge of the winner's hold again.
     *
     * @param auction auction being settled, in {@code CONFIRMING_LEDGER}
     * @param bid winning bid, locked
     * @param step ledger confirmation step
     * @param now moment of the retry
     * @return what the transaction did
     */
    private RetryOutcome resendCharge(AuctionEntity auction, AuctionBidEntity bid, AuctionSettlementStepEntity step,
            LocalDateTime now) {
        String holdId = step.getHoldId() != null ? step.getHoldId() : bid.getHoldId();
        if (!bid.getStatus().isConfirmed() || holdId == null || holdId.isBlank()) {
            ledger.markFailed(auction.getOrganizationId(), step.getId(),
                    AuctionWinnerSettlementWriter.WINNER_HOLD_UNAVAILABLE_ERROR, null, null);
            auction.transitionTo(AuctionStatus.FAILED_SETTLEMENT);
            auctions.saveAndFlush(auction);
            return RetryOutcome.HOLD_UNAVAILABLE;
        }
        if (auction.getItemSnapshot() != null && auction.getItemSnapshot().getItemType() == ItemType.AI_CREDITS) {
            RetryOutcome aiOutcome = handleAiCreditsChargeRetry(auction, step, now);
            if (aiOutcome != null) {
                return aiOutcome;
            }
        }
        SagaRouting routing = SagaRouting.auctionBid(bid.getId(), bid.getStudentId(), bid.getCourseId(),
                bid.getOrganizationId());
        holdTtlPolicy.settlementExtension(auction.getEndsAt(), now, clock.getZone()).ifPresentOrElse(
                expiry -> extendHolds(routing, auction, bid, expiry),
                () -> AuctionSettlementLog.step(LOGGER, Level.DEBUG, "settlement.hold_extension.skipped",
                        step, "early_close"));
        UUID commandId = UUID.randomUUID();
        bankHoldClient.confirmHold(routing, new BankHoldConfirmRequestDto(null, holdId), commandId);
        ledger.recordAttempt(auction.getOrganizationId(), step.getId(), commandId, retryPolicy.nextAttemptAt(now));
        return RetryOutcome.RETRIED;
    }

    /**
     * Decides the AI credits charge from the reservation stored before this
     * transaction by {@link AuctionAiCreditsReservation}; no LLM call here.
     *
     * @param auction auction being settled
     * @param step ledger confirmation step
     * @param now moment of the retry
     * @return the outcome when the charge is not sent, or {@code null} to charge
     */
    private RetryOutcome handleAiCreditsChargeRetry(AuctionEntity auction, AuctionSettlementStepEntity step,
            LocalDateTime now) {
        if (aiCreditOrderService == null) {
            return null;
        }
        CourseCatalogOfferEntity offer = (auction.getSourceOfferId() != null && offerRepository != null)
                ? offerRepository.findById(auction.getSourceOfferId()).orElse(null) : null;
        if (offer == null || offer.getCapacityPoolId() == null) {
            return failAiCreditsRetry(auction, step, "CAPACITY_POOL_CLOSED");
        }
        AiCreditOrderEntity aiOrder = aiCreditOrderService.findByLlmOrderId(auction.getId()).orElse(null);
        return switch (AuctionAiCreditsReservation.verdictOf(aiOrder)) {
            case WAIT -> {
                ledger.markFailed(auction.getOrganizationId(), step.getId(), "LLM_RESERVATION_UNKNOWN", null,
                        retryPolicy.nextAttemptAt(now));
                yield RetryOutcome.RETRIED;
            }
            case REJECTED -> failAiCreditsRetry(auction, step, "AI_CREDITS_UNAVAILABLE");
            case RESTRICTED -> failAiCreditsRetry(auction, step, "CAPACITY_POOL_RESTRICTED");
            case CHARGE -> null;
        };
    }

    /**
     * Schedules the release of the auction's AI credits reservation, if any;
     * LLM checks the winner's hold and delivers instead when it was charged.
     *
     * @param auction auction failing its settlement
     * @param holdId winner's hold, so LLM can verify it was not charged
     */
    private void releaseAiCreditsReservation(AuctionEntity auction, String holdId) {
        if (aiCreditOrderService != null && auction.getItemSnapshot() != null
                && auction.getItemSnapshot().getItemType() == ItemType.AI_CREDITS) {
            aiCreditOrderService.scheduleCancellation(auction.getId(), holdId);
        }
    }

    private RetryOutcome failAiCreditsRetry(AuctionEntity auction, AuctionSettlementStepEntity step, String error) {
        releaseAiCreditsReservation(auction, step.getHoldId());
        if (releaser != null) {
            releaser.releaseBidHolds(auction, BankHoldReleaseReason.AUCTION_CANCELLED);
        }
        ledger.markFailed(auction.getOrganizationId(), step.getId(), error, null, null);
        auction.transitionTo(AuctionStatus.FAILED_SETTLEMENT);
        auctions.saveAndFlush(auction);
        return RetryOutcome.HOLD_UNAVAILABLE;
    }

    /**
     * Sends the prize delivery again; a prize that cannot be delivered fails
     * the step and the auction.
     *
     * @param auction auction being settled, in {@code CREDITING_ITEM}
     * @param bid winning bid, locked
     * @param step item credit step
     * @param now moment of the retry
     * @return what the transaction did
     */
    private RetryOutcome resendDelivery(AuctionEntity auction, AuctionBidEntity bid,
            AuctionSettlementStepEntity step, LocalDateTime now) {
        if (auction.getItemSnapshot() != null && auction.getItemSnapshot().getItemType() == ItemType.AI_CREDITS) {
            if (aiCreditOrderService != null) {
                aiCreditOrderService.scheduleDelivery(auction.getId(), bid.getHoldId(),
                        AiCreditCharge.of(bid.getHoldOrderId(), bid.getAmount()));
            }
            ledger.markConfirmed(auction.getOrganizationId(), step.getId(), null);
            auction.transitionTo(AuctionStatus.RELEASING_LOSERS);
            auctions.saveAndFlush(auction);
            if (closer != null) {
                closer.closeIfSettled(auction.getId());
            }
            return RetryOutcome.RETRIED;
        }
        Optional<UUID> commandId = itemDelivery.dispatch(auction, bid);
        if (commandId.isPresent()) {
            ledger.recordAttempt(auction.getOrganizationId(), step.getId(), commandId.get(),
                    retryPolicy.nextAttemptAt(now));
            return RetryOutcome.RETRIED;
        }
        ledger.markFailed(auction.getOrganizationId(), step.getId(),
                AuctionWinnerSettlementAnswerHandler.ITEM_NOT_DELIVERABLE_ERROR, null, null);
        auction.transitionTo(AuctionStatus.FAILED_SETTLEMENT);
        auctions.saveAndFlush(auction);
        return RetryOutcome.NOT_DELIVERABLE;
    }

    /**
     * Fails the step for good and the auction with it.
     *
     * @param auction auction waiting for the step
     * @param step step whose attempts ran out
     */
    private void exhaust(AuctionEntity auction, AuctionSettlementStepEntity step) {
        releaseAiCreditsReservation(auction, step.getHoldId());
        String cause = step.getLastError() == null ? NO_ANSWER_ERROR : step.getLastError();
        ledger.markFailed(auction.getOrganizationId(), step.getId(), EXHAUSTED_ERROR + ": " + cause,
                step.getAnswerEventId(), null);
        auction.transitionTo(AuctionStatus.FAILED_SETTLEMENT);
        auctions.saveAndFlush(auction);
    }

    /**
     * State of the auction while a winner step is awaited.
     *
     * @param step winner step
     * @return {@code CONFIRMING_LEDGER} for the charge, {@code CREDITING_ITEM}
     *         for the delivery, {@code null} for any other step
     */
    private static AuctionStatus awaitedState(AuctionSettlementStepEntity step) {
        return switch (step.getStepType()) {
            case LEDGER_CONFIRM -> AuctionStatus.CONFIRMING_LEDGER;
            case ITEM_CREDIT -> AuctionStatus.CREDITING_ITEM;
            case LOSER_RELEASE, LOSER_CHARGE -> null;
        };
    }

    /**
     * Whether the step is a winner retry to send now: in flight or failed with
     * a next attempt that is due. A pending or confirmed step never is, nor a
     * loser step: the loser sweep sends releases and charges, and a failed
     * charge is final (decision D3).
     *
     * @param step step read in this transaction
     * @param now moment of the retry
     * @return {@code true} when a command may be sent again
     */
    private static boolean isDue(AuctionSettlementStepEntity step, LocalDateTime now) {
        return !step.getStepType().isPerLosingBid() && RETRYABLE.contains(step.getStatus())
                && step.getNextAttemptAt() != null && !step.getNextAttemptAt().isAfter(now);
    }
}
