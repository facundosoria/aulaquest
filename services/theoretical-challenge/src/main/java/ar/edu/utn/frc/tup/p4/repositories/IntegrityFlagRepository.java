package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.IntegrityFlagEntity;
import ar.edu.utn.frc.tup.p4.models.IntegrityFlagCode;
import ar.edu.utn.frc.tup.p4.models.IntegrityFlagStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** HU113: persistencia de alertas de integridad sin operaciones de borrado físico. HU116: resolucion. */
@SuppressWarnings("PMD.AvoidDuplicateLiterals")
public interface IntegrityFlagRepository extends NoDeleteRepository<IntegrityFlagEntity, UUID> {
    /**
     * D22: alertas activas de una evaluacion para el detalle del intento docente.
     * @param evaluationId evaluacion autorizada
     * @return alertas ordenadas por fecha e id
     */
    List<IntegrityFlagEntity> findByEvaluationIdAndDeletedAtIsNullOrderByCreatedAtAscIdAsc(UUID evaluationId);
    /**
     * Las alertas de una evaluacion, incluidas las dadas de baja: una anulacion ya asentada sigue apuntando a su
     * pregunta aunque la alerta despues se haya dado de baja.
     * @param evaluationId evaluacion autorizada
     * @return alertas ordenadas por fecha e id
     */
    List<IntegrityFlagEntity> findByEvaluationIdOrderByCreatedAtAscIdAsc(UUID evaluationId);

    /**
     * Evita duplicar alertas si el cierre se reintenta.
     * @param attemptId intento cerrado
     * @param versionId pregunta alertada
     * @param code regla disparada
     * @return si ya existe una alerta activa
     */
    @Query("select count(f) > 0 from IntegrityFlagEntity f where f.attemptId = :attemptId "
            + "and f.itemVersionId = :versionId and f.code = :code and f.deletedAt is null")
    boolean existsActive(@Param("attemptId") UUID attemptId, @Param("versionId") Long versionId,
                         @Param("code") IntegrityFlagCode code);

    /**
     * HU116: una alerta activa de un intento, sin importar su evaluacion.
     *
     * @param id        la alerta
     * @param attemptId el intento que la origino
     * @return la alerta, si existe y no fue dada de baja
     */
    Optional<IntegrityFlagEntity> findByIdAndAttemptIdAndDeletedAtIsNull(UUID id, UUID attemptId);

    /**
     * HU116: las alertas de un intento que todavia no se resolvieron.
     *
     * @param attemptId el intento
     * @param statuses  los estados abiertos ({@code OPEN}, {@code CONTACTED})
     * @return las alertas abiertas del intento
     */
    List<IntegrityFlagEntity> findByAttemptIdAndStatusInAndDeletedAtIsNull(UUID attemptId,
                                                                           Collection<IntegrityFlagStatus> statuses);

    /**
     * HU116: las alertas abiertas de una pregunta dentro de un intento.
     *
     * @param attemptId el intento
     * @param versionId la version de la pregunta alertada
     * @param statuses  los estados abiertos
     * @return las alertas abiertas de esa pregunta
     */
    List<IntegrityFlagEntity> findByAttemptIdAndItemVersionIdAndStatusInAndDeletedAtIsNull(UUID attemptId,
                                                                                           Long versionId,
                                                                                           Collection<IntegrityFlagStatus> statuses);

    /**
     * HU117: la alerta de una evaluacion, sin bloqueo, para leer su historial de contactos.
     * @param id identificador de la alerta
     * @param evaluationId evaluacion a la que debe pertenecer
     * @return la alerta activa, si pertenece a esa evaluacion
     */
    Optional<IntegrityFlagEntity> findByIdAndEvaluationIdAndDeletedAtIsNull(UUID id, UUID evaluationId);

    /**
     * Finds an active flag only when its evaluation belongs to the caller organization.
     * @param id flag identifier
     * @param evaluationId evaluation identifier
     * @param organizationId owning organization identifier
     * @return the active flag, if it belongs to the evaluation and organization
     */
    @Query("select f from IntegrityFlagEntity f join EvaluationEntity e on e.id = f.evaluationId "
            + "join ContentEntity c on c.id = e.contentId where f.id = :id and e.id = :evaluationId "
            + "and c.organizationId = :organizationId and e.deletedAt is null and c.deletedAt is null "
            + "and f.deletedAt is null")
    Optional<IntegrityFlagEntity> findByIdAndEvaluationIdAndOrganizationIdAndDeletedAtIsNull(
            @Param("id") UUID id, @Param("evaluationId") UUID evaluationId,
            @Param("organizationId") UUID organizationId);

    /**
     * HU117: la alerta de una evaluacion, bloqueada hasta el fin de la transaccion para que dos contactos
     * simultaneos no pisen su estado.
     * @param id identificador de la alerta
     * @param evaluationId evaluacion a la que debe pertenecer
     * @return la alerta activa, si pertenece a esa evaluacion
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select f from IntegrityFlagEntity f where f.id = :id and f.evaluationId = :evaluationId "
            + "and f.deletedAt is null")
    Optional<IntegrityFlagEntity> lockByIdAndEvaluationId(@Param("id") UUID id,
                                                          @Param("evaluationId") UUID evaluationId);

    /**
     * Locks an active flag only when its evaluation belongs to the caller organization.
     * @param id flag identifier
     * @param evaluationId evaluation identifier
     * @param organizationId owning organization identifier
     * @return the locked flag, if it belongs to the evaluation and organization
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select f from IntegrityFlagEntity f join EvaluationEntity e on e.id = f.evaluationId "
            + "join ContentEntity c on c.id = e.contentId where f.id = :id and e.id = :evaluationId "
            + "and c.organizationId = :organizationId and e.deletedAt is null and c.deletedAt is null "
            + "and f.deletedAt is null")
    Optional<IntegrityFlagEntity> lockByIdAndEvaluationIdAndOrganizationId(
            @Param("id") UUID id, @Param("evaluationId") UUID evaluationId,
            @Param("organizationId") UUID organizationId);

    /**
     * Finds active flags in the requested states for an evaluation in the caller organization.
     * @param evaluationId evaluation identifier
     * @param organizationId owning organization identifier
     * @param statuses states to include
     * @return matching active flags
     */
    @Query("select f from IntegrityFlagEntity f join EvaluationEntity e on e.id = f.evaluationId "
            + "join ContentEntity c on c.id = e.contentId where e.id = :evaluationId "
            + "and c.organizationId = :organizationId and e.deletedAt is null and c.deletedAt is null "
            + "and f.status in :statuses and f.deletedAt is null")
    List<IntegrityFlagEntity> findByEvaluationIdAndOrganizationIdAndStatusInAndDeletedAtIsNull(
            @Param("evaluationId") UUID evaluationId, @Param("organizationId") UUID organizationId,
            @Param("statuses") Collection<IntegrityFlagStatus> statuses);

    /**
     * Finds active flags for one question in an evaluation in the caller organization.
     * @param evaluationId evaluation identifier
     * @param versionId item version identifier
     * @param organizationId owning organization identifier
     * @param statuses states to include
     * @return matching active flags
     */
    @Query("select f from IntegrityFlagEntity f join EvaluationEntity e on e.id = f.evaluationId "
            + "join ContentEntity c on c.id = e.contentId where e.id = :evaluationId "
            + "and f.itemVersionId = :versionId and c.organizationId = :organizationId "
            + "and e.deletedAt is null and c.deletedAt is null and f.status in :statuses and f.deletedAt is null")
    List<IntegrityFlagEntity> findByEvaluationIdAndItemVersionIdAndOrganizationIdAndStatusInAndDeletedAtIsNull(
            @Param("evaluationId") UUID evaluationId, @Param("versionId") Long versionId,
            @Param("organizationId") UUID organizationId, @Param("statuses") Collection<IntegrityFlagStatus> statuses);
}
