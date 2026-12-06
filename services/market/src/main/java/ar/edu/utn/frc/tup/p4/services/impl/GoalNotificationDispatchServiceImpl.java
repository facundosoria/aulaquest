package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.GoalEventPublisher;
import ar.edu.utn.frc.tup.p4.configs.GoalProperties;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.GoalNotificationPayloadDto;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalNotificationEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalNotificationStatus;
import ar.edu.utn.frc.tup.p4.repositories.GoalNotificationRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import ar.edu.utn.frc.tup.p4.services.GoalNotificationDispatchService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

/**
 * Implementation of {@link GoalNotificationDispatchService} processing pending
 * collective goal notification intents in batches, resolving recipients,
 * writing outbox events, and managing per-item transactional isolation and
 * retries (US-9479 T02 / Task-9560).
 */
@Service
@RequiredArgsConstructor
public class GoalNotificationDispatchServiceImpl implements GoalNotificationDispatchService {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(GoalNotificationDispatchServiceImpl.class);

    /**
     * Repository managing collective goal notification intents.
     */
    private final GoalNotificationRepository goalNotificationRepository;

    /**
     * Repository managing collective goals.
     */
    private final GoalRepository goalRepository;

    /**
     * Resolver computing recipient user IDs.
     */
    private final GoalNotificationRecipientResolver recipientResolver;

    /**
     * Event publisher writing the event envelope into the transactional outbox.
     */
    private final GoalEventPublisher goalEventPublisher;

    /**
     * Messaging configuration holding producer name and destination topic.
     */
    private final MessagingProperties messagingProperties;

    /**
     * Goal configuration properties supplying batch size.
     */
    private final GoalProperties goalProperties;

    /**
     * Transaction template for processing each notification in its own transaction.
     */
    private final TransactionTemplate transactionTemplate;

    /**
     * System clock for deterministic timestamps.
     */
    private final Clock clock;

    /**
     * {@inheritDoc}
     */
    @Override
    public void dispatchPendingNotifications() {
        int batchSize = goalProperties.getNotifications().getDispatch().getBatchSize();
        List<GoalNotificationEntity> batch = goalNotificationRepository.findByStatusOrderByIdAsc(
                GoalNotificationStatus.PENDING, PageRequest.of(0, batchSize));

        for (GoalNotificationEntity notificationItem : batch) {
            dispatchSingleNotification(notificationItem.getId());
        }
    }

    /**
     * Dispatches a single notification intent in its own transaction.
     *
     * @param notificationId identifier of the notification to dispatch
     */
    private void dispatchSingleNotification(Long notificationId) {
        try {
            transactionTemplate.execute(status -> {
                GoalNotificationEntity notification = goalNotificationRepository.findById(notificationId).orElse(null);
                if (notification == null || notification.getStatus() != GoalNotificationStatus.PENDING) {
                    return null;
                }

                GoalEntity goal = goalRepository.findById(notification.getGoalId()).orElse(null);
                if (goal == null) {
                    throw new NonRetryableDispatchException("Collective goal not found for id: "
                            + notification.getGoalId());
                }

                List<String> recipients = recipientResolver.resolveRecipients(
                        goal, notification.getEventType(), notification.getCancelReason());

                GoalNotificationPayloadDto payload = buildPayload(goal, notification, recipients);

                EventEnvelope<GoalNotificationPayloadDto> envelope = EventEnvelope.of(
                        notification.getEventType().name(),
                        messagingProperties.getProducer(),
                        payload,
                        Instant.now(clock)
                );

                String topic = messagingProperties.getTopics().getMarketEvents();
                goalEventPublisher.publish(topic, goal.getOrganizationId(), goal.getId(), goal.getCourseId(), envelope);

                notification.setStatus(GoalNotificationStatus.DISPATCHED);
                notification.setDispatchedAt(Instant.now(clock));
                goalNotificationRepository.save(notification);

                return null;
            });
        } catch (Exception ex) {
            boolean nonRetryable = isNonRetryable(ex);
            if (nonRetryable) {
                LOGGER.error("Non-retryable failure dispatching goal notification id={}: {}",
                        notificationId, ex.getMessage(), ex);
            } else {
                LOGGER.warn("Failed to dispatch goal notification id={}: {}", notificationId, ex.getMessage(), ex);
            }
            recordDispatchFailure(notificationId, ex.getMessage(), nonRetryable);
        }
    }

    /**
     * Records a dispatch attempt failure and error message in a separate transaction,
     * transitioning to FAILED if non-retryable or if max attempts are exceeded.
     *
     * @param notificationId identifier of the failed notification
     * @param errorMessage error message to record
     * @param nonRetryable whether the failure is permanent and unrecoverable
     */
    private void recordDispatchFailure(Long notificationId, String errorMessage, boolean nonRetryable) {
        try {
            TransactionTemplate requiresNew = new TransactionTemplate(
                    transactionTemplate.getTransactionManager());
            requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            requiresNew.execute(status -> {
                goalNotificationRepository.findById(notificationId).ifPresent(notification -> {
                    if (notification.getStatus() == GoalNotificationStatus.PENDING) {
                        int attempts = notification.getAttempts() + 1;
                        notification.setAttempts(attempts);
                        notification.setLastError(errorMessage);
                        int maxAttempts = goalProperties.getNotifications().getDispatch().getMaxAttempts();
                        if (nonRetryable) {
                            notification.setStatus(GoalNotificationStatus.FAILED);
                        } else if (attempts >= maxAttempts) {
                            LOGGER.error("Goal notification id={} exceeded max dispatch attempts ({}); marking FAILED",
                                    notificationId, maxAttempts);
                            notification.setStatus(GoalNotificationStatus.FAILED);
                        }
                        goalNotificationRepository.save(notification);
                    }
                });
                return null;
            });
        } catch (Exception ex) {
            LOGGER.warn("Failed to record dispatch failure for goal notification id={}: {}",
                    notificationId, ex.getMessage(), ex);
        }
    }

    /**
     * Builds the notification domain payload combining goal aggregate state
     * and snapshot attributes.
     *
     * @param goal collective goal entity
     * @param notification notification intent entity
     * @param recipients resolved recipient user identifiers
     * @return populated notification domain payload
     */
    private GoalNotificationPayloadDto buildPayload(
            GoalEntity goal, GoalNotificationEntity notification, List<String> recipients) {
        String benefitTitle = goal.getBenefitType() == GoalBenefitType.ITEM
                ? goal.getItemName()
                : goal.getExternalBenefitTitle();

        Long targetAmount = toWholeCoins(goal.getTargetAmount(), "target_amount");

        BigDecimal rawConfirmed = notification.getConfirmedAmount() != null
                ? notification.getConfirmedAmount()
                : (goal.getConfirmedAmount() != null ? goal.getConfirmedAmount() : BigDecimal.ZERO);
        Long confirmedAmount = toWholeCoins(rawConfirmed, "confirmed_amount");

        Instant closesAt = notification.getClosesAt() != null
                ? notification.getClosesAt().toInstant(ZoneOffset.UTC)
                : (goal.getClosesAt() != null ? goal.getClosesAt().toInstant(ZoneOffset.UTC) : null);

        return GoalNotificationPayloadDto.builder()
                .goalId(goal.getGoalRef())
                .courseId(goal.getCourseId())
                .title(goal.getTitle())
                .benefitType(goal.getBenefitType())
                .benefitTitle(benefitTitle)
                .targetAmount(targetAmount)
                .confirmedAmount(confirmedAmount)
                .closesAt(closesAt)
                .professorId(goal.getProfessorId())
                .recipientUserIds(recipients)
                .coinsOutcome(notification.getCoinsOutcome())
                .cancelReason(notification.getCancelReason())
                .build();
    }

    /**
     * Converts a monetary amount to a whole-coin long value, rejecting
     * fractional amounts or out-of-range values.
     *
     * @param amount monetary amount
     * @param fieldName field name for error reporting
     * @return whole-coin value as Long, or null if amount is null
     * @throws IllegalStateException if amount has a fractional part or overflows
     */
    private Long toWholeCoins(BigDecimal amount, String fieldName) {
        if (amount == null) {
            return null;
        }
        try {
            return amount.stripTrailingZeros().longValueExact();
        } catch (ArithmeticException ex) {
            throw new NonRetryableDispatchException("Invalid whole-coin amount for " + fieldName + ": " + amount, ex);
        }
    }

    /**
     * Determines whether a dispatch failure is permanent and non-retryable.
     *
     * @param ex failure cause
     * @return true if error cannot be resolved by retrying
     */
    private boolean isNonRetryable(Throwable ex) {
        Throwable current = ex;
        while (current != null) {
            if (current instanceof NonRetryableDispatchException
                    || current instanceof ArithmeticException) {
                return true;
            }
            if (current instanceof IllegalStateException ise) {
                String msg = ise.getMessage();
                if (msg != null && (msg.startsWith("Invalid whole-coin amount")
                        || msg.startsWith("Collective goal not found"))) {
                    return true;
                }
            }
            current = current.getCause();
        }
        return false;
    }

    /**
     * Unrecoverable exception during notification dispatch (poison pill).
     */
    private static final class NonRetryableDispatchException extends IllegalStateException {
        private static final long serialVersionUID = 1L;

        NonRetryableDispatchException(String message) {
            super(message);
        }

        NonRetryableDispatchException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
