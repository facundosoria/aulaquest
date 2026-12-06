package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.IntegrityEvaluationSettings;
import ar.edu.utn.frc.tup.p4.entities.IntegrityEvaluationJobEntity;
import ar.edu.utn.frc.tup.p4.repositories.IntegrityEvaluationJobRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** ITG-03 (revision PR #187): la espera entre reintentos se duplica y tiene techo. */
class IntegrityEvaluationJobsTest {

    private static final Instant NOW = Instant.parse("2026-11-05T12:00:00Z");

    @ParameterizedTest
    @CsvSource({"0, PT1M", "1, PT2M", "2, PT4M", "6, PT1H", "40, PT1H"})
    @DisplayName("ITG-03: tras cada fallo el proximo intento espera el doble, hasta una hora")
    void theRetryWaitDoublesUpToOneHour(final int previousFailures, final Duration expectedWait) {
        final IntegrityEvaluationJobRepository repository = mock(IntegrityEvaluationJobRepository.class);
        final IntegrityFlagEvaluator evaluator = mock(IntegrityFlagEvaluator.class);
        final TenantJobOrganizations organizations = mock(TenantJobOrganizations.class);
        final PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
        when(manager.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());
        final UUID evaluationId = UUID.randomUUID();
        final IntegrityEvaluationJobEntity job = new IntegrityEvaluationJobEntity();
        job.setEvaluationId(evaluationId);
        job.setAttemptId(UUID.randomUUID());
        job.setAttempts(previousFailures);
        when(organizations.findAll()).thenReturn(List.of(TestOrganizations.PRIMARY));
        when(repository.findDue(any(), any(), anyInt(), any())).thenReturn(List.of(evaluationId));
        when(repository.lockJob(evaluationId, TestOrganizations.PRIMARY)).thenReturn(Optional.of(job));
        when(repository.findActive(evaluationId, TestOrganizations.PRIMARY)).thenReturn(Optional.of(job));
        doThrow(new IllegalStateException("falla")).when(evaluator).evaluate(any(), any());

        new IntegrityEvaluationJobs(repository, evaluator, organizations,
                new IntegrityEvaluationSettings(200, 100, Duration.ofMinutes(1)), Clock.fixed(NOW, ZoneOffset.UTC), manager)
                .runBatch();

        assertThat(job.getAttempts()).isEqualTo(previousFailures + 1);
        assertThat(job.getNextAttemptAt()).isEqualTo(NOW.plus(expectedWait));
        assertThat(job.getCompletedAt()).isNull();
    }
}
