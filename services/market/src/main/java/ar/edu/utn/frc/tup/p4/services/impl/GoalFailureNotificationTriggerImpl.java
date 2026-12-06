package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalCancelReason;
import ar.edu.utn.frc.tup.p4.models.enums.GoalCoinsOutcome;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.services.GoalFailureNotificationTrigger;
import ar.edu.utn.frc.tup.p4.services.GoalNotificationPublisher;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Objects;

/**
 * Implementation of {@link GoalFailureNotificationTrigger} that delegates
 * collective goal failure and cancellation notifications to
 * {@link GoalNotificationPublisher} (US-9479 T02 / Task-9560).
 */
@Component
@RequiredArgsConstructor
public class GoalFailureNotificationTriggerImpl implements GoalFailureNotificationTrigger {

    /**
     * Message of the null check on every hook.
     */
    private static final String GOAL_REQUIRED = "goal must not be null";

    /**
     * Goal notification publisher.
     */
    private final GoalNotificationPublisher goalNotificationPublisher;

    /**
     * {@inheritDoc}
     */
    @Override
    public void onGoalFailedWithRefund(GoalEntity goal) {
        Objects.requireNonNull(goal, GOAL_REQUIRED);
        if (goal.getOnFailure() == GoalFailurePolicy.FORFEIT) {
            throw new IllegalArgumentException(
                    "Cannot trigger refund failure notification for goal with FORFEIT policy: goalId=" + goal.getId());
        }
        goalNotificationPublisher.goalFailed(goal);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void onGoalFailedWithForfeit(GoalEntity goal) {
        Objects.requireNonNull(goal, GOAL_REQUIRED);
        if (goal.getOnFailure() != GoalFailurePolicy.FORFEIT) {
            throw new IllegalArgumentException(
                    "Cannot trigger forfeit failure notification for goal with REFUND policy: goalId=" + goal.getId());
        }
        goalNotificationPublisher.goalFailed(goal);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void onForfeitRefunded(GoalEntity goal) {
        Objects.requireNonNull(goal, GOAL_REQUIRED);
        if (goal.getOnFailure() != GoalFailurePolicy.FORFEIT) {
            throw new IllegalArgumentException(
                    "Cannot notify a refunded forfeit for goal with REFUND policy: goalId=" + goal.getId());
        }
        goalNotificationPublisher.goalFailed(goal, GoalCoinsOutcome.REFUNDED);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void onGoalCancelled(GoalEntity goal) {
        Objects.requireNonNull(goal, GOAL_REQUIRED);
        goalNotificationPublisher.goalCancelled(goal, GoalCancelReason.PROFESSOR);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void onGoalCancelledByCourseArchive(GoalEntity goal) {
        Objects.requireNonNull(goal, GOAL_REQUIRED);
        goalNotificationPublisher.goalCancelled(goal, GoalCancelReason.COURSE_ARCHIVED);
    }
}
