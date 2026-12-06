package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.IntegrityEvaluationJobEntity;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** ITG-03: pendientes por organizacion y bloqueo para no evaluar dos veces en paralelo. */
public interface IntegrityEvaluationJobRepository extends NoDeleteRepository<IntegrityEvaluationJobEntity, UUID> {
    /**
     * Busca un lote de tareas a las que ya les toca, de la que toca antes a la ultima.
     *
     * <p>Una tarea que falla corre su {@code nextAttemptAt} hacia adelante, asi que pasa al final de
     * la fila: no hace falta paginar por desplazamiento, y las que salen bien no corren a las demas.
     * Las que agotaron los intentos ya no entran.</p>
     *
     * @param organizationId organizacion
     * @param now el instante del barrido
     * @param maxAttempts intentos a partir de los cuales la tarea ya no se reintenta
     * @param page tamano del lote
     * @return ids de evaluaciones pendientes
     */
    @Query("select j.evaluationId from IntegrityEvaluationJobEntity j where j.organizationId = :organizationId "
            + "and j.completedAt is null and j.deletedAt is null and j.attempts < :maxAttempts "
            + "and j.nextAttemptAt <= :now order by j.nextAttemptAt, j.evaluationId")
    List<UUID> findDue(@Param("organizationId") UUID organizationId, @Param("now") Instant now,
                       @Param("maxAttempts") int maxAttempts, Pageable page);

    /**
     * Toma la tarea para calcularla; si otra replica ya la tiene, no espera y devuelve vacio
     * ({@code SKIP LOCKED}), asi cada replica sigue con otra. Su estado se revalida bajo el lock.
     *
     * @param id evaluacion
     * @param organizationId organizacion
     * @return tarea bloqueada, o vacio si no existe o esta tomada
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    @Query("select j from IntegrityEvaluationJobEntity j where j.evaluationId = :id "
            + "and j.organizationId = :organizationId and j.deletedAt is null")
    Optional<IntegrityEvaluationJobEntity> lockJob(@Param("id") UUID id, @Param("organizationId") UUID organizationId);

    /**
     * Lee la tarea para registrar un fallo, en una transaccion aparte de la que se revirtio.
     *
     * @param id evaluacion
     * @param organizationId organizacion
     * @return la tarea, si sigue activa
     */
    @Query("select j from IntegrityEvaluationJobEntity j where j.evaluationId = :id "
            + "and j.organizationId = :organizationId and j.deletedAt is null")
    Optional<IntegrityEvaluationJobEntity> findActive(@Param("id") UUID id, @Param("organizationId") UUID organizationId);
}
