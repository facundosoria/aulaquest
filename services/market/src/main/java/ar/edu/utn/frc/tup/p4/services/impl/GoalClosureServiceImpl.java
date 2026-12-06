package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.configs.GoalProperties;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankCollectivePurchaseConfirmRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldReleaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalSettlementType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import ar.edu.utn.frc.tup.p4.services.GoalClosureService;
import ar.edu.utn.frc.tup.p4.services.GoalFailureNotificationTrigger;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Limit;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Implementation of {@link GoalClosureService} (US-9475 T01, Taiga task #9541).
 *
 * <p>Sweeps overdue {@link GoalStatus#OPEN} goals in batches outside
 * any transaction. Each goal is closed inside its own transaction via
 * {@link TransactionTemplate}, guarded by {@link GoalStatus#OPEN} and
 * {@code @Version}. If another instance took the goal concurrently,
 * {@link ObjectOptimisticLockingFailureException} is caught and skipped
 * without error.</p>
 */
@Service
public class GoalClosureServiceImpl implements GoalClosureService {

    /**
     * Smallest valid batch size accepted by {@link Limit#of(int)}.
     */
    private static final int MIN_BATCH_SIZE = 1;

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(GoalClosureServiceImpl.class);

    /**
     * Rejection reasons of a forfeit charge that are never retried: Mercado
     * would resend the same batch, so Accounting would reject it again
     * (GitHub #374).
     */
    private static final Set<String> UNRETRIABLE_FORFEIT_REASONS =
            Set.of(GoalSettlementServiceImpl.REASON_HOLD_SET_MISMATCH, "BATCH_TOO_LARGE");

    /**
     * Active statuses for contributions: confirmed holds and in-flight
     * hold requests (D15).
     */
    private static final Set<GoalContributionStatus> ACTIVE_CONTRIBUTION_STATUSES = Set.of(
            GoalContributionStatus.HELD,
            GoalContributionStatus.HOLD_REQUESTED,
            GoalContributionStatus.INCREASE_REQUESTED
    );

    /**
     * Repository used to query and persist collective goals.
     */
    private final GoalRepository goalRepository;

    /**
     * Repository used to query goal contributions.
     */
    private final GoalContributionRepository contributionRepository;

    /**
     * Client used to dispatch hold release commands to Accounting.
     */
    private final BankHoldClient bankHoldClient;

    /**
     * Hook triggered when a collective goal fails with refund.
     */
    private final GoalFailureNotificationTrigger failureNotificationTrigger;

    /**
     * Programmatic transaction boundary ensuring each goal closes in
     * its own transaction.
     */
    private final TransactionTemplate transactionTemplate;

    /**
     * Application clock for evaluating deadlines.
     */
    private final Clock clock;

    /**
     * Counts the forfeit charges already requested (GitHub #374).
     */
    private final GoalForfeitChargeCounter forfeitChargeCounter;

    /**
     * Push signal of the staff contributors table (tpi-market#445).
     */
    private final GoalContributorsResourceSignal contributorsSignal;

    /**
     * Default batch size when none is configured.
     */
    public static final int DEFAULT_BATCH_SIZE = 50;

    /**
     * Maximum number of goals fetched per sweep tick.
     */
    @Value("${market.goals.closure.batch-size:50}")
    private int batchSize = DEFAULT_BATCH_SIZE;

    /**
     * Goal configuration properties including extension timeout.
     */
    private final GoalProperties goalProperties;

    /**
     * Builds the service with its collaborators and configuration.
     *
     * @param repository repository for collective goals
     * @param contributions repository for goal contributions
     * @param holdClient client used to dispatch hold release commands
     * @param notificationTrigger hook for failure notifications
     * @param template programmatic transaction template
     * @param applicationClock application clock
     * @param chargeCounter counts the forfeit charges already requested
     * @param signal push signal of the contributors table
     * @param properties goal configuration properties
     */
    @Autowired
    public GoalClosureServiceImpl(GoalRepository repository,
                                  GoalContributionRepository contributions,
                                  BankHoldClient holdClient,
                                  GoalFailureNotificationTrigger notificationTrigger,
                                  TransactionTemplate template,
                                  Clock applicationClock,
                                  GoalForfeitChargeCounter chargeCounter,
                                  GoalContributorsResourceSignal signal,
                                  GoalProperties properties) {
        this.goalRepository = repository;
        this.contributionRepository = contributions;
        this.bankHoldClient = holdClient;
        this.failureNotificationTrigger = notificationTrigger;
        this.transactionTemplate = template;
        this.clock = applicationClock;
        this.forfeitChargeCounter = chargeCounter;
        this.contributorsSignal = signal;
        this.goalProperties = properties != null ? properties : new GoalProperties();
    }

    /**
     * Backward-compatible constructor for testing with explicit batch size.
     *
     * @param repository repository for collective goals
     * @param contributions repository for goal contributions
     * @param holdClient client used to dispatch hold release commands
     * @param notificationTrigger hook for failure notifications
     * @param template programmatic transaction template
     * @param applicationClock application clock
     * @param chargeCounter counts the forfeit charges already requested
     * @param signal push signal of the contributors table
     * @param configuredBatchSize maximum number of goals fetched per tick
     * @throws IllegalStateException when batch size is below 1
     */
    public GoalClosureServiceImpl(GoalRepository repository,
                                  GoalContributionRepository contributions,
                                  BankHoldClient holdClient,
                                  GoalFailureNotificationTrigger notificationTrigger,
                                  TransactionTemplate template,
                                  Clock applicationClock,
                                  GoalForfeitChargeCounter chargeCounter,
                                  GoalContributorsResourceSignal signal,
                                  int configuredBatchSize) {
        this(repository, contributions, holdClient, notificationTrigger, template, applicationClock,
                chargeCounter, signal, new GoalProperties());
        if (configuredBatchSize < MIN_BATCH_SIZE) {
            throw new IllegalStateException("market.goals.closure.batch-size must be at least 1, got "
                    + configuredBatchSize);
        }
        this.batchSize = configuredBatchSize;
    }

    /**
     * Validates that the configured batch size is at least 1 at startup
     * (US-9475 T01, US-9477 T03).
     *
     * @throws IllegalStateException when batch size is below 1
     */
    @PostConstruct
    void validateBatchSize() {
        if (batchSize < MIN_BATCH_SIZE) {
            throw new IllegalStateException("market.goals.closure.batch-size must be at least 1, got "
                    + batchSize);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void closeOverdueGoals() {
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        List<GoalEntity> batch = goalRepository.findByStatusAndClosesAtLessThanEqual(
                GoalStatus.OPEN, now, Limit.of(batchSize));

        for (GoalEntity goal : batch) {
            try {
                closeGoal(goal.getId());
            } catch (ObjectOptimisticLockingFailureException ex) {
                LOGGER.info("Skipping goalId={} already modified or closed concurrently by another instance: {}",
                        goal.getId(), ex.getMessage());
            } catch (RuntimeException ex) {
                LOGGER.warn("Skipping goalId={} after unexpected failure during closure: {}",
                        goal.getId(), ex.getMessage(), ex);
            }
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void closeGoal(Long goalId) {
        transactionTemplate.executeWithoutResult(status -> {
            doCloseGoal(goalId);
        });
    }

    /**
     * Executes single-goal closure logic within the active transaction.
     *
     * @param goalId identifier of the goal to close
     */
    private void doCloseGoal(Long goalId) {
        GoalEntity goal = goalRepository.findById(goalId).orElse(null);
        if (goal == null || goal.getStatus() != GoalStatus.OPEN) {
            LOGGER.info("Skipping goalId={} as it is no longer OPEN", goalId);
            return;
        }

        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        if (goal.getClosesAt().isAfter(now)) {
            LOGGER.info("Skipping goalId={} as closes_at ({}) is after current time ({})",
                    goalId, goal.getClosesAt(), now);
            return;
        }

        if (shouldSkipForPendingExtension(goal, now)) {
            return;
        }

        List<GoalContributionEntity> activeContributions = contributionRepository.findByGoalIdAndStatusIn(
                goalId, ACTIVE_CONTRIBUTION_STATUSES);

        if (activeContributions.isEmpty()) {
            goal.fail();
            goalRepository.saveAndFlush(goal);
            LOGGER.info("Goal closed without held or in-flight contributions, transitioned to FAILED: goalId={}",
                    goalId);
            if (goal.getOnFailure() == GoalFailurePolicy.FORFEIT) {
                failureNotificationTrigger.onGoalFailedWithForfeit(goal);
            } else {
                failureNotificationTrigger.onGoalFailedWithRefund(goal);
            }
            return;
        }

        if (goal.getOnFailure() == GoalFailurePolicy.FORFEIT) {
            failWithForfeit(goal);
        } else {
            failWithRefund(goal);
        }
    }

    /**
     * Evaluates whether a pending extension blocks goal closure. If the
     * extension timed out, discards it so closure can proceed with the original
     * deadline.
     *
     * @param goal target goal entity
     * @param now current UTC timestamp
     * @return true if closure should be skipped, false if it may proceed
     */
    private boolean shouldSkipForPendingExtension(GoalEntity goal, LocalDateTime now) {
        if (goal.getPendingClosesAt() == null) {
            return false;
        }
        LocalDateTime requestedAt = goal.getPendingClosesAtRequestedAt() != null
                ? goal.getPendingClosesAtRequestedAt()
                : (goal.getCreatedAt() != null ? goal.getCreatedAt() : now);
        LocalDateTime timeoutAt = requestedAt.plus(goalProperties.getExtensionTimeout());
        if (timeoutAt.isAfter(now)) {
            LOGGER.info("Skipping goalId={} with pending closes_at extension requested at {} "
                    + "(timeout at {} is after {})",
                    goal.getId(), requestedAt, timeoutAt, now);
            return true;
        }
        LOGGER.warn("extension timed out, closing with original closes_at: goalId={}", goal.getId());
        goal.discardPendingClosesAt();
        return false;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void failWithRefund(GoalEntity goal) {
        failAndReleaseHeld(goal);
        LOGGER.info("Goal closed under REFUND policy, transitioned to FAILED: goalId={}",
                goal.getId());
        failureNotificationTrigger.onGoalFailedWithRefund(goal);
    }

    /**
     * Fails the goal and writes one {@code COLLECTIVE_GOAL_NOT_REACHED}
     * release per {@code HELD} contribution, in the caller's transaction.
     *
     * @param goal the goal to fail
     */
    private void failAndReleaseHeld(GoalEntity goal) {
        if (goal.getStatus() != GoalStatus.FAILED) {
            goal.fail();
        }
        goalRepository.saveAndFlush(goal);

        List<GoalContributionEntity> heldContributions =
                contributionRepository.findByGoalIdAndStatusIn(
                        goal.getId(), Set.of(GoalContributionStatus.HELD));

        for (GoalContributionEntity contribution : heldContributions) {
            releaseContribution(goal, contribution, BankHoldReleaseReason.COLLECTIVE_GOAL_NOT_REACHED);
        }
    }

    /**
     * Releases a single held contribution through Accounting.
     *
     * @param goal collective goal being released
     * @param contribution contribution whose hold is being released
     * @param reason cancellation or failure reason
     */
    private void releaseContribution(GoalEntity goal, GoalContributionEntity contribution,
                                     BankHoldReleaseReason reason) {
        if (contribution.getHoldId() == null || contribution.getHoldId().isBlank()) {
            return;
        }
        SagaRouting routing = SagaRouting.goalContribution(
                contribution.getId(),
                contribution.getStudentId(),
                goal.getCourseId(),
                goal.bankOrderId(),
                goal.getOrganizationId());
        BankHoldReleaseRequestDto request = new BankHoldReleaseRequestDto(
                null,
                contribution.getHoldId(),
                reason);
        bankHoldClient.releaseHold(routing, request);
        LOGGER.info("Issued HOLD_RELEASE_REQUESTED: contributionId={}, holdId={}, reason={}",
                contribution.getId(), contribution.getHoldId(), reason);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void failWithForfeit(GoalEntity goal) {
        goal.startForfeiting();
        goalRepository.saveAndFlush(goal);
        LOGGER.info("Goal closed under FORFEIT policy, transitioned to FORFEITING: goalId={}", goal.getId());

        List<GoalContributionEntity> heldContributions =
                contributionRepository.findByGoalIdAndStatusIn(
                        goal.getId(), Set.of(GoalContributionStatus.HELD));

        if (heldContributions.isEmpty()) {
            goal.fail();
            goalRepository.saveAndFlush(goal);
            LOGGER.info("Goal failed under FORFEIT policy with no held contributions: goalId={}",
                    goal.getId());
            failureNotificationTrigger.onGoalFailedWithForfeit(goal);
            return;
        }

        dispatchForfeitConfirmation(goal, heldContributions);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void applyForfeitConfirmed(UUID goalRef) {
        transactionTemplate.executeWithoutResult(status -> {
            GoalEntity goal = goalRepository.findByGoalRef(goalRef).orElse(null);
            if (goal == null) {
                LOGGER.warn("Cannot apply forfeit confirmation, goal not found: goalRef={}", goalRef);
                return;
            }
            if (goal.getStatus() != GoalStatus.FORFEITING) {
                LOGGER.warn("Ignoring forfeit confirmation for goalId={} with status={}",
                        goal.getId(), goal.getStatus());
                return;
            }

            List<GoalContributionEntity> heldContributions =
                    contributionRepository.findByGoalIdAndStatusIn(
                            goal.getId(), Set.of(GoalContributionStatus.HELD));

            for (GoalContributionEntity contribution : heldContributions) {
                contribution.markCharged();
            }
            contributionRepository.saveAll(heldContributions);
            contributorsSignal.batchMoved(goal, heldContributions);

            goal.fail();
            goalRepository.saveAndFlush(goal);
            LOGGER.info("Goal successfully forfeited and failed: goalId={}, chargedContributions={}",
                    goal.getId(), heldContributions.size());

            failureNotificationTrigger.onGoalFailedWithForfeit(goal);
        });
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void applyForfeitRejected(UUID goalRef, String reason) {
        transactionTemplate.executeWithoutResult(status -> {
            GoalEntity goal = goalRepository.findByGoalRef(goalRef).orElse(null);
            if (goal == null) {
                LOGGER.warn("Cannot apply forfeit rejection, goal not found: goalRef={}", goalRef);
                return;
            }

            if (Boolean.TRUE.equals(goal.getCancelPending())) {
                LOGGER.info("Goal had cancel_pending set, cancelling upon charge rejection: goalId={}, status={}",
                        goal.getId(), goal.getStatus());
                goal.cancel();
                goalRepository.saveAndFlush(goal);
                releaseHeldContributions(goal, BankHoldReleaseReason.COLLECTIVE_CANCELLED);
                failureNotificationTrigger.onGoalCancelledByCourseArchive(goal);
                return;
            }

            if (goal.getStatus() != GoalStatus.FORFEITING) {
                LOGGER.warn("Ignoring forfeit rejection for goalId={} with status={}",
                        goal.getId(), goal.getStatus());
                return;
            }

            LOGGER.info("Forfeit debit rejected by Accounting: goalId={}, reason={}",
                    goal.getId(), reason);

            List<GoalContributionEntity> heldContributions =
                    contributionRepository.findByGoalIdAndStatusIn(
                            goal.getId(), Set.of(GoalContributionStatus.HELD));

            if (heldContributions.isEmpty()) {
                goal.fail();
                goalRepository.saveAndFlush(goal);
                LOGGER.info("Goal failed after forfeit rejection with no remaining held contributions: goalId={}",
                        goal.getId());
                failureNotificationTrigger.onGoalFailedWithForfeit(goal);
                return;
            }

            if (!isForfeitRetriable(goal, reason)) {
                LOGGER.error("Forfeit charge not retried, goal fails and its holds are released instead: "
                        + "goalId={}, reason={}, maxAttempts={}", goal.getId(), reason,
                        goalProperties.getSettlementMaxAttempts());
                failAndReleaseHeld(goal);
                failureNotificationTrigger.onForfeitRefunded(goal);
                return;
            }

            dispatchForfeitConfirmation(goal, heldContributions);
        });
    }

    /**
     * Tells whether a rejected forfeit charge may be requested again
     * (GitHub #374): its reason would not repeat with the same batch, and
     * the goal has requested fewer forfeit charges than
     * {@code market.goals.settlement-max-attempts}, the first one included.
     *
     * @param goal the locked {@code FORFEITING} goal
     * @param reason Accounting's rejection code
     * @return {@code true} to charge again
     */
    private boolean isForfeitRetriable(GoalEntity goal, String reason) {
        return !UNRETRIABLE_FORFEIT_REASONS.contains(reason)
                && forfeitChargeCounter.forfeitChargesOf(goal) < goalProperties.getSettlementMaxAttempts();
    }

    /**
     * Dispatches collective purchase confirmation for forfeiture to Accounting.
     *
     * @param goal collective goal being forfeited
     * @param heldContributions active held contributions to debit
     */
    private void dispatchForfeitConfirmation(GoalEntity goal, List<GoalContributionEntity> heldContributions) {
        List<String> holdIds = heldContributions.stream()
                .map(GoalContributionEntity::getHoldId)
                .filter(Objects::nonNull)
                .toList();

        BigDecimal expectedTotal = heldContributions.stream()
                .map(GoalContributionEntity::getConfirmedAmount)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        SagaRouting routing = SagaRouting.goal(goal.getId(), goal.getCourseId(), goal.bankOrderId(),
                goal.getOrganizationId());
        BankCollectivePurchaseConfirmRequestDto request = new BankCollectivePurchaseConfirmRequestDto(
                goal.bankOrderId(),
                goal.getCourseId(),
                holdIds,
                expectedTotal,
                GoalSettlementType.GOAL_FORFEITED);

        bankHoldClient.confirmCollectivePurchase(routing, request);
        LOGGER.info("Dispatched COLLECTIVE_PURCHASE_CONFIRM_REQUESTED for forfeit: goalId={}, "
                + "holds={}, expectedTotal={}", goal.getId(), holdIds.size(), expectedTotal);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void cancel(GoalEntity goal) {
        if (goal.getStatus() != GoalStatus.CANCELLED) {
            goal.cancel();
            goalRepository.saveAndFlush(goal);
        }
        LOGGER.info("Goal cancelled by instructor, releasing active held contributions: goalId={}",
                goal.getId());
        releaseHeldContributions(goal, BankHoldReleaseReason.COLLECTIVE_CANCELLED);
        failureNotificationTrigger.onGoalCancelled(goal);
    }

    /**
     * Writes one release command per {@code HELD} contribution of a goal.
     * The commands share the caller's transaction, so they commit together
     * with the goal's new status through the outbox. Each one is routed as
     * its own contribution aggregate, which is what lets
     * {@code GoalRecoveryService} see it and not send a second release.
     *
     * @param goal goal whose held contributions are released
     * @param reason release reason sent to Accounting
     */
    private void releaseHeldContributions(GoalEntity goal, BankHoldReleaseReason reason) {
        List<GoalContributionEntity> heldContributions =
                contributionRepository.findByGoalIdAndStatusIn(
                        goal.getId(), Set.of(GoalContributionStatus.HELD));
        for (GoalContributionEntity contribution : heldContributions) {
            releaseContribution(goal, contribution, reason);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void cancelGoalsOnCourseArchived(UUID organizationId, String courseId) {
        if (courseId == null || courseId.isBlank()) {
            return;
        }
        List<GoalEntity> goals = goalRepository.findByOrganizationIdAndCourseIdAndDeletedFalse(organizationId, courseId);
        LOGGER.info("Cancelling goals for archived course: organizationId={}, courseId={}, found={}",
                organizationId, courseId, goals.size());

        for (GoalEntity goal : goals) {
            GoalStatus status = goal.getStatus();
            if (status == GoalStatus.DRAFT) {
                goal.discard();
                goalRepository.save(goal);
                LOGGER.info("Discarded draft goal for archived course: goalId={}", goal.getId());
            } else if (status == GoalStatus.OPEN) {
                goal.cancel();
                goalRepository.saveAndFlush(goal);
                LOGGER.info("Cancelled open goal for archived course: goalId={}", goal.getId());
                releaseHeldContributions(goal, BankHoldReleaseReason.COLLECTIVE_CANCELLED);
                failureNotificationTrigger.onGoalCancelledByCourseArchive(goal);
            } else if (status == GoalStatus.SETTLING || status == GoalStatus.FORFEITING) {
                goal.markCancelPending();
                goalRepository.saveAndFlush(goal);
                LOGGER.info("Marked cancel_pending on {} goal for archived course: goalId={}",
                        status, goal.getId());
            } else {
                LOGGER.debug("No action for goal in status {} for archived course: goalId={}",
                        status, goal.getId());
            }
        }
    }
}
