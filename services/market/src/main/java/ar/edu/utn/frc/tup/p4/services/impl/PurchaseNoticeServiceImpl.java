package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.OrderEventPublisher;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.PurchaseConfirmedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.PurchaseFailedPayloadDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.models.enums.PurchaseFailureReason;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.services.PurchaseNoticeService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

/**
 * Implementation of {@link PurchaseNoticeService} (US-1051 T02). Publishes
 * through {@link OrderEventPublisher}, which writes an {@code ORDER} outbox
 * row in the caller's transaction; the relay keys it by the order's
 * {@code studentId}. Topic and producer come from
 * {@link MessagingProperties}.
 *
 * <p>Each notice is written only when the order is at the matching final
 * state (US-1051 T03); otherwise nothing is written and a {@code WARN} is
 * logged, never an exception, so the purchase close is never rolled back.
 * Together with the state guard of the transition that calls it, a
 * repeated answer from Accounting or Inventario writes no second notice.</p>
 *
 * <p>The offer name, item type and quantity come from the order's
 * snapshot. An order created before the snapshot existed reads them from
 * the offer; if the offer is gone too, or the quantity or the amount are
 * not whole positive values, no notice is written and an {@code ERROR} is
 * logged, since the contract makes them mandatory.</p>
 */
@Service
@RequiredArgsConstructor
public class PurchaseNoticeServiceImpl implements PurchaseNoticeService {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(PurchaseNoticeServiceImpl.class);

    /**
     * Notice type written when a purchase is confirmed.
     */
    private static final String CONFIRMED_EVENT_TYPE = "PURCHASE_CONFIRMED";

    /**
     * Notice type written when a purchase fails.
     */
    private static final String FAILED_EVENT_TYPE = "PURCHASE_FAILED";

    /**
     * Port writing the notice to the outbox.
     */
    private final OrderEventPublisher orderEventPublisher;

    /**
     * Topic and producer configuration.
     */
    private final MessagingProperties messagingProperties;

    /**
     * Repository read only for orders without the offer snapshot.
     */
    private final CourseCatalogOfferRepository offerRepository;

    /**
     * Clock giving {@code confirmedAt} and {@code failedAt}, and the
     * envelope's {@code timestamp}.
     */
    private final Clock clock;

    /**
     * Offer fields copied into the notice.
     *
     * @param offerName offer name at purchase time
     * @param itemType item type of the offer
     * @param quantity units per purchase
     */
    private record OfferSnapshot(String offerName, ItemType itemType, Integer quantity) {
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void noticeConfirmed(OrderEntity order) {
        if (order.getStatus() != OrderStatus.CONFIRMED) {
            LOGGER.warn("Rejecting {} notice for orderId={}: order is at {} instead of CONFIRMED",
                    CONFIRMED_EVENT_TYPE, order.getId(), order.getStatus());
            return;
        }
        Optional<OfferSnapshot> snapshot = resolveSnapshot(order, CONFIRMED_EVENT_TYPE);
        if (snapshot.isEmpty()) {
            return;
        }
        Optional<Integer> amount = wholeCoins(order);
        if (amount.isEmpty()) {
            return;
        }
        Instant now = clock.instant();
        publish(CONFIRMED_EVENT_TYPE, order, now, new PurchaseConfirmedPayloadDto(
                order.bankOrderId(),
                order.getStudentId(),
                order.getCourseId(),
                offerIdOf(order),
                snapshot.get().offerName(),
                snapshot.get().itemType(),
                snapshot.get().quantity(),
                amount.get(),
                order.getHoldId(),
                now,
                order.getId()));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void noticeFailed(OrderEntity order) {
        Optional<PurchaseFailureReason> reason = PurchaseFailureReason.of(order.getStatus(),
                order.getRejectionReason(), order.getCancellationReason());
        if (reason.isEmpty()) {
            LOGGER.warn("Rejecting {} notice for orderId={}: status={}, cancellationReason={} has no failure notice",
                    FAILED_EVENT_TYPE, order.getId(), order.getStatus(), order.getCancellationReason());
            return;
        }
        Optional<OfferSnapshot> snapshot = resolveSnapshot(order, FAILED_EVENT_TYPE);
        if (snapshot.isEmpty()) {
            return;
        }
        Instant now = clock.instant();
        publish(FAILED_EVENT_TYPE, order, now, new PurchaseFailedPayloadDto(
                order.bankOrderId(),
                order.getStudentId(),
                order.getCourseId(),
                offerIdOf(order),
                snapshot.get().offerName(),
                snapshot.get().itemType(),
                snapshot.get().quantity(),
                reason.get(),
                now,
                order.getId()));
    }

    /**
     * Wire offer id of a notice: {@code null} for a chest order, which has no
     * offer (US-12004 T04), instead of the text {@code "null"}.
     *
     * @param order the order being noticed
     * @return the offer id as text, or {@code null}
     */
    private static String offerIdOf(OrderEntity order) {
        return order.getOfferId() == null ? null : String.valueOf(order.getOfferId());
    }

    /**
     * Returns the order's offer snapshot, reading the offer only when the
     * order predates the snapshot columns. A chest order that drew coins has
     * no item type and no offer: its snapshot keeps a {@code null} item type
     * and the quantity 1 (DEC-034). A quantity that is missing or
     * below 1 (a life offer with corrupted {@code livesGranted}, which
     * {@code LIFE_PURCHASE_CONFIRMED} does not credit either) yields no
     * notice.
     *
     * @param order the order being noticed
     * @param eventType notice type, for logging
     * @return the snapshot, or empty when the offer no longer exists or the
     *     quantity is invalid
     */
    private Optional<OfferSnapshot> resolveSnapshot(OrderEntity order, String eventType) {
        Optional<OfferSnapshot> snapshot;
        boolean complete = order.getOfferName() != null && order.getQuantity() != null
                && (order.getItemType() != null || order.isChestPostChargePrize());
        if (complete) {
            snapshot = Optional.of(new OfferSnapshot(order.getOfferName(), order.getItemType(), order.getQuantity()));
        } else {
            snapshot = snapshotFromOffer(order, eventType);
        }
        return snapshot.filter(found -> hasValidQuantity(order, eventType, found));
    }

    /**
     * Reads the snapshot fields from the offer, for an order created before
     * the snapshot columns existed.
     *
     * @param order the order being noticed
     * @param eventType notice type, for logging
     * @return the snapshot, or empty when the offer no longer exists
     */
    private Optional<OfferSnapshot> snapshotFromOffer(OrderEntity order, String eventType) {
        Optional<CourseCatalogOfferEntity> offer = offerRepository.findById(order.getOfferId());
        if (offer.isEmpty()) {
            LOGGER.error("Skipping {} notice for orderId={}: no offer snapshot and offerId={} not found; "
                    + "the student gets no notice", eventType, order.getId(), order.getOfferId());
            return Optional.empty();
        }
        CourseCatalogOfferEntity found = offer.get();
        return Optional.of(new OfferSnapshot(found.getCustomName(), found.getItemType(),
                found.unitsPerPurchase()));
    }

    /**
     * Tells whether the snapshot's quantity is a positive number of units,
     * logging an {@code ERROR} when it is not.
     *
     * @param order the order being noticed, for logging
     * @param eventType notice type, for logging
     * @param snapshot the resolved snapshot
     * @return {@code true} when the quantity is at least 1
     */
    private static boolean hasValidQuantity(OrderEntity order, String eventType, OfferSnapshot snapshot) {
        if (snapshot.quantity() != null && snapshot.quantity() >= 1) {
            return true;
        }
        LOGGER.error("Skipping {} notice for orderId={}: invalid quantity {} for a {} offer; "
                + "manual reconciliation required", eventType, order.getId(), snapshot.quantity(),
                snapshot.itemType());
        return false;
    }

    /**
     * Converts the order's applied price to whole coins without rounding.
     * A price with a fractional part (impossible today: offer prices are
     * whole coins) yields no notice and an {@code ERROR} instead of a wrong
     * amount, and never an exception that would roll back the purchase.
     *
     * @param order the confirmed order
     * @return the amount in coins, or empty when it is not a whole number
     */
    private static Optional<Integer> wholeCoins(OrderEntity order) {
        try {
            return Optional.of(order.getAppliedPrice().stripTrailingZeros().intValueExact());
        } catch (ArithmeticException ex) {
            LOGGER.error("Skipping {} notice for orderId={}: applied price {} is not a whole number of coins",
                    CONFIRMED_EVENT_TYPE, order.getId(), order.getAppliedPrice());
            return Optional.empty();
        }
    }

    /**
     * Wraps the payload in the platform envelope, stamped with the same
     * instant as the payload, and writes it to the outbox on the order
     * events topic ({@code market.messaging.topics.order-events}, which
     * defaults to {@code market.events}).
     *
     * @param eventType notice type
     * @param order the order being noticed, for logging
     * @param timestamp instant of the notice, also carried by the payload
     * @param payload the built payload
     */
    private void publish(String eventType, OrderEntity order, Instant timestamp, Object payload) {
        EventEnvelope<Object> envelope =
                EventEnvelope.of(eventType, messagingProperties.getProducer(), payload, timestamp);
        orderEventPublisher.publishForOrder(messagingProperties.getTopics().getOrderEvents(),
                order.getOrganizationId(), envelope);
        LOGGER.info("Purchase notice {} written for orderId={}, studentId={}",
                eventType, order.getId(), order.getStudentId());
    }
}
