package ar.edu.utn.frc.tup.p4.llm.outbox;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.Optional;

/** Persistence access for pending LLM domain events. */
public interface LlmOutboxRepository extends JpaRepository<LlmOutboxEventEntity, UUID> {

    /**
     * Serializes eligibility decisions against stored delivery state.
     * @param id immutable event identity
     * @return locked event when present
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select event from LlmOutboxEventEntity event where event.id = :id and exists "
            + "(select attempt.id from AttemptEntity attempt join attempt.practicalChallenge challenge "
            + "where attempt.id = event.aggregateId and attempt.organizationId = event.organizationId "
            + "and challenge.organizationId = event.organizationId)")
    Optional<LlmOutboxEventEntity> findByIdForUpdate(UUID id);

    /**
     * Checks every delivery state, including exhausted and published events.
     * @param aggregateId owning attempt
     * @param eventType event identity category
     * @return whether an event already owns the evaluation request
     */
    Optional<LlmOutboxEventEntity> findByAggregateIdAndEventType(String aggregateId, String eventType);

    /**
     * Scans committed close events independently of their broker delivery state.
     * @param eventType event category
     * @param afterId exclusive attempt cursor
     * @param page bounded scan size
     * @return events ordered by attempt identity
     */
    List<LlmOutboxEventEntity> findByEventTypeAndAggregateIdGreaterThanOrderByAggregateIdAsc(
            String eventType, String afterId, Pageable page);

    /**
     * Returns a bounded oldest-first delivery batch.
     * @param status required outbox status
     * @param now latest eligible retry instant
     * @return pending events
     */
    List<LlmOutboxEventEntity> findTop50ByStatusAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
            LlmOutboxStatus status, Instant now);

    /**
     * Cuenta los eventos de un estado agrupados por su motivo de retención.
     * @param status estado que se quiere contar
     * @return una fila por motivo y su total, como {@code [String, Long]}
     */
    @Query("select event.lastError, count(event) from LlmOutboxEventEntity event "
            + "where event.status = :status group by event.lastError")
    List<Object[]> countByStatusGroupedByLastError(@Param("status") LlmOutboxStatus status);

    /**
     * Cuenta los eventos de un estado anteriores a un corte, por motivo.
     * @param status estado que se quiere contar
     * @param createdBefore instante límite excluyente de creación
     * @return una fila por motivo y su total, como {@code [String, Long]}
     */
    @Query("select event.lastError, count(event) from LlmOutboxEventEntity event "
            + "where event.status = :status and event.createdAt < :createdBefore group by event.lastError")
    List<Object[]> countByStatusCreatedBeforeGroupedByLastError(@Param("status") LlmOutboxStatus status,
            @Param("createdBefore") Instant createdBefore);
}
