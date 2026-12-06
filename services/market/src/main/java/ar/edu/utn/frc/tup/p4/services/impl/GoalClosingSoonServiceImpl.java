package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.configs.GoalProperties;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import ar.edu.utn.frc.tup.p4.services.GoalClosingSoonService;
import ar.edu.utn.frc.tup.p4.services.GoalNotificationPublisher;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * Implementation of {@link GoalClosingSoonService} sweeping candidate
 * collective goals closing within the configured time window, revalidating
 * eligibility under pessimistic write lock within an isolated per-item
 * transaction, and publishing closing-soon notification intents
 * (US-9479 T03 / Task-9561).
 */
@Service
@RequiredArgsConstructor
public class GoalClosingSoonServiceImpl implements GoalClosingSoonService {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(GoalClosingSoonServiceImpl.class);

    /**
     * Repository managing collective goals.
     */
    private final GoalRepository goalRepository;

    /**
     * Domain publisher for collective goal notification intents.
     */
    private final GoalNotificationPublisher goalNotificationPublisher;

    /**
     * Configuration properties supplying closing-soon window duration.
     */
    private final GoalProperties goalProperties;

    /**
     * Transaction template for executing each goal evaluation in an
     * isolated transaction.
     */
    private final TransactionTemplate transactionTemplate;

    /**
     * System clock for deterministic temporal evaluation.
     */
    private final Clock clock;

    /**
     * Resolves the current timestamp in UTC from the configured clock.
     *
     * @return current UTC local date time
     */
    private LocalDateTime nowUtc() {
        return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void notifyClosingSoon() {
        LocalDateTime now = nowUtc();
        Duration window = goalProperties.getClosingSoonWindow();
        LocalDateTime windowThreshold = now.plus(window);

        List<Long> candidateIds = goalRepository.findCandidateClosingSoonGoalIds(now, windowThreshold);

        for (Long goalId : candidateIds) {
            notifySingleGoalClosingSoon(goalId);
        }
    }

    /**
     * Re-reads the goal with a pessimistic write lock, revalidates
     * eligibility conditions, sets the notification timestamp, and publishes
     * the notification intent within an isolated transaction.
     *
     * @param goalId identifier of the candidate collective goal
     */
    private void notifySingleGoalClosingSoon(Long goalId) {
        try {
            transactionTemplate.execute(status -> {
                GoalEntity goal = goalRepository.findByIdForUpdate(goalId).orElse(null);
                if (goal == null) {
                    return null;
                }

                LocalDateTime currentNow = nowUtc();
                Duration currentWindow = goalProperties.getClosingSoonWindow();
                LocalDateTime currentThreshold = currentNow.plus(currentWindow);

                if (goal.getStatus() != GoalStatus.OPEN
                        || Boolean.TRUE.equals(goal.getDeleted())
                        || goal.getClosingSoonNotifiedAt() != null
                        || goal.getClosesAt() == null
                        || !goal.getClosesAt().isAfter(currentNow)
                        || goal.getClosesAt().isAfter(currentThreshold)) {
                    return null;
                }

                goal.setClosingSoonNotifiedAt(currentNow);
                goalRepository.save(goal);
                goalNotificationPublisher.goalClosingSoon(goal);
                return null;
            });
        } catch (Exception ex) {
            LOGGER.warn("Failed to notify closing soon for goal id={}: {}", goalId, ex.getMessage(), ex);
        }
    }
}
