package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemCreditFailedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemCreditedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemRevokeFailedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemRevokedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.LifeCreditedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.LifePurchaseRejectedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.PurchaseRefundRejectedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.PurchaseRefundedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.CollectivePurchaseEventDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldEventDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldsExpiryExtendedDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

/**
 * Kafka-only consumer for Accounting's events (US-138 T07, design KD1, KD8;
 * saga-messaging spec), now the shared {@code accounting.events} topic
 * (DEC-008). Registered only under the {@code kafka} transport. Reads the
 * envelope's {@code producer} first to discard self-published commands
 * (US-5193 T03), then routes remaining messages by {@code eventType}
 * (US-6268 T04, US-5193 T06, US-7697 T05, US-7697 T08, US-9477 T01):
 * hold events to {@link AccountingHoldEventHandler},
 * {@code LIFE_PURCHASE_REJECTED} and {@code LIFE_CREDITED} to
 * {@link AccountingLifePurchaseEventHandler},
 * {@code ITEM_CREDITED} to {@link AccountingItemCreditedEventHandler},
 * {@code ITEM_CREDIT_FAILED} to
 * {@link AccountingItemCreditFailedEventHandler}, {@code ITEM_REVOKED} and
 * {@code ITEM_REVOKE_FAILED} to {@link AccountingItemRevocationEventHandler},
 * the collective charge answers to
 * {@link AccountingCollectivePurchaseEventHandler} (US-9474 T02), and any
 * other Accounting event, {@code BALANCE_DEBITED} included, is acked and
 * ignored. Tenant events without an organization are retried and then
 * dead-lettered by KafkaConfig.
 */
@Component
@ConditionalOnProperty(name = "market.messaging.transport", havingValue = "kafka")
public class AccountingHoldKafkaListener {

    /**
     * Producer identity used by Mercado for self-published commands (DEC-008).
     */
    static final String MARKET_PRODUCER = "market-service";

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(AccountingHoldKafkaListener.class);

    /**
     * Shared envelope parser (KD3: plain JSON strings end to end).
     */
    private final SagaEventParser sagaEventParser;

    /**
     * Handler applying hold events, shared with the mock loopback.
     */
    private final AccountingHoldEventHandler accountingHoldEventHandler;

    /**
     * Handler applying life-purchase outcomes (US-6268 T04).
     */
    private final AccountingLifePurchaseEventHandler accountingLifePurchaseEventHandler;

    /**
     * Handler applying item-credited outcomes (US-5193 T06).
     */
    private final AccountingItemCreditedEventHandler accountingItemCreditedEventHandler;

    /**
     * Handler applying item-credit-failed outcomes (US-7697 T05).
     */
    private final AccountingItemCreditFailedEventHandler accountingItemCreditFailedEventHandler;

    /**
     * Handler applying item-revocation reply outcomes (US-7697 T05).
     */
    private final AccountingItemRevocationEventHandler accountingItemRevocationEventHandler;

    /**
     * Handler applying the collective charge answers of a settling or
     * forfeiting goal (US-9474 T02, US-9475 T03).
     */
    private final AccountingCollectivePurchaseEventHandler accountingCollectivePurchaseEventHandler;

    /**
     * Handler of the refund answers (tpi-market#375); {@code null} acks them
     * without effect.
     */
    private AccountingPurchaseRefundEventHandler accountingPurchaseRefundEventHandler;

    /**
     * Builds the listener with all event handlers.
     *
     * @param parser shared envelope parser
     * @param holdHandler handler applying hold events
     * @param lifeHandler handler applying life events
     * @param itemCreditedHandler handler applying item events
     * @param itemCreditFailedHandler handler applying item credit failure events
     * @param itemRevocationHandler handler applying revocation reply events
     * @param collectivePurchaseHandler handler applying collective charge answers
     */
    @Autowired
    public AccountingHoldKafkaListener(SagaEventParser parser,
            AccountingHoldEventHandler holdHandler,
            AccountingLifePurchaseEventHandler lifeHandler,
            AccountingItemCreditedEventHandler itemCreditedHandler,
            AccountingItemCreditFailedEventHandler itemCreditFailedHandler,
            AccountingItemRevocationEventHandler itemRevocationHandler,
            AccountingCollectivePurchaseEventHandler collectivePurchaseHandler) {
        this.sagaEventParser = parser;
        this.accountingHoldEventHandler = holdHandler;
        this.accountingLifePurchaseEventHandler = lifeHandler;
        this.accountingItemCreditedEventHandler = itemCreditedHandler;
        this.accountingItemCreditFailedEventHandler = itemCreditFailedHandler;
        this.accountingItemRevocationEventHandler = itemRevocationHandler;
        this.accountingCollectivePurchaseEventHandler = collectivePurchaseHandler;
    }

    /**
     * Wires the handler of the refund answers (tpi-market#375). Optional:
     * without it the answers are acked without effect.
     *
     * @param purchaseRefundHandler handler of {@code PURCHASE_REFUNDED} and
     *        {@code PURCHASE_REFUND_REJECTED}
     */
    @Autowired(required = false)
    public void setPurchaseRefundHandler(AccountingPurchaseRefundEventHandler purchaseRefundHandler) {
        this.accountingPurchaseRefundEventHandler = purchaseRefundHandler;
    }

    /**
     * Test-convenience constructor omitting the collective charge handler.
     *
     * @param parser shared envelope parser
     * @param holdHandler handler applying hold events
     * @param lifeHandler handler applying life events
     * @param itemCreditedHandler handler applying item events
     * @param itemCreditFailedHandler handler applying item credit failure events
     * @param itemRevocationHandler handler applying revocation reply events
     */
    public AccountingHoldKafkaListener(SagaEventParser parser,
            AccountingHoldEventHandler holdHandler,
            AccountingLifePurchaseEventHandler lifeHandler,
            AccountingItemCreditedEventHandler itemCreditedHandler,
            AccountingItemCreditFailedEventHandler itemCreditFailedHandler,
            AccountingItemRevocationEventHandler itemRevocationHandler) {
        this(parser, holdHandler, lifeHandler, itemCreditedHandler, itemCreditFailedHandler,
                itemRevocationHandler, null);
    }

    /**
     * Test-convenience constructor omitting item credited, failure and
     * revocation handlers.
     *
     * @param parser shared envelope parser
     * @param holdHandler handler applying hold events
     * @param lifeHandler handler applying life events
     */
    public AccountingHoldKafkaListener(SagaEventParser parser,
            AccountingHoldEventHandler holdHandler,
            AccountingLifePurchaseEventHandler lifeHandler) {
        this(parser, holdHandler, lifeHandler, null, null, null, null);
    }

    /**
     * Test convenience for a message without Kafka headers.
     *
     * @param message raw message from {@code accounting.events}
     */
    public void onMessage(String message) {
        onMessage(message, null);
    }

    /**
     * Consumes one raw message from {@code accounting.events}, including its tenant
     * header.
     *
     * @param message raw JSON message body
     * @param organizationHeader Kafka {@code organization_id} header, when present
     */
    @KafkaListener(topics = "${market.messaging.topics.accounting-holds-events}",
            containerFactory = "accountingEventsListenerContainerFactory",
            groupId = "${spring.kafka.consumer.group-id:market-service}",
            concurrency = "${market.messaging.accounting-holds-concurrency:3}")
    public void onMessage(String message,
            @Header(name = "organization_id", required = false) byte[] organizationHeader) {
        String producer = sagaEventParser.producerOf(message);
        if (MARKET_PRODUCER.equals(producer)) {
            LOGGER.debug("Ignoring self-published message on shared topic: producer={}", producer);
            return;
        }
        String eventType = sagaEventParser.eventTypeOf(message);
        if (routeLifeAndItemEvents(message, eventType, organizationHeader)
                || routeRevocationEvents(message, eventType, organizationHeader)
                || routeCollectivePurchaseEvents(message, eventType, organizationHeader)
                || routePurchaseRefundEvents(message, eventType, organizationHeader)) {
            return;
        }
        if (AccountingHoldEventHandler.EVENT_TYPE_HOLDS_EXPIRY_EXTENDED.equals(eventType)) {
            EventEnvelope<HoldsExpiryExtendedDto> envelope =
                    sagaEventParser.parse(message, HoldsExpiryExtendedDto.class, organizationHeader);
            accountingHoldEventHandler.handleHoldsExpiryExtended(envelope);
            return;
        }
        if (!AccountingHoldEventHandler.consumes(eventType)) {
            LOGGER.debug("Ignoring unhandled event on shared topic: eventType={}", eventType);
            return;
        }
        EventEnvelope<HoldEventDto> envelope = sagaEventParser.parse(message, HoldEventDto.class, organizationHeader);
        accountingHoldEventHandler.handle(envelope);
    }

    /**
     * Routes life purchase and item credit events.
     *
     * @param message raw JSON message body
     * @param eventType envelope event type
     * @param organizationHeader Kafka {@code organization_id} header, when present
     * @return true when handled
     */
    private boolean routeLifeAndItemEvents(String message, String eventType, byte[] organizationHeader) {
        if (AccountingLifePurchaseEventHandler.EVENT_TYPE_LIFE_PURCHASE_REJECTED.equals(eventType)) {
            EventEnvelope<LifePurchaseRejectedPayloadDto> envelope =
                    sagaEventParser.parse(message, LifePurchaseRejectedPayloadDto.class, organizationHeader);
            accountingLifePurchaseEventHandler.handle(envelope);
            return true;
        }
        if (AccountingLifePurchaseEventHandler.EVENT_TYPE_LIFE_CREDITED.equals(eventType)) {
            EventEnvelope<LifeCreditedPayloadDto> envelope =
                    sagaEventParser.parse(message, LifeCreditedPayloadDto.class, organizationHeader);
            accountingLifePurchaseEventHandler.handleLifeCredited(envelope);
            return true;
        }
        if (AccountingItemCreditedEventHandler.EVENT_TYPE_ITEM_CREDITED.equals(eventType)) {
            if (accountingItemCreditedEventHandler != null) {
                EventEnvelope<ItemCreditedPayloadDto> envelope =
                        sagaEventParser.parse(message, ItemCreditedPayloadDto.class, organizationHeader);
                accountingItemCreditedEventHandler.handle(envelope);
            }
            return true;
        }
        if (AccountingItemCreditFailedEventHandler.EVENT_TYPE_ITEM_CREDIT_FAILED.equals(eventType)) {
            EventEnvelope<ItemCreditFailedPayloadDto> envelope =
                    sagaEventParser.parse(message, ItemCreditFailedPayloadDto.class, organizationHeader);
            accountingItemCreditFailedEventHandler.handle(envelope);
            return true;
        }
        return false;
    }

    /**
     * Routes item revocation outcome events.
     *
     * @param message raw JSON message body
     * @param eventType envelope event type
     * @param organizationHeader Kafka {@code organization_id} header, when present
     * @return true when handled
     */
    private boolean routeRevocationEvents(String message, String eventType, byte[] organizationHeader) {
        if (AccountingItemRevocationEventHandler.EVENT_TYPE_ITEM_REVOKED.equals(eventType)) {
            EventEnvelope<ItemRevokedPayloadDto> envelope =
                    sagaEventParser.parse(message, ItemRevokedPayloadDto.class, organizationHeader);
            accountingItemRevocationEventHandler.handleItemRevoked(envelope);
            return true;
        }
        if (AccountingItemRevocationEventHandler.EVENT_TYPE_ITEM_REVOKE_FAILED.equals(eventType)) {
            EventEnvelope<ItemRevokeFailedPayloadDto> envelope =
                    sagaEventParser.parse(message, ItemRevokeFailedPayloadDto.class, organizationHeader);
            accountingItemRevocationEventHandler.handleItemRevokeFailed(envelope);
            return true;
        }
        return false;
    }

    /**
     * Routes the collective charge answers (US-9474 T02), acked without
     * effect when no handler is wired.
     *
     * @param message raw JSON message body
     * @param eventType envelope event type
     * @param organizationHeader Kafka {@code organization_id} header, when present
     * @return true when handled
     */
    private boolean routeCollectivePurchaseEvents(String message, String eventType, byte[] organizationHeader) {
        if (!AccountingCollectivePurchaseEventHandler.consumes(eventType)) {
            return false;
        }
        if (accountingCollectivePurchaseEventHandler != null) {
            EventEnvelope<CollectivePurchaseEventDto> envelope =
                    sagaEventParser.parse(message, CollectivePurchaseEventDto.class, organizationHeader);
            accountingCollectivePurchaseEventHandler.handle(envelope);
        }
        return true;
    }

    /**
     * Routes the refund answers (tpi-market#375), acked without effect when
     * no handler is wired.
     *
     * @param message raw JSON message body
     * @param eventType envelope event type
     * @param organizationHeader Kafka {@code organization_id} header, when present
     * @return true when handled
     */
    private boolean routePurchaseRefundEvents(String message, String eventType, byte[] organizationHeader) {
        if (!AccountingPurchaseRefundEventHandler.consumes(eventType)) {
            return false;
        }
        if (accountingPurchaseRefundEventHandler == null) {
            return true;
        }
        if (AccountingPurchaseRefundEventHandler.EVENT_TYPE_PURCHASE_REFUNDED.equals(eventType)) {
            EventEnvelope<PurchaseRefundedPayloadDto> envelope =
                    sagaEventParser.parse(message, PurchaseRefundedPayloadDto.class, organizationHeader);
            accountingPurchaseRefundEventHandler.handleRefunded(envelope);
        } else {
            EventEnvelope<PurchaseRefundRejectedPayloadDto> envelope =
                    sagaEventParser.parse(message, PurchaseRefundRejectedPayloadDto.class, organizationHeader);
            accountingPurchaseRefundEventHandler.handleRejected(envelope);
        }
        return true;
    }
}
