package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEventSink;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class SessionEventsTest {

    /** Per-test registry for durable transitions and sink outcomes. */
    private final MeterRegistry registry = new SimpleMeterRegistry();

    /** Best-effort SERVER sink boundary. */
    private final SessionEventSink sink = mock(SessionEventSink.class);

    /** Post-commit evidence helper under test. */
    private final SessionEvents events = new SessionEvents(sink, metrics());

    private SessionMetrics metrics() {
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("registry", registry);
        return new SessionMetrics(beans.getBeanProvider(MeterRegistry.class));
    }

    @Test
    void anEventAppendedRightAwayIsRecordedAndCounted() {
        UUID sessionId = UUID.randomUUID();

        events.append(sessionId, "SESSION_STARTED", Map.of());

        verify(sink).append(sessionId, "SESSION_STARTED", Map.of());
        assertThat(registry.counter(SessionMetrics.EVENTS, "type", "SESSION_STARTED").count()).isEqualTo(1);
    }

    @Test
    void aFailedAppendIsNotThrownAndNotCounted() {
        doThrow(new IllegalStateException("down")).when(sink).append(any(), any(), any());

        assertThatCode(() -> events.append(UUID.randomUUID(), "SESSION_STARTED", Map.of()))
                .doesNotThrowAnyException();
        assertThat(registry.counter(SessionMetrics.EVENTS, "type", "SESSION_STARTED").count()).isZero();
        assertThat(registry.get("assessment.session.event.failures").counter().count()).isEqualTo(1);
    }

    @Test
    void onlyCommittedLivenessTransitionsCountEvenWhenTheServerSinkFails() {
        doThrow(new IllegalStateException("down")).when(sink).append(any(), any(), any());
        TransactionSynchronizationManager.initSynchronization();
        try {
            events.appendAfterCommit(UUID.randomUUID(), "SESSION_STATE_CHANGED", Map.of("to", "ONLINE"));
            assertThat(registry.counter("assessment.session.liveness.changes", "state", "ONLINE").count()).isZero();
            TransactionSynchronizationUtils.triggerAfterCommit();
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
        assertThat(registry.counter("assessment.session.liveness.changes", "state", "ONLINE").count()).isEqualTo(1);
        assertThat(registry.get("assessment.session.event.failures").counter().count()).isEqualTo(1);
    }

    @Test
    void offlineCountsAfterCommitButUnknownValuesAndRollbacksNeverProduceNewLabels() {
        TransactionSynchronizationManager.initSynchronization();
        try {
            events.appendAfterCommit(UUID.randomUUID(), "SESSION_STATE_CHANGED", Map.of("to", "OFFLINE"));
            events.appendAfterCommit(UUID.randomUUID(), "SESSION_STATE_CHANGED", Map.of("to", "private-student"));
            events.appendAfterCommit(UUID.randomUUID(), "SESSION_STARTED", Map.of());
            TransactionSynchronizationUtils.triggerAfterCommit();
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
        assertThat(registry.counter("assessment.session.liveness.changes", "state", "OFFLINE").count()).isEqualTo(1);
        TransactionSynchronizationManager.initSynchronization();
        try {
            events.appendAfterCommit(UUID.randomUUID(), "SESSION_STATE_CHANGED", Map.of("to", "ONLINE"));
            TransactionSynchronizationUtils.triggerAfterCompletion(
                    org.springframework.transaction.support.TransactionSynchronization.STATUS_ROLLED_BACK);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
        assertThat(registry.counter("assessment.session.liveness.changes", "state", "ONLINE").count()).isZero();
        assertThat(registry.find("assessment.session.liveness.changes").counters()).hasSize(2);
    }
}
