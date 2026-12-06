package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemCreditFailedPayloadDto;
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
 * Transport-agnostic handler for Accounting's {@code ITEM_CREDIT_FAILED} events
 * on {@code accounting.events} (US-7697 T05).
 *
 * <p>Shared by {@link AccountingHoldKafkaListener} and the mock loopback in
 * {@link ar.edu.utn.frc.tup.p4.clients.impl.MockOrderEventPublisher}.
 * The owner is resolved by {@code sourceReferenceId} and {@code studentId}
 * through {@link ItemCreditOwnerResolver}, as for {@code ITEM_CREDITED}
 * (US-9474 T04): an order, a goal contribution or an auction winner (#8418).
 * The dedupe row in
 * {@code processed_events} and the owner's seam call commit in one
 * transaction.</p>
 */
@Component
@RequiredArgsConstructor
public class AccountingItemCreditFailedEventHandler {

    /**
     * Envelope {@code eventType} for an item credit failed event from Accounting.
     */
    public static final String EVENT_TYPE_ITEM_CREDIT_FAILED = "ITEM_CREDIT_FAILED";

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(AccountingItemCreditFailedEventHandler.class);

    /**
     * Idempotent-consumption dedupe check.
     */
    private final ProcessedEventService processedEventService;

    /**
     * Resolves the order or goal contribution the item credit failed for.
     */
    private final ItemCreditOwnerResolver itemCreditOwnerResolver;

    /**
     * Seam this handler applies an order's credit failure through.
     */
    private final OrderItemProvisionService orderItemProvisionService;

    /**
     * Seam this handler applies a goal contribution's credit failure through.
     */
    private final GoalItemDeliveryEventHandler goalItemDeliveryEventHandler;

    /**
     * Seam this handler applies an auction winner's credit failure through
     * (US #8397, Task #8418).
     */
    private final AuctionWinnerSettlementAnswerHandler auctionWinnerSettlementAnswerHandler;

    /**
     * Short-transaction boundary for the dedupe row plus the seam call.
     */
    private final TransactionTemplate transactionTemplate;

    /**
     * Handles one {@code ITEM_CREDIT_FAILED} envelope.
     *
     * @param envelope the parsed envelope
     */
    public void handle(EventEnvelope<ItemCreditFailedPayloadDto> envelope) {
        if (envelope == null || !EVENT_TYPE_ITEM_CREDIT_FAILED.equals(envelope.eventType())
                || envelope.payload() == null) {
            LOGGER.warn("Ignoring invalid or unhandled event: envelope={}", envelope);
            return;
        }

        ItemCreditFailedPayloadDto payload = envelope.payload();
        ItemCreditOwner owner = itemCreditOwnerResolver
                .resolve(payload.sourceReferenceId(), payload.studentId()).orElse(null);
        if (owner == null) {
            envelope.requireOrganizationId();
            LOGGER.warn("Unknown sourceReferenceId for ITEM_CREDIT_FAILED event, acking with no dedupe row: "
                            + "eventId={}, eventType={}, sourceReferenceId={}",
                    envelope.eventId(), envelope.eventType(), payload.sourceReferenceId());
            return;
        }
        UUID organizationId = envelope.requireOrganizationId(owner.organizationId());

        transactionTemplate.executeWithoutResult(status -> {
            boolean firstTime = processedEventService.markProcessed(organizationId,
                    ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType());
            if (!firstTime) {
                LOGGER.info("Duplicate ITEM_CREDIT_FAILED event, no-op: eventId={}, eventType={}, organizationId={}",
                        envelope.eventId(), envelope.eventType(), organizationId);
                return;
            }
            switch (owner) {
                case ItemCreditOwner.Order order ->
                        orderItemProvisionService.applyItemCreditFailed(order.orderId(), payload.reason());
                case ItemCreditOwner.GoalContribution contribution -> goalItemDeliveryEventHandler
                        .applyItemCreditFailed(contribution.contributionId(), payload.reason());
                case ItemCreditOwner.AuctionWinner winner -> auctionWinnerSettlementAnswerHandler
                        .applyItemCreditFailed(organizationId, winner.auctionId(), winner.bidId(), envelope.eventId(),
                                payload.reason());
            }
        });
    }
}
