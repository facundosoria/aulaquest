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
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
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
import ar.edu.utn.frc.tup.p4.services.impl.AuctionWinnerSettlementMetrics.StartOutcome;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.UUID;

/**
 * Short write transaction that starts the winner settlement of one auction
 * (US #8397, Task #8418; decision D2: charge first, then deliver). In a single
 * transaction it moves the auction from {@code EVALUATING_WINNER} to
 * {@code CONFIRMING_LEDGER}, marks the winning bid {@code WINNING}, writes to
 * the outbox the extension of the hold expiry (D2.2) and the
 * {@code HOLD_CONFIRM_REQUESTED} of the winner's hold, and records the attempt
 * on the {@code LEDGER_CONFIRM} step with the command's event id.
 *
 * <p>The winning bid row is locked first and held until commit; every answer
 * handler takes the same lock before the auction and the steps, so the order
 * is always bid, auction, step. The auction is then reloaded and must still be
 * the version the sweep read, and the step must still be pending. A winner
 * whose hold is already gone is never charged: the step fails and the auction
 * goes to {@code FAILED_SETTLEMENT} in the same transaction. Each state change
 * is flushed on its own because the entity validates every persisted change
 * against the state it was loaded in.</p>
 */
@Component
@RequiredArgsConstructor
public class AuctionWinnerSettlementWriter {

    /** Error recorded when the winner's hold cannot be charged. */
    public static final String WINNER_HOLD_UNAVAILABLE_ERROR = "WINNER_HOLD_UNAVAILABLE";

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AuctionWinnerSettlementWriter.class);

    /** Auction aggregate persistence. */
    private final AuctionRepository auctions;
    /** Stored bids, for the winner's hold and routing. */
    private final AuctionBidRepository bids;
    /** Settlement step persistence. */
    private final AuctionSettlementStepRepository steps;
    /** Ledger that records the attempt or the failure on the step. */
    private final AuctionSettlementLedger ledger;
    /** Port that writes the bank commands to the outbox. */
    private final BankHoldClient bankHoldClient;
    /** Lifetime of the winner's hold after the extension. */
    private final AuctionHoldTtlPolicy holdTtlPolicy;
    /** Retry wait, so an unanswered charge is sent again (decision D3). */
    private final AuctionSettlementRetryPolicy retryPolicy;
    /** Application clock. */
    private final Clock clock;
    /** Domain service managing the AI credit lifecycle. */
    private final AiCreditOrderService aiCreditOrderService;
    /** Course catalog offer persistence to resolve capacity pools. */
    private final CourseCatalogOfferRepository offerRepository;
    /** Releaser to release bid holds without debit. */
    private final AuctionBidReleaser releaser;
    /** Push signal of the staff bids table (tpi-market#445). */
    private final AuctionBidsResourceSignal bidsSignal;

    /**
     * Starts the settlement when the auction is still the one the sweep read.
     * A concurrent change that already moved the row makes the flush fail with
     * an optimistic locking exception, which rolls the commands back.
     *
     * @param organizationId organization of the auction, as the sweep read it
     * @param auctionId auction identifier
     * @param expectedVersion version the sweep read
     * @return what the transaction did
     */
    @Transactional
    public StartOutcome start(UUID organizationId, UUID auctionId, long expectedVersion) {
        Long winnerBidId = auctions.findWinnerBidIdById(auctionId).orElse(null);
        AuctionBidEntity bid = winnerBidId == null ? null
                : bids.findByOrganizationIdAndIdForUpdate(organizationId, winnerBidId).orElse(null);
        AuctionEntity auction = bid == null ? null : auctions.findById(auctionId)
                .filter(found -> organizationId.equals(found.getOrganizationId())).orElse(null);
        if (auction == null || auction.getStatus() != AuctionStatus.EVALUATING_WINNER
                || !Objects.equals(auction.getVersion(), expectedVersion)
                || !winnerBidId.equals(auction.getWinnerBidId())) {
            return StartOutcome.SKIPPED;
        }
        AuctionSettlementStepEntity ledgerStep = steps
                .findByOrganizationIdAndStepTypeAndBidId(organizationId, AuctionSettlementStepType.LEDGER_CONFIRM,
                        winnerBidId).orElse(null);
        if (ledgerStep == null || ledgerStep.getStatus() != AuctionSettlementStepStatus.PENDING) {
            return StartOutcome.SKIPPED;
        }
        auction.transitionTo(AuctionStatus.CONFIRMING_LEDGER);
        auctions.saveAndFlush(auction);
        if (!bid.getStatus().isConfirmed() || bid.getHoldId() == null || bid.getHoldId().isBlank()) {
            ledger.markFailed(organizationId, ledgerStep.getId(), WINNER_HOLD_UNAVAILABLE_ERROR, null, null);
            AuctionSettlementLog.step(LOGGER, Level.WARN, "settlement.step.failed", ledgerStep,
                    WINNER_HOLD_UNAVAILABLE_ERROR);
            auction.transitionTo(AuctionStatus.FAILED_SETTLEMENT);
            auctions.saveAndFlush(auction);
            return StartOutcome.WINNER_HOLD_UNAVAILABLE;
        }
        if (auction.getItemSnapshot() != null && auction.getItemSnapshot().getItemType() == ItemType.AI_CREDITS) {
            return startAiCreditsSettlement(auction, bid, ledgerStep);
        }
        bid.setStatus(AuctionBidStatus.WINNING);
        bidsSignal.changed(bid);
        requestCharge(auction, bid, ledgerStep);
        AuctionSettlementLog.step(LOGGER, Level.INFO, "settlement.charge.requested", ledgerStep, null);
        return StartOutcome.STARTED;
    }

    /**
     * Starts settlement for an AI credits lot from the reservation that
     * {@link AuctionAiCreditsReservation#mustWait(UUID, UUID)} stored before
     * this transaction; no LLM call happens here.
     * @param auction auction aggregate
     * @param bid winning bid
     * @param ledgerStep pending ledger confirm step
     * @return settlement start outcome
     */
    private StartOutcome startAiCreditsSettlement(AuctionEntity auction, AuctionBidEntity bid,
                                                  AuctionSettlementStepEntity ledgerStep) {
        UUID organizationId = auction.getOrganizationId();
        CourseCatalogOfferEntity offer = null;
        if (auction.getSourceOfferId() != null && offerRepository != null) {
            offer = offerRepository.findById(auction.getSourceOfferId()).orElse(null);
        }
        UUID capacityPoolId = offer != null ? offer.getCapacityPoolId() : null;
        if (capacityPoolId == null || aiCreditOrderService == null) {
            return failAiCreditsSettlement(auction, ledgerStep, "CAPACITY_POOL_CLOSED");
        }

        AiCreditOrderEntity aiOrder = aiCreditOrderService.findByLlmOrderId(auction.getId()).orElse(null);
        return switch (AuctionAiCreditsReservation.verdictOf(aiOrder)) {
            case WAIT -> {
                LOGGER.info("Reservation pending for auction {}, scheduling retry", auction.getId());
                ledger.markFailed(organizationId, ledgerStep.getId(), "LLM_RESERVATION_UNKNOWN", null,
                        retryPolicy.nextAttemptAt(LocalDateTime.now(clock)));
                yield StartOutcome.STARTED;
            }
            case REJECTED -> failAiCreditsSettlement(auction, ledgerStep, "AI_CREDITS_UNAVAILABLE");
            case RESTRICTED -> failAiCreditsSettlement(auction, ledgerStep, "CAPACITY_POOL_RESTRICTED");
            case CHARGE -> {
                bid.setStatus(AuctionBidStatus.WINNING);
                bidsSignal.changed(bid);
                requestCharge(auction, bid, ledgerStep);
                AuctionSettlementLog.step(LOGGER, Level.INFO, "settlement.charge.requested", ledgerStep, null);
                yield StartOutcome.STARTED;
            }
        };
    }

    /**
     * Fails AI credits settlement without debiting the winner's
     * hold and closes auction as failed.
     * @param auction auction entity
     * @param ledgerStep pending ledger confirm step
     * @param error error code
     * @return outcome WINNER_HOLD_UNAVAILABLE
     */
    private StartOutcome failAiCreditsSettlement(AuctionEntity auction, AuctionSettlementStepEntity ledgerStep,
                                                 String error) {
        UUID organizationId = auction.getOrganizationId();
        ledger.markFailed(organizationId, ledgerStep.getId(), error, null, null);
        AuctionSettlementStepEntity itemStep = steps
                .findByOrganizationIdAndStepTypeAndBidId(organizationId, AuctionSettlementStepType.ITEM_CREDIT,
                        ledgerStep.getBidId()).orElse(null);
        if (itemStep != null && itemStep.getStatus() == AuctionSettlementStepStatus.PENDING) {
            ledger.markFailed(organizationId, itemStep.getId(), error, null, null);
        }
        if (releaser != null) {
            releaser.releaseBidHolds(auction, BankHoldReleaseReason.AUCTION_CANCELLED);
        }
        auction.transitionTo(AuctionStatus.FAILED_SETTLEMENT);
        auctions.saveAndFlush(auction);
        AuctionSettlementLog.step(LOGGER, Level.WARN, "settlement.step.failed", ledgerStep, error);
        return StartOutcome.WINNER_HOLD_UNAVAILABLE;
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
    private void extendHolds(SagaRouting routing, AuctionEntity auction, AuctionBidEntity bid, Instant expiry) {
        bankHoldClient.extendHoldsExpiry(routing, new HoldExpiryExtendRequestDto(
                auction.getId().toString(), bid.getCourseId(), expiry), UUID.randomUUID());
        if (!auction.getId().equals(bid.getHoldOrderId())) {
            bankHoldClient.extendHoldsExpiry(routing, new HoldExpiryExtendRequestDto(
                    bid.getHoldOrderId().toString(), bid.getCourseId(), expiry), UUID.randomUUID());
        }
    }

    /**
     * Writes the hold expiry extension and the charge of the winner's hold,
     * and records the charge as the attempt of the ledger step. The extension
     * goes first on the winner's partition key, so Accounting applies it
     * before the charge.
     *
     * @param auction auction being settled
     * @param bid winning bid, locked
     * @param ledgerStep pending {@code LEDGER_CONFIRM} step of the bid
     */
    private void requestCharge(AuctionEntity auction, AuctionBidEntity bid,
            AuctionSettlementStepEntity ledgerStep) {
        LocalDateTime now = LocalDateTime.now(clock);
        SagaRouting routing = SagaRouting.auctionBid(bid.getId(), bid.getStudentId(), bid.getCourseId(),
                auction.getOrganizationId());
        holdTtlPolicy.settlementExtension(auction.getEndsAt(), now, clock.getZone()).ifPresentOrElse(
                expiry -> extendHolds(routing, auction, bid, expiry),
                () -> AuctionSettlementLog.step(LOGGER, Level.DEBUG, "settlement.hold_extension.skipped",
                        ledgerStep, "early_close"));
        UUID commandId = UUID.randomUUID();
        bankHoldClient.confirmHold(routing, new BankHoldConfirmRequestDto(null, bid.getHoldId()), commandId);
        ledger.recordAttempt(auction.getOrganizationId(), ledgerStep.getId(), commandId,
                retryPolicy.nextAttemptAt(now));
    }
}
