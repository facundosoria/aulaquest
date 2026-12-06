package ar.edu.utn.frc.tup.p4.reporting.repositories;

import ar.edu.utn.frc.tup.p4.reporting.entities.StudentChallengeId;
import ar.edu.utn.frc.tup.p4.reporting.entities.StudentChallengeOutcome;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Spring Data JPA repository of the settled challenges (V30).
 */
@Repository
public interface StudentChallengeOutcomeRepository
        extends JpaRepository<StudentChallengeOutcome, StudentChallengeId> {
}
