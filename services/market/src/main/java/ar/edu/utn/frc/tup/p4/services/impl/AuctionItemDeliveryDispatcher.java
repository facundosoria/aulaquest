package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.OrderEventPublisher;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.ItemConfirmedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.models.BoostEligibility;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Delivers the prize of an auction to its winner (US #8397, Task #8418;
 * decision D2.3): one {@code ITEM_CONFIRMED} on {@code market.events}, written
 * through the outbox in the caller's transaction once the winner's hold was
 * charged.
 *
 * <p>The payload comes only from the auction's frozen item snapshot (DEC-027),
 * never from the current catalog. {@code order_id} is the winning bid's
 * {@code hold_order_id} (the auction id on a student's first entry), which
 * Accounting echoes as the {@code source_reference_id} of the answer; the
 * message is keyed by the winner and routed to the winning bid, so no other
 * bidder of the shared auction can be mistaken for the recipient. The mechanics
 * follow the direct purchase: a shield sends its charges and scope, a boost its
 * multiplier, duration and consumption rule, with {@code max_charges} the
 * attempts of a {@code PER_EXAM} boost.</p>
 */
@Component
@RequiredArgsConstructor
public class AuctionItemDeliveryDispatcher {

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AuctionItemDeliveryDispatcher.class);

    /** Order event publisher port (outbox-backed). */
    private final OrderEventPublisher orderEventPublisher;

    /** Messaging configuration holding topics and default producer. */
    private final MessagingProperties messagingProperties;

    /** Adds the snapshot's icon while its property is on (US-13382 T04). */
    private final ItemConfirmedIconPolicy iconPolicy;

    /**
     * Writes the {@code ITEM_CONFIRMED} of the auction's prize for its winner.
     * A prize Accounting could not accept (no snapshot, not a shield or a boost,
     * or a shield without a positive charge count) is logged at {@code ERROR}
     * and nothing is sent: the caller must fail the delivery.
     *
     * @param auction the auction being settled, with its frozen snapshot
     * @param winnerBid the winning bid
     * @return the event id of the command written, or empty when the prize is
     *         not deliverable and nothing was written
     * @throws NullPointerException when an argument is null
     */
    public Optional<UUID> dispatch(AuctionEntity auction, AuctionBidEntity winnerBid) {
        Objects.requireNonNull(auction, "auction must not be null");
        Objects.requireNonNull(winnerBid, "winnerBid must not be null");
        AuctionItemSnapshot snapshot = auction.getItemSnapshot();
        if (!deliverable(snapshot)) {
            LOGGER.error("Auction prize not deliverable, no ITEM_CONFIRMED sent: auctionId={}, itemType={}",
                    auction.getId(), snapshot == null ? null : snapshot.getItemType());
            return Optional.empty();
        }
        EventEnvelope<ItemConfirmedPayloadDto> envelope = EventEnvelope.of(
                ItemProvisionDispatcher.ITEM_CONFIRMED_EVENT_TYPE, messagingProperties.getProducer(),
                iconPolicy.withIcon(payloadOf(winnerBid, snapshot), snapshot.getIconShape(),
                        snapshot.getIconVariant()));
        orderEventPublisher.publish(messagingProperties.getTopics().getMarketEvents(),
                SagaRouting.auctionItem(winnerBid.getId(), winnerBid.getStudentId(),
                        auction.getOrganizationId()), envelope);
        return Optional.of(envelope.eventId());
    }

    /**
     * Tells whether Accounting can accept the prize: a complete snapshot of a
     * shield with a positive charge count, or of a boost.
     *
     * @param snapshot the auction's snapshot, possibly {@code null}
     * @return {@code true} when an {@code ITEM_CONFIRMED} can be built
     */
    private static boolean deliverable(AuctionItemSnapshot snapshot) {
        if (snapshot == null || snapshot.getItemType() == null || snapshot.getTemplateId() == null
                || snapshot.getTemplateId().isBlank() || snapshot.getItemName() == null
                || snapshot.getItemName().isBlank()) {
            return false;
        }
        return switch (snapshot.getItemType()) {
            case SHIELD -> snapshot.getCharges() != null && snapshot.getCharges() > 0;
            case BOOST_XP, BOOST_COINS -> true;
            case LIFE, AI_CREDITS, ROBOT_SKIN -> false;
        };
    }

    /**
     * Builds the payload from the snapshot. The builder is a local {@code var}
     * so no signature names the Lombok-generated type.
     *
     * @param winnerBid the winning bid
     * @param snapshot the auction's frozen prize
     * @return the {@code ITEM_CONFIRMED} payload
     */
    private static ItemConfirmedPayloadDto payloadOf(AuctionBidEntity winnerBid,
            AuctionItemSnapshot snapshot) {
        ItemType itemType = snapshot.getItemType();
        var builder = ItemConfirmedPayloadDto.builder()
                .studentId(winnerBid.getStudentId())
                .courseId(winnerBid.getCourseId())
                .orderId(winnerBid.getHoldOrderId().toString())
                .catalogItemId(snapshot.getTemplateId())
                .itemName(snapshot.getItemName())
                .itemType(itemType)
                .effect(ItemConfirmedPayloadDto.effectCodeFor(itemType));
        if (itemType == ItemType.SHIELD) {
            builder.maxCharges(snapshot.getCharges()).applicableChallengeScope(snapshot.getApplicableChallenges())
                    .usableInExams(Boolean.TRUE.equals(snapshot.getUsableInExams()));
        } else {
            builder.applicableChallengeScope(BoostEligibility.scopeOrDefault(snapshot.getApplicableChallenges()))
                    .usableInExams(BoostEligibility.usableInExamsOrDefault(snapshot.getUsableInExams()))
                    .maxCharges(snapshot.getBoostMode() == BoostMode.PER_EXAM ? snapshot.getAttempts() : null)
                    .multiplier(snapshot.getMultiplier())
                    .durationMinutes(snapshot.getDurationMinutes())
                    .consumptionRule(snapshot.getConsumptionRule());
        }
        return builder.build();
    }
}
