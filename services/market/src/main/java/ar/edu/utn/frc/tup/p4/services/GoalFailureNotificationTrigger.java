package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.GoalEntity;

/**
 * Hook triggered when a collective goal fails, notifying course students
 * or contributors about the outcome (US-9475 T02, DEC-029 D26).
 */
public interface GoalFailureNotificationTrigger {

    /**
     * Hook invoked when a collective goal fails and its coin contributions
     * are refunded to the students.
     *
     * @param goal the failed goal entity
     */
    void onGoalFailedWithRefund(GoalEntity goal);

    /**
     * Hook invoked when a collective goal fails under FORFEIT policy and
     * debited coins are lost from the course economy.
     *
     * @param goal the failed goal entity
     */
    void onGoalFailedWithForfeit(GoalEntity goal);

    /**
     * Hook invoked when a collective goal under FORFEIT policy fails without
     * its forfeit charge: Accounting kept rejecting it, so its holds are
     * released and the coins go back to the students (GitHub #374).
     *
     * @param goal the failed goal entity
     */
    void onForfeitRefunded(GoalEntity goal);

    /**
     * Hook invoked when a collective goal is cancelled by the instructor
     * and its coin contributions are refunded to the students (US-9475 T04).
     *
     * @param goal the cancelled goal entity
     */
    void onGoalCancelled(GoalEntity goal);

    /**
     * Hook invoked when a collective goal is cancelled because its course
     * cohort was archived (US-9476 T03, D24). The notification carries
     * {@code cancel_reason = COURSE_ARCHIVED}, so the professor is among
     * its recipients.
     *
     * @param goal the cancelled goal entity
     */
    void onGoalCancelledByCourseArchive(GoalEntity goal);
}
