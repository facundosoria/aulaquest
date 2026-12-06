package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitBranchRef;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.dtos.ChallengeCopyRequest;
import ar.edu.utn.frc.tup.p4.dtos.ChallengeCopyResponse;
import ar.edu.utn.frc.tup.p4.enginestub.EngineStubDataResolver;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeCopyEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ReferenceSolutionEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeCopyStatus;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.exceptions.ChallengeCopyException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.publication.infrastructure.PublicationEntity;
import ar.edu.utn.frc.tup.p4.publication.infrastructure.PublicationRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeCopyJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ReferenceSolutionJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitResult;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.net.URI;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PracticalChallengeCopyServiceTest {

    private static final String SOURCE = "10000000-0000-4000-8000-000000000101";
    private static final String DESTINATION = "10000000-0000-4000-8000-000000000202";
    private static final String PROFESSOR = "10000000-0000-4000-8000-000000000303";
    private static final String SOURCE_REPO = "https://git.test/org/source-template";
    private static final String DESTINATION_REPO = "https://git.test/org/destination-template";
    private static final String SOURCE_REVISION = "a".repeat(40);
    private static final String SOURCE_VERSION = "3";
    private static final String TESTS_REVISION = "b".repeat(40);
    private static final String COPIED_MAIN = "c".repeat(40);
    private static final String COPIED_TESTS = "d".repeat(40);
    private static final java.util.UUID ORGANIZATION =
            java.util.UUID.fromString("10000000-0000-4000-8000-000000000404");

    private final PracticalChallengeJpaRepository challenges = mock(PracticalChallengeJpaRepository.class);
    private final PracticalChallengeCopyJpaRepository copies = mock(PracticalChallengeCopyJpaRepository.class);
    private final ReferenceSolutionJpaRepository references = mock(ReferenceSolutionJpaRepository.class);
    private final OrganizationAccess organizationAccess = mock(OrganizationAccess.class);
    private final PublicationRepository publications = mock(PublicationRepository.class);
    private final OrganizationGitRepositoryConfigPort organizationConfigs =
            mock(OrganizationGitRepositoryConfigPort.class);
    private final GitProviderFactory providers = mock(GitProviderFactory.class);
    private final RepositoryNamingService naming = mock(RepositoryNamingService.class);
    private final EngineStubDataResolver engineData = mock(EngineStubDataResolver.class);
    private final GitProviderPort provider = mock(GitProviderPort.class);
    private final TransactionTemplate transactions = mock(TransactionTemplate.class);
    private final AtomicReference<PracticalChallengeCopyEntity> stored = new AtomicReference<>();
    private final Map<String, ReferenceSolutionEntity> referenceByChallenge = new HashMap<>();
    private PracticalChallengeCopyService service;
    private PracticalChallengeEntity source;
    private OrganizationGitRepositoryConfig config;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        config = new OrganizationGitRepositoryConfig(GitProviderType.GITHUB, "org",
                URI.create("https://api.github.com"), 1L);
        source = PracticalChallengeEntity.builder()
                .id(SOURCE)
                .organizationId(ORGANIZATION)
                .challengeId(SOURCE)
                .statement("# Add two numbers")
                .repositoryUrl(SOURCE_REPO)
                .versionCommitSha(SOURCE_REVISION)
                .testsVersionCommitSha(TESTS_REVISION)
                .courseId("course-1")
                .courseCohortId("cohort-1")
                .provisioningStatus(ProvisioningStatus.READY)
                .build();
        when(organizationAccess.currentServiceOrganization()).thenReturn(ORGANIZATION);
        when(publications.findByChallengeIdOrderByRevisionNumberAsc(SOURCE))
                .thenReturn(List.of(publication(2, "9".repeat(40)), publication(3, SOURCE_REVISION)));
        when(challenges.findByIdWithCatalog(SOURCE)).thenReturn(Optional.of(source));
        when(challenges.findByIdForUpdate(DESTINATION)).thenReturn(Optional.empty());
        when(challenges.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(copies.findForUpdate(DESTINATION)).thenAnswer(invocation -> Optional.ofNullable(stored.get()));
        when(copies.findById(DESTINATION)).thenAnswer(invocation -> Optional.ofNullable(stored.get()));
        when(copies.saveAndFlush(any())).thenAnswer(invocation -> {
            PracticalChallengeCopyEntity entity = invocation.getArgument(0);
            stored.set(entity);
            return entity;
        });
        when(copies.save(any())).thenAnswer(invocation -> {
            PracticalChallengeCopyEntity entity = invocation.getArgument(0);
            stored.set(entity);
            return entity;
        });
        when(references.findFirstByChallengeIdOrderByRevisionNumberDesc(anyString()))
                .thenAnswer(invocation -> Optional.ofNullable(referenceByChallenge.get(invocation.getArgument(0))));
        when(references.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(organizationConfigs.resolve(ORGANIZATION)).thenReturn(config);
        when(providers.getProvider(GitProviderType.GITHUB)).thenReturn(provider);
        when(naming.reserveTemplateName(eq(DESTINATION), anyString(), eq("platform")))
                .thenReturn("destination-template");
        when(provider.createTemplateRepository(eq(config), any())).thenReturn(
                new WorkspaceRepository("repo-1", DESTINATION_REPO, "main", "generated-head"));
        when(provider.getRepositoryFiles(any(), eq(SOURCE_REPO), eq(SOURCE_REVISION)))
                .thenReturn(List.of(new WorkspaceFile("README.md", "# Add two numbers"),
                        new WorkspaceFile("src/main/java/Main.java", "class Main {}")));
        when(provider.getRepositoryFiles(any(), eq(SOURCE_REPO), eq(TESTS_REVISION)))
                .thenReturn(List.of(new WorkspaceFile("tests/hidden/MainTest.java", "class MainTest {}")));
        when(provider.getRepositoryFiles(any(), eq(DESTINATION_REPO), eq("main"))).thenReturn(List.of());
        when(provider.getRepositoryFiles(any(), eq(DESTINATION_REPO), eq("tests"))).thenReturn(List.of());
        when(provider.commitBranch(any(), eq(DESTINATION_REPO), any())).thenAnswer(invocation -> {
            CommitCommand command = invocation.getArgument(2);
            return new CommitResult("main".equals(command.branch()) ? COPIED_MAIN : COPIED_TESTS,
                    command.branch(), Instant.now());
        });
        when(transactions.execute(any())).thenAnswer(invocation ->
                ((org.springframework.transaction.support.TransactionCallback<?>) invocation.getArgument(0))
                        .doInTransaction(mock(TransactionStatus.class)));
        doAnswer(invocation -> {
            ((Consumer<TransactionStatus>) invocation.getArgument(0)).accept(mock(TransactionStatus.class));
            return null;
        }).when(transactions).executeWithoutResult(any());
        service = new PracticalChallengeCopyService(challenges, copies, references, publications, organizationConfigs, providers,
                naming, engineData, organizationAccess, transactions);
    }

    @Test
    void copiesTemplateTestsAndReferenceWithoutTouchingTheSource() {
        referenceByChallenge.put(SOURCE, ReferenceSolutionEntity.builder()
                .id(java.util.UUID.randomUUID()).challengeId(SOURCE).revisionNumber(1)
                .content("class Main { /* answer */ }").contentHash("hash")
                .templateCommitSha(SOURCE_REVISION).statementHash("statement-hash")
                .createdBy(PROFESSOR).createdAt(Instant.now()).build());

        PracticalChallengeCopyService.CopyResult result = service.copy(request(PROFESSOR));

        assertThat(result.created()).isTrue();
        assertThat(result.response()).isEqualTo(new ChallengeCopyResponse(DESTINATION, DESTINATION_REPO,
                SOURCE_REPO, SOURCE_REVISION));
        assertThat(stored.get().getStatus()).isEqualTo(ChallengeCopyStatus.COMPLETED);
        assertThat(stored.get().getRepositoryUrl()).isEqualTo(DESTINATION_REPO);

        ArgumentCaptor<PracticalChallengeEntity> saved = ArgumentCaptor.forClass(PracticalChallengeEntity.class);
        verify(challenges).save(saved.capture());
        PracticalChallengeEntity destination = saved.getValue();
        assertThat(destination.getId()).isEqualTo(DESTINATION);
        assertThat(destination.getProvisioningStatus()).isEqualTo(ProvisioningStatus.READY);
        assertThat(destination.getRepositoryUrl()).isEqualTo(DESTINATION_REPO);
        assertThat(destination.getVersionCommitSha()).isEqualTo(COPIED_MAIN);
        assertThat(destination.getTestsVersionCommitSha()).isEqualTo(COPIED_TESTS);
        assertThat(destination.getUserCreatorId()).isEqualTo(PROFESSOR);
        assertThat(destination.isPoolBase()).isTrue();

        ArgumentCaptor<ReferenceSolutionEntity> reference = ArgumentCaptor.forClass(ReferenceSolutionEntity.class);
        verify(references).saveAndFlush(reference.capture());
        assertThat(reference.getValue().getChallengeId()).isEqualTo(DESTINATION);
        assertThat(reference.getValue().getTemplateCommitSha()).isEqualTo(COPIED_MAIN);
        assertThat(reference.getValue().getCreatedBy()).isEqualTo(PROFESSOR);

        verify(provider, never()).commitBranch(any(), eq(SOURCE_REPO), any());
    }

    @Test
    void replaysTheSameDestinationWithTheSameBodyAndConflictsWithAnotherBody() {
        service.copy(request(PROFESSOR));

        PracticalChallengeCopyService.CopyResult replay = service.copy(request(PROFESSOR));

        assertThat(replay.created()).isFalse();
        assertThat(replay.response().repoUrl()).isEqualTo(DESTINATION_REPO);
        verify(provider).createTemplateRepository(any(OrganizationGitRepositoryConfig.class), any());

        assertThatThrownBy(() -> service.copy(request("another-professor")))
                .isInstanceOfSatisfying(ChallengeCopyException.class, refusal -> {
                    assertThat(refusal.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(refusal.getCode()).isEqualTo(PracticalErrorCode.PRACTICAL_CHALLENGE_COPY_CONFLICT);
                });
    }

    @Test
    void aRepositoryFailureLeavesNoDestinationAndRecordsAFailedOperation() {
        when(provider.createTemplateRepository(any(OrganizationGitRepositoryConfig.class), any()))
                .thenThrow(new ProviderTransientException("provider timeout"));

        assertThatThrownBy(() -> service.copy(request(PROFESSOR)))
                .isInstanceOfSatisfying(ChallengeCopyException.class, refusal -> {
                    assertThat(refusal.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(refusal.getCode())
                            .isEqualTo(PracticalErrorCode.PRACTICAL_CHALLENGE_COPY_PROVIDER_UNAVAILABLE);
                });

        assertThat(stored.get().getStatus()).isEqualTo(ChallengeCopyStatus.FAILED);
        verify(challenges, never()).save(any());
    }

    @Test
    void aFailureAfterTheRepositoryExistsIsMarkedForCleanupAndNeverPublishesTheDestination() {
        when(provider.getRepositoryFiles(any(), eq(SOURCE_REPO), eq(SOURCE_REVISION))).thenReturn(List.of());

        assertThatThrownBy(() -> service.copy(request(PROFESSOR)))
                .isInstanceOfSatisfying(ChallengeCopyException.class, refusal ->
                        assertThat(refusal.getCode())
                                .isEqualTo(PracticalErrorCode.PRACTICAL_CHALLENGE_COPY_SOURCE_NOT_READY));

        assertThat(stored.get().getStatus()).isEqualTo(ChallengeCopyStatus.CLEANUP_PENDING);
        assertThat(stored.get().getRepositoryUrl()).isEqualTo(DESTINATION_REPO);
        verify(challenges, never()).save(any());
    }

    @Test
    void theSourceRevisionMustStillBeTheCurrentVersion() {
        assertThatThrownBy(() -> service.copy(new ChallengeCopyRequest(SOURCE, DESTINATION, "e".repeat(40),
                PROFESSOR)))
                .isInstanceOfSatisfying(ChallengeCopyException.class, refusal -> {
                    assertThat(refusal.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(refusal.getCode())
                            .isEqualTo(PracticalErrorCode.PRACTICAL_CHALLENGE_COPY_REVISION_CONFLICT);
                });

        verify(provider, never()).createTemplateRepository(any(OrganizationGitRepositoryConfig.class), any());
    }

    @Test
    void aSourceThatIsNotReadyIsRefusedBeforeAnyProviderCall() {
        PracticalChallengeEntity notReady = PracticalChallengeEntity.builder()
                .id(SOURCE).organizationId(ORGANIZATION).repositoryUrl(SOURCE_REPO)
                .provisioningStatus(ProvisioningStatus.PROVISIONING).build();
        when(challenges.findByIdWithCatalog(SOURCE)).thenReturn(Optional.of(notReady));

        assertThatThrownBy(() -> service.copy(request(PROFESSOR)))
                .isInstanceOfSatisfying(ChallengeCopyException.class, refusal -> {
                    assertThat(refusal.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(refusal.getCode())
                            .isEqualTo(PracticalErrorCode.PRACTICAL_CHALLENGE_COPY_SOURCE_NOT_READY);
                });

        verify(provider, never()).createTemplateRepository(any(OrganizationGitRepositoryConfig.class), any());
    }

    @Test
    void aVersionTokenThatIsStaleOrUnknownIsRefusedWith409() {
        for (String token : List.of("2", "9")) {
            assertThatThrownBy(() -> service.copy(new ChallengeCopyRequest(SOURCE, DESTINATION, token, PROFESSOR)))
                    .isInstanceOfSatisfying(ChallengeCopyException.class, refusal -> {
                        assertThat(refusal.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                        assertThat(refusal.getCode())
                                .isEqualTo(PracticalErrorCode.PRACTICAL_CHALLENGE_COPY_REVISION_CONFLICT);
                    });
        }
        verify(provider, never()).createTemplateRepository(any(OrganizationGitRepositoryConfig.class), any());
    }

    /** Replaces the source the service reads with the same one at another version. */
    private void withVersion(int version) {
        PracticalChallengeEntity versioned = PracticalChallengeEntity.builder()
                .id(SOURCE).organizationId(ORGANIZATION).challengeId(SOURCE).statement(source.getStatement())
                .repositoryUrl(SOURCE_REPO).versionCommitSha(SOURCE_REVISION).testsVersionCommitSha(TESTS_REVISION)
                .courseId("course-1").courseCohortId("cohort-1").provisioningStatus(ProvisioningStatus.READY)
                .version(version).build();
        when(challenges.findByIdWithCatalog(SOURCE)).thenReturn(Optional.of(versioned));
    }

    /** Another request takes over the row, as a retry does once the lease expired, while this attempt runs. */
    private void takeOverTheRow() {
        stored.get().restart(SOURCE, SOURCE_REVISION, SOURCE_REPO, SOURCE_REVISION, PROFESSOR, "other-hash",
                Instant.now());
    }

    @Test
    void anAttemptWhoseLeaseWasTakenOverCannotMarkTheRetryAsFailed() {
        when(provider.createTemplateRepository(eq(config), any())).thenAnswer(invocation -> {
            takeOverTheRow();
            throw new ProviderTransientException("provider down", new RuntimeException("down"));
        });

        assertThatThrownBy(() -> service.copy(request(PROFESSOR))).isInstanceOf(ChallengeCopyException.class);

        // The retry owns the row: the original attempt failing does not turn it into FAILED.
        assertThat(stored.get().getStatus()).isEqualTo(ChallengeCopyStatus.IN_PROGRESS);
        assertThat(stored.get().getFailureCode()).isNull();
    }

    @Test
    void anAttemptWhoseLeaseWasTakenOverCannotCompleteTheOperation() {
        when(provider.commitBranch(any(), eq(DESTINATION_REPO), any())).thenAnswer(invocation -> {
            takeOverTheRow();
            CommitCommand command = invocation.getArgument(2);
            return new CommitResult("main".equals(command.branch()) ? COPIED_MAIN : COPIED_TESTS,
                    command.branch(), Instant.now());
        });

        assertThatThrownBy(() -> service.copy(request(PROFESSOR))).isInstanceOfSatisfying(
                ChallengeCopyException.class, refusal -> assertThat(refusal.getStatus()).isEqualTo(HttpStatus.CONFLICT));

        assertThat(stored.get().getStatus()).isEqualTo(ChallengeCopyStatus.IN_PROGRESS);
        verify(challenges, never()).save(any());
    }

    @Test
    void anAttemptThatLostItsLeaseDoesNotPruneTheRepositoryTheRetryUses() {
        when(provider.commitBranch(any(), eq(DESTINATION_REPO), any())).thenAnswer(invocation -> {
            takeOverTheRow();
            CommitCommand command = invocation.getArgument(2);
            return new CommitResult("main".equals(command.branch()) ? COPIED_MAIN : COPIED_TESTS,
                    command.branch(), Instant.now());
        });

        assertThatThrownBy(() -> service.copy(request(PROFESSOR))).isInstanceOf(ChallengeCopyException.class);

        verify(provider, never()).listBranchRefs(any(), any());
        verify(provider, never()).updateRefCas(any(), any(), any(), any(), any());
    }

    @Test
    void theCopiedRepositoryKeepsOnlyMainAndTests() {
        when(provider.listBranchRefs(any(), eq(DESTINATION_REPO))).thenReturn(List.of(
                new GitBranchRef("refs/heads/main", COPIED_MAIN),
                new GitBranchRef("refs/heads/tests", COPIED_TESTS),
                new GitBranchRef("refs/heads/test", "b".repeat(40)),
                new GitBranchRef("refs/heads/draft/idea", "c".repeat(40))));

        service.copy(request(PROFESSOR));

        verify(provider).updateRefCas(any(), eq(DESTINATION_REPO), eq("test"), eq("b".repeat(40)), eq(null));
        verify(provider).updateRefCas(any(), eq(DESTINATION_REPO), eq("draft/idea"), eq("c".repeat(40)),
                eq(null));
        verify(provider, never()).updateRefCas(any(), any(), eq("main"), any(), any());
        verify(provider, never()).updateRefCas(any(), any(), eq("tests"), any(), any());
    }

    @Test
    void aChallengeWithoutPublicationsIsCopiedByItsOwnCurrentVersion() {
        // Created before publications existed: its version token is the one it carries now.
        when(publications.findByChallengeIdOrderByRevisionNumberAsc(SOURCE)).thenReturn(List.of());
        withVersion(1);

        service.copy(new ChallengeCopyRequest(SOURCE, DESTINATION, "1", PROFESSOR));

        assertThat(stored.get().getStatus()).isNotEqualTo(ChallengeCopyStatus.FAILED);
    }

    @Test
    void aChallengeWithoutPublicationsRefusesAVersionItNoLongerHas() {
        when(publications.findByChallengeIdOrderByRevisionNumberAsc(SOURCE)).thenReturn(List.of());
        withVersion(2);

        assertThatThrownBy(() -> service.copy(new ChallengeCopyRequest(SOURCE, DESTINATION, "1", PROFESSOR)))
                .isInstanceOfSatisfying(ChallengeCopyException.class, refusal ->
                        assertThat(refusal.getCode())
                                .isEqualTo(PracticalErrorCode.PRACTICAL_CHALLENGE_COPY_REVISION_CONFLICT));
        verify(provider, never()).createTemplateRepository(any(OrganizationGitRepositoryConfig.class), any());
    }

    @Test
    void aTokenThatIsNeitherAVersionNorACommitIsInvalid() {
        assertThatThrownBy(() -> service.copy(new ChallengeCopyRequest(SOURCE, DESTINATION, "latest", PROFESSOR)))
                .isInstanceOfSatisfying(ChallengeCopyException.class, refusal ->
                        assertThat(refusal.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void aFailedCopyRestartedWithAnotherSourceMovesTheSourceFields() {
        String otherCommit = "e".repeat(40);
        stored.set(PracticalChallengeCopyEntity.builder().destinationChallengeId(DESTINATION).organizationId(ORGANIZATION)
                .sourceChallengeId("old-source").sourceRevision("1").sourceRepository("https://git.test/old")
                .sourceCommit("f".repeat(40)).targetProfessorId(PROFESSOR).requestHash("old")
                .status(ChallengeCopyStatus.FAILED).createdAt(Instant.EPOCH).updatedAt(Instant.EPOCH).build());
        source.recordVersionCommitSha(otherCommit);
        when(provider.getRepositoryFiles(any(), eq(SOURCE_REPO), eq(otherCommit)))
                .thenReturn(List.of(new WorkspaceFile("README.md", "# Changed")));

        service.copy(new ChallengeCopyRequest(SOURCE, DESTINATION, otherCommit, PROFESSOR));

        PracticalChallengeCopyEntity row = stored.get();
        assertThat(row.getSourceChallengeId()).isEqualTo(SOURCE);
        assertThat(row.getSourceRevision()).isEqualTo(otherCommit);
        assertThat(row.getSourceRepository()).isEqualTo(SOURCE_REPO);
        assertThat(row.getCreatedAt()).isAfter(Instant.EPOCH);
        assertThat(row.getStatus()).isEqualTo(ChallengeCopyStatus.COMPLETED);
    }

    @Test
    void anExpiredInProgressClaimIsTakenOverAndAFreshOneIsRefused() {
        stored.set(PracticalChallengeCopyEntity.builder().destinationChallengeId(DESTINATION).organizationId(ORGANIZATION)
                .sourceChallengeId(SOURCE).sourceRevision(SOURCE_VERSION).sourceRepository(SOURCE_REPO)
                .sourceCommit(SOURCE_REVISION).targetProfessorId(PROFESSOR).requestHash("x")
                .status(ChallengeCopyStatus.IN_PROGRESS).createdAt(Instant.now()).updatedAt(Instant.now()).build());

        assertThatThrownBy(() -> service.copy(request(PROFESSOR)))
                .isInstanceOfSatisfying(ChallengeCopyException.class, refusal -> assertThat(refusal.getCode())
                        .isEqualTo(PracticalErrorCode.PRACTICAL_CHALLENGE_COPY_IN_PROGRESS));

        Instant old = Instant.now().minus(java.time.Duration.ofHours(2));
        stored.set(PracticalChallengeCopyEntity.builder().destinationChallengeId(DESTINATION).organizationId(ORGANIZATION)
                .sourceChallengeId(SOURCE).sourceRevision(SOURCE_VERSION).sourceRepository(SOURCE_REPO)
                .sourceCommit(SOURCE_REVISION).targetProfessorId(PROFESSOR).requestHash("x")
                .status(ChallengeCopyStatus.IN_PROGRESS).createdAt(old).updatedAt(old).build());

        assertThat(service.copy(request(PROFESSOR)).created()).isTrue();
    }

    @Test
    void aRetryAfterAProviderErrorReusesTheReservedRepositoryName() {
        when(provider.createTemplateRepository(any(OrganizationGitRepositoryConfig.class), any()))
                .thenThrow(new ProviderTransientException("timeout after creating"))
                .thenReturn(new WorkspaceRepository("repo-1", DESTINATION_REPO, "main", "generated-head"));

        assertThatThrownBy(() -> service.copy(request(PROFESSOR))).isInstanceOf(ChallengeCopyException.class);
        assertThat(stored.get().getStatus()).isEqualTo(ChallengeCopyStatus.FAILED);

        assertThat(service.copy(request(PROFESSOR)).created()).isTrue();
        verify(naming, org.mockito.Mockito.times(2)).reserveTemplateName(eq(DESTINATION), anyString(), eq("platform"));
    }

    @Test
    void anExistingDestinationWithoutContentOfTheSameOrganizationReceivesTheCopy() {
        PracticalChallengeEntity destination = destinationRow(ORGANIZATION, null, null);
        when(challenges.findByIdForUpdate(DESTINATION)).thenReturn(Optional.of(destination));

        assertThat(service.copy(request(PROFESSOR)).created()).isTrue();

        assertThat(destination.getRepositoryUrl()).isEqualTo(DESTINATION_REPO);
        assertThat(destination.getVersionCommitSha()).isEqualTo(COPIED_MAIN);
    }

    @Test
    void anExistingDestinationOfAnotherOrganizationOrWithARepositoryIsRefused() {
        for (PracticalChallengeEntity destination : List.of(
                destinationRow(java.util.UUID.randomUUID(), null, null),
                destinationRow(ORGANIZATION, "https://git.test/org/old", null),
                destinationRow(ORGANIZATION, null, "old-slug"))) {
            stored.set(null);
            when(challenges.findByIdForUpdate(DESTINATION)).thenReturn(Optional.of(destination));

            assertThatThrownBy(() -> service.copy(request(PROFESSOR)))
                    .isInstanceOfSatisfying(ChallengeCopyException.class, refusal -> assertThat(refusal.getCode())
                            .isEqualTo(PracticalErrorCode.PRACTICAL_CHALLENGE_COPY_CONFLICT));
            assertThat(destination.getVersionCommitSha()).isNull();
        }
    }

    @Test
    void anExistingDestinationStillBeingProvisionedIsRefused() {
        PracticalChallengeEntity destination = PracticalChallengeEntity.builder().id(DESTINATION)
                .organizationId(ORGANIZATION).challengeId(DESTINATION).statement("draft")
                .provisioningStatus(ProvisioningStatus.PROVISIONING).build();
        when(challenges.findByIdForUpdate(DESTINATION)).thenReturn(Optional.of(destination));

        assertThatThrownBy(() -> service.copy(request(PROFESSOR)))
                .isInstanceOfSatisfying(ChallengeCopyException.class, refusal -> assertThat(refusal.getCode())
                        .isEqualTo(PracticalErrorCode.PRACTICAL_CHALLENGE_COPY_CONFLICT));
        assertThat(destination.getVersionCommitSha()).isNull();
    }

    @Test
    void aSourceOfAnotherOrganizationIsNotFound() {
        when(organizationAccess.currentServiceOrganization()).thenReturn(java.util.UUID.randomUUID());

        assertThatThrownBy(() -> service.copy(request(PROFESSOR)))
                .isInstanceOfSatisfying(ChallengeCopyException.class, refusal -> {
                    assertThat(refusal.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(refusal.getCode())
                            .isEqualTo(PracticalErrorCode.PRACTICAL_CHALLENGE_COPY_SOURCE_NOT_FOUND);
                });

        verify(provider, never()).createTemplateRepository(any(OrganizationGitRepositoryConfig.class), any());
        verify(copies, never()).saveAndFlush(any());
    }

    @Test
    void aCopyRecordOfAnotherOrganizationIsNeverReplayed() {
        service.copy(request(PROFESSOR));
        when(organizationAccess.currentServiceOrganization()).thenReturn(java.util.UUID.randomUUID());

        assertThatThrownBy(() -> service.copy(request(PROFESSOR)))
                .isInstanceOf(ChallengeCopyException.class);
        assertThat(stored.get().getOrganizationId()).isEqualTo(ORGANIZATION);
    }

    @Test
    void theDestinationKeepsTheRequestedCohortNewOrExisting() {
        String cohort = "10000000-0000-4000-8000-000000000505";
        service.copy(new ChallengeCopyRequest(SOURCE, DESTINATION, SOURCE_VERSION, PROFESSOR, cohort));
        ArgumentCaptor<PracticalChallengeEntity> saved = ArgumentCaptor.forClass(PracticalChallengeEntity.class);
        verify(challenges).save(saved.capture());
        assertThat(saved.getValue().getCourseCohortId()).isEqualTo(cohort);

        stored.set(null);
        PracticalChallengeEntity existing = destinationRow(ORGANIZATION, null, null);
        when(challenges.findByIdForUpdate(DESTINATION)).thenReturn(Optional.of(existing));
        service.copy(new ChallengeCopyRequest(SOURCE, DESTINATION, SOURCE_VERSION, PROFESSOR, cohort));
        assertThat(existing.getCourseCohortId()).isEqualTo(cohort);
    }

    private static PracticalChallengeEntity destinationRow(java.util.UUID organization, String repositoryUrl,
            String slug) {
        PracticalChallengeEntity row = PracticalChallengeEntity.builder().id(DESTINATION).organizationId(organization)
                .challengeId(DESTINATION).repositoryUrl(repositoryUrl).statement("draft").build();
        if (slug != null) {
            row.recordRepositorySlug(slug);
        }
        return row;
    }

    private static PublicationEntity publication(int revision, String mainSha) {
        return PublicationEntity.builder().challengeId(SOURCE).revisionNumber(revision).mainSha(mainSha).build();
    }

    private static ChallengeCopyRequest request(String professor) {
        return new ChallengeCopyRequest(SOURCE, DESTINATION, SOURCE_VERSION, professor);
    }
}
