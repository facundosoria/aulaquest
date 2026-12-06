package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.QuizDraftEntity;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

/**
 * El borrador del creador de desafios teoricos: a lo sumo uno vivo por profesor y curso, en su organizacion.
 */
@Repository
public interface QuizDraftRepository extends NoDeleteRepository<QuizDraftEntity, UUID> {

    /**
     * El borrador vivo del profesor para un curso, en su organizacion.
     *
     * @param organizationId la organizacion del contexto validado
     * @param professorId    el profesor
     * @param courseCohortId el curso del desafio
     * @return el borrador, o vacio si no tiene uno para ese curso o ya lo borro
     */
    Optional<QuizDraftEntity> findByOrganizationIdAndProfessorIdAndCourseCohortIdAndDeletedAtIsNull(
            UUID organizationId, String professorId, UUID courseCohortId);
}
