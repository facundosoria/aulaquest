package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemCreditedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.services.ItemCreditOwnerResolver;
import ar.edu.utn.frc.tup.p4.services.ItemCreditOwnerResolver.ItemCreditOwner;
import ar.edu.utn.frc.tup.p4.services.OrderItemProvisionService;
import ar.edu.utn.frc.tup.p4.services.ProcessedEventService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

/**
 * Transport-agnostic handler for Accounting's {@code ITEM_CREDITED} events
 * on {@code accounting.events} (DEC-009, US-5193 T06).
 *
 * <p>Shared by {@link AccountingHoldKafkaListener} and the mock loopback in
 * {@link ar.edu.utn.frc.tup.p4.clients.impl.MockOrderEventPublisher}.
 * The owner is resolved by {@code sourceReferenceId} and {@code studentId}
 * through {@link ItemCreditOwnerResolver} (US-9472 T04): an order, or a goal
 * contribution. The dedupe row in {@code processed_events} and the owner's
 * seam call commit in one transaction.</p>
 */
@Component
@RequiredArgsConstructor
public class AccountingItemCreditedEventHandler {

    /**
     * Envelope {@code eventType} for an item credited by Accounting.
     */
    public static final String EVENT_TYPE_ITEM_CREDITED = "ITEM_CREDITED";

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(AccountingItemCreditedEventHandler.class);

    /**
     * Idempotent-consumption dedupe check.
     */
    private final ProcessedEventService processedEventService;

    /**
     * Resolves the order or goal contribution the item was credited for.
     */
    private final ItemCreditOwnerResolver itemCreditOwnerResolver;

    /**
     * Seam this handler applies an order's item credit through.
     */
    private final OrderItemProvisionService orderItemProvisionService;

    /**
     * Seam this handler applies a goal contribution's item credit through.
     */
    private final GoalItemDeliveryEventHandler goalItemDeliveryEventHandler;

    /**
     * Seam this handler applies an auction winner's item credit through
     * (US #8397, Task #8418).
     */
    private final AuctionWinnerSettlementAnswerHandler auctionWinnerSettlementAnswerHandler;

    /**
     * Short-transaction boundary for the dedupe row plus the seam call.
     */
    private final TransactionTemplate transactionTemplate;

    /**
     * Handles one {@code ITEM_CREDITED} envelope.
     *
     * @param envelope the parsed envelope
     */
    public void handle(EventEnvelope<ItemCreditedPayloadDto> envelope) {
        if (envelope == null || !EVENT_TYPE_ITEM_CREDITED.equals(envelope.eventType())
                || envelope.payload() == null) {
            LOGGER.warn("Ignoring invalid or unhandled event: envelope={}", envelope);
            return;
        }

        ItemCreditedPayloadDto payload = envelope.payload();
        ItemCreditOwner owner = itemCreditOwnerResolver
                .resolve(payload.sourceReferenceId(), payload.studentId()).orElse(null);
        if (owner == null) {
            envelope.requireOrganizationId();
            LOGGER.warn("Unknown sourceReferenceId for ITEM_CREDITED event, acking with no dedupe row: "
                            + "eventId={}, eventType={}, sourceReferenceId={}",
                    envelope.eventId(), envelope.eventType(), payload.sourceReferenceId());
            return;
        }
        UUID organizationId = envelope.requireOrganizationId(owner.organizationId());

        transactionTemplate.executeWithoutResult(status -> {
            boolean firstTime = processedEventService.markProcessed(organizationId,
                    ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType());
            if (!firstTime) {
                LOGGER.info("Duplicate ITEM_CREDITED event, no-op: eventId={}, eventType={}, organizationId={}",
                        envelope.eventId(), envelope.eventType(), organizationId);
                return;
            }
            switch (owner) {
                case ItemCreditOwner.Order order -> orderItemProvisionService.applyItemCredited(order.orderId());
                case ItemCreditOwner.GoalContribution contribution -> goalItemDeliveryEventHandler
                        .applyItemCredited(contribution.contributionId(), payload.itemInstanceId());
                case ItemCreditOwner.AuctionWinner winner -> auctionWinnerSettlementAnswerHandler
                        .applyItemCredited(organizationId, winner.auctionId(), winner.bidId(), envelope.eventId());
            }
        });
    }
}
