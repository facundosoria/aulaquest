package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AiCreditOrderEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.AiCreditOfferRef;
import ar.edu.utn.frc.tup.p4.models.AiCreditReservationCommand;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditReservationStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditSourceType;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.services.AiCreditOrderService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/**
 * Talks to LLM for an AI credits auction before its settlement transaction
 * starts, so no LLM call holds the auction's rows or a connection: it
 * reserves the credits for the winner and checks that the pool can still
 * deliver. The settlement writers then decide from the stored reservation
 * alone, with {@link #verdictOf(AiCreditOrderEntity)}.
 */
@Component
public class AuctionAiCreditsReservation {

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AuctionAiCreditsReservation.class);

    /** What the settlement does with the winner's charge, from the stored reservation. */
    public enum Verdict {
        /** The outcome is still unknown: wait and retry. */
        WAIT,
        /** LLM refused the reservation: fail without charging. */
        REJECTED,
        /** The pool cannot deliver and the reservation is being released. */
        RESTRICTED,
        /** Reserved and the pool can deliver: charge the winner. */
        CHARGE
    }

    /** Auction persistence. */
    private final AuctionRepository auctions;
    /** Bid persistence, for the winner. */
    private final AuctionBidRepository bids;
    /** Offer persistence, for the capacity pool. */
    private final CourseCatalogOfferRepository offers;
    /** AI credit lifecycle. */
    private final AiCreditOrderService aiCredits;

    /**
     * Creates the step.
     *
     * @param auctionRepository auction persistence
     * @param bidRepository bid persistence
     * @param offerRepository offer persistence
     * @param aiCreditOrderService AI credit lifecycle
     */
    public AuctionAiCreditsReservation(AuctionRepository auctionRepository, AuctionBidRepository bidRepository,
            CourseCatalogOfferRepository offerRepository, AiCreditOrderService aiCreditOrderService) {
        this.auctions = auctionRepository;
        this.bids = bidRepository;
        this.offers = offerRepository;
        this.aiCredits = aiCreditOrderService;
    }

    /**
     * Reserves the credits for the winner and checks the pool, outside any
     * transaction. Auctions of other items are left alone.
     *
     * @param organizationId organization of the auction
     * @param auctionId auction about to be settled
     * @return {@code true} when the pool could not be read, so the settlement
     *     must wait for a later sweep instead of charging
     */
    public boolean mustWait(UUID organizationId, UUID auctionId) {
        AuctionEntity auction = auctions.findByOrganizationIdAndId(organizationId, auctionId).orElse(null);
        if (auction == null || auction.getItemSnapshot() == null
                || auction.getItemSnapshot().getItemType() != ItemType.AI_CREDITS) {
            return false;
        }
        AiCreditOrderEntity order = aiCredits.findByLlmOrderId(auctionId).orElse(null);
        if (order != null && order.getReservationStatus() != AiCreditReservationStatus.PENDING
                && order.getReservationStatus() != AiCreditReservationStatus.RESERVED) {
            return false;
        }
        if (order != null && verdictOf(order) == Verdict.RESTRICTED) {
            return false;
        }
        AuctionBidEntity winner = auction.getWinnerBidId() == null ? null
                : bids.findById(auction.getWinnerBidId()).orElse(null);
        UUID poolId = poolOf(auction);
        if (winner == null || !winner.getStatus().isConfirmed() || winner.getHoldId() == null
                || winner.getHoldId().isBlank() || poolId == null) {
            // The writer fails the settlement with nothing reserved.
            return false;
        }
        if (order == null || order.getReservationStatus() == AiCreditReservationStatus.PENDING) {
            order = aiCredits.reserve(new AiCreditReservationCommand(organizationId, auction.getCourseId(),
                    winner.getStudentId(), auctionId, AiCreditSourceType.AUCTION, auctionId.toString(),
                    AiCreditOfferRef.of(auction.getSourceOfferId()), poolId,
                    Optional.ofNullable(auction.getItemSnapshot().getCreditsQuantity()).orElse(0)));
        }
        if (order.getReservationStatus() != AiCreditReservationStatus.RESERVED) {
            return false;
        }
        Optional<Boolean> deliverable = aiCredits.checkDeliverable(order);
        if (deliverable.isEmpty()) {
            LOGGER.warn("Pool of auction {} could not be read; settlement waits for a later sweep", auctionId);
            return true;
        }
        if (!deliverable.get()) {
            LOGGER.warn("Capacity pool restricted or closed for auction {}; releasing the reservation", auctionId);
            aiCredits.scheduleCancellation(auctionId, winner.getHoldId());
            aiCredits.requestCancellation(auctionId, winner.getHoldId());
        }
        return false;
    }

    /**
     * Reads the capacity pool of the auction's source offer.
     *
     * @param auction auction of AI credits
     * @return the pool, or {@code null} when the offer has none
     */
    private UUID poolOf(AuctionEntity auction) {
        if (auction.getSourceOfferId() == null) {
            return null;
        }
        return offers.findById(auction.getSourceOfferId()).map(CourseCatalogOfferEntity::getCapacityPoolId)
                .orElse(null);
    }

    /**
     * Decides the charge from the stored reservation, without calling LLM.
     *
     * @param order reservation of the auction, or {@code null} when there is none yet
     * @return what the settlement does
     */
    public static Verdict verdictOf(AiCreditOrderEntity order) {
        if (order == null || order.getReservationStatus() == AiCreditReservationStatus.PENDING) {
            return Verdict.WAIT;
        }
        return switch (order.getReservationStatus()) {
            case REJECTED -> Verdict.REJECTED;
            // A reserved order with a due attempt and no delivery is being cancelled.
            case RESERVED -> order.getNextAttemptAt() != null
                    && order.getDeliveryStatus() == AiCreditDeliveryStatus.NOT_REQUESTED
                    ? Verdict.RESTRICTED : Verdict.CHARGE;
            default -> Verdict.RESTRICTED;
        };
    }
}
