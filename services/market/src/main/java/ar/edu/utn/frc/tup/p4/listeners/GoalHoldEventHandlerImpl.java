package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldIncreaseResultDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldReleaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldResultDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import ar.edu.utn.frc.tup.p4.services.GoalSettlementTrigger;
import ar.edu.utn.frc.tup.p4.services.impl.GoalContributorsResourceSignal;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;

/**
 * {@link GoalHoldEventHandler} that applies Accounting's answers to a
 * student's goal contribution (US-9473 T04; DEC-029 D15, D25). Each answer
 * runs under the goal lock, inside the caller's transaction: a created or
 * increased hold is confirmed, a rejection gives the commitment back, and a
 * hold that arrives after the goal closed is released and never charged.
 * Reaching the target hands the goal to {@link GoalSettlementTrigger}.
 *
 * <p>An answer that does not match the contribution's state is logged and
 * ignored, never thrown: throwing would roll back the caller's dedupe row
 * and the event would be redelivered. Releases and expiries subtract the
 * contribution and decrement confirmed/committed amounts and contributor
 * count on active goals (US-9476 Task #9547; DEC-029 D21, D25).</p>
 */
@Component
@RequiredArgsConstructor
public class GoalHoldEventHandlerImpl implements GoalHoldEventHandler {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(GoalHoldEventHandlerImpl.class);

    /**
     * Reason code for holds released due to student account deactivation.
     */
    private static final String REASON_ACCOUNT_DEACTIVATED = "ACCOUNT_DEACTIVATED";

    /**
     * Reason code for holds expired by Accounting.
     */
    private static final String REASON_HOLD_EXPIRED = "HOLD_EXPIRED";

    /** Accounting reason of a command on a hold that is no longer pending. */
    private static final String REASON_INVALID_HOLD_STATE = "INVALID_HOLD_STATE";

    /**
     * Reads the contribution's goal id before the lock, and the contribution
     * itself after it.
     */
    private final GoalContributionRepository contributionRepository;

    /**
     * Locks the contribution's goal ({@code findByIdForUpdate}, section 3.3).
     */
    private final GoalRepository goalRepository;

    /**
     * Outbox port the late-hold release is written through.
     */
    private final BankHoldClient bankHoldClient;

    /**
     * Hook called when the confirmed amount reaches the target (US-9474).
     */
    private final GoalSettlementTrigger goalSettlementTrigger;

    /**
     * {@code REQUIRED} boundary that joins the caller's transaction.
     */
    private final TransactionTemplate transactionTemplate;

    /**
     * Push signal of the staff contributors table (tpi-market#445).
     */
    private final GoalContributorsResourceSignal contributorsSignal;

    /**
     * {@inheritDoc}
     */
    @Override
    public void applyHoldResult(Long contributionId, BankHoldResultDto result) {
        underGoalLock(contributionId, (goal, contribution) -> {
            if (!hasStatus(contribution, GoalContributionStatus.HOLD_REQUESTED)) {
                return;
            }
            switch (result) {
                case BankHoldResultDto.Granted granted -> onCreated(goal, contribution, granted.holdId());
                case BankHoldResultDto.Rejected rejected -> reject(goal, contribution, rejected.reason());
            }
        });
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void applyIncreaseResult(Long contributionId, BankHoldIncreaseResultDto result) {
        underGoalLock(contributionId, (goal, contribution) -> {
            if (!hasStatus(contribution, GoalContributionStatus.INCREASE_REQUESTED)) {
                return;
            }
            switch (result) {
                case BankHoldIncreaseResultDto.Increased increased -> onIncreased(goal, contribution, increased);
                case BankHoldIncreaseResultDto.Rejected rejected -> reject(goal, contribution, rejected.reason());
            }
        });
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void applyHoldReleased(Long contributionId, String holdId) {
        onHoldEnded(contributionId, holdId, REASON_ACCOUNT_DEACTIVATED);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void applyHoldExpired(Long contributionId, String holdId) {
        onHoldEnded(contributionId, holdId, REASON_HOLD_EXPIRED);
    }

    /**
     * Applies a hold release or expiration under the goal lock (US-9476
     * Task #9547; DEC-029 D21, D25). Transitions a {@code HELD} contribution
     * to {@code RELEASED}. On {@code OPEN}, {@code SETTLING}, and
     * {@code FORFEITING} goals, unconfirms and uncommits the amount,
     * decrementing the contributors count, while keeping the goal's status
     * intact. On {@code FAILED} and {@code CANCELLED} goals, only marks the
     * contribution as {@code RELEASED}. Contributions already in
     * {@code RELEASED} or {@code CHARGED} are ignored idempotently.
     *
     * @param contributionId the goal contribution identifier
     * @param holdId the released or expired hold identifier
     * @param reason reason description for audit logging
     */
    private void onHoldEnded(Long contributionId, String holdId, String reason) {
        underGoalLock(contributionId, (goal, contribution) -> endHold(goal, contribution, holdId, reason));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean applyReleaseRejected(Long contributionId, String holdId, String reason) {
        if (!REASON_INVALID_HOLD_STATE.equals(reason)) {
            return false;
        }
        AtomicBoolean applied = new AtomicBoolean();
        underGoalLock(contributionId, (goal, contribution) -> {
            if (goal.getStatus() != GoalStatus.CANCELLED) {
                return;
            }
            // A cancelled goal never charged its holds: the hold was released by Accounting.
            applied.set(true);
            endHold(goal, contribution, holdId, REASON_INVALID_HOLD_STATE);
        });
        return applied.get();
    }

    /**
     * Releases a locked {@code HELD} contribution whose hold ended, ignoring a
     * finished contribution, another state or a mismatched hold.
     *
     * @param goal the locked goal
     * @param contribution the locked contribution
     * @param holdId the hold that ended
     * @param reason reason description for audit logging
     */
    private void endHold(GoalEntity goal, GoalContributionEntity contribution, String holdId, String reason) {
        Long contributionId = contribution.getId();
        if (isFinished(contribution, contributionId, holdId, reason)) {
            return;
        }
        if (!hasStatus(contribution, GoalContributionStatus.HELD)) {
            return;
        }
        if (isMismatchedHold(contribution, contributionId, holdId, reason)) {
            return;
        }
        applyContributionRelease(goal, contribution, holdId, reason);
    }

    /**
     * Tells whether the contribution has already concluded its lifecycle in
     * {@code RELEASED} or {@code CHARGED}, logging an {@code INFO} and
     * ignoring repeated events idempotently.
     *
     * @param contribution the locked contribution
     * @param contributionId the contribution id
     * @param holdId the hold id
     * @param reason the termination reason
     * @return {@code true} when already finished
     */
    private static boolean isFinished(GoalContributionEntity contribution, Long contributionId,
                                      String holdId, String reason) {
        GoalContributionStatus status = contribution.getStatus();
        if (status == GoalContributionStatus.RELEASED || status == GoalContributionStatus.CHARGED) {
            LOGGER.info("Goal hold end acknowledged for already {} contribution: "
                    + "contributionId={}, holdId={}, reason={}",
                    status, contributionId, holdId, reason);
            return true;
        }
        return false;
    }

    /**
     * Tells whether the incoming hold id differs from the contribution's held
     * hold id.
     *
     * @param contribution the locked contribution
     * @param contributionId the contribution id
     * @param holdId the incoming hold id
     * @param reason the termination reason
     * @return {@code true} when hold id is mismatched
     */
    private static boolean isMismatchedHold(GoalContributionEntity contribution, Long contributionId,
                                            String holdId, String reason) {
        if (holdId != null && contribution.getHoldId() != null
                && !Objects.equals(holdId, contribution.getHoldId())) {
            LOGGER.warn("Ignoring hold end ({}) with mismatched holdId: "
                    + "contributionId={}, holdId={}, expected={}",
                    reason, contributionId, holdId, contribution.getHoldId());
            return true;
        }
        return false;
    }

    /**
     * Marks the contribution {@code RELEASED} and updates the goal amounts
     * unless the goal is already closed ({@code FAILED} or {@code CANCELLED}).
     *
     * @param goal the locked goal
     * @param contribution the locked contribution
     * @param holdId the hold id
     * @param reason the termination reason
     */
    private void applyContributionRelease(GoalEntity goal, GoalContributionEntity contribution,
                                          String holdId, String reason) {
        BigDecimal confirmed = contribution.getConfirmedAmount();
        GoalContributionStatus previous = contribution.getStatus();
        contribution.markReleased();
        contributorsSignal.moved(goal, previous, contribution.getStatus());
        GoalStatus status = goal.getStatus();
        if (status == GoalStatus.FAILED || status == GoalStatus.CANCELLED) {
            LOGGER.info("Goal contribution marked as RELEASED on closed goal: "
                    + "goalId={}, goalStatus={}, contributionId={}, holdId={}, reason={}",
                    goal.getId(), status, contribution.getId(), holdId, reason);
            return;
        }
        if (confirmed != null && confirmed.compareTo(BigDecimal.ZERO) > 0) {
            goal.unconfirm(confirmed, true);
            goal.uncommit(confirmed);
        }
        LOGGER.info("Goal contribution hold ended ({}): goalId={}, goalStatus={}, "
                + "contributionId={}, holdId={}, amount={}, remainingConfirmed={}, contributorsCount={}",
                reason, goal.getId(), status, contribution.getId(), holdId, confirmed,
                goal.getConfirmedAmount(), goal.getContributorsCount());
    }

    /**
     * Runs the action in a {@code REQUIRED} transaction: reads the
     * contribution's goal id, locks the goal, then reads the contribution.
     * Logs a {@code WARN} and does nothing when either is missing.
     *
     * @param contributionId the correlated contribution identifier
     * @param action what to apply to the locked goal and its contribution
     */
    private void underGoalLock(Long contributionId, BiConsumer<GoalEntity, GoalContributionEntity> action) {
        transactionTemplate.executeWithoutResult(status -> {
            Optional<GoalEntity> goal = contributionRepository.findGoalIdById(contributionId)
                    .flatMap(goalRepository::findByIdForUpdate);
            Optional<GoalContributionEntity> contribution =
                    goal.flatMap(locked -> contributionRepository.findById(contributionId));
            if (contribution.isEmpty()) {
                LOGGER.warn("Ignoring goal hold answer, contribution or goal not found: contributionId={}",
                        contributionId);
                return;
            }
            action.accept(goal.get(), contribution.get());
        });
    }

    /**
     * Tells whether the contribution is waiting for this answer, logging a
     * {@code WARN} for a repeated or out-of-order one.
     *
     * @param contribution the locked goal's contribution
     * @param expected the status the answered command left it in
     * @return {@code true} when the contribution is in {@code expected}
     */
    private static boolean hasStatus(GoalContributionEntity contribution, GoalContributionStatus expected) {
        if (contribution.getStatus() == expected) {
            return true;
        }
        LOGGER.warn("Ignoring goal hold answer: contributionId={}, status={} instead of {}",
                contribution.getId(), contribution.getStatus(), expected);
        return false;
    }

    /**
     * Applies {@code HOLD_CREATED}: confirms a first contribution of an
     * {@code OPEN} goal, or releases the hold of a closed one (D25).
     *
     * @param goal the locked goal
     * @param contribution its contribution, in {@code HOLD_REQUESTED}
     * @param holdId the created hold
     */
    private void onCreated(GoalEntity goal, GoalContributionEntity contribution, String holdId) {
        if (holdId == null || holdId.isBlank()) {
            LOGGER.warn("Ignoring HOLD_CREATED without hold id: contributionId={}", contribution.getId());
            return;
        }
        if (goal.getStatus() == GoalStatus.OPEN) {
            confirm(goal, contribution, holdId, true);
        } else {
            releaseLate(goal, contribution, holdId);
        }
    }

    /**
     * Applies {@code HOLD_INCREASED} once its hold and total match the
     * contribution: confirms the increment of an {@code OPEN} goal, releases
     * the whole hold of a failed or cancelled one, and leaves any other goal
     * to settlement and closing (US-9474, US-9475).
     *
     * @param goal the locked goal
     * @param contribution its contribution, in {@code INCREASE_REQUESTED}
     * @param increased Accounting's answer
     */
    private void onIncreased(GoalEntity goal, GoalContributionEntity contribution,
            BankHoldIncreaseResultDto.Increased increased) {
        if (!Objects.equals(increased.holdId(), contribution.getHoldId())) {
            LOGGER.warn("Ignoring HOLD_INCREASED of another hold: contributionId={}, holdId={}, expected={}",
                    contribution.getId(), increased.holdId(), contribution.getHoldId());
            return;
        }
        BigDecimal expected = contribution.getConfirmedAmount().add(contribution.getPendingAmount());
        if (increased.totalAmount() != null && increased.totalAmount().compareTo(expected) != 0) {
            LOGGER.error("Ignoring HOLD_INCREASED with an unexpected total: contributionId={}, total={}, expected={}",
                    contribution.getId(), increased.totalAmount(), expected);
            return;
        }
        GoalStatus status = goal.getStatus();
        if (status == GoalStatus.OPEN) {
            confirm(goal, contribution, contribution.getHoldId(), false);
        } else if (status == GoalStatus.FAILED || status == GoalStatus.CANCELLED) {
            releaseLate(goal, contribution, contribution.getHoldId());
        } else {
            LOGGER.error("Late HOLD_INCREASED left for settlement or closing: contributionId={}, goalId={}, "
                    + "goalStatus={}", contribution.getId(), goal.getId(), status);
        }
    }

    /**
     * Confirms the pending amount: the contribution becomes {@code HELD} with
     * the new total and the goal adds it to its confirmed amount, counting a
     * contributor only on a first contribution. Hands the goal to the
     * settlement trigger when it reaches its target.
     *
     * @param goal the locked {@code OPEN} goal
     * @param contribution its in-flight contribution
     * @param holdId the created or increased hold
     * @param first whether this confirms the student's first contribution
     */
    private void confirm(GoalEntity goal, GoalContributionEntity contribution, String holdId, boolean first) {
        BigDecimal pending = contribution.getPendingAmount();
        GoalContributionStatus previous = contribution.getStatus();
        contribution.applyHeld(holdId, contribution.getConfirmedAmount().add(pending));
        goal.confirm(pending, first);
        contributorsSignal.moved(goal, previous, contribution.getStatus());
        LOGGER.info("Goal contribution confirmed: goalId={}, contributionId={}, first={}, amount={}, "
                + "goalConfirmed={}", goal.getId(), contribution.getId(), first, pending, goal.getConfirmedAmount());
        if (goal.getConfirmedAmount().compareTo(goal.getTargetAmount()) == 0) {
            LOGGER.info("Goal reached its target, handing it to settlement: goalId={}", goal.getId());
            goalSettlementTrigger.onTargetReached(goal);
        }
    }

    /**
     * Applies a rejection: the contribution becomes {@code REJECTED}, or
     * {@code HELD} with its previous total for an increase, and the goal
     * uncommits the pending amount, read before it is reset (CA5).
     *
     * @param goal the locked goal, in any status
     * @param contribution its in-flight contribution
     * @param reason Accounting's rejection code, kept on a rejected increase
     */
    private void reject(GoalEntity goal, GoalContributionEntity contribution, String reason) {
        BigDecimal pending = contribution.getPendingAmount();
        GoalContributionStatus previous = contribution.getStatus();
        contribution.applyRejected(reason);
        goal.uncommit(pending);
        contributorsSignal.moved(goal, previous, contribution.getStatus());
        LOGGER.info("Goal contribution rejected by Accounting: goalId={}, contributionId={}, reason={}, "
                + "amount={}, status={}", goal.getId(), contribution.getId(), reason, pending,
                contribution.getStatus());
    }

    /**
     * Releases a hold that arrived after the goal closed (D25): the
     * contribution records it and becomes {@code RELEASED}, the goal only
     * uncommits the pending amount, and a {@code HOLD_RELEASE_REQUESTED}
     * with {@code COLLECTIVE_LATE_CONTRIBUTION} goes to the outbox.
     *
     * @param goal the locked, no longer {@code OPEN} goal
     * @param contribution its in-flight contribution
     * @param holdId the hold to release
     */
    private void releaseLate(GoalEntity goal, GoalContributionEntity contribution, String holdId) {
        BigDecimal pending = contribution.getPendingAmount();
        GoalContributionStatus previous = contribution.getStatus();
        contribution.applyHeld(holdId, contribution.getConfirmedAmount().add(pending));
        contribution.markReleased();
        goal.uncommit(pending);
        contributorsSignal.moved(goal, previous, contribution.getStatus());
        bankHoldClient.releaseHold(SagaRouting.goalContribution(contribution.getId(), contribution.getStudentId(),
                goal.getCourseId(), goal.bankOrderId(), goal.getOrganizationId()),
                new BankHoldReleaseRequestDto(null, holdId, BankHoldReleaseReason.COLLECTIVE_LATE_CONTRIBUTION));
        LOGGER.info("Late goal hold released: goalId={}, goalStatus={}, contributionId={}, holdId={}, amount={}",
                goal.getId(), goal.getStatus(), contribution.getId(), holdId, pending);
    }
}
