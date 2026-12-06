package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.IntegrityFlagResolutionEntity;
import ar.edu.utn.frc.tup.p4.models.IntegrityResolutionAction;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** HU116: asientos de resolucion de alertas, sin operaciones de borrado fisico. */
public interface IntegrityFlagResolutionRepository extends NoDeleteRepository<IntegrityFlagResolutionEntity, UUID> {

    /**
     * El historial de resoluciones de una alerta, sin las que se dieron de baja.
     *
     * @param flagId la alerta
     * @return los asientos de esa alerta
     */
    List<IntegrityFlagResolutionEntity> findByFlagIdAndDeletedAtIsNull(UUID flagId);

    /**
     * Las anulaciones vigentes de una evaluacion: de las acciones pedidas, sin las dadas de baja y sin las que
     * una rectificacion de la nota levanto ({@code integrity_annulment_lift}), de la mas vieja a la mas nueva.
     *
     * @param evaluationId la evaluacion
     * @param actions      las acciones que interesan
     * @return los asientos que siguen vigentes
     */
    @Query("""
            select r from IntegrityFlagResolutionEntity r
            where r.evaluationId = :evaluationId and r.action in :actions and r.deletedAt is null
              and not exists (select l.id from IntegrityAnnulmentLiftEntity l
                              where l.resolutionId = r.id and l.deletedAt is null)
            order by r.resolvedAt asc""")
    List<IntegrityFlagResolutionEntity> findVigentesByEvaluationIdAndActionIn(
            @Param("evaluationId") UUID evaluationId, @Param("actions") Collection<IntegrityResolutionAction> actions);

    /**
     * D26: las anulaciones de una pregunta (ANNUL_ITEM) vigentes, las de la version de ese item de contenido. Una
     * anulacion de intento (ANNUL_ATTEMPT) no entra: corregir una sola pregunta no la levanta.
     *
     * @param evaluationId  la evaluacion del intento
     * @param contentItemId la pregunta corregida
     * @param action        la accion a buscar; en la practica, ANNUL_ITEM
     * @return las anulaciones vigentes de esa pregunta, de la mas antigua a la mas nueva
     */
    @Query("""
            select r from IntegrityFlagResolutionEntity r, IntegrityFlagEntity f, ContentItemEntity ci
            where f.id = r.flagId and ci.id = :contentItemId and ci.itemVersion.id = f.itemVersionId
              and r.evaluationId = :evaluationId and r.action = :action and r.deletedAt is null
              and not exists (select l.id from IntegrityAnnulmentLiftEntity l
                              where l.resolutionId = r.id and l.deletedAt is null)
            order by r.resolvedAt asc""")
    List<IntegrityFlagResolutionEntity> findVigentesItemByContentItem(
            @Param("evaluationId") UUID evaluationId, @Param("contentItemId") Long contentItemId,
            @Param("action") IntegrityResolutionAction action);
}
