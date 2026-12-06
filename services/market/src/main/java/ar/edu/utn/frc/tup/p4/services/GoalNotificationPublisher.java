package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalCoinsOutcome;
import ar.edu.utn.frc.tup.p4.models.enums.GoalCancelReason;

/**
 * Domain port recording goal notification intents within the caller's active
 * transaction (US-9479 T02 / Task-9560).
 *
 * <p>Never invokes remote microservices synchronously. Inserts an intent row in
 * {@code goal_notification} to be dispatched asynchronously by the background
 * dispatcher.</p>
 */
public interface GoalNotificationPublisher {

    /**
     * Records a notification intent for when a collective goal is published.
     *
     * @param goal the published goal entity
     */
    void goalPublished(GoalEntity goal);

    /**
     * Records a notification intent for when a collective goal is close to closing.
     *
     * @param goal the closing soon goal entity
     */
    void goalClosingSoon(GoalEntity goal);

    /**
     * Records a notification intent for when a collective goal is fully funded.
     *
     * @param goal the funded goal entity
     */
    void goalFunded(GoalEntity goal);

    /**
     * Records a notification intent for when a collective goal has failed to
     * reach its target.
     *
     * @param goal the failed goal entity
     */
    void goalFailed(GoalEntity goal);

    /**
     * Records a notification intent for when a collective goal has failed,
     * with the given coins outcome instead of the one its failure policy
     * implies: a {@code FORFEIT} goal whose forfeit charge was given up
     * releases its holds, so it is {@code REFUNDED} (GitHub #374).
     *
     * @param goal the failed goal entity
     * @param coinsOutcome what happened to the contributed coins
     */
    void goalFailed(GoalEntity goal, GoalCoinsOutcome coinsOutcome);

    /**
     * Records a notification intent for when a collective goal is cancelled.
     *
     * @param goal the cancelled goal entity
     * @param cancelReason reason why the goal was cancelled
     */
    void goalCancelled(GoalEntity goal, GoalCancelReason cancelReason);
}
