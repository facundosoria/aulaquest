package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.clients.PurchaseRefundClient;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.accounting.PurchaseRefundRequestedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.OutboxRouting;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Writes {@code PURCHASE_REFUND_REQUESTED} to the transactional outbox on the
 * Accounting commands topic ({@code accounting.events}), keyed by the
 * student's account {@code student_id:course_id} like every command about one
 * hold (contratos-kafka §4.5). The outbox aggregate is the AI credit order.
 */
@Component
@RequiredArgsConstructor
public class OutboxPurchaseRefundClient implements PurchaseRefundClient {

    /** Event type of the command. */
    public static final String EVENT_TYPE = "PURCHASE_REFUND_REQUESTED";

    /** Envelope version of the command. */
    private static final int EVENT_VERSION = 1;

    /** Producer of every Mercado command. */
    private static final String PRODUCER = "market-service";

    /** Outbox writer. */
    private final OutboxWriter writer;

    /** Topic configuration. */
    private final MessagingProperties properties;

    /**
     * {@inheritDoc}
     */
    @Override
    public void requestRefund(UUID organizationId, Long aiCreditOrderId, PurchaseRefundRequestedPayloadDto request,
                              UUID eventId) {
        append(organizationId, aiCreditOrderId, request, eventId);
    }

    /**
     * Appends the command row.
     *
     * @param organizationId tenant of the order
     * @param aiCreditOrderId outbox aggregate id
     * @param request command payload
     * @param eventId command event id
     * @return the event id of the written row
     */
    UUID append(UUID organizationId, Long aiCreditOrderId, PurchaseRefundRequestedPayloadDto request,
                UUID eventId) {
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        Objects.requireNonNull(request, "request must not be null");
        Objects.requireNonNull(eventId, "eventId must not be null");
        EventEnvelope<PurchaseRefundRequestedPayloadDto> envelope = new EventEnvelope<>(
                eventId, EVENT_TYPE, EVENT_VERSION, Instant.now(), PRODUCER, request);
        OutboxRouting routing = new OutboxRouting(OutboxEventEntity.AGGREGATE_AI_CREDIT_ORDER, aiCreditOrderId,
                SagaRouting.accountKey(request.studentId(), request.courseId()), organizationId);
        return writer.append(properties.getTopics().getAccountingHoldsCommands(), routing, envelope);
    }
}
