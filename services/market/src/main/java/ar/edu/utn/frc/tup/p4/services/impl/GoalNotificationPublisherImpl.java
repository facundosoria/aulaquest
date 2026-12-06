package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalNotificationEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalCancelReason;
import ar.edu.utn.frc.tup.p4.models.enums.GoalCoinsOutcome;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalNotificationStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalNotificationType;
import ar.edu.utn.frc.tup.p4.repositories.GoalNotificationRepository;
import ar.edu.utn.frc.tup.p4.services.GoalNotificationPublisher;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

/**
 * Implementation of {@link GoalNotificationPublisher} that inserts a
 * notification intent row into {@code goal_notification} within the caller's
 * active transaction (US-9479 T02 / Task-9560).
 */
@Service
@RequiredArgsConstructor
public class GoalNotificationPublisherImpl implements GoalNotificationPublisher {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(GoalNotificationPublisherImpl.class);

    /**
     * Message for null goal assertions.
     */
    private static final String GOAL_NOT_NULL = "goal must not be null";

    /**
     * Repository for goal notification intents.
     */
    private final GoalNotificationRepository goalNotificationRepository;

    /**
     * Clock for deterministic temporal evaluation.
     */
    private final Clock clock;

    /**
     * {@inheritDoc}
     */
    @Override
    public void goalPublished(GoalEntity goal) {
        requireActiveTransaction();
        Objects.requireNonNull(goal, GOAL_NOT_NULL);
        recordIntent(goal, GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED, null, null);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void goalClosingSoon(GoalEntity goal) {
        requireActiveTransaction();
        Objects.requireNonNull(goal, GOAL_NOT_NULL);
        recordIntent(goal, GoalNotificationType.COLLECTIVE_GOAL_CLOSING_SOON, null, null);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void goalFunded(GoalEntity goal) {
        requireActiveTransaction();
        Objects.requireNonNull(goal, GOAL_NOT_NULL);
        recordIntent(goal, GoalNotificationType.COLLECTIVE_GOAL_FUNDED, null, null);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void goalFailed(GoalEntity goal) {
        Objects.requireNonNull(goal, GOAL_NOT_NULL);
        goalFailed(goal, goal.getOnFailure() == GoalFailurePolicy.FORFEIT
                ? GoalCoinsOutcome.FORFEITED
                : GoalCoinsOutcome.REFUNDED);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void goalFailed(GoalEntity goal, GoalCoinsOutcome coinsOutcome) {
        requireActiveTransaction();
        Objects.requireNonNull(goal, GOAL_NOT_NULL);
        Objects.requireNonNull(coinsOutcome, "coinsOutcome must not be null");
        if (goalNotificationRepository.existsByGoalIdAndEventType(
                goal.getId(), GoalNotificationType.COLLECTIVE_GOAL_FAILED)) {
            LOGGER.info("Notification intent of type COLLECTIVE_GOAL_FAILED already exists for goalId={}, skipping duplicate",
                    goal.getId());
            return;
        }
        recordIntent(goal, GoalNotificationType.COLLECTIVE_GOAL_FAILED, coinsOutcome, null);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void goalCancelled(GoalEntity goal, GoalCancelReason cancelReason) {
        requireActiveTransaction();
        Objects.requireNonNull(goal, GOAL_NOT_NULL);
        Objects.requireNonNull(cancelReason, "cancelReason must not be null");
        if (goalNotificationRepository.existsByGoalIdAndEventType(
                goal.getId(), GoalNotificationType.COLLECTIVE_GOAL_CANCELLED)) {
            LOGGER.info("Notification intent of type COLLECTIVE_GOAL_CANCELLED already exists for goalId={}, skipping duplicate",
                    goal.getId());
            return;
        }
        recordIntent(goal, GoalNotificationType.COLLECTIVE_GOAL_CANCELLED,
                GoalCoinsOutcome.REFUNDED, cancelReason);
    }

    /**
     * Validates that an active database transaction is present.
     */
    private void requireActiveTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("GoalNotificationPublisher requires an active transaction");
        }
    }

    /**
     * Persists the notification intent entity with captured snapshots.
     *
     * @param goal target goal
     * @param eventType notification type
     * @param coinsOutcome coin resolution outcome, if applicable
     * @param cancelReason cancellation reason, if applicable
     */
    private void recordIntent(GoalEntity goal, GoalNotificationType eventType,
                              GoalCoinsOutcome coinsOutcome, GoalCancelReason cancelReason) {
        BigDecimal confirmed = goal.getConfirmedAmount() != null
                ? goal.getConfirmedAmount() : BigDecimal.ZERO;
        GoalNotificationEntity entity = GoalNotificationEntity.builder()
                .organizationId(goal.getOrganizationId())
                .goalId(goal.getId())
                .eventType(eventType)
                .confirmedAmount(confirmed)
                .closesAt(goal.getClosesAt())
                .coinsOutcome(coinsOutcome)
                .cancelReason(cancelReason)
                .status(GoalNotificationStatus.PENDING)
                .attempts(0)
                .createdAt(Instant.now(clock))
                .build();
        goalNotificationRepository.save(entity);
    }
}
