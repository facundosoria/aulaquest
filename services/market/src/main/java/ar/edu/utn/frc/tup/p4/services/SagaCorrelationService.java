package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;

import java.util.Objects;
import java.util.UUID;

/**
 * Resolves a saga event's {@code correlationId} back to the aggregate its
 * originating command belongs to, and that command's type (US-138 T07, design
 * KD10; US-9472 T04). No new column is added to {@code orders}: resolution
 * always goes through the originating command's outbox row.
 */
public interface SagaCorrelationService {

    /**
     * A resolved correlation: the aggregate the originating command belongs
     * to, and that command's {@code event_type} — the only signal that lets a
     * shared result (e.g. {@code HOLD_REJECTED}) be disambiguated between a
     * create, a confirm, a release and an increase (KD10). The aggregate type
     * tells an order's answer from a goal contribution's (US-9472 T04).
     *
     * @param aggregateType the outbox row's {@code aggregate_type}
     * @param aggregateId the resolved aggregate identifier
     * @param commandType the originating command's {@code event_type}
     * @param organizationId the outbox row's organization, the one of the
     *     aggregate the command was written for: the organization an answer to
     *     it must belong to
     */
    record Correlation(String aggregateType, Long aggregateId, String commandType, UUID organizationId) {

        /**
         * Validates the correlation: the aggregate type and the organization
         * are required.
         *
         * @throws NullPointerException when {@code aggregateType} or {@code
         *     organizationId} is null
         */
        public Correlation {
            Objects.requireNonNull(aggregateType, "aggregateType must not be null");
            Objects.requireNonNull(organizationId, "organizationId must not be null");
        }

        /**
         * Builds the correlation of an order command.
         *
         * @param orderId the resolved order identifier
         * @param orderCommandType the originating command's {@code event_type}
         * @param orderOrganizationId the organization of the command's outbox row
         */
        public Correlation(Long orderId, String orderCommandType, UUID orderOrganizationId) {
            this(OutboxEventEntity.AGGREGATE_ORDER, orderId, orderCommandType, orderOrganizationId);
        }
    }

    /**
     * Resolves {@code correlationId} to its {@link Correlation}, by matching
     * it against an outbox row's id (equal to that row's own envelope
     * {@code eventId}).
     *
     * @param correlationId the wire {@code correlationId}, expected to be
     *                       the originating command's envelope {@code eventId}
     * @return the resolved correlation, or {@code null} when unresolved
     *     (a {@code null}/malformed id, or no matching outbox row)
     */
    Correlation resolve(String correlationId);
}
