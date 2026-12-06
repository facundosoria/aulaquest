package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.dtos.bank.HoldsExpiryExtendedDto;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Real transactional implementation of {@link GoalHoldExpiryExtensionHandler}
 * (US-9477 T02 / Task-9552): locks the goal with pessimistic write lock and
 * applies holds expiry extension outcomes to the collective goal aggregate.
 */
@Component
@Transactional
@RequiredArgsConstructor
public class GoalHoldExpiryExtensionHandlerImpl implements GoalHoldExpiryExtensionHandler {

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(GoalHoldExpiryExtensionHandlerImpl.class);

    /** Repository for collective goals. */
    private final GoalRepository goalRepository;

    /** Repository for collective goal contributions. */
    private final GoalContributionRepository goalContributionRepository;

    /**
     * {@inheritDoc}
     */
    @Override
    public void applyExtended(Long goalId, HoldsExpiryExtendedDto result) {
        Optional<GoalEntity> goalOpt = goalRepository.findByIdForUpdate(goalId);
        if (goalOpt.isEmpty()) {
            LOGGER.warn("Goal holds expiry extended for nonexistent goal: goalId={}", goalId);
            return;
        }
        GoalEntity goal = goalOpt.get();

        if (goal.getStatus() != GoalStatus.OPEN) {
            LOGGER.warn("Goal holds expiry extended received for non-OPEN goal (status: {}): goalId={}, clearing pending extension",
                    goal.getStatus(), goalId);
            goal.discardPendingClosesAt();
            goalRepository.save(goal);
            return;
        }

        if (goal.getPendingClosesAt() == null) {
            LOGGER.warn("Duplicate or late HOLDS_EXPIRY_EXTENDED received with no pending extension: goalId={}", goalId);
            return;
        }

        goal.applyPendingClosesAt();
        goalRepository.save(goal);

        List<GoalContributionEntity> activeContributions = goalContributionRepository.findByGoalIdAndStatusIn(
                goalId, List.of(GoalContributionStatus.HELD, GoalContributionStatus.INCREASE_REQUESTED));
        List<String> expectedHoldIds = activeContributions.stream()
                .map(GoalContributionEntity::getHoldId)
                .filter(Objects::nonNull)
                .toList();

        List<String> extendedIds = result != null && result.extendedHoldIds() != null
                ? result.extendedHoldIds()
                : List.of();

        List<String> missingHoldIds = expectedHoldIds.stream()
                .filter(id -> !extendedIds.contains(id))
                .toList();

        if (!missingHoldIds.isEmpty()) {
            LOGGER.warn("HOLDS_EXPIRY_EXTENDED missing expected holds for goalId={}: missingHoldIds={}",
                    goalId, missingHoldIds);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void applyRejected(Long goalId, String reason) {
        Optional<GoalEntity> goalOpt = goalRepository.findByIdForUpdate(goalId);
        if (goalOpt.isEmpty()) {
            LOGGER.warn("Goal holds expiry extension rejected for nonexistent goal: goalId={}, reason={}",
                    goalId, reason);
            return;
        }
        GoalEntity goal = goalOpt.get();
        goal.discardPendingClosesAt();
        goalRepository.save(goal);

        if (goal.getStatus() != GoalStatus.OPEN) {
            LOGGER.warn("Goal holds expiry extension rejected for non-OPEN goal (status: {}): goalId={}, clearing pending extension",
                    goal.getStatus(), goalId);
        } else {
            LOGGER.warn("Goal holds expiry extension rejected by Accounting: goalId={}, reason={}", goalId, reason);
        }
    }
}
