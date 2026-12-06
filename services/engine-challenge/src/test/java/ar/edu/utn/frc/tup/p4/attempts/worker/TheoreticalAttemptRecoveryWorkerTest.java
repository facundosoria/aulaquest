package ar.edu.utn.frc.tup.p4.attempts.worker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.attempts.service.AttemptGradeRectification;
import ar.edu.utn.frc.tup.p4.attempts.service.TheoreticalAttemptRecovery;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptGradeRevisionRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.lang.reflect.Method;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Pruebas unitarias para TheoreticalAttemptRecoveryWorker verificando la delegación programada y configuración condicional.
 */
class TheoreticalAttemptRecoveryWorkerTest {

    private static final Instant NOW = Instant.parse("2026-10-23T12:00:00Z");

    private TheoreticalAttemptRecovery recovery;
    private AttemptGradeRevisionRepository revisions;
    private SimpleMeterRegistry meters;
    private TheoreticalAttemptRecoveryWorker worker;

    @BeforeEach
    void setUp() {
        recovery = mock(TheoreticalAttemptRecovery.class);
        revisions = mock(AttemptGradeRevisionRepository.class);
        meters = new SimpleMeterRegistry();
        worker = new TheoreticalAttemptRecoveryWorker(recovery, revisions, Clock.fixed(NOW, ZoneOffset.UTC), meters);
    }

    @Test
    @DisplayName("G09-HU18 Task #7043: reconcile delegates directly to TheoreticalAttemptRecovery")
    void reconcileDelegatesToRecovery() {
        worker.reconcile();
        verify(recovery).reconcile();
    }

    @Test
    @DisplayName("Each run refreshes the pending revision count and the age of the oldest one")
    void reconcileRefreshesThePendingRevisionGauges() {
        when(revisions.countByApplicationStatus(AttemptGradeRectification.PENDING)).thenReturn(3L);
        when(revisions.findFirstByApplicationStatusOrderByReceivedAtAsc(AttemptGradeRectification.PENDING))
                .thenReturn(Optional.of(AttemptGradeRevisionEntity.builder().receivedAt(NOW.minusSeconds(90)).build()));

        worker.reconcile();

        assertThat(meters.get(TheoreticalAttemptRecoveryWorker.PENDING_METRIC).gauge().value()).isEqualTo(3.0);
        assertThat(meters.get(TheoreticalAttemptRecoveryWorker.PENDING_AGE_METRIC).gauge().value()).isEqualTo(90.0);
    }

    @Test
    @DisplayName("G09-HU18 Task #7043: reconcile method declares @Scheduled configuration")
    void reconcileDeclaresScheduledAnnotation() throws NoSuchMethodException {
        Method method = TheoreticalAttemptRecoveryWorker.class.getMethod("reconcile");
        Scheduled scheduled = method.getAnnotation(Scheduled.class);

        assertThat(scheduled).isNotNull();
        assertThat(scheduled.fixedDelayString()).isEqualTo("${app.theoretical-challenge.reconciliation.interval-ms:60000}");
        assertThat(scheduled.initialDelayString()).isEqualTo("${app.theoretical-challenge.reconciliation.initial-delay-ms:60000}");
        assertThat(scheduled.scheduler()).isEqualTo("attemptRecoveryTaskScheduler");
    }

    @Test
    @DisplayName("G09-HU18 Task #7043: Class declares @Component and @ConditionalOnProperty")
    void classDeclaresComponentAndConditionalOnProperty() {
        Component component = TheoreticalAttemptRecoveryWorker.class.getAnnotation(Component.class);
        assertThat(component).isNotNull();

        ConditionalOnProperty conditional = TheoreticalAttemptRecoveryWorker.class.getAnnotation(ConditionalOnProperty.class);
        assertThat(conditional).isNotNull();
        assertThat(conditional.prefix()).isEqualTo("app.theoretical-challenge.reconciliation");
        assertThat(conditional.name()).containsExactly("enabled");
        assertThat(conditional.havingValue()).isEqualTo("true");
    }

    @Test
    @DisplayName("G09-HU18 Task #7043: Propagates exception when recovery fails")
    void propagatesExceptionWhenRecoveryFails() {
        doThrow(new RuntimeException("Transient sweep error")).when(recovery).reconcile();

        assertThatThrownBy(() -> worker.reconcile())
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("Transient sweep error");
    }
}
