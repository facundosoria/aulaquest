package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeProgressEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Repositorio de persistencia para la proyeccion de progreso por alumno y desafio.
 */
public interface ChallengeProgressRepository
        extends JpaRepository<ChallengeProgressEntity, UUID> {

    /**
     * Busca la proyeccion de progreso de un alumno en un desafio.
     * @param organizationId organization owning the records
     * @param studentId Identificador del alumno
     * @param challengeId Identificador del desafio
     * @param courseId Identificador del curso o cohorte
     * @return Registro de progreso si existe
     */
    Optional<ChallengeProgressEntity> findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(
            UUID organizationId, UUID studentId, UUID challengeId, UUID courseId);

    /** Loads existing projections for a locked progress page.
     * @param organizationId owning organization
     * @param studentId student identity
     * @param courseId cohort identity
     * @param challengeIds page challenge identities
     * @return existing projections
     */
    List<ChallengeProgressEntity> findByOrganizationIdAndStudentIdAndCourseIdAndChallengeIdIn(
            UUID organizationId, UUID studentId, UUID courseId, Collection<UUID> challengeIds);
}
