package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.GradeRectificationEntity;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * HU54 - Los asientos inmutables de rectificacion. Solo se insertan y se leen.
 */
@Repository
public interface GradeRectificationRepository extends NoDeleteRepository<GradeRectificationEntity, UUID> {

    /**
     * El asiento de una revision concreta. Se busca por la revision que se leyo de la evaluacion, no por
     * la ultima: si entre las dos lecturas se confirma otra, la respuesta sigue siendo coherente.
     *
     * @param evaluationId  la evaluacion
     * @param gradeRevision la revision leida
     * @return el asiento de esa revision, o vacio si no existe
     */
    Optional<GradeRectificationEntity> findByEvaluationIdAndGradeRevision(UUID evaluationId, int gradeRevision);

    /**
     * El historial de rectificaciones de una evaluacion, de la mas vieja a la mas nueva.
     *
     * @param evaluationId la evaluacion
     * @return los asientos ordenados por revision
     */
    List<GradeRectificationEntity> findByEvaluationIdOrderByGradeRevisionAsc(UUID evaluationId);
}
