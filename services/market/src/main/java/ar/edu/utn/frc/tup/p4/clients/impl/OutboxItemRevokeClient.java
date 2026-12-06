package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.clients.ItemRevokeClient;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.ItemRevokeRequestedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.OutboxRouting;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/**
 * Transactional outbox implementation of the revocation command.
 */
@Component
@RequiredArgsConstructor
public class OutboxItemRevokeClient implements ItemRevokeClient {

    /**
     * Frozen revocation command event name.
     */
    static final String EVENT_TYPE = "ITEM_REVOKE_REQUESTED";

    /**
     * Frozen command contract version.
     */
    private static final int EVENT_VERSION = 1;

    /**
     * Shared transactional outbox writer.
     */
    private final OutboxWriter writer;

    /**
     * Existing Accounting command topic configuration.
     */
    private final MessagingProperties properties;

    /**
     * {@inheritDoc}
     */
    @Override
    public void requestRevoke(SagaRouting routing, ItemRevokeRequestedPayloadDto request) {
        append(routing, request);
    }

    /**
     * Appends the same row for Kafka and mock transports.
     *
     * @param routing internal aggregate identity
     * @param request command identity and reason
     * @return persisted envelope event identifier
     */
    UUID append(SagaRouting routing, ItemRevokeRequestedPayloadDto request) {
        UUID eventId = UUID.randomUUID();
        ItemRevokeRequestedPayloadDto filled = new ItemRevokeRequestedPayloadDto(
                eventId.toString(), request.orderId(), request.studentId(),
                request.courseId(), request.revokeReason());
        EventEnvelope<ItemRevokeRequestedPayloadDto> envelope = new EventEnvelope<>(
                eventId, EVENT_TYPE, EVENT_VERSION, Instant.now(), "market-service", filled);
        OutboxRouting outboxRouting = new OutboxRouting(OutboxEventEntity.AGGREGATE_ORDER,
                routing.aggregateId(), request.studentId() + ":" + request.courseId(), routing.organizationId());
        return writer.append(properties.getTopics().getAccountingHoldsCommands(), outboxRouting, envelope);
    }
}
