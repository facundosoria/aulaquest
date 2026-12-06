package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.TeacherCorrectionEntity;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;
import java.util.Optional;

/**
 * JPA repository for {@link TeacherCorrectionEntity}.
 */
@SuppressWarnings("PMD.CommentSize")
public interface TeacherCorrectionJpaRepository extends JpaRepository<TeacherCorrectionEntity, UUID> {
    /**
     * Existing teacher grades block initial automated correction publication.
     * @param attemptId owning attempt
     * @return whether a manual correction exists
     */
    boolean existsByAttemptId(String attemptId);

    /**
     * Latest manual correction always wins the effective grade shown with automated feedback.
     * @param attemptId owning attempt
     * @return newest manual correction, empty when none exists
     */
    Optional<TeacherCorrectionEntity> findFirstByAttemptIdOrderByVersionDescCreationDatetimeDesc(String attemptId);
}
