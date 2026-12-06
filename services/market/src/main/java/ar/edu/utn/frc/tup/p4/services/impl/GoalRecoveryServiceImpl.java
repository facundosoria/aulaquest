package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.impl.OutboxBankHoldClient;
import ar.edu.utn.frc.tup.p4.configs.GoalProperties;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankCollectivePurchaseConfirmRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldReleaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldExpiryExtendRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalItemDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalSettlementType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.services.GoalFailureNotificationTrigger;
import ar.edu.utn.frc.tup.p4.services.GoalRecoveryService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Implementation of {@link GoalRecoveryService} (US-9475 T05, Task #9545).
 *
 * <p>Recovers in-flight collective goals upon application startup and
 * during periodic scheduled closure ticks:</p>
 * <ul>
 *   <li>SETTLING and FORFEITING goals with unacknowledged collective confirm
 *       commands in the outbox.</li>
 *   <li>FAILED and CANCELLED goals with contributions still HELD.</li>
 *   <li>FUNDED goals with CHARGED contributions whose reward items have not
 *       been requested yet, delivered through
 *       {@link GoalItemDeliveryDispatcher} like the settlement (US-9474 T03).</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class GoalRecoveryServiceImpl implements GoalRecoveryService {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(GoalRecoveryServiceImpl.class);

    /**
     * Repository used to query and update collective goals.
     */
    private final GoalRepository goalRepository;

    /**
     * Repository used to query and update goal contributions.
     */
    private final GoalContributionRepository contributionRepository;

    /**
     * Repository used to inspect transactional outbox entries.
     */
    private final OutboxEventRepository outboxEventRepository;

    /**
     * Client used to dispatch Accounting bank hold and settlement commands.
     */
    private final BankHoldClient bankHoldClient;

    /**
     * Notification trigger hook for collective goal failure events.
     */
    private final GoalFailureNotificationTrigger failureNotificationTrigger;

    /**
     * Configuration properties for collective goals.
     */
    private final GoalProperties goalProperties;

    /**
     * Writes the {@code ITEM_CONFIRMED} of each pending contribution, with
     * the same payload and routing as the settlement (US-9474 T03).
     */
    private final GoalItemDeliveryDispatcher itemDeliveryDispatcher;

    /**
     * Clock for evaluating settlement retry timeouts and timestamps.
     */
    private final Clock clock;

    /**
     * Transaction template ensuring each recovery operation runs atomically.
     */
    private final TransactionTemplate transactionTemplate;

    /**
     * Recovers in-flight collective goals when the application context is
     * ready.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        LOGGER.info("Application ready: initiating collective goal recovery sweep");
        recoverGoals();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void recoverGoals() {
        LOGGER.info("Starting collective goal recovery sweep");
        recoverSettlingAndForfeitingGoals();
        recoverFailedAndCancelledGoals();
        recoverFundedGoals();
        recoverPendingClosesAtExtensions();
        LOGGER.info("Completed collective goal recovery sweep");
    }

    /**
     * Recovers goals in SETTLING and FORFEITING states.
     */
    private void recoverSettlingAndForfeitingGoals() {
        List<GoalEntity> inFlightGoals = goalRepository.findByStatusIn(
                List.of(GoalStatus.SETTLING, GoalStatus.FORFEITING));
        for (GoalEntity goal : inFlightGoals) {
            try {
                recoverSingleSettlingOrForfeitingGoal(goal.getId());
            } catch (RuntimeException ex) {
                LOGGER.warn("Skipping recovery for in-flight goalId={}: {}",
                        goal.getId(), ex.getMessage(), ex);
            }
        }
    }

    /**
     * Recovers a single goal in SETTLING or FORFEITING within a transaction.
     *
     * @param goalId identifier of the goal to recover
     */
    private void recoverSingleSettlingOrForfeitingGoal(Long goalId) {
        transactionTemplate.executeWithoutResult(status -> {
            Optional<GoalEntity> goalOpt = goalRepository.findByIdForUpdate(goalId);
            if (goalOpt.isEmpty()) {
                return;
            }
            GoalEntity goal = goalOpt.get();
            if (goal.getStatus() != GoalStatus.SETTLING && goal.getStatus() != GoalStatus.FORFEITING) {
                return;
            }
            if (isCollectiveConfirmPendingOrRecent(goal.getId())) {
                return;
            }

            List<GoalContributionEntity> heldContributions = contributionRepository.findByGoalIdAndStatusIn(
                    goal.getId(), Set.of(GoalContributionStatus.HELD));

            if (heldContributions.isEmpty()) {
                handleEmptyHeldContributions(goal);
                return;
            }

            UUID eventId = findTimedOutEventId(goal.getId());
            dispatchCollectivePurchaseConfirmation(goal, heldContributions, eventId);
        });
    }

    /**
     * Tells whether a collective confirm command is still pending relay or was
     * recently sent.
     *
     * @param goalId goal identifier
     * @return true when command is in outbox or within retryAfter window
     */
    private boolean isCollectiveConfirmPendingOrRecent(Long goalId) {
        List<OutboxEventEntity> outboxEvents = outboxEventRepository
                .findByAggregateIdAndEventType(goalId, OutboxBankHoldClient.EVENT_TYPE_COLLECTIVE_CONFIRM);
        return isPendingOrRecent(outboxEvents, "Collective confirm for goalId=" + goalId);
    }

    /**
     * Tells whether a hold release command of a contribution is still pending
     * relay or was sent within the retry window, so the sweep does not resend
     * a release Accounting has not answered yet, e.g. the one the closure job
     * issued in the same tick.
     *
     * @param contributionId goal contribution identifier
     * @return true when the release is in the outbox or within retryAfter window
     */
    private boolean isReleasePendingOrRecent(Long contributionId) {
        List<OutboxEventEntity> outboxEvents = outboxEventRepository
                .findByAggregateTypeAndAggregateIdAndEventType(OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION,
                        contributionId, OutboxBankHoldClient.EVENT_TYPE_RELEASE);
        return isPendingOrRecent(outboxEvents, "Hold release for contributionId=" + contributionId);
    }

    /**
     * Tells whether the latest of the given command rows is still pending
     * relay or was created within {@code settlementRetryAfter}.
     *
     * @param outboxEvents outbox rows of one command of one aggregate
     * @param command description of the command, for the log line
     * @return true when the command must not be resent yet
     */
    private boolean isPendingOrRecent(List<OutboxEventEntity> outboxEvents, String command) {
        OutboxEventEntity latest = outboxEvents.stream()
                .max(Comparator.comparing(OutboxEventEntity::getCreatedAt))
                .orElse(null);
        if (latest == null) {
            return false;
        }
        if (!latest.isProcessed()) {
            LOGGER.info("{} is pending outbox relay, skipping", command);
            return true;
        }
        Duration retryAfter = goalProperties.getSettlementRetryAfter();
        Instant cutoff = Instant.now(clock).minus(retryAfter);
        Instant sentAt = latest.getProcessedAt() != null
                ? latest.getProcessedAt() : latest.getCreatedAt();
        if (sentAt.isAfter(cutoff)) {
            LOGGER.info("{} sent recently at {}, skipping retry", command, sentAt);
            return true;
        }
        return false;
    }

    /**
     * Finds the event ID of the most recent processed outbox event for
     * resending.
     *
     * @param goalId goal identifier
     * @return event ID or null if none
     */
    private UUID findTimedOutEventId(Long goalId) {
        List<OutboxEventEntity> outboxEvents = outboxEventRepository
                .findByAggregateIdAndEventType(goalId, OutboxBankHoldClient.EVENT_TYPE_COLLECTIVE_CONFIRM);
        return outboxEvents.stream()
                .filter(OutboxEventEntity::isProcessed)
                .max(Comparator.comparing(OutboxEventEntity::getCreatedAt))
                .map(OutboxEventEntity::getId)
                .orElse(null);
    }

    /**
     * Handles the case where an in-flight goal has no held contributions left.
     *
     * @param goal goal being recovered
     */
    private void handleEmptyHeldContributions(GoalEntity goal) {
        if (Boolean.TRUE.equals(goal.getCancelPending())) {
            GoalStatus inFlight = goal.getStatus();
            goal.cancel();
            goalRepository.saveAndFlush(goal);
            failureNotificationTrigger.onGoalCancelledByCourseArchive(goal);
            LOGGER.info("{} goalId={} of an archived course has no held contributions, moved to CANCELLED",
                    inFlight, goal.getId());
        } else if (goal.getStatus() == GoalStatus.FORFEITING) {
            goal.fail();
            goalRepository.saveAndFlush(goal);
            failureNotificationTrigger.onGoalFailedWithForfeit(goal);
            LOGGER.info("Forfeiting goalId={} has no remaining held contributions, moved to FAILED",
                    goal.getId());
        } else {
            LOGGER.warn("Settling goalId={} has no held contributions during recovery", goal.getId());
        }
    }

    /**
     * Dispatches the collective purchase confirmation command to Accounting.
     *
     * @param goal collective goal
     * @param heldContributions active held contributions to debit
     * @param eventId event ID to reuse for deduplication, or null
     */
    private void dispatchCollectivePurchaseConfirmation(GoalEntity goal,
                                                        List<GoalContributionEntity> heldContributions,
                                                        UUID eventId) {
        List<String> holdIds = heldContributions.stream()
                .map(GoalContributionEntity::getHoldId)
                .filter(Objects::nonNull)
                .toList();

        BigDecimal expectedTotal = heldContributions.stream()
                .map(GoalContributionEntity::getConfirmedAmount)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        GoalSettlementType settlementType = goal.getStatus() == GoalStatus.SETTLING
                ? GoalSettlementType.GOAL_REACHED
                : GoalSettlementType.GOAL_FORFEITED;

        SagaRouting routing = SagaRouting.goal(goal.getId(), goal.getCourseId(), goal.bankOrderId(),
                goal.getOrganizationId());
        BankCollectivePurchaseConfirmRequestDto request = new BankCollectivePurchaseConfirmRequestDto(
                goal.bankOrderId(),
                goal.getCourseId(),
                holdIds,
                expectedTotal,
                settlementType);

        bankHoldClient.confirmCollectivePurchase(routing, request, eventId);
        LOGGER.info("Dispatched collective purchase confirmation during recovery: goalId={}, "
                        + "eventId={}, holds={}, total={}, settlement={}",
                goal.getId(), eventId, holdIds.size(), expectedTotal, settlementType);
    }

    /**
     * Recovers goals in FAILED and CANCELLED states with contributions
     * still HELD.
     */
    private void recoverFailedAndCancelledGoals() {
        List<GoalEntity> closedGoals = goalRepository.findByStatusIn(
                List.of(GoalStatus.FAILED, GoalStatus.CANCELLED));
        for (GoalEntity goal : closedGoals) {
            try {
                recoverSingleFailedOrCancelledGoal(goal.getId());
            } catch (RuntimeException ex) {
                LOGGER.warn("Skipping release recovery for closed goalId={}: {}",
                        goal.getId(), ex.getMessage(), ex);
            }
        }
    }

    /**
     * Recovers a single failed or cancelled goal within a transaction.
     *
     * @param goalId identifier of the goal to recover
     */
    private void recoverSingleFailedOrCancelledGoal(Long goalId) {
        transactionTemplate.executeWithoutResult(status -> {
            Optional<GoalEntity> goalOpt = goalRepository.findByIdForUpdate(goalId);
            if (goalOpt.isEmpty()) {
                return;
            }
            GoalEntity goal = goalOpt.get();
            if (goal.getStatus() != GoalStatus.FAILED && goal.getStatus() != GoalStatus.CANCELLED) {
                return;
            }

            List<GoalContributionEntity> heldContributions = contributionRepository.findByGoalIdAndStatusIn(
                    goal.getId(), Set.of(GoalContributionStatus.HELD));

            if (heldContributions.isEmpty()) {
                return;
            }

            BankHoldReleaseReason reason = goal.getStatus() == GoalStatus.CANCELLED
                    ? BankHoldReleaseReason.COLLECTIVE_CANCELLED
                    : BankHoldReleaseReason.COLLECTIVE_GOAL_NOT_REACHED;

            for (GoalContributionEntity contribution : heldContributions) {
                releaseContribution(goal, contribution, reason);
            }
        });
    }

    /**
     * Dispatches a single hold release command to Accounting, unless the last
     * one is still unanswered within the retry window.
     *
     * @param goal collective goal
     * @param contribution contribution to release
     * @param reason release reason
     */
    private void releaseContribution(GoalEntity goal,
                                     GoalContributionEntity contribution,
                                     BankHoldReleaseReason reason) {
        if (contribution.getHoldId() == null || contribution.getHoldId().isBlank()
                || isReleasePendingOrRecent(contribution.getId())) {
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
        LOGGER.info("Resent HOLD_RELEASE_REQUESTED during recovery: goalId={}, "
                        + "contributionId={}, holdId={}, reason={}",
                goal.getId(), contribution.getId(), contribution.getHoldId(), reason);
    }

    /**
     * Recovers goals in FUNDED state with pending reward items.
     */
    private void recoverFundedGoals() {
        List<GoalEntity> fundedGoals = goalRepository.findByStatusIn(
                List.of(GoalStatus.FUNDED));
        for (GoalEntity goal : fundedGoals) {
            try {
                recoverSingleFundedGoal(goal.getId());
            } catch (RuntimeException ex) {
                LOGGER.warn("Skipping reward item recovery for funded goalId={}: {}",
                        goal.getId(), ex.getMessage(), ex);
            }
        }
    }

    /**
     * Recovers a single funded goal within a transaction.
     *
     * @param goalId identifier of the goal to recover
     */
    private void recoverSingleFundedGoal(Long goalId) {
        transactionTemplate.executeWithoutResult(status -> {
            Optional<GoalEntity> goalOpt = goalRepository.findByIdForUpdate(goalId);
            if (goalOpt.isEmpty()) {
                return;
            }
            GoalEntity goal = goalOpt.get();
            if (goal.getStatus() != GoalStatus.FUNDED || goal.getBenefitType() != GoalBenefitType.ITEM) {
                return;
            }

            List<GoalContributionEntity> chargedContributions = contributionRepository.findByGoalIdAndStatus(
                    goal.getId(), GoalContributionStatus.CHARGED);

            List<GoalContributionEntity> pendingItems = chargedContributions.stream()
                    .filter(c -> c.getItemStatus() == GoalItemDeliveryStatus.PENDING)
                    .toList();

            if (pendingItems.isEmpty()) {
                return;
            }

            itemDeliveryDispatcher.dispatch(goal, pendingItems, LocalDateTime.now(clock));
            contributionRepository.saveAll(pendingItems);
        });
    }
    /**
     * Recovers OPEN collective goals with pending closes_at extensions
     * whose extension command timed out in the outbox (US-9477 T03 / Task-9553).
     */
    private void recoverPendingClosesAtExtensions() {
        List<GoalEntity> openGoals = goalRepository.findByStatusIn(List.of(GoalStatus.OPEN));
        for (GoalEntity goal : openGoals) {
            if (goal.getPendingClosesAt() == null) {
                continue;
            }
            try {
                recoverSinglePendingClosesAtExtension(goal.getId());
            } catch (RuntimeException ex) {
                LOGGER.warn("Skipping extension recovery for goalId={}: {}",
                        goal.getId(), ex.getMessage(), ex);
            }
        }
    }

    /**
     * Recovers a single goal with pending closes_at extension within a
     * transaction.
     *
     * @param goalId identifier of the goal to recover
     */
    private void recoverSinglePendingClosesAtExtension(Long goalId) {
        transactionTemplate.executeWithoutResult(status -> {
            Optional<GoalEntity> goalOpt = goalRepository.findByIdForUpdate(goalId);
            if (goalOpt.isEmpty()) {
                return;
            }
            GoalEntity goal = goalOpt.get();
            if (goal.getStatus() != GoalStatus.OPEN || goal.getPendingClosesAt() == null) {
                return;
            }
            resendExtensionIfEligible(goal);
        });
    }

    /**
     * Resends hold expiry extend command if the pending extension is eligible.
     *
     * @param goal open goal with pending extension
     */
    private void resendExtensionIfEligible(GoalEntity goal) {
        LocalDateTime nowUtc = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        LocalDateTime requestedAt = goal.getPendingClosesAtRequestedAt() != null
                ? goal.getPendingClosesAtRequestedAt()
                : (goal.getCreatedAt() != null ? goal.getCreatedAt() : nowUtc);
        LocalDateTime timeoutAt = requestedAt.plus(goalProperties.getExtensionTimeout());
        if (!timeoutAt.isAfter(nowUtc)) {
            LOGGER.info("Pending closes_at extension timed out for goalId={}, skipping recovery", goal.getId());
            return;
        }

        List<OutboxEventEntity> outboxEvents = outboxEventRepository
                .findByAggregateTypeAndAggregateIdAndEventType(
                        OutboxEventEntity.AGGREGATE_GOAL,
                        goal.getId(),
                        OutboxBankHoldClient.EVENT_TYPE_EXTEND);

        if (isPendingOrRecent(outboxEvents, "Hold expiry extend for goalId=" + goal.getId())) {
            return;
        }

        OutboxEventEntity latest = outboxEvents.stream()
                .filter(OutboxEventEntity::isProcessed)
                .max(Comparator.comparing(OutboxEventEntity::getCreatedAt))
                .orElse(null);
        if (latest == null) {
            LOGGER.warn("No processed outbox event found to resend extension for goalId={}", goal.getId());
            return;
        }

        LocalDateTime newExpiresAtLocal = goal.getPendingClosesAt().plus(goalProperties.getHoldTtlMargin());
        Instant newExpiresAt = newExpiresAtLocal.toInstant(ZoneOffset.UTC);

        SagaRouting routing = SagaRouting.goal(goal.getId(), goal.getCourseId(), goal.bankOrderId(),
                goal.getOrganizationId());
        HoldExpiryExtendRequestDto request = new HoldExpiryExtendRequestDto(
                goal.bankOrderId(), goal.getCourseId(), newExpiresAt);

        bankHoldClient.extendHoldsExpiry(routing, request, latest.getId());
        LOGGER.info("Resent hold expiry extend command during recovery: goalId={}, eventId={}",
                goal.getId(), latest.getId());
    }
}
