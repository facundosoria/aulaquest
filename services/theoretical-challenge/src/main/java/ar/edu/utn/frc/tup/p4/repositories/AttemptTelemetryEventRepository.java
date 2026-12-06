package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AttemptTelemetryEventEntity;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** HU113: persistencia de hechos telemétricos sin operaciones de borrado físico. */
public interface AttemptTelemetryEventRepository
        extends NoDeleteRepository<AttemptTelemetryEventEntity, UUID>, AttemptTelemetryBatch {
    /**
     * Hechos activos ordenados por secuencia para cálculo reproducible de alertas.
     * @param attemptId intento evaluado
     * @return hechos activos en orden de secuencia
     */
    @Query("select e from AttemptTelemetryEventEntity e where e.attemptId = :attemptId and e.deletedAt is null "
            + "order by e.sequence")
    List<AttemptTelemetryEventEntity> findActiveByAttemptId(@Param("attemptId") UUID attemptId);

    /**
     * HU118: vacia el texto de las fotos ({@code ANSWER_SNAPSHOT}) de hasta {@code batchSize} intentos cerrados,
     * sin alertas {@code OPEN} ni {@code CONTACTED}, cuyo cierre y ultima resolucion (HU116) son anteriores al
     * corte. Saca la clave {@code text} y marca {@code deleted_at}: no hace falta {@code DELETE} (HU20) y la fila
     * conserva su {@code seq} para la idempotencia de la ingesta.
     *
     * <p>Las alertas y las resoluciones dadas de baja no cuentan. El intento se elige en el mismo {@code UPDATE}
     * que lo vacia, asi una alerta que cambia de estado en el medio no deja una foto vaciada por error. Es nativa
     * porque usa el operador {@code -} de {@code jsonb}.</p>
     * @param organizationId organization that owns the attempts
     * @param cutoff instante hasta el cual el cierre y la ultima resolucion ya cumplieron el margen
     * @param now instante del barrido, que queda en {@code deleted_at}
     * @param batchSize tope de intentos por vuelta
     * @return cuantas fotos vacio
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE teoricos.attempt_telemetry_event t SET data = t.data - 'text', deleted_at = :now "
            + "WHERE t.type = 'ANSWER_SNAPSHOT' AND t.deleted_at IS NULL AND t.attempt_id IN ("
            + "SELECT e.delivery_id FROM teoricos.evaluation e "
            + "JOIN teoricos.contents c ON c.id = e.content_id "
            + "WHERE c.organization_id = :organizationId AND e.closed_at IS NOT NULL "
            + "AND e.closed_at <= :cutoff AND e.deleted_at IS NULL "
            + "AND EXISTS (SELECT 1 FROM teoricos.attempt_telemetry_event s WHERE s.attempt_id = e.delivery_id "
            + "AND s.type = 'ANSWER_SNAPSHOT' AND s.deleted_at IS NULL) "
            + "AND NOT EXISTS (SELECT 1 FROM teoricos.integrity_flag f WHERE f.attempt_id = e.delivery_id "
            + "AND f.status IN ('OPEN', 'CONTACTED') AND f.deleted_at IS NULL) "
            + "AND NOT EXISTS (SELECT 1 FROM teoricos.integrity_flag_resolution r WHERE r.evaluation_id = e.id "
            + "AND r.resolved_at > :cutoff AND r.deleted_at IS NULL) "
            + "ORDER BY e.closed_at LIMIT :batchSize)", nativeQuery = true)
    int purgeResolvedSnapshots(@Param("organizationId") UUID organizationId, @Param("cutoff") Instant cutoff,
                               @Param("now") Instant now,
                               @Param("batchSize") int batchSize);
}
