package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.ResourceChangedPublisher;
import ar.edu.utn.frc.tup.p4.dtos.events.ResourceChangedPayloadDto;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Map;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Unit tests for {@link GoalContributorsResourceSignal} (tpi-market#445).
 */
@DisplayName("GoalContributorsResourceSignal: market.goal-contributors when the listed contributors change")
class GoalContributorsResourceSignalTest {

    private final ResourceChangedPublisher publisher = mock(ResourceChangedPublisher.class);
    private final GoalContributorsResourceSignal signal = new GoalContributorsResourceSignal(publisher);
    private final GoalEntity goal = GoalEntity.builder().organizationId(ORG_A).id(21L).courseId("cohort-a").build();

    @ParameterizedTest(name = "{0} -> {1}: {2} signal(s)")
    @CsvSource({
        "HOLD_REQUESTED, HELD, 1",
        "INCREASE_REQUESTED, HELD, 1",
        "HELD, INCREASE_REQUESTED, 1",
        "HELD, RELEASED, 1",
        "INCREASE_REQUESTED, RELEASED, 1",
        "HELD, CHARGED, 1",
        "HOLD_REQUESTED, REJECTED, 0",
        "HOLD_REQUESTED, RELEASED, 0",
        "REJECTED, HOLD_REQUESTED, 0"
    })
    @DisplayName("moved: signals when the previous or the new status is listed")
    void moved_signalsListedTransitions(GoalContributionStatus previous, GoalContributionStatus current,
                                        int expected) {
        signal.moved(goal, previous, current);

        verify(publisher, times(expected)).publish(ORG_A, "cohort-a", 21L, new ResourceChangedPayloadDto(
                "market.goal-contributors", Map.of("course_id", "cohort-a", "goal_id", "21"), "course_staff"));
    }

    @Test
    @DisplayName("batchMoved: one signal for the whole batch, none for an empty one")
    void batchMoved_signalsOncePerNonEmptyBatch() {
        signal.batchMoved(goal, List.of());
        verify(publisher, never()).publish(any(), any(), any(), any());

        signal.batchMoved(goal, List.of(new GoalContributionEntity(), new GoalContributionEntity(),
                new GoalContributionEntity()));
        verify(publisher, times(1)).publish(any(), any(), any(), any());
    }
}
