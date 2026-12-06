package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptTemplateBindingService;
import ar.edu.utn.frc.tup.p4.services.PreparedTemplateBinding;
import ar.edu.utn.frc.tup.p4.support.MutableClock;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.application.port.BaseTemplateResolver;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.VerifiedTemplateSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderClientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.observability.ProvisioningTimings;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@SuppressWarnings("PMD.CommentSize")
class AttemptProvisioningJobTest {

    private static final String ATTEMPT_ID = "attempt-1";
    private static final java.util.UUID ORGANIZATION =
            java.util.UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final String REPOSITORY_URL = "https://git.test/org/add-two-numbers-professor-12345678-1";
    private static final String HEAD_SHA = "workspace-head-sha";
    private static final Instant NOW = Instant.parse("2026-10-18T12:00:00Z");

    private final AttemptJpaRepository repository = mock(AttemptJpaRepository.class);
    private final AttemptProvisioningProperties properties = new AttemptProvisioningProperties();
    private final CourseGitConfigPort courseGitConfigPort = mock(CourseGitConfigPort.class);
    private final BaseTemplateResolver baseTemplateResolver = spy(new BaseTemplateResolver());
    private final WorkspaceService workspaceService = mock(WorkspaceService.class);
    private final AttemptTemplateBindingService templateBindings = mock(AttemptTemplateBindingService.class);
    private final AttemptProvisioningMetrics metrics = mock(AttemptProvisioningMetrics.class);
    private final MutableClock clock = new MutableClock(NOW);

    private final AttemptProvisioningJob job = new AttemptProvisioningJob(repository, properties,
            courseGitConfigPort, baseTemplateResolver, new WorkspaceGitProperties(), workspaceService,
            templateBindings, ProvisioningTimings.logOnly(), metrics, clock);

    private final GitCourseConfig courseConfig =
            new GitCourseConfig(GitProviderType.GITHUB, "org", "https://api.github.com");

    private final OrganizationGitRepositoryConfig globalConfig =
            new OrganizationGitRepositoryConfig(GitProviderType.GITHUB, "global-org",
                    java.net.URI.create("https://api.github.com"), 42L);

    private final PracticalChallengeEntity challenge = PracticalChallengeEntity.builder()
            .id("challenge-1")
            .organizationId(ORGANIZATION)
            .courseId("course-1")
            .challengeType(ChallengeTypeEntity.builder().id("java-algorithms-auto-tests-v1")
                    .frontendKind(FrontendKind.ANGULAR).build())
            .repositoryUrl("https://git.test/org/challenge-template")
            .repositorySlug("add-two-numbers-professor")
            .versionCommitSha("template-sha")
            .sanitizedTemplateCommitSha("template-sha")
            .statement("statement")
            .creationDatetime(NOW)
            .version(1)
            .build();

    private final PreparedTemplateBinding prepared = PreparedTemplateBinding.builder()
            .challengeId("challenge-1")
            .courseId("course-1")
            .templateRepository("https://git.test/org/challenge-template")
            .templateCommitSha("template-sha")
            .sanitizedTemplateCommitSha("template-sha")
            .statementHash("a".repeat(64))
            .build();

    private final VerifiedTemplateSnapshot verified =
            new VerifiedTemplateSnapshot("template-sha", HEAD_SHA, "workspace-tree");

    private final WorkspaceRepository workspace =
            new WorkspaceRepository("repo-1", REPOSITORY_URL, "main", HEAD_SHA);

    private AttemptEntity attempt;

    @BeforeEach
    void setUp() {
        org.mockito.Mockito.lenient().when(templateBindings.sourceFor(any(), any()))
                .thenReturn(AttemptTemplateBindingService.AttemptTemplateSource.CURRENT);
        attempt = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .practicalChallenge(challenge)
                .studentId("student-1")
                .studentLegajo("12345678")
                .courseCohortId("cohort-1")
                .creationDatetime(NOW)
                .provisioningStatus(ProvisioningStatus.PROVISIONING)
                .provisioningAttempts(1)
                .build();
        attempt.recordRepositoryName("add-two-numbers-professor-12345678-1", 1);

        when(repository.claimForProvisioning(eq(ATTEMPT_ID), eq(ProvisioningStatus.PROVISIONING), eq(NOW),
                eq(NOW.plus(properties.getLease())), any(), anyInt())).thenReturn(1);
        when(repository.renewClaim(any(), any(), any(), any())).thenReturn(1);
        when(repository.releaseForRetry(any(), any(), any(), any(), any(), any(), any())).thenReturn(1);
        when(repository.markFailed(any(), any(), any(), any(), any(), any(), any())).thenReturn(1);
        when(repository.findByIdWithEvaluationContext(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(courseGitConfigPort.findByCohortId("cohort-1")).thenReturn(Optional.of(courseConfig));
        when(workspaceService.resolveTemplateSource(ORGANIZATION)).thenReturn(globalConfig);
        when(workspaceService.provision(eq(courseConfig), eq(globalConfig), eq("template-sha"), any()))
                .thenReturn(workspace);
        when(workspaceService.verifyTemplateSnapshot(eq(courseConfig), eq(globalConfig), any(), eq(workspace),
                eq("template-sha"))).thenReturn(verified);
        when(templateBindings.prepare(any(), any(), any())).thenReturn(prepared);
    }

    @Test
    void provisionsTheWorkspaceAndBindsItWhenTheRowIsClaimable() {
        job.run(ATTEMPT_ID);

        String token = claimToken();
        verify(workspaceService).resolveTemplateSource(ORGANIZATION);
        verify(workspaceService).provision(eq(courseConfig), eq(globalConfig), eq("template-sha"), any());
        verify(templateBindings).completeProvisioning(ATTEMPT_ID, prepared, verified, workspace, token);
        verify(metrics).ready(anyLong());
    }

    @Test
    void resolvesTheStudentTemplateWithTheChallengeFrontendKind() {
        job.run(ATTEMPT_ID);

        verify(baseTemplateResolver).resolve(eq(challenge.getRepositoryUrl()), eq(challenge.getVersionCommitSha()),
                any(), any(), eq(ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.JAVA), eq(FrontendKind.ANGULAR));
    }

    @Test
    void renewsTheTokenFencedLeaseBeforeEveryStep() {
        job.run(ATTEMPT_ID);

        String token = claimToken();
        verify(repository, times(3)).renewClaim(eq(ATTEMPT_ID), eq(ProvisioningStatus.PROVISIONING), eq(token),
                eq(NOW.plus(properties.getLease())));
        verify(repository).claimForProvisioning(eq(ATTEMPT_ID), eq(ProvisioningStatus.PROVISIONING), eq(NOW),
                eq(NOW.plus(properties.getLease())), eq(token), eq(properties.getMaxAttempts()));
    }

    @Test
    void aRunThatLostItsLeaseStopsWithoutTouchingTheRow() {
        when(repository.renewClaim(any(), any(), any(), any())).thenReturn(0);

        job.run(ATTEMPT_ID);

        verifyNoInteractions(workspaceService);
        verify(templateBindings, never()).completeProvisioning(any(), any(), any(), any(), any());
        verify(repository, never()).markFailed(any(), any(), any(), any(), any(), any(), any());
        verify(repository, never()).releaseForRetry(any(), any(), any(), any(), any(), any(), any());
        verify(metrics, never()).ready(anyLong());
        verify(metrics, never()).failed(any());
    }

    @Test
    void aRunThatLosesTheLeaseAfterProvisioningAbandonsTheWorkspace() {
        // The first renewal (before the provider call) succeeds, the second (before
        // the verification) finds the row taken over: the run must stop without
        // verifying, binding, recording or counting anything.
        when(repository.renewClaim(any(), any(), any(), any())).thenReturn(1, 0);

        job.run(ATTEMPT_ID);

        verify(workspaceService).provision(eq(courseConfig), eq(globalConfig), eq("template-sha"), any());
        verify(workspaceService, never()).verifyTemplateSnapshot(any(), any(), any(), any(), any());
        verify(templateBindings, never()).completeProvisioning(any(), any(), any(), any(), any());
        verify(repository, never()).markFailed(any(), any(), any(), any(), any(), any(), any());
        verify(repository, never()).releaseForRetry(any(), any(), any(), any(), any(), any(), any());
        verify(metrics, never()).ready(anyLong());
        verify(metrics, never()).failed(any());
    }

    @Test
    void doesNothingWhenTheRowIsNotClaimable() {
        when(repository.claimForProvisioning(any(), any(), any(), any(), any(), anyInt())).thenReturn(0);

        job.run(ATTEMPT_ID);

        verifyNoInteractions(workspaceService);
        verify(templateBindings, never()).completeProvisioning(any(), any(), any(), any(), any());
    }

    @Test
    void aTransientFailureSchedulesTheNextAttemptWithCappedBackoffFencedByTheToken() {
        when(workspaceService.provision(eq(courseConfig), eq(globalConfig), eq("template-sha"), any()))
                .thenThrow(new ProviderTransientException("provider is down"));

        job.run(ATTEMPT_ID);

        String token = claimToken();
        verify(repository).releaseForRetry(ATTEMPT_ID, ProvisioningStatus.PROVISIONING, token,
                "SERVICE_UNAVAILABLE", null, NOW.plus(Duration.ofSeconds(2)), NOW);
        verify(repository, never()).markFailed(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void runningOutOfAttemptsMarksTheRowFailedFencedByTheToken() {
        properties.setMaxAttempts(1);
        when(workspaceService.provision(eq(courseConfig), eq(globalConfig), eq("template-sha"), any()))
                .thenThrow(new ProviderTransientException("provider is down"));

        job.run(ATTEMPT_ID);

        String token = claimToken();
        verify(repository).markFailed(ATTEMPT_ID, ProvisioningStatus.PROVISIONING, ProvisioningStatus.FAILED,
                token, "SERVICE_UNAVAILABLE", null, NOW);
        verify(repository, never()).releaseForRetry(any(), any(), any(), any(), any(), any(), any());
        verify(metrics).failed("SERVICE_UNAVAILABLE");
    }

    @Test
    void aPermanentFailureMarksTheRowFailedImmediately() {
        when(workspaceService.provision(eq(courseConfig), eq(globalConfig), eq("template-sha"), any()))
                .thenThrow(new ProviderClientException("refused"));

        job.run(ATTEMPT_ID);

        String token = claimToken();
        verify(repository).markFailed(ATTEMPT_ID, ProvisioningStatus.PROVISIONING, ProvisioningStatus.FAILED,
                token, "BAD_GATEWAY", null, NOW);
        verify(metrics).failed("BAD_GATEWAY");
    }

    @Test
    void aFailureThatLostTheLeaseIsNeitherRecordedNorCounted() {
        when(workspaceService.provision(eq(courseConfig), eq(globalConfig), eq("template-sha"), any()))
                .thenThrow(new ProviderClientException("refused"));
        when(repository.markFailed(any(), any(), any(), any(), any(), any(), any())).thenReturn(0);

        job.run(ATTEMPT_ID);

        verify(metrics, never()).failed(any());
    }

    @Test
    void anAttemptThatDisappearedAfterTheClaimIsLeftAlone() {
        when(repository.findByIdWithEvaluationContext(ATTEMPT_ID)).thenReturn(Optional.empty());

        assertThatCode(() -> job.run(ATTEMPT_ID)).doesNotThrowAnyException();

        verifyNoInteractions(workspaceService);
        verify(repository, never()).markFailed(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void anUnexpectedFailureNeverEscapesTheJob() {
        when(repository.claimForProvisioning(any(), any(), any(), any(), any(), anyInt()))
                .thenThrow(new IllegalStateException("database is gone"));

        assertThatCode(() -> job.run(ATTEMPT_ID)).doesNotThrowAnyException();
    }

    @Test
    void theBackoffGrowsCappedAndHonoursTheProviderHint() {
        properties.setInitialBackoff(Duration.ofSeconds(10));
        properties.setMaxBackoff(Duration.ofSeconds(15));

        assertThat(job.backoff(1, 0)).isEqualTo(Duration.ofSeconds(10));
        assertThat(job.backoff(2, 0)).isEqualTo(Duration.ofSeconds(15));
        assertThat(job.backoff(5, 0)).isEqualTo(Duration.ofSeconds(15));
        assertThat(job.backoff(1, 90)).isEqualTo(Duration.ofSeconds(90));
    }

    @Test
    void theStudentRepositoryNameComesFromTheImmutableReservation() {
        assertThat(AttemptProvisioningJob.attemptRepositoryName(attempt))
                .isEqualTo("add-two-numbers-professor-12345678-1");
    }

    @Test
    void provisionsWithTheGlobalSourceAndTheAttemptOwnershipMarker() {
        job.run(ATTEMPT_ID);

        ArgumentCaptor<ar.edu.utn.frc.tup.p4.workspace.domain.CreateWorkspaceCommand> command =
                ArgumentCaptor.forClass(
                        ar.edu.utn.frc.tup.p4.workspace.domain.CreateWorkspaceCommand.class);
        verify(workspaceService).provision(eq(courseConfig), eq(globalConfig), eq("template-sha"),
                command.capture());
        assertThat(command.getValue().ownershipMarker()).isEqualTo("practical-attempt:attempt-1");
        assertThat(command.getValue().repositoryName()).isEqualTo("add-two-numbers-professor-12345678-1");
    }

    @Test
    void aCohortWithoutGitFailsClosedWithoutAnyFallback() {
        when(courseGitConfigPort.findByCohortId("cohort-1")).thenReturn(Optional.empty());

        job.run(ATTEMPT_ID);

        verifyNoInteractions(workspaceService);
        verify(repository, never()).releaseForRetry(any(), any(), any(), any(), any(), any(), any());
        String token = claimToken();
        verify(repository).markFailed(ATTEMPT_ID, ProvisioningStatus.PROVISIONING, ProvisioningStatus.FAILED,
                token, "PRACTICAL_WORKSPACE_NOT_CONFIGURED", null, NOW);
    }

    @Test
    void aMissingSanitizedCertificateFailsBeforeAnyProviderWrite() {
        runOnAttemptOf(challengeWith("template-sha", null));

        job.run(ATTEMPT_ID);

        verifyNoInteractions(workspaceService);
        verify(templateBindings, never()).prepare(any(), any(), any());
        verify(repository, never()).releaseForRetry(any(), any(), any(), any(), any(), any(), any());
        String token = claimToken();
        verify(repository).markFailed(ATTEMPT_ID, ProvisioningStatus.PROVISIONING, ProvisioningStatus.FAILED,
                token, "PRACTICAL_TEMPLATE_NOT_READY", null, NOW);
        verify(metrics).failed("PRACTICAL_TEMPLATE_NOT_READY");
    }

    @Test
    void aStaleSanitizedCertificateFailsBeforeAnyProviderWrite() {
        runOnAttemptOf(challengeWith("version-sha", "other-sanitized-sha"));

        job.run(ATTEMPT_ID);

        verifyNoInteractions(workspaceService);
        verify(templateBindings, never()).prepare(any(), any(), any());
        verify(repository, never()).releaseForRetry(any(), any(), any(), any(), any(), any(), any());
        String token = claimToken();
        verify(repository).markFailed(ATTEMPT_ID, ProvisioningStatus.PROVISIONING, ProvisioningStatus.FAILED,
                token, "PRACTICAL_TEMPLATE_NOT_READY", null, NOW);
        verify(metrics).failed("PRACTICAL_TEMPLATE_NOT_READY");
    }

    @Test
    void provisionsExactlyTheCertifiedSanitizedCommit() {
        String sanitized = "sanitized-commit-sha";
        runOnAttemptOf(challengeWith(sanitized, sanitized));
        when(workspaceService.provision(eq(courseConfig), eq(globalConfig), eq(sanitized), any()))
                .thenReturn(workspace);
        when(workspaceService.verifyTemplateSnapshot(eq(courseConfig), eq(globalConfig), any(), eq(workspace),
                eq(sanitized))).thenReturn(verified);

        job.run(ATTEMPT_ID);

        verify(workspaceService).provision(eq(courseConfig), eq(globalConfig), eq(sanitized), any());
        verify(workspaceService).verifyTemplateSnapshot(eq(courseConfig), eq(globalConfig), any(), eq(workspace),
                eq(sanitized));
    }

    private void runOnAttemptOf(PracticalChallengeEntity practicalChallenge) {
        attempt = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .practicalChallenge(practicalChallenge)
                .studentId("student-1")
                .studentLegajo("12345678")
                .courseCohortId("cohort-1")
                .creationDatetime(NOW)
                .provisioningStatus(ProvisioningStatus.PROVISIONING)
                .provisioningAttempts(1)
                .build();
        attempt.recordRepositoryName("add-two-numbers-professor-12345678-1", 1);
        when(repository.findByIdWithEvaluationContext(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
    }

    private PracticalChallengeEntity challengeWith(String version, String sanitized) {
        return PracticalChallengeEntity.builder()
                .id("challenge-1")
                .organizationId(ORGANIZATION)
                .courseId("course-1")
                .challengeType(ChallengeTypeEntity.builder().id("java-algorithms-auto-tests-v1").build())
                .repositoryUrl("https://git.test/org/challenge-template")
                .repositorySlug("add-two-numbers-professor")
                .versionCommitSha(version)
                .sanitizedTemplateCommitSha(sanitized)
                .statement("statement")
                .creationDatetime(NOW)
                .version(1)
                .build();
    }

    private String claimToken() {
        ArgumentCaptor<String> token = ArgumentCaptor.forClass(String.class);
        verify(repository).claimForProvisioning(eq(ATTEMPT_ID), eq(ProvisioningStatus.PROVISIONING), eq(NOW),
                eq(NOW.plus(properties.getLease())), token.capture(), eq(properties.getMaxAttempts()));
        return token.getValue();
    }
}
