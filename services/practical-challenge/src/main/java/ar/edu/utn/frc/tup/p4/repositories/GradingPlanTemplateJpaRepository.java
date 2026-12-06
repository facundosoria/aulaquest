package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.GradingPlanTemplateEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Professor-owned template lookups; every query is scoped by the owner so a foreign id never resolves. */
@SuppressWarnings("PMD.CommentSize")
public interface GradingPlanTemplateJpaRepository extends JpaRepository<GradingPlanTemplateEntity, UUID> {
    /**
     * Lists every template of a professor, newest update first.
     * @param ownerProfessorId authenticated professor
     * @return the professor's templates
     */
    List<GradingPlanTemplateEntity> findAllByOwnerProfessorIdOrderByUpdatedAtDescCreatedAtDesc(String ownerProfessorId);

    /**
     * Lists the templates of a professor for one language, newest update first.
     * @param ownerProfessorId authenticated professor
     * @param language document language
     * @return the matching templates
     */
    List<GradingPlanTemplateEntity> findAllByOwnerProfessorIdAndLanguageOrderByUpdatedAtDescCreatedAtDesc(
            String ownerProfessorId, ProgrammingLanguage language);

    /**
     * Resolves a template only when it belongs to the professor.
     * @param id template identity
     * @param ownerProfessorId authenticated professor
     * @return the template, empty when unknown or foreign
     */
    Optional<GradingPlanTemplateEntity> findByIdAndOwnerProfessorId(UUID id, String ownerProfessorId);

    /**
     * Counts the templates of a professor.
     * @param ownerProfessorId authenticated professor
     * @return how many exist
     */
    long countByOwnerProfessorId(String ownerProfessorId);

    /**
     * Tells whether the professor already uses a name, ignoring case.
     * @param ownerProfessorId authenticated professor
     * @param name trimmed name
     * @return true when taken
     */
    boolean existsByOwnerProfessorIdAndNameIgnoreCase(String ownerProfessorId, String name);

    /**
     * Tells whether another template of the professor uses a name, ignoring case.
     * @param ownerProfessorId authenticated professor
     * @param name trimmed name
     * @param id the template being renamed
     * @return true when taken by a different template
     */
    boolean existsByOwnerProfessorIdAndNameIgnoreCaseAndIdNot(String ownerProfessorId, String name, UUID id);
}
