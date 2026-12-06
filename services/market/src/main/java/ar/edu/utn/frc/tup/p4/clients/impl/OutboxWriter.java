package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.OutboxRouting;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.services.OutboxRelayTrigger;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Shared transactional-outbox writer (US-138 T07, design KD4, N1). Every
 * saga command port and {@code OutboxOrderEventPublisher} delegate here to
 * serialize an {@link EventEnvelope} and persist it inside the caller's
 * active transaction. Saga rows take their aggregate and key from the
 * {@link SagaRouting} ({@code "ORDER"}, KD5, or {@code "GOAL_CONTRIBUTION"},
 * US-9472 T03) and catalog offer notices use the {@code "OFFER"} aggregate
 * (US-1052 T02); the row id is the envelope's {@code eventId} itself, not a
 * generated value.
 *
 * <p>Under the {@code kafka} transport, a saved row also wakes the relay once
 * the caller's transaction commits (GitHub #358 / Task #14241, design KD4): the
 * {@code afterCommit} only calls {@link OutboxRelayTrigger#requestRun()}, so
 * nothing is sent on the committing thread and a rollback wakes nothing. With
 * no relay bean ({@code mock}, any other transport) or with {@code
 * market.messaging.relay.wake-on-commit=false}, append works as before.</p>
 */
@Component
public class OutboxWriter {

    /**
     * Repository used to persist the outbox row.
     */
    private final OutboxEventRepository outboxEventRepository;

    /**
     * Mapper used to serialize the envelope to JSON (KD3: plain strings end
     * to end).
     */
    private final ObjectMapper objectMapper;

    /**
     * Supplies the relay runner, or {@code null} when no relay exists in this
     * transport.
     */
    private final Supplier<OutboxRelayTrigger> relayTrigger;

    /**
     * Whether a committed row wakes the relay (KD5).
     */
    private final boolean wakeOnCommit;

    /**
     * Builds a writer that never wakes a relay: rows wait for the scheduled
     * tick. Used where no relay is involved, such as unit tests of the
     * producers.
     *
     * @param repository repository used to persist the outbox row
     * @param mapper mapper used to serialize the envelope
     */
    public OutboxWriter(OutboxEventRepository repository, ObjectMapper mapper) {
        this.outboxEventRepository = repository;
        this.objectMapper = mapper;
        this.relayTrigger = () -> null;
        this.wakeOnCommit = false;
    }

    /**
     * Builds the application writer, which wakes the relay after commit when
     * a relay exists and {@code wake-on-commit} is on.
     *
     * @param repository repository used to persist the outbox row
     * @param mapper mapper used to serialize the envelope
     * @param relayTriggers provider of the relay runner, empty outside
     *     {@code kafka}
     * @param properties messaging properties carrying {@code wake-on-commit}
     */
    @Autowired
    public OutboxWriter(OutboxEventRepository repository, ObjectMapper mapper,
            ObjectProvider<OutboxRelayTrigger> relayTriggers, MessagingProperties properties) {
        this.outboxEventRepository = repository;
        this.objectMapper = mapper;
        this.relayTrigger = relayTriggers::getIfAvailable;
        this.wakeOnCommit = properties.getRelay().isWakeOnCommit();
    }

    /**
     * Serializes and persists the given envelope as an outbox row inside
     * the caller's active transaction.
     *
     * @param topic destination topic the row must eventually be delivered to
     * @param routing routing context; fills {@code aggregate_type},
     *                {@code aggregate_id}, {@code message_key} and
     *                {@code organization_id}
     * @param envelope the fully built envelope to persist
     * @return the envelope's {@code eventId}, i.e. the persisted row's id
     * @throws IllegalStateException when no database transaction is
     *         currently active
     */
    public UUID append(String topic, SagaRouting routing, EventEnvelope<?> envelope) {
        return append(topic, new OutboxRouting(routing.aggregateType(), routing.aggregateId(), routing.messageKey(),
                routing.organizationId()), envelope);
    }

    /**
     * Serializes and persists the given envelope as an outbox row of any
     * aggregate, with its own message key (US-1052 T02), inside the caller's
     * active transaction. The serialized envelope carries {@code
     * organization_id}, the organization of the row (identity adoption, B3):
     * the producers never set it themselves.
     *
     * @param topic destination topic the row must eventually be delivered to
     * @param routing aggregate type and id, message key and organization
     * @param envelope the fully built envelope to persist
     * @return the envelope's {@code eventId}, i.e. the persisted row's id
     * @throws IllegalStateException when no database transaction is currently
     *     active, or when the envelope already belongs to another organization
     */
    public UUID append(String topic, OutboxRouting routing, EventEnvelope<?> envelope) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("OutboxWriter.append requires an active transaction");
        }
        String payload = serialize(routing.organizationId() == null ? envelope
                : envelope.withOrganization(routing.organizationId()));
        OutboxEventEntity entity = OutboxEventEntity.builder()
                .id(envelope.eventId())
                .organizationId(routing.organizationId())
                .aggregateType(routing.aggregateType())
                .aggregateId(routing.aggregateId())
                .messageKey(routing.messageKey())
                .topic(topic)
                .eventType(envelope.eventType())
                .payload(payload)
                .createdAt(Instant.now())
                .processed(false)
                .processedAt(null)
                .build();
        outboxEventRepository.save(entity);
        registerWake();
        return envelope.eventId();
    }

    /**
     * Registers an {@code afterCommit} that asks the relay for a run, when the
     * wake is on and a relay exists (KD4, KD6). One registration per row: the
     * runner coalesces, so the extra requests of a multi-row transaction cost
     * nothing.
     */
    private void registerWake() {
        if (!wakeOnCommit || !TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        OutboxRelayTrigger trigger = relayTrigger.get();
        if (trigger == null) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                trigger.requestRun();
            }
        });
    }

    /**
     * Serializes the envelope to JSON, wrapping the checked Jackson
     * exception since a serialization failure here is a programming error,
     * not a recoverable condition.
     *
     * @param envelope the envelope to serialize
     * @return the JSON representation
     */
    private String serialize(EventEnvelope<?> envelope) {
        try {
            return objectMapper.writeValueAsString(envelope);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize outbox envelope: " + ex.getMessage(), ex);
        }
    }
}
