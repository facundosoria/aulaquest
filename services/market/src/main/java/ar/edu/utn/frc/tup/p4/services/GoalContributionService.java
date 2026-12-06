package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.goals.GoalContributionRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalContributionResponseDto;
import java.util.UUID;

/**
 * Service for a student's contribution to a collective goal (US-9473 T03).
 *
 * <p>A contribution runs at most once per idempotency key. It locks the
 * goal, computes the effective amount, requests the Accounting hold (or its
 * increase) through the outbox and commits the amount on the goal. The
 * Accounting answer is applied later by {@code GoalHoldEventHandler}.</p>
 */
public interface GoalContributionService {

    /**
     * Contributes coins to an open collective goal of the course. Also
     * rejects a disabled market and a goal missing from the course.
     *
     * @param organizationId organization of the caller; the goal must belong to it
     * @param courseId identifier of the course cohort
     * @param goalId identifier of the collective goal
     * @param studentId identifier of the contributing student (gateway header)
     * @param request validated amount and idempotency key
     * @return the accepted contribution, or the replay of an earlier one
     * @throws ar.edu.utn.frc.tup.p4.exceptions.IdempotencyKeyConflictException
     *         when the key was used for a different contribution
     * @throws ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException
     *         when the requester is not a student of the course
     * @throws ar.edu.utn.frc.tup.p4.exceptions.GoalNotOpenException
     *         when the goal no longer accepts the student's contributions
     * @throws ar.edu.utn.frc.tup.p4.exceptions.ContributionInProgressException
     *         when the student's previous contribution awaits Accounting
     */
    GoalContributionResponseDto contribute(UUID organizationId, String courseId, Long goalId, String studentId,
            GoalContributionRequestDto request);
}
