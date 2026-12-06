package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.GoalEntity;

import java.util.UUID;

/**
 * Service orchestrating the scheduled closing of expired collective goals
 * (US-9475 T01, Taiga task #9541).
 *
 * <p>Finds {@code OPEN} goals past their {@code closes_at} deadline in batches
 * and closes each in its own transaction. Concurrency conflicts on the same goal
 * are resolved by optimistic locking ({@code @Version}), allowing a single
 * winning instance while concurrent attempts are skipped without error (CA1).</p>
 */
public interface GoalClosureService {

    /**
     * Scans for expired {@code OPEN} collective goals in batches and closes each
     * in its own transaction.
     */
    void closeOverdueGoals();

    /**
     * Closes a single collective goal by identifier in its own transaction.
     * Skips without error if the goal is no longer {@code OPEN} or if another
     * instance wins the {@code @Version} optimistic lock.
     *
     * @param goalId identifier of the collective goal to close
     */
    void closeGoal(Long goalId);

    /**
     * Fails an expired goal under the {@code REFUND} failure policy
     * (US-9475 / Task #9542). Transitions the goal to {@code FAILED}.
     *
     * @param goal the open goal to fail with refund
     */
    void failWithRefund(GoalEntity goal);

    /**
     * Fails an expired goal under the {@code FORFEIT} failure policy
     * (US-9475 / Task #9543). Transitions the goal to {@code FORFEITING}.
     *
     * @param goal the open goal to fail with forfeiture
     */
    void failWithForfeit(GoalEntity goal);

    /**
     * Applies confirmation of collective purchase forfeit from Accounting
     * (US-9475 / Task #9543). Transitions all held contributions to
     * {@code CHARGED}, the goal to {@code FAILED}, and triggers the forfeit
     * failure notification.
     *
     * @param goalRef canonical reference of the collective goal
     */
    void applyForfeitConfirmed(UUID goalRef);

    /**
     * Applies rejection of collective purchase forfeit from Accounting
     * (US-9475 / Task #9543). Recalculates with remaining held contributions
     * and re-dispatches the charge. If no held contributions remain,
     * transitions the goal to {@code FAILED}. A goal marked
     * {@code cancel_pending} by an archived cohort is cancelled instead, and
     * every contribution still held is released with
     * {@code COLLECTIVE_CANCELLED} (issue #357).
     *
     * @param goalRef canonical reference of the collective goal
     * @param reason rejection reason from Accounting
     */
    void applyForfeitRejected(UUID goalRef, String reason);

    /**
     * Cancels an open collective goal (D11, US-9475 / Task #9544).
     * Transitions the goal to {@code CANCELLED}, releases every held
     * contribution with {@code COLLECTIVE_CANCELLED} regardless of the
     * failure policy, and triggers the cancellation notification hook.
     *
     * @param goal the collective goal to cancel
     */
    void cancel(GoalEntity goal);

    /**
     * Cancels all active goals for an archived course cohort (US-9476
     * Task #9549, issue #357). Draft goals are logically discarded; open
     * goals are cancelled and every held contribution is released with
     * {@code COLLECTIVE_CANCELLED} in the same transaction, because
     * Accounting keeps the cohort pending until those holds are released;
     * settling and forfeiting goals are marked with {@code cancel_pending}
     * and release their holds when the charge is rejected; terminal goals
     * remain untouched.
     *
     * <p>Issue #357 supersedes the premise of DEC-029 D24, which assumed
     * Accounting released the holds itself when it deactivated the
     * accounts.</p>
     *
     * @param organizationId organization the event is processed under; only its
     *     goals are touched
     * @param courseId identifier of the archived course cohort
     */
    void cancelGoalsOnCourseArchived(UUID organizationId, String courseId);
}
