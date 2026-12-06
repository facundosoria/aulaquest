package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.listeners.GoalItemDeliveryEventHandler;
import ar.edu.utn.frc.tup.p4.models.enums.GoalItemDeliveryStatus;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records Accounting's answer to a goal item delivery (US-9474 T04; DEC-029
 * D17): {@code ITEM_CREDITED} moves the contribution to
 * {@link GoalItemDeliveryStatus#ITEM_CREDITED}, also correcting a delivery
 * already failed, and {@code ITEM_CREDIT_FAILED} moves it to
 * {@link GoalItemDeliveryStatus#ITEM_FAILED}, left for manual resolution.
 *
 * <p>Runs in the Accounting handler's transaction. A contribution whose state
 * does not take the answer is logged and left unchanged, never thrown: an
 * exception would roll back the dedupe row and send the event to the DLT.</p>
 */
@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class GoalItemDeliveryTracker implements GoalItemDeliveryEventHandler {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(GoalItemDeliveryTracker.class);

    /**
     * Goal contributions whose delivery is recorded.
     */
    private final GoalContributionRepository goalContributionRepository;

    /**
     * Failed delivery counter.
     */
    private final GoalItemDeliveryMetrics goalItemDeliveryMetrics;

    /**
     * {@inheritDoc}
     */
    @Override
    public void applyItemCredited(Long contributionId, String itemInstanceId) {
        GoalContributionEntity contribution = goalContributionRepository.findById(contributionId).orElse(null);
        if (contribution == null) {
            LOGGER.warn("Goal item credited for a missing contribution, ignored: contributionId={}", contributionId);
            return;
        }
        GoalItemDeliveryStatus current = contribution.getItemStatus();
        if (!current.canTransitionTo(GoalItemDeliveryStatus.ITEM_CREDITED)) {
            LOGGER.info("Goal item credited ignored, item status is {}: contributionId={}, itemInstanceId={}",
                    current, contributionId, itemInstanceId);
            return;
        }
        contribution.markItemCredited();
        if (current == GoalItemDeliveryStatus.ITEM_FAILED) {
            LOGGER.warn("Late goal item credit corrects a failed delivery: goalId={}, studentId={}, "
                    + "contributionId={}, itemInstanceId={}",
                    contribution.getGoalId(), contribution.getStudentId(), contributionId, itemInstanceId);
        } else {
            LOGGER.info("Goal item credited: goalId={}, studentId={}, contributionId={}, itemInstanceId={}",
                    contribution.getGoalId(), contribution.getStudentId(), contributionId, itemInstanceId);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void applyItemCreditFailed(Long contributionId, String reason) {
        GoalContributionEntity contribution = goalContributionRepository.findById(contributionId).orElse(null);
        if (contribution == null) {
            LOGGER.warn("Goal item credit failed for a missing contribution, ignored: contributionId={}",
                    contributionId);
            return;
        }
        if (contribution.getItemStatus() != GoalItemDeliveryStatus.ITEM_REQUESTED) {
            LOGGER.info("Goal item credit failed ignored, item status is {}: contributionId={}, reason={}",
                    contribution.getItemStatus(), contributionId, reason);
            return;
        }
        contribution.markItemFailed();
        goalItemDeliveryMetrics.recordCreditFailed();
        LOGGER.warn("Goal item delivery failed, left for manual resolution: goalId={}, studentId={}, "
                + "contributionId={}, reason={}",
                contribution.getGoalId(), contribution.getStudentId(), contributionId, reason);
    }
}
