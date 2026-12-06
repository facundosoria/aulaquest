package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/**
 * Persistence of the consents.
 */
public interface AssessmentConsentJpaRepository extends JpaRepository<AssessmentConsentEntity, UUID> {

    /**
     * Gives the consents recorded for an attempt, so their version and text hash can
     * be retrieved.
     * @param attemptId the attempt
     * @return the consents, oldest first
     */
    List<AssessmentConsentEntity> findByAttemptIdOrderByRecordedAtAsc(String attemptId);
}
