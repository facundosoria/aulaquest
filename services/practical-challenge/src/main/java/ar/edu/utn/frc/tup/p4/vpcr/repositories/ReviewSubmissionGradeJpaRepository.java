package ar.edu.utn.frc.tup.p4.vpcr.repositories;

import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewSubmissionGradeEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

/** Repository for VPCR submission grades. */
public interface ReviewSubmissionGradeJpaRepository
        extends JpaRepository<ReviewSubmissionGradeEntity, UUID> {
    /** Loads the latest grade of an attempt.
     * @param attemptId attempt identifier
     * @return latest grade, if any
     */
    Optional<ReviewSubmissionGradeEntity> findFirstByAttemptIdOrderByRevisionDesc(String attemptId);
}
