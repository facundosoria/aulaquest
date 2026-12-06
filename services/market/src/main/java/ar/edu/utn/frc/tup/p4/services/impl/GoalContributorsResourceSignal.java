package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.ResourceChangedPublisher;
import ar.edu.utn.frc.tup.p4.dtos.events.ResourceChangedPayloadDto;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Collection;

/**
 * Signals {@code market.goal-contributors} to the course staff
 * (tpi-market#445) when a contribution enters, leaves or changes within the
 * staff contributors table, which lists the statuses of
 * {@link GoalQueryServiceImpl#CONTRIBUTOR_STATUSES} with their status and
 * confirmed amount. Called inside the transaction of the change, after it;
 * the goal is the outbox aggregate, so one row per goal and transaction.
 */
@Component
@RequiredArgsConstructor
public class GoalContributorsResourceSignal {

    /** Resource of the staff contributors table in the push channel. */
    public static final String RESOURCE = "market.goal-contributors";

    /** Scope key of the goal. */
    public static final String SCOPE_GOAL_ID = "goal_id";

    /** {@code RESOURCE_CHANGED} outbox port. */
    private final ResourceChangedPublisher resourceChangedPublisher;

    /**
     * Signals a contribution that moved between two statuses, when either is
     * listed. A move between unlisted statuses (a first hold requested or
     * rejected, a late first hold released) changes nothing on the table.
     *
     * @param goal goal of the contribution
     * @param previous status before the change
     * @param current status after the change
     */
    public void moved(GoalEntity goal, GoalContributionStatus previous, GoalContributionStatus current) {
        if (GoalQueryServiceImpl.CONTRIBUTOR_STATUSES.contains(previous)
                || GoalQueryServiceImpl.CONTRIBUTOR_STATUSES.contains(current)) {
            publish(goal);
        }
    }

    /**
     * Signals a batch transition of the goal's contributions (collective
     * charge or forfeit) once, when it touched any contribution.
     *
     * @param goal the goal
     * @param changed contributions the batch moved
     */
    public void batchMoved(GoalEntity goal, Collection<GoalContributionEntity> changed) {
        if (!changed.isEmpty()) {
            publish(goal);
        }
    }

    /**
     * Writes the signal of the goal.
     *
     * @param goal the goal
     */
    private void publish(GoalEntity goal) {
        resourceChangedPublisher.publish(goal.getOrganizationId(), goal.getCourseId(), goal.getId(),
                ResourceChangedPayloadDto.forCourseStaff(RESOURCE, goal.getCourseId(), SCOPE_GOAL_ID,
                        goal.getId()));
    }
}
