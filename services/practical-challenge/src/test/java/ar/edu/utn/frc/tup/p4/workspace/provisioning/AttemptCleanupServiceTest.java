package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTemplateBindingJpaRepository;
import ar.edu.utn.frc.tup.p4.support.MutableClock;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.StudentRepositoryCleanupResult;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AttemptCleanupServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-02T12:00:00Z");
    private static final String ATTEMPT = "attempt-1";

    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);
    private final AttemptTemplateBindingJpaRepository bindings = mock(AttemptTemplateBindingJpaRepository.class);
    private final CourseGitConfigPort configs = mock(CourseGitConfigPort.class);
    private final GitProviderFactory providers = mock(GitProviderFactory.class);
    private final GitProviderPort provider = mock(GitProviderPort.class);
    private final AttemptProvisioningProperties properties = new AttemptProvisioningProperties();
    private final MutableClock clock = new MutableClock(NOW);
    private final AttemptCleanupService service = new AttemptCleanupService(attempts, bindings, configs, providers,
            properties, clock);

    private final GitCourseConfig config = new GitCourseConfig(GitProviderType.GITHUB, "org",
            "https://api.github.com");

    private AttemptEntity attempt;

    @BeforeEach
    void setUp() {
        attempt = AttemptEntity.builder().id(ATTEMPT).studentId("student-1").courseCohortId("cohort-1")
                .organizationId(UUID.randomUUID())
                .practicalChallenge(PracticalChallengeEntity.builder().id("challenge").organizationId(UUID.randomUUID())
                        .build())
                .cleanupState(AttemptEntity.CLEANUP_PENDING).creationDatetime(NOW.minusSeconds(60)).build();
        attempt.recordRepositoryName("challenge-12345678-1", 1);
        when(attempts.claimCleanup(eq(ATTEMPT), eq(AttemptEntity.CLEANUP_PENDING), eq(NOW), any(), any()))
                .thenReturn(1);
        when(attempts.findByIdWithChallenge(ATTEMPT)).thenReturn(Optional.of(attempt));
        when(bindings.findById(ATTEMPT)).thenReturn(Optional.empty());
        when(configs.findByCohortId("cohort-1")).thenReturn(Optional.of(config));
        when(providers.getProvider(GitProviderType.GITHUB)).thenReturn(provider);
    }

    @Test
    void confirmsAnAbsentOrDeletedRepository() {
        when(provider.deleteOwnedStudentRepository(eq(config), eq("challenge-12345678-1"),
                eq("practical-attempt:" + ATTEMPT), any(), any()))
                .thenReturn(StudentRepositoryCleanupResult.deleted("org/challenge-12345678-1"));

        assertThat(service.cleanup(ATTEMPT)).isEqualTo(AttemptCleanupService.Outcome.CONFIRMED);
        verify(attempts).confirmCleanup(eq(ATTEMPT), any(), eq(AttemptEntity.CLEANUP_CONFIRMED));
    }

    @Test
    void passesThePersistedGeneratedHeadWhenThereIsNoBinding() {
        attempt.recordGeneratedRepository("provider-1", "generated-head", NOW);
        when(provider.deleteOwnedStudentRepository(eq(config), eq("challenge-12345678-1"),
                eq("practical-attempt:" + ATTEMPT), eq("provider-1"), eq("generated-head")))
                .thenReturn(StudentRepositoryCleanupResult.deleted("org/challenge-12345678-1"));

        assertThat(service.cleanup(ATTEMPT)).isEqualTo(AttemptCleanupService.Outcome.CONFIRMED);
        verify(attempts).confirmCleanup(eq(ATTEMPT), any(), eq(AttemptEntity.CLEANUP_CONFIRMED));
    }

    @Test
    void preservesARepositoryWithStudentWorkAndNeverDeletesIt() {
        when(provider.deleteOwnedStudentRepository(eq(config), anyString(), anyString(), any(), any()))
                .thenReturn(StudentRepositoryCleanupResult.preserved(
                        StudentRepositoryCleanupResult.HAS_STUDENT_WORK, "org/challenge-12345678-1"));

        assertThat(service.cleanup(ATTEMPT)).isEqualTo(AttemptCleanupService.Outcome.PRESERVED);
        verify(attempts).preserveCleanup(eq(ATTEMPT), any(), eq(AttemptEntity.CLEANUP_PRESERVED),
                eq(StudentRepositoryCleanupResult.HAS_STUDENT_WORK));
        verify(attempts, never()).confirmCleanup(any(), any(), any());
    }

    @Test
    void reschedulesAProviderFailureWithThePendingReason() {
        when(provider.deleteOwnedStudentRepository(any(), anyString(), anyString(), any(), any()))
                .thenThrow(new IllegalStateException("provider down"));

        assertThat(service.cleanup(ATTEMPT)).isEqualTo(AttemptCleanupService.Outcome.RETRY);
        verify(attempts).rescheduleCleanup(eq(ATTEMPT), any(), eq(AttemptEntity.CLEANUP_PENDING),
                eq(NOW.plus(properties.getCleanupInitialBackoff())), eq("CLEANUP_RETRY_PENDING"));
    }

    @Test
    void doesNothingWhenAnotherRunOwnsTheCleanup() {
        when(attempts.claimCleanup(any(), any(), any(), any(), any())).thenReturn(0);

        assertThat(service.cleanup(ATTEMPT)).isEqualTo(AttemptCleanupService.Outcome.NOT_ATTEMPTED);
        verify(provider, never()).deleteOwnedStudentRepository(any(), any(), any(), any(), any());
    }

    @Test
    void backsOffExponentiallyUpToTheCap() {
        assertThat(service.backoff(1)).isEqualTo(Duration.ofSeconds(15));
        assertThat(service.backoff(2)).isEqualTo(Duration.ofSeconds(30));
        assertThat(service.backoff(20)).isEqualTo(Duration.ofMinutes(10));
    }
}
