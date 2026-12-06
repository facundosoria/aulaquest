package ar.edu.utn.frc.tup.p4.services;

import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;

import java.lang.reflect.Method;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The sweep is the runtime path that advances deterministic criteria. */
class GradingPlanDeterministicWorkerTest {

    private static final Instant NOW = Instant.parse("2026-10-24T12:00:00Z");

    private final GradingPlanDeterministicDispatch dispatch = mock(GradingPlanDeterministicDispatch.class);
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    @Test
    void delegatesOneBoundedPassAtTheApplicationClock() {
        new GradingPlanDeterministicWorker(dispatch, 10, clock).dispatchDue();

        verify(dispatch).dispatch(NOW, 10);
    }

    @Test
    void aFailedPassIsLoggedInsteadOfEscapingTheScheduler() {
        when(dispatch.dispatch(NOW, 5)).thenThrow(new IllegalStateException("dispatch failed"));

        new GradingPlanDeterministicWorker(dispatch, 5, clock).dispatchDue();

        verify(dispatch).dispatch(NOW, 5);
    }

    @Test
    void rejectsANonPositiveBatchAndDeclaresItsCadence() throws NoSuchMethodException {
        assertThatThrownBy(() -> new GradingPlanDeterministicWorker(dispatch, 0, clock))
                .isInstanceOf(IllegalArgumentException.class);

        Method method = GradingPlanDeterministicWorker.class.getMethod("dispatchDue");
        Scheduled scheduled = method.getAnnotation(Scheduled.class);
        assertThat(scheduled).isNotNull();
        assertThat(scheduled.fixedDelayString()).isEqualTo("${app.grading-plan.dispatch-ms:30000}");
        assertThat(scheduled.initialDelayString())
                .isEqualTo("${app.grading-plan.dispatch-initial-delay-ms:45000}");
    }
}
