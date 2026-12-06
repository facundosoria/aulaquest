package com.utn.tpi.roadmap.events.outbox;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Repositorio JPA para la persistencia y sondeo de {@link OutboxEventEntity} (T-01.12.5).
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public interface OutboxEventRepository extends JpaRepository<OutboxEventEntity, UUID> {

    /**
     * Bloquea un lote de eventos elegibles usando FOR UPDATE SKIP LOCKED para permitir
     * procesamiento concurrente sin contención entre instancias. Incluye PENDING sin
     * backoff pendiente y PROCESSING cuyo lock ya venció (recuperación ante caídas).
     *
     * @param limit tamaño máximo del lote a reclamar
     * @param organizationId organización cuyos eventos se reclaman
     * @return lista de eventos bloqueados para que el poller los marque PROCESSING
     */
    @Query(value = "SELECT * FROM outbox_event WHERE deleted_at IS NULL AND ("
            + "(status = 'PENDING' AND (next_attempt_at IS NULL OR next_attempt_at <= now())) "
            + "OR (status = 'PROCESSING' AND (locked_until IS NULL OR locked_until <= now()))"
            + ") AND organization_id = :organizationId"
            + " ORDER BY created_at, id LIMIT :limit FOR UPDATE SKIP LOCKED", nativeQuery = true)
    List<OutboxEventEntity> lockClaimableBatch(@Param("limit") int limit,
                                               @Param("organizationId") UUID organizationId);

    /**
     * Claims rows for the bound organization, retaining the simple test and legacy call shape.
     * @param limit maximum batch size
     * @return claimed events
     */
    default List<OutboxEventEntity> lockClaimableBatch(int limit) {
        return lockClaimableBatch(limit,
                com.utn.tpi.roadmap.common.organization.OrganizationContext.requireCurrent());
    }

    /**
     * Cuenta los eventos PROCESSING cuyo lock ya venció.
     *
     * @param status estado PROCESSING
     * @param now instante de referencia
     * @return cantidad de eventos recuperables
     */
    @Query("SELECT COUNT(e) FROM OutboxEventEntity e WHERE e.status = :status "
            + "AND (e.lockedUntil IS NULL OR e.lockedUntil <= :now)")
    long countByStatusWithExpiredLock(@Param("status") OutboxStatus status, @Param("now") Instant now);

    /**
     * Resetea un evento FAILED a PENDING para reintentarlo, limpiando lock, error y backoff.
     *
     * @param eventId identificador de contrato del evento
     * @param organizationId organización dueña del evento
     * @param pending estado destino
     * @param failed estado exigido
     * @return cantidad de filas actualizadas (0 si no existe o no está FAILED)
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE OutboxEventEntity e SET e.status = :pending, e.attempts = 0, e.lockedUntil = null, "
            + "e.lockedBy = null, e.lastError = null, e.nextAttemptAt = null "
            + "WHERE e.eventId = :eventId AND e.organizationId = :organizationId "
            + "AND e.status = :failed AND e.deletedAt IS NULL")
    int resetFailedByEventId(@Param("eventId") UUID eventId, @Param("organizationId") UUID organizationId,
                             @Param("pending") OutboxStatus pending, @Param("failed") OutboxStatus failed);

    /**
     * Resetea todos los eventos FAILED a PENDING para reintentarlos en lote.
     *
     * @param organizationId organización dueña de los eventos
     * @param pending estado destino
     * @param failed estado exigido
     * @return cantidad de filas actualizadas
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE OutboxEventEntity e SET e.status = :pending, e.attempts = 0, e.lockedUntil = null, "
            + "e.lockedBy = null, e.lastError = null, e.nextAttemptAt = null "
            + "WHERE e.organizationId = :organizationId AND e.status = :failed AND e.deletedAt IS NULL")
    int resetAllFailed(@Param("organizationId") UUID organizationId,
                       @Param("pending") OutboxStatus pending, @Param("failed") OutboxStatus failed);

    /**
     * Busca un evento por su eventId único del envelope.
     *
     * @param eventId identificador del evento
     * @return el evento si existe
     */
    Optional<OutboxEventEntity> findByEventId(UUID eventId);

    /**
     * Cuenta la cantidad de eventos en un estado dado.
     *
     * @param status estado buscado
     * @return cantidad de eventos en ese estado
     */
    long countByStatus(OutboxStatus status);

    /**
     * Obtiene el created_at más antiguo de los eventos en un estado dado.
     * Se usa para medir la edad del backlog y alimentar la sonda de salud.
     *
     * @param status estado consultado
     * @return instante de creación más antiguo, vacío si no hay filas
     */
    @Query("SELECT MIN(e.createdAt) FROM OutboxEventEntity e WHERE e.status = :status")
    Optional<Instant> findOldestCreatedAtByStatus(@Param("status") OutboxStatus status);
}
