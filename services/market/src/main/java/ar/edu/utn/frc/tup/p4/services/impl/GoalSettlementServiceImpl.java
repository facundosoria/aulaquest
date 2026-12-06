package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.impl.OutboxBankHoldClient;
import ar.edu.utn.frc.tup.p4.configs.GoalProperties;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankCollectivePurchaseConfirmRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldReleaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalCancelReason;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalSettlementType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.services.GoalClosureService;
import ar.edu.utn.frc.tup.p4.services.GoalNotificationPublisher;
import ar.edu.utn.frc.tup.p4.services.GoalSettlementService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/**
 * {@link GoalSettlementService} that starts the settlement of a reached goal
 * (US-9474 T01) and applies Accounting's answer to the collective charge
 * (T02); once funded, a goal with an item delivers it to every contributor
 * (T03), never before the charge is confirmed, and every funded goal is
 * announced (T05). Every caller hands over the
 * goal locked inside its own transaction. With
 * {@code confirmed == target} nothing is in flight, because the committed
 * amount never exceeds the target and a settling goal takes no contribution.
 *
 * <p>A goal in an unexpected status is logged and left as is, never thrown:
 * throwing would roll back the caller's dedupe row.</p>
 */
@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class GoalSettlementServiceImpl implements GoalSettlementService {

    /**
     * Rejection code of a charge whose holds no longer match, e.g. after a
     * contributor's account was deactivated. It is never retried: until
     * US-9476 subtracts the released contribution, a retry would send the
     * same holds again.
     */
    public static final String REASON_HOLD_SET_MISMATCH = "HOLD_SET_MISMATCH";

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(GoalSettlementServiceImpl.class);

    /**
     * Reads the held contributions whose holds are charged.
     */
    private final GoalContributionRepository contributionRepository;

    /**
     * Outbox port the collective charge is written through.
     */
    private final BankHoldClient bankHoldClient;

    /**
     * Applies {@code on_failure} to a goal that fails during settlement
     * (US-9475).
     */
    private final GoalClosureService closureService;

    /**
     * Counts the collective charges already written for a goal.
     */
    private final OutboxEventRepository outboxEventRepository;

    /**
     * Holds {@code market.goals.settlement-max-attempts}.
     */
    private final GoalProperties goalProperties;

    /**
     * Writes a funded goal's {@code ITEM_CONFIRMED} per contributor (T03).
     */
    private final GoalItemDeliveryDispatcher itemDeliveryDispatcher;

    /**
     * Hook announcing a funded goal, with an item or external (T05).
     */
    private final GoalNotificationPublisher notificationPublisher;

    /**
     * Clock {@code closes_at} and {@code item_requested_at} are read from.
     */
    private final Clock clock;

    /**
     * Push signal of the staff contributors table (tpi-market#445).
     */
    private final GoalContributorsResourceSignal contributorsSignal;

    /**
     * {@inheritDoc}
     *
     * @throws NullPointerException when {@code goal} is null
     */
    @Override
    public void onTargetReached(GoalEntity goal) {
        Objects.requireNonNull(goal, "goal must not be null");
        if (goal.getStatus() != GoalStatus.OPEN || !reachesTarget(goal)) {
            LOGGER.warn("Goal not ready for settlement, left as is: goalId={}, status={}, confirmed={}, target={}",
                    goal.getId(), goal.getStatus(), goal.getConfirmedAmount(), goal.getTargetAmount());
            return;
        }
        List<GoalContributionEntity> held = heldOf(goal);
        goal.startSettling();
        requestCharge(goal, held);
        LOGGER.info("Goal settlement started: goalId={}, holds={}, total={}",
                goal.getId(), held.size(), goal.getConfirmedAmount());
    }

    /**
     * {@inheritDoc}
     *
     * @throws NullPointerException when {@code goal} is null
     */
    @Override
    public void onCollectiveChargeConfirmed(GoalEntity goal) {
        Objects.requireNonNull(goal, "goal must not be null");
        if (!isSettling(goal, "COLLECTIVE_PURCHASE_CONFIRMED")) {
            return;
        }
        List<GoalContributionEntity> held = heldOf(goal);
        held.forEach(GoalContributionEntity::markCharged);
        contributorsSignal.batchMoved(goal, held);
        goal.markFunded();
        LOGGER.info("Goal funded: goalId={}, charged={}, total={}",
                goal.getId(), held.size(), goal.getConfirmedAmount());
        if (goal.getBenefitType() == GoalBenefitType.ITEM) {
            itemDeliveryDispatcher.dispatch(goal, held, LocalDateTime.now(clock));
        }
        notificationPublisher.goalFunded(goal);
    }

    /**
     * {@inheritDoc}
     *
     * <p>The retry goes first: a goal still at its target after a transient
     * rejection was reached before closing (D9), so it is charged again even
     * after {@code closes_at}, up to {@code settlement-max-attempts} charges.
     * {@link #REASON_HOLD_SET_MISMATCH} is never retried. A goal that fails
     * goes to {@link GoalClosureService}: {@code REFUND} releases its holds
     * and {@code FORFEIT} charges them as a forfeit.</p>
     *
     * @throws NullPointerException when {@code goal} is null
     */
    @Override
    public void onCollectiveChargeRejected(GoalEntity goal, String reason) {
        Objects.requireNonNull(goal, "goal must not be null");
        if (!isSettling(goal, "COLLECTIVE_PURCHASE_REJECTED")) {
            return;
        }
        if (Boolean.TRUE.equals(goal.getCancelPending())) {
            goal.cancel();
            // Accounting keeps the cohort archive pending until these holds
            // are released (issue #357).
            releaseHeld(goal);
            notificationPublisher.goalCancelled(goal, GoalCancelReason.COURSE_ARCHIVED);
            LOGGER.info("Collective charge rejected for a goal of an archived course, goal cancelled: "
                    + "goalId={}, reason={}", goal.getId(), reason);
            return;
        }
        List<GoalContributionEntity> held = heldOf(goal);
        BigDecimal confirmed = held.stream()
                .map(GoalContributionEntity::getConfirmedAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        goal.updateAmounts(confirmed, confirmed, goal.getTargetAmount());
        goal.setContributorsCount(held.size());
        int attempts = chargesOf(goal);
        boolean retriable = !REASON_HOLD_SET_MISMATCH.equals(reason)
                && attempts < goalProperties.getSettlementMaxAttempts();
        if (reachesTarget(goal) && retriable) {
            requestCharge(goal, held);
            LOGGER.warn("Collective charge rejected, retried: goalId={}, reason={}, attempt={}",
                    goal.getId(), reason, attempts + 1);
        } else if (goal.getClosesAt().isAfter(LocalDateTime.now(clock))) {
            goal.reopenAfterRejectedCharge();
            LOGGER.warn("Collective charge rejected, goal reopened: goalId={}, reason={}, confirmed={}, target={}",
                    goal.getId(), reason, confirmed, goal.getTargetAmount());
        } else {
            LOGGER.warn("Collective charge rejected after closing, goal fails: goalId={}, reason={}, onFailure={}",
                    goal.getId(), reason, goal.getOnFailure());
            if (goal.getOnFailure() == GoalFailurePolicy.FORFEIT) {
                closureService.failWithForfeit(goal);
            } else {
                closureService.failWithRefund(goal);
            }
        }
    }

    /**
     * Writes {@code COLLECTIVE_PURCHASE_CONFIRM_REQUESTED} for the given held
     * contributions, a new outbox row each time (T01, and a T02 retry).
     *
     * @param goal the locked {@code SETTLING} goal
     * @param held its {@code HELD} contributions
     */
    private void requestCharge(GoalEntity goal, List<GoalContributionEntity> held) {
        List<String> holdIds = held.stream().map(GoalContributionEntity::getHoldId).sorted().toList();
        String orderId = goal.bankOrderId();
        bankHoldClient.confirmCollectivePurchase(SagaRouting.goal(goal.getId(), goal.getCourseId(), orderId,
                        goal.getOrganizationId()),
                new BankCollectivePurchaseConfirmRequestDto(orderId, goal.getCourseId(), holdIds,
                        goal.getConfirmedAmount(), GoalSettlementType.GOAL_REACHED));
    }

    /**
     * Writes one {@code HOLD_RELEASE_REQUESTED} with
     * {@code COLLECTIVE_CANCELLED} per {@code HELD} contribution of a goal
     * the archive cancelled (issue #357). Each command is routed as its
     * contribution, so the recovery sweep does not resend it.
     *
     * @param goal the locked goal, already {@code CANCELLED}
     */
    private void releaseHeld(GoalEntity goal) {
        for (GoalContributionEntity contribution : heldOf(goal)) {
            release(goal, contribution);
        }
    }

    /**
     * Writes the {@code COLLECTIVE_CANCELLED} release of one contribution,
     * unless it has no hold id.
     *
     * @param goal the locked goal, already {@code CANCELLED}
     * @param contribution one of its {@code HELD} contributions
     */
    private void release(GoalEntity goal, GoalContributionEntity contribution) {
        String holdId = contribution.getHoldId();
        if (holdId == null || holdId.isBlank()) {
            return;
        }
        bankHoldClient.releaseHold(SagaRouting.goalContribution(contribution.getId(),
                        contribution.getStudentId(), goal.getCourseId(), goal.bankOrderId(),
                        goal.getOrganizationId()),
                new BankHoldReleaseRequestDto(null, holdId, BankHoldReleaseReason.COLLECTIVE_CANCELLED));
    }

    /**
     * Counts the collective charges written for the goal so far, one outbox
     * row each; a recovery resend reuses its row and is not counted.
     *
     * @param goal the locked goal
     * @return the number of charges requested
     */
    private int chargesOf(GoalEntity goal) {
        return outboxEventRepository.findByAggregateTypeAndAggregateIdAndEventType(OutboxEventEntity.AGGREGATE_GOAL,
                goal.getId(), OutboxBankHoldClient.EVENT_TYPE_COLLECTIVE_CONFIRM).size();
    }

    /**
     * Reads the goal's {@code HELD} contributions.
     *
     * @param goal the locked goal
     * @return its held contributions
     */
    private List<GoalContributionEntity> heldOf(GoalEntity goal) {
        return contributionRepository.findByGoalIdAndStatus(goal.getId(), GoalContributionStatus.HELD);
    }

    /**
     * Tells whether the confirmed amount equals the target.
     *
     * @param goal the goal
     * @return {@code true} when {@code confirmed == target}
     */
    private static boolean reachesTarget(GoalEntity goal) {
        return goal.getConfirmedAmount().compareTo(goal.getTargetAmount()) == 0;
    }

    /**
     * Tells whether the goal waits for the charge's answer, logging a
     * {@code WARN} otherwise.
     *
     * @param goal the locked goal
     * @param eventType the answer, for the log
     * @return {@code true} when the goal is {@code SETTLING}
     */
    private static boolean isSettling(GoalEntity goal, String eventType) {
        if (goal.getStatus() == GoalStatus.SETTLING) {
            return true;
        }
        LOGGER.warn("Ignoring {} for a goal that is not SETTLING: goalId={}, status={}",
                eventType, goal.getId(), goal.getStatus());
        return false;
    }
}
