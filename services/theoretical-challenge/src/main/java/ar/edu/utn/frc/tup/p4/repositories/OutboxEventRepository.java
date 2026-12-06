package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Repositorio de la tabla outbox (HU32-CA7).
 */
public interface OutboxEventRepository extends NoDeleteRepository<OutboxEventEntity, UUID> {

    /** @return organizaciones con eventos pendientes vivos, incluidos los que esperan backoff (INF-05) */
    @Query("select distinct event.organizationId from OutboxEventEntity event "
            + "where event.status = '" + OutboxEventEntity.STATUS_PENDING
            + "' and event.deletedAt IS NULL order by event.organizationId")
    List<UUID> findDistinctOrganizationIds();

    /**
     * Los eventos de un agregado, por ejemplo los de una evaluacion.
     *
     * @param aggregateType el tipo del agregado
     * @param aggregateId   el id del agregado
     * @return los eventos escritos para ese agregado
     */
    List<OutboxEventEntity> findByAggregateTypeAndAggregateId(String aggregateType, String aggregateId);

    /**
     * Contrato G04-Motor v0.5, §5.1: filas listas, sin adelantar a otra de su clave que espera backoff.
     * Se excluyen tambien las sucesoras antes de paginar, para no ocultar otras claves del lote.
     * INT-04: conserva el bloqueo exclusivo hasta guardar el acuse o fallo; otro publicador espera.
     *
     * @param organizationId organization that owns the events
     * @param status el estado, por ejemplo {@code PENDING}
     * @param now    instante de consulta, en UTC
     * @param page   cuantas traer
     * @return las filas disponibles por fecha ascendente e id como desempate estable, sin implicar orden academico
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT event FROM OutboxEventEntity event WHERE event.organizationId = :organizationId "
            + "AND event.status = :status AND event.deletedAt IS NULL "
            + "AND event.nextAttemptAt <= :now AND NOT EXISTS (SELECT previous.outboxId FROM OutboxEventEntity previous "
            + "WHERE previous.organizationId = :organizationId AND previous.status = :status "
            + "AND previous.deletedAt IS NULL AND previous.kafkaKey = event.kafkaKey "
            + "AND previous.createdAt <= event.createdAt AND previous.nextAttemptAt > :now) "
            + "ORDER BY event.createdAt ASC, event.outboxId ASC")
    List<OutboxEventEntity> findReadyToPublish(@Param("organizationId") UUID organizationId,
                                               @Param("status") String status, @Param("now") Instant now,
                                               Pageable page);

    /**
     * INT-04: si una fila anterior de la misma clave espera su backoff. Se consulta despues del lock de
     * {@link #findReadyToPublish}: en READ COMMITTED esa sentencia puede evaluar el {@code NOT EXISTS} con el
     * snapshot de antes de esperar, y esta, por ser nueva, ve el backoff que el otro publicador confirmo.
     *
     * @param organizationId organization that owns the events
     * @param status         el estado, {@code PENDING}
     * @param kafkaKey       la clave de la fila a publicar
     * @param createdAt      cuando se escribio la fila a publicar
     * @param now            instante de consulta, en UTC
     * @return {@code true} si hay que dejarla para la proxima vuelta
     */
    @Query("SELECT COUNT(previous) > 0 FROM OutboxEventEntity previous WHERE previous.organizationId = :organizationId "
            + "AND previous.status = :status AND previous.deletedAt IS NULL AND previous.kafkaKey = :kafkaKey "
            + "AND previous.createdAt <= :createdAt AND previous.nextAttemptAt > :now")
    boolean existsWaitingPredecessor(@Param("organizationId") UUID organizationId, @Param("status") String status,
                                     @Param("kafkaKey") String kafkaKey, @Param("createdAt") Instant createdAt,
                                     @Param("now") Instant now);
}
