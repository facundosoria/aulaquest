package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInputTooLargeException;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GradingPlanComponentDispatchTest {

    private final Instant now = Instant.parse("2026-11-06T06:00:00Z");
    private final UUID runId = UUID.randomUUID();
    private final GradingPlanRunService runs = mock(GradingPlanRunService.class);
    private final GradingPlanInferenceAdmission admission = mock(GradingPlanInferenceAdmission.class);
    private final GradingPlanComponentRequestFactory requests = mock(GradingPlanComponentRequestFactory.class);
    private final GradingPlanComponentDispatch dispatch = new GradingPlanComponentDispatch(runs, admission, requests);
    private final GradingPlanRunService.Claim claim = new GradingPlanRunService.Claim(runId, UUID.randomUUID(),
            "bomba", UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "a".repeat(40),
            GradingPlan.Source.NON_DETERMINISTIC);

    @Test
    void anOversizedItemGoesToReviewWithItsOwnReasonAndIsNeverReserved() {
        when(runs.due(now, 10)).thenReturn(List.of(runId));
        when(runs.claimNext(eq(runId), eq(now), anySet())).thenReturn(Optional.of(claim));
        when(requests.prepare(claim)).thenThrow(new GradingInputTooLargeException(70_000, 64_000));

        assertThat(dispatch.dispatch(now, 10)).isZero();

        verify(runs).requireReview(claim, GradingPlanRunService.ReviewReason.REQUEST_TOO_LARGE, now);
        verify(admission, never()).reserve(any(), any(), any());
    }

    @Test
    void anItemWithoutPreparedInputKeepsTheAdapterReason() {
        when(runs.due(now, 10)).thenReturn(List.of(runId));
        when(runs.claimNext(eq(runId), eq(now), anySet())).thenReturn(Optional.of(claim));
        when(requests.prepare(claim)).thenReturn(Optional.empty());

        assertThat(dispatch.dispatch(now, 10)).isZero();

        verify(runs).requireReview(claim, GradingPlanRunService.ReviewReason.ADAPTER_UNAVAILABLE, now);
    }
}
