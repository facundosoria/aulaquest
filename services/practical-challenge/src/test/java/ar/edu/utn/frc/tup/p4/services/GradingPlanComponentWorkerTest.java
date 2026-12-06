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

/** The sweep is the productive caller that lets a mixed or model-only plan advance. */
class GradingPlanComponentWorkerTest {

    private static final Instant NOW = Instant.parse("2026-05-01T10:00:00Z");

    private final GradingPlanComponentDispatch dispatch = mock(GradingPlanComponentDispatch.class);
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    @Test
    void delegatesOneBoundedPassAtTheApplicationInstant() {
        when(dispatch.dispatch(NOW, 10)).thenReturn(2);

        new GradingPlanComponentWorker(dispatch, 10, clock).dispatchDue();

        verify(dispatch).dispatch(NOW, 10);
    }

    @Test
    void aFailedPassIsLoggedInsteadOfEscapingTheScheduler() {
        when(dispatch.dispatch(NOW, 5)).thenThrow(new IllegalStateException("scan failed"));

        new GradingPlanComponentWorker(dispatch, 5, clock).dispatchDue();

        verify(dispatch).dispatch(NOW, 5);
    }

    @Test
    void rejectsANonPositiveBatchAndDeclaresItsCadence() throws NoSuchMethodException {
        assertThatThrownBy(() -> new GradingPlanComponentWorker(dispatch, 0, clock))
                .isInstanceOf(IllegalArgumentException.class);

        Method method = GradingPlanComponentWorker.class.getMethod("dispatchDue");
        Scheduled scheduled = method.getAnnotation(Scheduled.class);
        assertThat(scheduled).isNotNull();
        assertThat(scheduled.fixedDelayString()).isEqualTo("${app.grading-plan.component-dispatch-ms:30000}");
        assertThat(scheduled.initialDelayString())
                .isEqualTo("${app.grading-plan.component-dispatch-initial-delay-ms:60000}");
    }
}
