package ar.edu.utn.frc.tup.p4.assessment.session.application;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionLiveness;
import org.springframework.beans.factory.ObjectProvider;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

class SessionMetricsTest {

    /** Per-test registry, including existing sweep compatibility. */
    private final MeterRegistry registry = new SimpleMeterRegistry();

    private SessionMetrics withRegistry() {
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("registry", registry);
        return new SessionMetrics(beans.getBeanProvider(MeterRegistry.class));
    }

    @Test
    void countsEventsCodesAndSweepFailuresWithOnlyGenericTags() {
        SessionMetrics metrics = withRegistry();

        metrics.event("SESSION_ENDED");
        metrics.event("SESSION_ENDED");
        metrics.event("SESSION_STARTED");
        metrics.codeIssued();
        metrics.sweepFailed("closure");

        assertThat(registry.counter(SessionMetrics.EVENTS, "type", "SESSION_ENDED").count()).isEqualTo(2);
        assertThat(registry.counter(SessionMetrics.EVENTS, "type", "SESSION_STARTED").count()).isEqualTo(1);
        assertThat(registry.counter(SessionMetrics.CODES_ISSUED).count()).isEqualTo(1);
        assertThat(registry.counter(SessionMetrics.SWEEP_FAILURES, "job", "closure").count()).isEqualTo(1);
    }

    @Test
    void doesNothingWithoutARegistry() {
        SessionMetrics metrics = new SessionMetrics(new StaticListableBeanFactory().getBeanProvider(
                MeterRegistry.class));

        assertThatCode(() -> {
            metrics.event("SESSION_ENDED");
            metrics.codeIssued();
            metrics.sweepFailed("liveness");
            metrics.livenessChanged(SessionLiveness.ONLINE);
            metrics.eventFailed();
        }).doesNotThrowAnyException();
    }

    @Test
    void aBrokenExporterCannotInterruptNewPostCommitInstrumentation() {
        @SuppressWarnings("unchecked")
        ObjectProvider<MeterRegistry> provider = mock(ObjectProvider.class);
        doThrow(new IllegalStateException("unavailable")).when(provider).ifAvailable(any());
        SessionMetrics metrics = new SessionMetrics(provider);
        assertThatCode(() -> {
            metrics.livenessChanged(SessionLiveness.OFFLINE);
            metrics.eventFailed();
            metrics.event("SESSION_STARTED");
            metrics.codeIssued();
            metrics.sweepFailed("deadline-dispatch");
        }).doesNotThrowAnyException();
    }
}
