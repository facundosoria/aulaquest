package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLifeDepletionEntity;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Life depletions recorded from Accounting life debits. */
public interface AttemptLifeDepletionRepository extends JpaRepository<AttemptLifeDepletionEntity, UUID> {

    /** Latest non-reversed depletion of one life account.
     * @param organizationId owning organization
     * @param studentId student of the account
     * @param courseId course cohort of the account
     * @return the newest depletion still in force, if any
     */
    Optional<AttemptLifeDepletionEntity>
            findFirstByOrganizationIdAndStudentIdAndCourseIdAndReversedFalseOrderByDebitedAtDescReceivedAtDesc(
                    UUID organizationId, UUID studentId, UUID courseId);

    /** Depletions caused by one attempt.
     * @param attemptId debited Motor attempt
     * @return recorded depletions, reversed or not
     */
    List<AttemptLifeDepletionEntity> findByAttemptId(UUID attemptId);
}
