package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.dtos.attempts.AttemptResultItem;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Repositorio del detalle por pregunta de una evaluacion corregida (HU32).
 */
@SuppressWarnings("PMD.AvoidDuplicateLiterals")
public interface EvaluationItemRepository extends NoDeleteRepository<EvaluationItemEntity, Long> {

    /**
     * El detalle de una evaluacion.
     *
     * @param evaluationId la evaluacion
     * @return una fila por pregunta corregida
     */
    List<EvaluationItemEntity> findByEvaluationId(UUID evaluationId);

    /**
     * El detalle de varias evaluaciones en una sola consulta (vista previa del impacto).
     *
     * @param evaluationIds las evaluaciones
     * @return las filas de todas, sin orden entre evaluaciones
     */
    List<EvaluationItemEntity> findByEvaluationIdIn(Collection<UUID> evaluationIds);

    /**
     * Finds evaluation detail rows only when the evaluation belongs to the caller organization.
     * @param evaluationId evaluation identifier
     * @param organizationId owning organization identifier
     * @return the active detail rows for the evaluation
     */
    @Query("select ei from EvaluationItemEntity ei join EvaluationEntity e on e.id = ei.evaluationId "
            + "join ContentEntity c on c.id = e.contentId where e.id = :evaluationId "
            + "and c.organizationId = :organizationId and e.deletedAt is null and c.deletedAt is null "
            + "and ei.deletedAt is null")
    List<EvaluationItemEntity> findByEvaluationIdAndOrganizationId(@Param("evaluationId") UUID evaluationId,
                                                                    @Param("organizationId") UUID organizationId);

    /**
     * HU116: el detalle de una evaluacion que corresponde a una version de pregunta del banco.
     *
     * <p>Es una consulta historica (AGENTS §6.4, HU11): no filtra {@code ci.deletedAt}. La alerta apunta a la
     * pregunta que el alumno respondio en esa entrega; si despues se dio de baja del contenido, la fila del
     * detalle sigue siendo parte de la nota y se tiene que poder anular. Es el mismo criterio que
     * {@link #findByEvaluationId}, que usa {@code ANNUL_ATTEMPT}: anular la pregunta o el intento alcanza
     * las mismas filas.</p>
     *
     * @param evaluationId la evaluacion
     * @param versionId    la version de la pregunta alertada
     * @return las filas del detalle cuya pregunta del contenido usa esa version
     */
    @Query("select ei from EvaluationItemEntity ei, ContentItemEntity ci where ci.id = ei.contentItemId "
            + "and ei.evaluationId = :evaluationId and ci.itemVersion.id = :versionId and ei.deletedAt is null")
    List<EvaluationItemEntity> findByEvaluationIdAndItemVersionId(@Param("evaluationId") UUID evaluationId,
                                                                  @Param("versionId") Long versionId);

    /**
     * Finds evaluation detail rows for one question in the caller organization.
     * @param evaluationId evaluation identifier
     * @param versionId item version identifier
     * @param organizationId owning organization identifier
     * @return the active detail rows for the question
     */
    @Query("select ei from EvaluationItemEntity ei, ContentItemEntity ci, EvaluationEntity e, ContentEntity c "
            + "where ci.id = ei.contentItemId and e.id = ei.evaluationId and c.id = e.contentId "
            + "and e.id = :evaluationId and ci.itemVersion.id = :versionId and c.organizationId = :organizationId "
            + "and ei.deletedAt is null and e.deletedAt is null and c.deletedAt is null")
    List<EvaluationItemEntity> findByEvaluationIdAndItemVersionIdAndOrganizationId(
            @Param("evaluationId") UUID evaluationId, @Param("versionId") Long versionId,
            @Param("organizationId") UUID organizationId);

    /**
     * El detalle de una evaluacion ya proyectado a la fila del resultado del alumno (HU62),
     * con el {@code itemVersionId} resuelto desde {@code content_items} y en el orden del contenido.
     *
     * @param evaluationId la evaluacion
     * @return una fila por pregunta, con la version de la pregunta y sus puntajes
     */
    @Query("select new ar.edu.utn.frc.tup.p4.dtos.attempts.AttemptResultItem("
            + "ci.itemVersion.id, ei.pointsObtained, ei.pointsAssigned) "
            + "from EvaluationItemEntity ei, ContentItemEntity ci "
            + "where ci.id = ei.contentItemId and ei.evaluationId = :evaluationId "
            + "order by ci.order")
    List<AttemptResultItem> findResultItems(@Param("evaluationId") UUID evaluationId);
}
