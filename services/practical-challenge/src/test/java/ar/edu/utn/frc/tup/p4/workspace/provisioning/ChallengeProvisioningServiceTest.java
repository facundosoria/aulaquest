package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefMap;

import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeEditForbiddenException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.RequestTeachingMemberships;
import ar.edu.utn.frc.tup.p4.support.MutableClock;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateSnapshotService;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.TemplateSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeNotFailedException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeProvisioningException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProvisioningRetryRateLimitedException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.TemplateSnapshotNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.ChallengeProvisioningStatusResponse;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ChallengeProvisioningServiceTest {

    private static final String CHALLENGE_ID = "challenge-1";
    private static final String TYPE_ID = "java-algorithms-auto-tests-v1";
    private static final UUID ORGANIZATION = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final String COHORT = "cohort-1";
    private static final Instant NOW = Instant.parse("2026-10-17T12:00:00Z");
    private static final Instant CREATED_AT = NOW.minusSeconds(30);

    private final PracticalChallengeJpaRepository repository = mock(PracticalChallengeJpaRepository.class);
    private final WorkspaceService workspaceService = mock(WorkspaceService.class);
    private final TemplateSnapshotService snapshots = mock(TemplateSnapshotService.class);
    private final ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefReader refReader =
            mock(ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefReader.class);
    private final ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCoordinator versionLedger =
            mock(ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCoordinator.class);
    private final ChallengeProvisioningProperties properties = new ChallengeProvisioningProperties();
    private final ChallengeProvisioningGuard guard = new ChallengeProvisioningGuard(properties);
    private final ProvisioningRetryLimiter retryLimiter = mock(ProvisioningRetryLimiter.class);
    private final ChallengeProvisioningDispatcher dispatcher = mock(ChallengeProvisioningDispatcher.class);
    private final WorkspaceGitProperties gitProperties = new WorkspaceGitProperties();
    private final MutableClock clock = new MutableClock(NOW);

    private final TeachingMembershipPort membershipPort = mock(TeachingMembershipPort.class);
    private final ChallengeAccessPolicy accessPolicy =
            new ChallengeAccessPolicy(new RequestTeachingMemberships(membershipPort));
    private final ChallengeProvisioningService service = new ChallengeProvisioningService(repository,
            workspaceService, snapshots, refReader, versionLedger, guard, retryLimiter, dispatcher, gitProperties,
            clock, accessPolicy);

    @Test
    void aProvisioningStatusReportsNoErrorAndNoBaseline() {
        givenChallenge(ProvisioningStatus.PROVISIONING, NOW, null, null);

        ChallengeProvisioningStatusResponse status = service.status(CHALLENGE_ID, "professor-1", false);

        assertThat(status.challengeId()).isEqualTo(CHALLENGE_ID);
        assertThat(status.status()).isEqualTo(ProvisioningStatus.PROVISIONING);
        assertThat(status.retryable()).isFalse();
        assertThat(status.errorCode()).isNull();
        assertThat(status.baselineMatches()).isNull();
        assertThat(status.updatedAt()).isEqualTo(NOW);
    }

    @Test
    void aFailedStatusReportsItsCodeAndRetryability() {
        givenChallenge(ProvisioningStatus.FAILED, NOW, "PRACTICAL_GIT_PROVIDER_RATE_LIMITED", null);

        ChallengeProvisioningStatusResponse status = service.status(CHALLENGE_ID, "professor-1", false);

        assertThat(status.status()).isEqualTo(ProvisioningStatus.FAILED);
        assertThat(status.retryable()).isTrue();
        assertThat(status.errorCode()).isEqualTo("PRACTICAL_GIT_PROVIDER_RATE_LIMITED");
        assertThat(status.baselineMatches()).isNull();
    }

    @Test
    void aFailedStatusWithAPermanentCodeIsNotRetryable() {
        givenChallenge(ProvisioningStatus.FAILED, NOW, "BAD_GATEWAY", null);

        assertThat(service.status(CHALLENGE_ID, "professor-1", false).retryable()).isFalse();
    }

    @Test
    void aReadyStatusReportsTheStoredBaseline() {
        givenChallenge(ProvisioningStatus.READY, NOW, null, false);

        ChallengeProvisioningStatusResponse status = service.status(CHALLENGE_ID, "professor-1", false);

        assertThat(status.status()).isEqualTo(ProvisioningStatus.READY);
        assertThat(status.baselineMatches()).isFalse();
        assertThat(status.retryable()).isFalse();
    }

    @Test
    void aRowWithoutUpdatedAtFallsBackToItsCreationInstant() {
        givenChallenge(ProvisioningStatus.PROVISIONING, null, null, null);

        assertThat(service.status(CHALLENGE_ID, "professor-1", false).updatedAt()).isEqualTo(CREATED_AT);
    }

    @Test
    void anotherProfessorCannotReadTheStatus() {
        givenChallenge(ProvisioningStatus.PROVISIONING, NOW, null, null);

        assertThatThrownBy(() -> service.status(CHALLENGE_ID, "professor-2", false))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
    }

    @Test
    void thePublishingServiceMayReadAnyStatus() {
        givenChallenge(ProvisioningStatus.PROVISIONING, NOW, null, null);

        assertThat(service.status(CHALLENGE_ID, null, true).status())
                .isEqualTo(ProvisioningStatus.PROVISIONING);
    }

    @Test
    void anUnknownChallengeHasNoStatus() {
        when(repository.findById("missing")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.status("missing", "professor-1", false))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
    }

    @Test
    void retryRequeuesAPermanentConfigurationFailureAfterTheFixIsDeployed() {
        givenChallenge(ProvisioningStatus.FAILED, NOW, "PRACTICAL_WORKSPACE_NOT_CONFIGURED", null);
        assertThat(service.status(CHALLENGE_ID, "professor-1", false).retryable()).isFalse();
        when(repository.requeueFailed(CHALLENGE_ID, ProvisioningStatus.FAILED, ProvisioningStatus.PROVISIONING, NOW))
                .thenReturn(1);

        ChallengeProvisioningStatusResponse status = service.retry(CHALLENGE_ID, "professor-1");

        verify(retryLimiter).acquire(CHALLENGE_ID);
        verify(dispatcher).submitAfterCommit(CHALLENGE_ID);
        assertThat(status.status()).isEqualTo(ProvisioningStatus.PROVISIONING);
        assertThat(status.errorCode()).isNull();
        assertThat(status.updatedAt()).isEqualTo(NOW);
    }

    @Test
    void retryOfANonFailedProvisioningIsRefused() {
        givenChallenge(ProvisioningStatus.PROVISIONING, NOW, null, null);

        assertThatThrownBy(() -> service.retry(CHALLENGE_ID, "professor-1"))
                .isInstanceOf(ChallengeNotFailedException.class);
        verifyNoInteractions(retryLimiter);
        verify(dispatcher, never()).submitAfterCommit(any());
    }

    @Test
    void retryLosingTheRaceWithTheJobIsRefused() {
        givenChallenge(ProvisioningStatus.FAILED, NOW, "BAD_GATEWAY", null);
        when(repository.requeueFailed(any(), any(), any(), any())).thenReturn(0);

        assertThatThrownBy(() -> service.retry(CHALLENGE_ID, "professor-1"))
                .isInstanceOf(ChallengeNotFailedException.class);
        verify(retryLimiter).release(eq(CHALLENGE_ID), any());
        verify(dispatcher, never()).submitAfterCommit(any());
    }

    @Test
    void aRetryThatLosesTheConditionalRequeueConsumesNoRetryBudget() {
        givenChallenge(ProvisioningStatus.FAILED, NOW, "BAD_GATEWAY", null);
        ChallengeProvisioningProperties retryProperties = new ChallengeProvisioningProperties();
        retryProperties.setRetriesPerWindow(1);
        ProvisioningRetryLimiter realLimiter = new ProvisioningRetryLimiter(retryProperties, clock);
        ChallengeProvisioningService serviceWithRetryBudget = new ChallengeProvisioningService(repository,
                workspaceService, snapshots, refReader, versionLedger, guard, realLimiter, dispatcher,
                gitProperties, clock, accessPolicy);
        when(repository.requeueFailed(CHALLENGE_ID, ProvisioningStatus.FAILED, ProvisioningStatus.PROVISIONING, NOW))
                .thenReturn(0, 1);

        assertThatThrownBy(() -> serviceWithRetryBudget.retry(CHALLENGE_ID, "professor-1"))
                .isInstanceOf(ChallengeNotFailedException.class);

        ChallengeProvisioningStatusResponse status = serviceWithRetryBudget.retry(CHALLENGE_ID, "professor-1");

        assertThat(status.status()).isEqualTo(ProvisioningStatus.PROVISIONING);
        verify(dispatcher).submitAfterCommit(CHALLENGE_ID);

        assertThatThrownBy(() -> serviceWithRetryBudget.retry(CHALLENGE_ID, "professor-1"))
                .isInstanceOf(ProvisioningRetryRateLimitedException.class);
    }

    @Test
    void aReadyChallengeReadsItsFilesFromTheRepository() {
        givenChallenge(ProvisioningStatus.READY, NOW, null, true);
        List<WorkspaceFile> files = List.of(new WorkspaceFile("README.md", "# Repo"));
        String mainSha = "a".repeat(40);
        TemplateRefMap refs = new TemplateRefMap(java.util.Map.of("refs/heads/main", mainSha));
        when(refReader.readBranchRefs(CHALLENGE_ID)).thenReturn(refs);
        when(workspaceService.getTemplateFilesAtObservedRefs(CHALLENGE_ID, "professor-1", "main", refs))
                .thenReturn(files);

        TemplateFilesRead read = service.professorTemplateFiles(CHALLENGE_ID, "professor-1", "main");

        assertThat(read.files()).isEqualTo(files);
        assertThat(read.refs()).isEqualTo(refs);
        assertThat(read.fromSnapshot()).isFalse();
        verify(workspaceService, never()).getTemplateFilesAtCommits(any(), any(), any(), any());
        verifyNoInteractions(snapshots);
    }

    @Test
    void aProvisioningChallengeServesTheSnapshotForMain() {
        givenChallenge(ProvisioningStatus.PROVISIONING, NOW, null, null);
        List<WorkspaceFile> files = List.of(new WorkspaceFile("README.md", "# Snapshot"));
        when(snapshots.snapshotForType(eq(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS),
                any(ProgrammingLanguage.class), eq(ORGANIZATION)))
                .thenReturn(new TemplateSnapshot("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "https://git.test/org/base-template", "tree-1", files));

        TemplateFilesRead read = service.professorTemplateFiles(CHALLENGE_ID, "professor-1", null);

        assertThat(read.files()).isEqualTo(files);
        assertThat(read.fromSnapshot()).isTrue();
        assertThat(read.snapshotId()).isEqualTo("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
        verifyNoInteractions(workspaceService);
    }

    @Test
    void aPendingJavaFrontendChallengeServesItsCompositeSnapshot() {
        ChallengeTypeEntity type = ChallengeTypeEntity.builder()
                .id("java-algorithms-auto-tests-angular-v1")
                .frontendKind(FrontendKind.ANGULAR)
                .build();
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id(CHALLENGE_ID)
                .organizationId(ORGANIZATION)
                .challengeType(type).userCreatorId("professor-1")
                .provisioningStatus(ProvisioningStatus.PROVISIONING).build();
        when(repository.findByIdWithCatalog(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        List<WorkspaceFile> files = List.of(new WorkspaceFile("frontend/angular.json", "{}"));
        when(snapshots.snapshotForChallengeType(eq(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS),
                eq(type), eq(ProgrammingLanguage.JAVA), eq(ORGANIZATION)))
                .thenReturn(new TemplateSnapshot("angular-sha", "org/base-template-java-angular",
                        "angular-tree", files));

        TemplateFilesRead read = service.professorTemplateFiles(CHALLENGE_ID, "professor-1", "main");

        assertThat(read.files()).isEqualTo(files);
        assertThat(read.snapshotId()).isEqualTo("angular-sha");
        verify(snapshots).snapshotForChallengeType(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS,
                type, ProgrammingLanguage.JAVA, ORGANIZATION);
    }

    @Test
    void aProvisioningChallengeRefusesAnyOtherRef() {
        givenChallenge(ProvisioningStatus.PROVISIONING, NOW, null, null);

        assertThatThrownBy(() -> service.professorTemplateFiles(CHALLENGE_ID, "professor-1", "tests"))
                .isInstanceOf(ChallengeProvisioningException.class)
                .satisfies(thrown -> assertThat(((ChallengeProvisioningException) thrown).getRetryAfterSeconds())
                        .isEqualTo(3));
    }

    @Test
    void aFailedChallengeRefusesTheFileReadWithoutARetryHint() {
        givenChallenge(ProvisioningStatus.FAILED, NOW, "BAD_GATEWAY", null);

        assertThatThrownBy(() -> service.professorTemplateFiles(CHALLENGE_ID, "professor-1", "main"))
                .isInstanceOf(ChallengeProvisioningException.class)
                .satisfies(thrown -> assertThat(((ChallengeProvisioningException) thrown).getRetryAfterSeconds())
                        .isZero());
    }

    @Test
    void anotherProfessorCannotReadTheProvisioningFiles() {
        givenChallenge(ProvisioningStatus.PROVISIONING, NOW, null, null);

        assertThatThrownBy(() -> service.professorTemplateFiles(CHALLENGE_ID, "professor-2", "main"))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
    }

    @Test
    void aStatementOfANonLegacyTemplateIsDatabaseOnly() {
        givenChallenge(ProvisioningStatus.PROVISIONING, NOW, null, null);
        when(snapshots.snapshotForType(any(ChallengeType.class), any(ProgrammingLanguage.class),
                nullable(UUID.class))).thenReturn(new TemplateSnapshot("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                "https://git.test/org/base-template", "tree-1",
                List.of(new WorkspaceFile("README.md", "# Base"))));

        assertThatCode(() -> service.requireDatabaseOnlyStatementEdit(givenChallenge(ProvisioningStatus.PROVISIONING,
                NOW, null, null))).doesNotThrowAnyException();
    }

    @Test
    void aStatementOfALegacyTemplateNeedsTheRepository() {
        PracticalChallengeEntity legacy = givenChallenge(ProvisioningStatus.PROVISIONING, NOW, null, null);
        when(snapshots.snapshotForType(any(ChallengeType.class), any(ProgrammingLanguage.class),
                nullable(UUID.class))).thenReturn(new TemplateSnapshot("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                "https://git.test/org/base-template", "tree-1",
                List.of(new WorkspaceFile("template/consigna.md", "Read two numbers"))));

        assertThatThrownBy(() -> service.requireDatabaseOnlyStatementEdit(legacy))
                .isInstanceOf(ChallengeProvisioningException.class);
    }

    @Test
    void aStatementEditWithoutASnapshotWaitsForTheRepository() {
        PracticalChallengeEntity pending = givenChallenge(ProvisioningStatus.PROVISIONING, NOW, null, null);
        when(snapshots.snapshotForType(any(ChallengeType.class), any(ProgrammingLanguage.class),
                nullable(UUID.class)))
                .thenThrow(new TemplateSnapshotNotFoundException("no snapshot"));

        assertThatThrownBy(() -> service.requireDatabaseOnlyStatementEdit(pending))
                .isInstanceOf(ChallengeProvisioningException.class);
    }

    @Test
    void aPendingJavaScriptChallengeServesTheJavaScriptSnapshot() {
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id(CHALLENGE_ID)
                .organizationId(ORGANIZATION)
                .userCreatorId("professor-1").provisioningStatus(ProvisioningStatus.PROVISIONING)
                .challengeType(ChallengeTypeEntity.builder().id("javascript-algorithms-auto-tests-v1")
                        .profile(ar.edu.utn.frc.tup.p4.entities.ProfileEntity.builder()
                                .language(ar.edu.utn.frc.tup.p4.entities.LanguageEntity.builder()
                                        .name("JAVASCRIPT").build()).build()).build()).build();
        when(repository.findByIdWithCatalog(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        List<WorkspaceFile> files = List.of(new WorkspaceFile("package.json", "{}"));
        when(snapshots.snapshotForType(eq(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS),
                eq(ProgrammingLanguage.JAVASCRIPT), eq(ORGANIZATION)))
                .thenReturn(new TemplateSnapshot("js-sha", "org/javascript-template", "js-tree", files));

        assertThat(service.professorTemplateFiles(CHALLENGE_ID, "professor-1", null).files()).isEqualTo(files);
        verify(snapshots).snapshotForType(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS,
                ProgrammingLanguage.JAVASCRIPT, ORGANIZATION);
    }

    @Test
    void aCoTeacherOfTheCohortReadsTheTemplateFilesOfAReadyChallenge() {
        givenCohortChallenge(ProvisioningStatus.READY, null);
        when(membershipPort.teachingMembershipOf(COHORT, "co-teacher")).thenReturn(Optional.of(
                new TeachingMembershipPort.TeachingMembership(COHORT, "co-teacher",
                        TeachingMembershipPort.TeachingRole.PROFESSOR)));
        when(refReader.readBranchRefs(CHALLENGE_ID)).thenReturn(TemplateRefMap.empty());
        when(workspaceService.getTemplateFilesAtObservedRefs(eq(CHALLENGE_ID), eq("co-teacher"), any(), any()))
                .thenReturn(List.of(new WorkspaceFile("README.md", "# Add two numbers")));

        TemplateFilesRead read = service.professorTemplateFiles(CHALLENGE_ID, "co-teacher", null);

        assertThat(read.files()).extracting(WorkspaceFile::path).containsExactly("README.md");
    }

    @Test
    void aReadOnlyTeacherReadsTheTemplateFilesButCannotRetryTheProvisioning() {
        givenCohortChallenge(ProvisioningStatus.READY, null);
        when(membershipPort.teachingMembershipOf(COHORT, "reader-1")).thenReturn(Optional.of(
                new TeachingMembershipPort.TeachingMembership(COHORT, "reader-1",
                        TeachingMembershipPort.TeachingRole.PROFESSOR_READ_ONLY)));
        when(refReader.readBranchRefs(CHALLENGE_ID)).thenReturn(TemplateRefMap.empty());
        when(workspaceService.getTemplateFilesAtObservedRefs(eq(CHALLENGE_ID), eq("reader-1"), any(), any()))
                .thenReturn(List.of());

        assertThat(service.professorTemplateFiles(CHALLENGE_ID, "reader-1", null).files()).isEmpty();

        givenCohortChallenge(ProvisioningStatus.FAILED, "BAD_GATEWAY");
        assertThatThrownBy(() -> service.retry(CHALLENGE_ID, "reader-1"))
                .isInstanceOf(PracticalChallengeEditForbiddenException.class);
        verify(repository, never()).requeueFailed(any(), any(), any(), any());
        verify(dispatcher, never()).submitAfterCommit(any());
    }

    @Test
    void aCoTeacherWithEditRightsRetriesAFailedProvisioning() {
        givenCohortChallenge(ProvisioningStatus.FAILED, "BAD_GATEWAY");
        when(membershipPort.teachingMembershipOf(COHORT, "co-teacher")).thenReturn(Optional.of(
                new TeachingMembershipPort.TeachingMembership(COHORT, "co-teacher",
                        TeachingMembershipPort.TeachingRole.PROFESSOR)));
        when(retryLimiter.acquire(CHALLENGE_ID)).thenReturn(NOW);
        when(repository.requeueFailed(CHALLENGE_ID, ProvisioningStatus.FAILED, ProvisioningStatus.PROVISIONING, NOW))
                .thenReturn(1);

        assertThat(service.retry(CHALLENGE_ID, "co-teacher").status()).isEqualTo(ProvisioningStatus.PROVISIONING);
        verify(dispatcher).submitAfterCommit(CHALLENGE_ID);
    }

    @Test
    void aCallerOutsideTheCohortGetsNotFoundForReadyAndProvisioningChallenges() {
        givenCohortChallenge(ProvisioningStatus.READY, null);
        assertThatThrownBy(() -> service.professorTemplateFiles(CHALLENGE_ID, "stranger", null))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
        assertThatThrownBy(() -> service.status(CHALLENGE_ID, "stranger", false))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
        verify(refReader, never()).readBranchRefs(any());

        givenCohortChallenge(ProvisioningStatus.PROVISIONING, null);
        assertThatThrownBy(() -> service.professorTemplateFiles(CHALLENGE_ID, "stranger", null))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
        assertThatThrownBy(() -> service.status(CHALLENGE_ID, "stranger", false))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
        verify(refReader, never()).readBranchRefs(any());
    }

    private PracticalChallengeEntity givenCohortChallenge(ProvisioningStatus status, String errorCode) {
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder()
                .id(CHALLENGE_ID)
                .challengeType(ChallengeTypeEntity.builder().id(TYPE_ID).build())
                .userCreatorId("professor-1")
                .courseId("course-1")
                .courseCohortId(COHORT)
                .provisioningStatus(status)
                .provisioningErrorCode(errorCode)
                .provisioningUpdatedAt(NOW)
                .creationDatetime(CREATED_AT)
                .build();
        when(repository.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        when(repository.findByIdWithCatalog(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        return challenge;
    }

    private PracticalChallengeEntity givenChallenge(ProvisioningStatus status, Instant updatedAt, String errorCode,
            Boolean baselineMatches) {
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder()
                .id(CHALLENGE_ID)
                .organizationId(ORGANIZATION)
                .challengeType(ChallengeTypeEntity.builder().id(TYPE_ID).build())
                .userCreatorId("professor-1")
                .courseId("course-1")
                .provisioningStatus(status)
                .provisioningErrorCode(errorCode)
                .provisioningUpdatedAt(updatedAt)
                .provisioningBaselineMatches(baselineMatches)
                .creationDatetime(CREATED_AT)
                .build();
        when(repository.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        when(repository.findByIdWithCatalog(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        return challenge;
    }
}
