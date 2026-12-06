package com.utn.socialnotifications.notifications.evaluationreview.repository;

import com.utn.socialnotifications.notifications.evaluationreview.model.EvaluationReviewPending;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * Intentos con la nota de la IA en revisión, contados en el aviso agrupado del docente.
 */
@Repository
public interface EvaluationReviewPendingRepository extends JpaRepository<EvaluationReviewPending, UUID> {

    /**
     * Cuenta los intentos pendientes de un grupo de aviso.
     *
     * @param teacherId docente titular.
     * @param referenceKey grupo del aviso.
     * @return cantidad de intentos pendientes.
     */
    long countByTeacherIdAndReferenceKey(UUID teacherId, String referenceKey);

    /**
     * Toma, hasta el fin de la transacción, el candado que serializa a los eventos de un mismo grupo.
     *
     * <p>Sin él, dos eventos concurrentes del mismo grupo contarían sobre una foto vieja y el segundo
     * chocaría con el índice único del aviso no leído.</p>
     *
     * @param groupKey clave textual del grupo (docente y referencia).
     * @return texto vacío; solo importa el efecto del candado.
     */
    @Query(value = "SELECT CAST(pg_advisory_xact_lock(hashtextextended(:groupKey, 0)) AS text)",
            nativeQuery = true)
    String lockGroup(@Param("groupKey") String groupKey);
}
