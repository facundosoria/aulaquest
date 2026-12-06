package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.configs.GoalProperties;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalItemDeliveryStatus;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import ar.edu.utn.frc.tup.p4.services.GoalItemDeliveryTimeoutService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Implementation of {@link GoalItemDeliveryTimeoutService} (US-9474 T04),
 * following {@link ConfirmationDeadlineServiceImpl}: one page read outside any
 * transaction, then one short transaction per contribution.
 *
 * <p>Several instances may sweep at once. Each contribution is re-read and
 * re-checked inside its transaction, and its {@code @Version} lets a single
 * writer win: the loser gets an {@link OptimisticLockingFailureException} and
 * skips it without logging the failure or counting it. No cursor is needed,
 * because every failed contribution leaves {@code ITEM_REQUESTED}.</p>
 */
@Service
@RequiredArgsConstructor
public class GoalItemDeliveryTimeoutServiceImpl implements GoalItemDeliveryTimeoutService {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(GoalItemDeliveryTimeoutServiceImpl.class);

    /**
     * Goal contributions awaiting their item.
     */
    private final GoalContributionRepository goalContributionRepository;

    /**
     * Timeout and batch size.
     */
    private final GoalProperties goalProperties;

    /**
     * Failed delivery counter.
     */
    private final GoalItemDeliveryMetrics goalItemDeliveryMetrics;

    /**
     * Short transaction per contribution.
     */
    private final TransactionTemplate transactionTemplate;

    /**
     * Clock {@code item_requested_at} is written with (US-9474 T03).
     */
    private final Clock clock;

    /**
     * {@inheritDoc}
     */
    @Override
    public void failOverdueDeliveries() {
        LocalDateTime cutoff = LocalDateTime.now(clock).minus(goalProperties.getItemCreditTimeout());
        List<GoalContributionEntity> page = goalContributionRepository.findByItemStatusAndItemRequestedAtBefore(
                GoalItemDeliveryStatus.ITEM_REQUESTED, cutoff, Limit.of(goalProperties.getItemCreditCheckBatchSize()));
        for (GoalContributionEntity overdue : page) {
            try {
                transactionTemplate.executeWithoutResult(status -> failIfStillOverdue(overdue.getId(), cutoff));
            } catch (OptimisticLockingFailureException concurrent) {
                LOGGER.debug("Goal item delivery changed concurrently, skipped: contributionId={}", overdue.getId());
            } catch (RuntimeException ex) {
                LOGGER.warn("Skipping goal item delivery timeout for contributionId={} after a failure: {}",
                        overdue.getId(), ex.getMessage());
            }
        }
    }

    /**
     * Fails one contribution, re-checked inside the transaction.
     *
     * @param contributionId the overdue contribution
     * @param cutoff the {@code item_requested_at} it must still be before
     */
    private void failIfStillOverdue(Long contributionId, LocalDateTime cutoff) {
        GoalContributionEntity contribution = goalContributionRepository.findById(contributionId).orElse(null);
        if (contribution == null || contribution.getItemStatus() != GoalItemDeliveryStatus.ITEM_REQUESTED
                || !contribution.getItemRequestedAt().isBefore(cutoff)) {
            return;
        }
        contribution.markItemFailed();
        goalContributionRepository.saveAndFlush(contribution);
        goalItemDeliveryMetrics.recordTimeout();
        LOGGER.warn("Goal item delivery timed out, left for manual resolution: goalId={}, studentId={}, "
                + "contributionId={}, itemRequestedAt={}",
                contribution.getGoalId(), contribution.getStudentId(), contributionId,
                contribution.getItemRequestedAt());
    }
}
