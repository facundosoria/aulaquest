package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalItemDeliveryStatus;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Repository interface for managing collective goal contributions
 * ({@link GoalContributionEntity}, US-9464 T04, Taiga task #9487).
 */
@Repository
public interface GoalContributionRepository
        extends JpaRepository<GoalContributionEntity, Long> {

    /**
     * Finds the single contribution row for a student in a collective goal
     * (matching the {@code uk_goal_contribution_goal_student} unique
     * constraint, CA3).
     *
     * @param organizationId organization the contribution must belong to
     * @param goalId collective goal identifier
     * @param studentId student identifier
     * @return the student's contribution row for that goal, if any
     */
    Optional<GoalContributionEntity> findByOrganizationIdAndGoalIdAndStudentId(
            UUID organizationId, Long goalId, String studentId);

    /**
     * Finds the contribution carrying the given Accounting-issued
     * {@code holdId} (indexed by {@code idx_goal_contribution_hold_id}, CA3).
     * Used to correlate asynchronous {@code HOLD_RELEASED} and
     * {@code HOLD_EXPIRED} events that arrive without a {@code correlationId}.
     * The index is non-unique; if corrupted data contains more than one match,
     * Spring Data raises {@code IncorrectResultSizeDataAccessException}.
     *
     * @param holdId Accounting-issued hold identifier
     * @return the contribution carrying that hold identifier, if any
     */
    Optional<GoalContributionEntity> findByHoldId(String holdId);

    /**
     * Reads a contribution's goal identifier as a scalar, without loading the
     * entity (US-9473 T04): the hold answer handler locks the goal first and
     * only then reads the contribution, so it sees the latest committed row.
     *
     * @param id contribution identifier
     * @return the contribution's goal identifier, if the contribution exists
     */
    @Query("SELECT c.goalId FROM GoalContributionEntity c WHERE c.id = :id")
    Optional<Long> findGoalIdById(@Param("id") Long id);

    /**
     * Finds all contributions for a collective goal matching the specified
     * status.
     *
     * @param goalId collective goal identifier
     * @param status required contribution status
     * @return matching contributions for that goal
     */
    List<GoalContributionEntity> findByGoalIdAndStatus(
            Long goalId, GoalContributionStatus status);

    /**
     * Finds all contributions for a collective goal whose status belongs to
     * the supplied set, used when building settlement, forfeiture, or refund
     * batches.
     *
     * @param goalId collective goal identifier
     * @param statuses contribution statuses to include
     * @return matching contributions for that goal
     */
    List<GoalContributionEntity> findByGoalIdAndStatusIn(
            Long goalId, Collection<GoalContributionStatus> statuses);

    /**
     * Finds the contributions of a collective goal of an organization whose
     * status belongs to the supplied set, for the HTTP read of its contributors.
     *
     * @param organizationId organization the contributions must belong to
     * @param goalId collective goal identifier
     * @param statuses contribution statuses to include
     * @return matching contributions for that goal
     */
    List<GoalContributionEntity> findByOrganizationIdAndGoalIdAndStatusIn(
            UUID organizationId, Long goalId, Collection<GoalContributionStatus> statuses);

    /**
     * Finds distinct student identifiers of all contributors for a collective goal
     * whose contribution is in one of the active hold, charge, or release statuses
     * (US-9479 T02 / Task-9560).
     *
     * @param goalId collective goal identifier
     * @param statuses contribution statuses qualifying as contributors
     * @return list of distinct student identifiers
     */
    @Query("""
            SELECT DISTINCT c.studentId FROM GoalContributionEntity c
            WHERE c.goalId = :goalId
              AND c.status IN :statuses
            """)
    List<String> findDistinctStudentIdsByGoalIdAndStatusIn(
            @Param("goalId") Long goalId,
            @Param("statuses") Collection<GoalContributionStatus> statuses);

    /**
     * Finds a student's contribution for a goal identified by its canonical
     * {@code goalRef} UUID, using an explicit JPQL join on
     * {@code goal_id = goal.id}. Used for asynchronous reward item crediting
     * where the event carries {@code goal_ref} as the external order identifier.
     *
     * @param goalRef canonical reference of the parent goal
     * @param studentId contributing student identifier
     * @return the matching contribution row, if any
     */
    @Query("""
            SELECT c FROM GoalContributionEntity c
            JOIN GoalEntity g ON c.goalId = g.id
            WHERE g.goalRef = :goalRef
              AND c.studentId = :studentId
            """)
    Optional<GoalContributionEntity> findByGoalRefAndStudentId(
            @Param("goalRef") UUID goalRef,
            @Param("studentId") String studentId);

    /**
     * Finds contributions in the given reward item delivery state whose item
     * request was dispatched before the specified threshold timestamp, used by
     * the delivery timeout job (US-9474 T04), at most {@code limit} at a time.
     *
     * @param itemStatus reward item delivery state
     * @param threshold cutoff timestamp for timeout evaluation
     * @param limit maximum number of contributions returned
     * @return contributions exceeding the delivery timeout threshold
     */
    List<GoalContributionEntity> findByItemStatusAndItemRequestedAtBefore(
            GoalItemDeliveryStatus itemStatus, LocalDateTime threshold, Limit limit);

    /**
     * Finds all contributions for a collective goal regardless of status.
     *
     * @param goalId collective goal identifier
     * @return all contributions recorded for that goal
     */
    List<GoalContributionEntity> findByGoalId(Long goalId);
}
