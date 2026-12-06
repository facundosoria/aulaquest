package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.GoalContributionRequestEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

/**
 * Repository interface for managing idempotent goal contribution request
 * records ({@link GoalContributionRequestEntity}, US-9464 T04).
 */
@Repository
public interface GoalContributionRequestRepository
        extends JpaRepository<GoalContributionRequestEntity, Long> {

    /**
     * Finds the idempotent contribution request record that consumed the given
     * idempotency key for a specific student (matching the
     * {@code uk_goal_contribution_request_student_idempotency_key} composite
     * unique constraint, CA3).
     *
     * @param organizationId organization the key is scoped to
     * @param studentId student identifier
     * @param idempotencyKey client-supplied idempotency key
     * @return the persisted request record for that student and key, if any
     */
    Optional<GoalContributionRequestEntity> findByOrganizationIdAndStudentIdAndIdempotencyKey(
            UUID organizationId, String studentId, String idempotencyKey);
}
