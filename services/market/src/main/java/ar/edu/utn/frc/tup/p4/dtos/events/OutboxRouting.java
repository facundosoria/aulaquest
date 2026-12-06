package ar.edu.utn.frc.tup.p4.dtos.events;

import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;

import java.util.Objects;
import java.util.UUID;

/**
 * Routing of an outbox row that does not belong to an order (US-1052 T02).
 * Order rows keep using {@link SagaRouting}.
 *
 * @param aggregateType discriminator stored in {@code aggregate_type}
 * @param aggregateId identifier stored in {@code aggregate_id}
 * @param messageKey Kafka message key stored in {@code message_key}
 * @param organizationId organization of the aggregate row; {@code null} only for
 *     the parameter catalog, which declares what Mercado itself offers and belongs
 *     to no organization
 */
public record OutboxRouting(String aggregateType, Long aggregateId, String messageKey, UUID organizationId) {

    /**
     * Requires the organization: no outbox row exists without one, except the
     * platform-level parameter catalog declaration.
     *
     * @throws NullPointerException when {@code organizationId} is null on any other
     *     aggregate
     */
    public OutboxRouting {
        if (!OutboxEventEntity.AGGREGATE_PARAMETER_CATALOG.equals(aggregateType)) {
            Objects.requireNonNull(organizationId, "organizationId must not be null");
        }
    }

    /**
     * Routing of the parameter catalog declaration, which belongs to no organization.
     *
     * @param aggregateId identifier stored in {@code aggregate_id}
     * @param messageKey Kafka message key stored in {@code message_key}
     * @return the routing of a platform row
     */
    public static OutboxRouting platform(Long aggregateId, String messageKey) {
        return new OutboxRouting(OutboxEventEntity.AGGREGATE_PARAMETER_CATALOG, aggregateId, messageKey, null);
    }
}
