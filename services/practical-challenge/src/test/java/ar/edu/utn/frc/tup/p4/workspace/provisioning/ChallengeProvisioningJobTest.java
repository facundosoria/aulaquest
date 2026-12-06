package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.composition.application.EvaluationDocumentWriter;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.composition.application.StackBaseTemplates;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.RepositoryNamingService;
import ar.edu.utn.frc.tup.p4.support.MutableClock;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateCommittedEvent;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateSnapshotService;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateProvisioningSanitizer;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateProvisioningSanitizer.SanitizedTemplate;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.application.port.BaseTemplateResolver;
import ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ResolvedBaseTemplate;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefMap;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCoordinator;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitResult;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.ResolvedGitRef;
import ar.edu.utn.frc.tup.p4.workspace.domain.TemplateSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeTemplateNotReadyException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderClientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.TemplateSnapshotNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.observability.ProvisioningTimings;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ChallengeProvisioningJobTest {

    private static final String CHALLENGE_ID = "challenge-1";
    private static final String GENERATED_URL = "https://git.test/org/challenge-1-template";
    private static final String GENERATED_SHA = "generated-head-sha";
    private static final Instant NOW = Instant.parse("2026-10-17T12:00:00Z");
    private static final String TYPE_ID = "java-algorithms-auto-tests-v1";
    private static final java.util.UUID ORGANIZATION =
            java.util.UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final String BASE_ID = "base-1";
    private static final String MAIN_SHA = "a".repeat(40);
    private static final String TESTS_SHA = "b".repeat(40);

    private final PracticalChallengeJpaRepository repository = mock(PracticalChallengeJpaRepository.class);
    private final ChallengeProvisioningProperties properties = new ChallengeProvisioningProperties();
    private final OrganizationGitRepositoryConfigPort organizationGitRepositoryConfigPort =
            mock(OrganizationGitRepositoryConfigPort.class);
    private final GitProviderFactory providerFactory = mock(GitProviderFactory.class);
    private final BaseTemplateResolver baseTemplateResolver = mock(BaseTemplateResolver.class);
    private final WorkspaceGitProperties gitProperties = new WorkspaceGitProperties();
    private final TemplateSnapshotService snapshots = mock(TemplateSnapshotService.class);
    private final WorkspaceService workspaceService = mock(WorkspaceService.class);
    private final RepositoryNamingService namingService = mock(RepositoryNamingService.class);
    private final TemplateProvisioningSanitizer sanitizer = mock(TemplateProvisioningSanitizer.class);
    private final PoolBaseContentCopier copier = mock(PoolBaseContentCopier.class);
    private final MutableClock clock = new MutableClock(NOW);
    private final GitProviderPort provider = mock(GitProviderPort.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final TemplateWriteCoordinator templateWriteCoordinator = mock(TemplateWriteCoordinator.class);

    private final ChallengeProvisioningJob job = new ChallengeProvisioningJob(repository, properties,
            organizationGitRepositoryConfigPort, providerFactory, baseTemplateResolver, gitProperties, snapshots,
            workspaceService, sanitizer, copier, ProvisioningTimings.logOnly(), namingService, clock, events,
            templateWriteCoordinator);

    private final OrganizationGitRepositoryConfig globalConfig =
            new OrganizationGitRepositoryConfig(GitProviderType.GITHUB, "org",
                    java.net.URI.create("https://api.github.com"), 42L);

    private PracticalChallengeEntity challenge;

    @BeforeEach
    void setUp() {
        challenge = PracticalChallengeEntity.builder()
                .id(CHALLENGE_ID)
                .organizationId(ORGANIZATION)
                .challengeType(ChallengeTypeEntity.builder().id(TYPE_ID).build())
                .repositoryUrl("org/challenge-1-template")
                .courseId("course-1")
                .provisioningStatus(ProvisioningStatus.PROVISIONING)
                .provisioningAttempts(1)
                .creationDatetime(NOW)
                .build();

        when(repository.claimForProvisioning(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING), eq(NOW),
                eq(NOW.plus(properties.getLease())), anyString(), anyInt())).thenReturn(1);
        when(repository.renewClaim(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING), anyString(), any()))
                .thenReturn(1);
        when(repository.findByIdWithCatalog(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        when(organizationGitRepositoryConfigPort.resolve(any())).thenReturn(globalConfig);
        when(baseTemplateResolver.resolve(null, null, null, null, ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.JAVA,
                ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind.NONE))
                .thenReturn(new ResolvedBaseTemplate("https://git.test/org/base-template", null));
        when(providerFactory.getProvider(GitProviderType.GITHUB)).thenReturn(provider);
        when(sanitizer.sanitize(eq(provider), eq(globalConfig.asCourseConfig()), eq(GENERATED_URL), any()))
                .thenReturn(new SanitizedTemplate(GENERATED_SHA, "tests-sha"));
        when(provider.createTemplateRepository(eq(globalConfig), any())).thenReturn(
                new WorkspaceRepository("repo-1", GENERATED_URL, "main", GENERATED_SHA));
        when(provider.resolveRef(globalConfig.asCourseConfig(), GENERATED_URL, GENERATED_SHA))
                .thenReturn(new ResolvedGitRef(GENERATED_SHA, "generated-tree"));
        when(snapshots.snapshotForType(eq(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS),
                any(ProgrammingLanguage.class), nullable(UUID.class)))
                .thenReturn(new TemplateSnapshot("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "https://git.test/org/base-template",
                        "generated-tree", List.of(new WorkspaceFile("README.md", "# Base"))));
    }

    @Test
    void provisionsTheRepositoryAndMovesTheRowToReady() {
        when(repository.markProvisioned(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.READY), eq(GENERATED_URL), eq(GENERATED_SHA), eq(true), eq("tests-sha"), anyString(), eq(NOW)))
                .thenReturn(1);

        job.run(CHALLENGE_ID);

        verify(organizationGitRepositoryConfigPort).resolve(ORGANIZATION);
        verify(provider).createTemplateRepository(eq(globalConfig), any());
        verify(provider).ensureBranch(globalConfig.asCourseConfig(), GENERATED_URL, "tests", "main");
        verify(provider).resolveRef(globalConfig.asCourseConfig(), GENERATED_URL, GENERATED_SHA);
        verifyMarkedReady(true);
        var ordered = inOrder(workspaceService, repository);
        ordered.verify(workspaceService).verifySanitizedTemplateMain(globalConfig.asCourseConfig(), GENERATED_URL, GENERATED_SHA);
        ordered.verify(repository).markProvisioned(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.READY), eq(GENERATED_URL), eq(GENERATED_SHA), eq(true), eq("tests-sha"), anyString(), eq(NOW));
        // A challenge with no web stack records the root layout, which is the one its tree has.
        verify(repository).markComponentsLayout(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                anyString(), eq(false));
    }

    @Test
    void generatedBugFixTemplateReceivesABrokenImplementationAndAHiddenRegressionTest() {
        challenge = PracticalChallengeEntity.builder().id(CHALLENGE_ID).organizationId(ORGANIZATION)
                .challengeType(ChallengeTypeEntity.builder().id("java-bug-fixing-v1").build())
                .repositoryUrl("org/challenge-1-template").courseId("course-1")
                .provisioningStatus(ProvisioningStatus.PROVISIONING).provisioningAttempts(1)
                .creationDatetime(NOW).build();
        when(repository.findByIdWithCatalog(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        when(provider.getRepositoryFiles(globalConfig.asCourseConfig(), GENERATED_URL, WorkspaceService.MAIN_BRANCH))
                .thenReturn(List.of(new WorkspaceFile("src/main/java/ar/edu/utn/Main.java",
                        "package ar.edu.utn; public class Main {}")));
        when(provider.getRepositoryFiles(globalConfig.asCourseConfig(), GENERATED_URL, WorkspaceService.TESTS_BRANCH))
                .thenReturn(List.of());
        when(provider.commitCode(eq(globalConfig.asCourseConfig()), eq(GENERATED_URL), any()))
                .thenReturn(new CommitResult(GENERATED_SHA, WorkspaceService.MAIN_BRANCH, NOW));

        job.run(CHALLENGE_ID);

        var commits = org.mockito.ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider, times(3)).commitCode(eq(globalConfig.asCourseConfig()), eq(GENERATED_URL), commits.capture());
        assertThat(commits.getAllValues()).extracting(CommitCommand::branch)
                .containsExactly(WorkspaceService.MAIN_BRANCH, WorkspaceService.MAIN_BRANCH,
                        WorkspaceService.TESTS_BRANCH);
        assertThat(commits.getAllValues().getFirst().files().getFirst().content())
                .contains("return left - right;");
        assertThat(commits.getAllValues().get(1).files().getFirst().path())
                .isEqualTo("src/test/java/ar/edu/utn/visible/GeneratedBugFixPublicTest.java");
        assertThat(commits.getAllValues().get(2).files().getFirst().content())
                .contains("assertEquals(5, Main.sum(2, 3));");
        verifyMarkedReady(false);
    }

    @Test
    void aJavaBugFixingChallengeWithAFrontendGetsTheSameSeededJavaBug() {
        ChallengeTypeEntity type = ChallengeTypeEntity.builder().id("java-bug-fixing-typescript-v1")
                .frontendKind(FrontendKind.TYPESCRIPT).build();
        challenge = PracticalChallengeEntity.builder().id(CHALLENGE_ID).organizationId(ORGANIZATION)
                .challengeType(type).repositoryUrl("org/challenge-1-template").courseId("course-1")
                .provisioningStatus(ProvisioningStatus.PROVISIONING).provisioningAttempts(1)
                .creationDatetime(NOW).build();
        when(repository.findByIdWithCatalog(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        when(baseTemplateResolver.resolveSelectedFrontend(null, null, null, null, ProgrammingLanguage.JAVA,
                FrontendKind.TYPESCRIPT))
                .thenReturn(new ResolvedBaseTemplate("org/base-template-java-typescript", null));
        when(provider.getRepositoryFiles(globalConfig.asCourseConfig(), GENERATED_URL, WorkspaceService.MAIN_BRANCH))
                .thenReturn(List.of(new WorkspaceFile("src/main/java/ar/edu/utn/Main.java",
                        "package ar.edu.utn; public final class Main {}"),
                        new WorkspaceFile("frontend/src/main.ts", "const app = 1;")));
        when(provider.getRepositoryFiles(globalConfig.asCourseConfig(), GENERATED_URL, WorkspaceService.TESTS_BRANCH))
                .thenReturn(List.of());
        when(provider.commitCode(eq(globalConfig.asCourseConfig()), eq(GENERATED_URL), any()))
                .thenReturn(new CommitResult(GENERATED_SHA, WorkspaceService.MAIN_BRANCH, NOW));

        job.run(CHALLENGE_ID);

        var commits = org.mockito.ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider, times(3)).commitCode(eq(globalConfig.asCourseConfig()), eq(GENERATED_URL), commits.capture());
        assertThat(commits.getAllValues()).flatExtracting(CommitCommand::files).extracting(WorkspaceFile::path)
                .containsExactly("src/main/java/ar/edu/utn/Main.java",
                        "src/test/java/ar/edu/utn/visible/GeneratedBugFixPublicTest.java",
                        "tests/src/test/java/ar/edu/utn/hidden/GeneratedBugFixTest.java");
    }

    @Test
    void withTheGradedFrontendSwitchOnTheFrontendGetsItsOwnGradedComponent() {
        aJavaBugFixingTypeScriptChallenge();
        var policy = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.services.ChallengeLanguagePolicy.class);
        when(policy.isGradedFrontendBugFixing(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVA,
                FrontendKind.TYPESCRIPT, (String) null)).thenReturn(true);
        job.setLanguagePolicy(policy);

        job.run(CHALLENGE_ID);

        var commits = org.mockito.ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider, times(5)).commitCode(eq(globalConfig.asCourseConfig()), eq(GENERATED_URL), commits.capture());
        List<CommitCommand> graded = commits.getAllValues().subList(3, 5);
        assertThat(graded.getFirst().files()).extracting(WorkspaceFile::path).contains(".tpi/composition.json",
                "components/api/src/main/java/ar/edu/utn/Main.java");
        assertThat(graded.getFirst().deletedPaths()).contains("src/main/java/ar/edu/utn/Main.java");
        // The Java project now lives under its backend component, and the challenge records that layout.
        verify(repository).markComponentsLayout(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                anyString(), eq(true));
        assertThat(graded.getLast().branch()).isEqualTo(WorkspaceService.TESTS_BRANCH);
        assertThat(graded.getLast().files()).extracting(WorkspaceFile::path)
                .contains("tests/components/web/tests/hidden/bug-fix.test.ts", "tests/composition-evaluation.json");
    }

    @Test
    void withTheGradedFrontendSwitchOffTheJavaProjectAloneIsGraded() {
        aJavaBugFixingTypeScriptChallenge();
        job.setLanguagePolicy(org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.services.ChallengeLanguagePolicy.class));

        job.run(CHALLENGE_ID);

        verify(provider, times(3)).commitCode(eq(globalConfig.asCourseConfig()), eq(GENERATED_URL), any());
    }

    private void aJavaBugFixingTypeScriptChallenge() {
        ChallengeTypeEntity type = ChallengeTypeEntity.builder().id("java-bug-fixing-typescript-v1")
                .frontendKind(FrontendKind.TYPESCRIPT).build();
        challenge = PracticalChallengeEntity.builder().id(CHALLENGE_ID).organizationId(ORGANIZATION)
                .challengeType(type).repositoryUrl("org/challenge-1-template").courseId("course-1")
                .provisioningStatus(ProvisioningStatus.PROVISIONING).provisioningAttempts(1)
                .creationDatetime(NOW).build();
        when(repository.findByIdWithCatalog(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        when(baseTemplateResolver.resolveSelectedFrontend(null, null, null, null, ProgrammingLanguage.JAVA,
                FrontendKind.TYPESCRIPT))
                .thenReturn(new ResolvedBaseTemplate("org/base-template-java-typescript", null));
        when(provider.getRepositoryFiles(globalConfig.asCourseConfig(), GENERATED_URL, WorkspaceService.MAIN_BRANCH))
                .thenReturn(List.of(new WorkspaceFile("src/main/java/ar/edu/utn/Main.java",
                        "package ar.edu.utn; public final class Main {}"),
                        new WorkspaceFile("frontend/src/main.ts", "const app = 1;")));
        when(provider.getRepositoryFiles(globalConfig.asCourseConfig(), GENERATED_URL, WorkspaceService.TESTS_BRANCH))
                .thenReturn(List.of());
        when(provider.commitCode(eq(globalConfig.asCourseConfig()), eq(GENERATED_URL), any()))
                .thenReturn(new CommitResult(GENERATED_SHA, WorkspaceService.MAIN_BRANCH, NOW));
    }

    @Test
    void anAlgorithmsChallengeWithAFrontendIsStillNotSeeded() {
        ChallengeTypeEntity type = ChallengeTypeEntity.builder().id("java-algorithms-auto-tests-typescript-v1")
                .frontendKind(FrontendKind.TYPESCRIPT).build();
        challenge = PracticalChallengeEntity.builder().id(CHALLENGE_ID).organizationId(ORGANIZATION)
                .challengeType(type).repositoryUrl("org/challenge-1-template").courseId("course-1")
                .provisioningStatus(ProvisioningStatus.PROVISIONING).provisioningAttempts(1)
                .creationDatetime(NOW).build();
        when(repository.findByIdWithCatalog(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        when(baseTemplateResolver.resolveSelectedFrontend(null, null, null, null, ProgrammingLanguage.JAVA,
                FrontendKind.TYPESCRIPT))
                .thenReturn(new ResolvedBaseTemplate("org/base-template-java-typescript", null));

        job.run(CHALLENGE_ID);

        verify(provider, never()).commitCode(any(), any(), any());
    }

    @Test
    void aPoolBaseThatBecomesReadyTellsItsContentOnceAfterTheRowIsReady() {
        when(repository.markProvisioned(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.READY), eq(GENERATED_URL), eq(GENERATED_SHA), eq(true), eq("tests-sha"), anyString(), eq(NOW)))
                .thenReturn(1);

        job.run(CHALLENGE_ID);

        // Motor only learns that the content exists from this announcement; a template generated complete never
        // goes through the save that used to send it, so READY has to send it.
        var ordered = inOrder(repository, workspaceService);
        ordered.verify(repository).markProvisioned(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.READY), eq(GENERATED_URL), eq(GENERATED_SHA), eq(true), eq("tests-sha"), anyString(), eq(NOW));
        ordered.verify(workspaceService).announceGeneratedContent(CHALLENGE_ID, GENERATED_SHA);
        verify(workspaceService, times(1)).announceGeneratedContent(any(), any());
    }

    @Test
    void aVariantNeverTellsItsContent() {
        asVariant();
        when(copier.copy(eq(challenge), eq(provider), eq(globalConfig.asCourseConfig()), eq(GENERATED_URL), any()))
                .thenReturn(new PoolBaseContentCopier.CopiedRefs("copied-main", "copied-tests", false));
        when(repository.markProvisioned(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.READY), eq(GENERATED_URL), eq("copied-main"), eq(false), eq("copied-tests"),
                anyString(), eq(NOW))).thenReturn(1);

        job.run(CHALLENGE_ID);

        // Motor only knows the pool base row, so a variant has no content event of its own.
        verify(workspaceService, never()).announceGeneratedContent(any(), any());
    }

    @Test
    void aRunThatNoLongerOwnsTheRowDoesNotTellItsContent() {
        when(repository.markProvisioned(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.READY), eq(GENERATED_URL), eq(GENERATED_SHA), eq(true), eq("tests-sha"), anyString(), eq(NOW)))
                .thenReturn(0);

        job.run(CHALLENGE_ID);

        verify(workspaceService, never()).announceGeneratedContent(any(), any());
    }

    @Test
    void aFailingAnnouncementNeverUndoesTheReadyRow() {
        when(repository.markProvisioned(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.READY), eq(GENERATED_URL), eq(GENERATED_SHA), eq(true), eq("tests-sha"), anyString(), eq(NOW)))
                .thenReturn(1);
        doThrow(new IllegalStateException("git provider unreachable")).when(workspaceService)
                .announceGeneratedContent(CHALLENGE_ID, GENERATED_SHA);

        assertThatCode(() -> job.run(CHALLENGE_ID)).doesNotThrowAnyException();

        // The row is already READY and committed: the failure must not release it for another attempt or fail it.
        verify(repository, never()).releaseForRetry(any(), any(), any(), any(), any(), any());
        verify(repository, never()).markFailed(any(), any(), any(), any(), any(), any());
    }

    @Test
    void aStackChallengeRecordsTheComponentsLayoutItsProjectLivesIn() {
        challenge = PracticalChallengeEntity.builder().id(CHALLENGE_ID).organizationId(ORGANIZATION)
                .challengeType(ChallengeTypeEntity.builder().id(TYPE_ID).build())
                .stackId("spring-boot").courseId("course-1")
                .repositoryUrl("org/challenge-1-template").provisioningStatus(ProvisioningStatus.PROVISIONING)
                .provisioningAttempts(1).creationDatetime(NOW).build();
        when(repository.findByIdWithCatalog(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        StackBaseTemplates stackTemplates = mock(StackBaseTemplates.class);
        when(stackTemplates.require("spring-boot"))
                .thenReturn(new ResolvedBaseTemplate("https://git.test/org/spring-stack", "stack-sha"));
        job.setStackBaseTemplates(stackTemplates);
        when(provider.getRepositoryFiles(globalConfig.asCourseConfig(), GENERATED_URL, GENERATED_SHA))
                .thenReturn(List.of(new WorkspaceFile("pom.xml", "<project/>")));
        when(provider.commitCode(eq(globalConfig.asCourseConfig()), eq(GENERATED_URL), any()))
                .thenReturn(new CommitResult(GENERATED_SHA, "main", NOW));
        when(repository.markProvisioned(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.READY), eq(GENERATED_URL), eq(GENERATED_SHA), any(), eq("tests-sha"),
                anyString(), eq(NOW))).thenReturn(1);

        job.run(CHALLENGE_ID);

        // The pairing reads no repository tree, so only this flag tells it where the project of a stack lives, and
        // it is written while the row is still PROVISIONING so READY never points at the wrong folder.
        var ordered = inOrder(repository);
        ordered.verify(repository).markComponentsLayout(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                anyString(), eq(true));
        ordered.verify(repository).markProvisioned(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.READY), eq(GENERATED_URL), eq(GENERATED_SHA), any(), eq("tests-sha"),
                anyString(), eq(NOW));
    }

    @Test
    void aSpringBootBugFixingChallengeReplacesTheGenericExerciseWithASeededBug() {
        challenge = PracticalChallengeEntity.builder().id(CHALLENGE_ID).organizationId(ORGANIZATION)
                .challengeType(ChallengeTypeEntity.builder().id("java-bug-fixing-v1").build())
                .stackId("spring-boot").courseId("course-1")
                .repositoryUrl("org/challenge-1-template").provisioningStatus(ProvisioningStatus.PROVISIONING)
                .provisioningAttempts(1).creationDatetime(NOW).build();
        when(repository.findByIdWithCatalog(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        StackBaseTemplates stackTemplates = mock(StackBaseTemplates.class);
        when(stackTemplates.require("spring-boot"))
                .thenReturn(new ResolvedBaseTemplate("https://git.test/org/spring-stack", "stack-sha"));
        job.setStackBaseTemplates(stackTemplates);
        when(provider.getRepositoryFiles(globalConfig.asCourseConfig(), GENERATED_URL, GENERATED_SHA))
                .thenReturn(List.of(new WorkspaceFile("pom.xml", "<project/>")));
        when(provider.getRepositoryFiles(globalConfig.asCourseConfig(), GENERATED_URL, WorkspaceService.MAIN_BRANCH))
                .thenReturn(List.of(new WorkspaceFile(
                        "components/api/src/main/java/ar/edu/utn/student/StudentService.java", "class S {}")));
        when(provider.commitCode(eq(globalConfig.asCourseConfig()), eq(GENERATED_URL), any()))
                .thenReturn(new CommitResult(GENERATED_SHA, "main", NOW));

        job.run(CHALLENGE_ID);

        var commits = org.mockito.ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider, org.mockito.Mockito.atLeastOnce()).commitCode(eq(globalConfig.asCourseConfig()),
                eq(GENERATED_URL), commits.capture());
        assertThat(commits.getAllValues()).flatExtracting(CommitCommand::files).extracting(WorkspaceFile::path)
                .contains(SpringBootBugFixSeed.CALCULATOR,
                        "tests/components/api/src/test/java/ar/edu/utn/hidden/ShippingBoundaryTest.java");
        assertThat(commits.getAllValues()).flatExtracting(CommitCommand::deletedPaths)
                .contains("components/api/src/main/java/ar/edu/utn/student/StudentService.java");
    }

    @Test
    void aSpringBootBugFixingChallengeWithATypeScriptFrontendGradesTheFrontendToo() {
        var commits = runSpringBootBugFixingWithFrontend(FrontendKind.TYPESCRIPT, true);

        assertThat(commits.getAllValues()).flatExtracting(CommitCommand::files).extracting(WorkspaceFile::path)
                .contains("tests/components/web/tests/hidden/bug-fix.test.ts", EvaluationDocument.PATH);
        assertThat(commits.getAllValues().stream().filter(command -> WorkspaceService.TESTS_BRANCH
                .equals(command.branch())).flatMap(command -> command.files().stream())
                .filter(file -> "tests/grading.yml".equals(file.path())).map(WorkspaceFile::content).findFirst())
                .hasValueSatisfying(grading -> assertThat(grading).contains("id: frontend", "frontend: web"));
    }

    @Test
    void aSpringBootBugFixingChallengeWithAnAngularFrontendStaysBackendOnly() {
        var commits = runSpringBootBugFixingWithFrontend(FrontendKind.ANGULAR, false);

        assertThat(commits.getAllValues()).flatExtracting(CommitCommand::files).extracting(WorkspaceFile::path)
                .contains(SpringBootBugFixSeed.CALCULATOR)
                .noneMatch(path -> path.contains("tests/hidden/bug-fix.test"));
        assertThat(commits.getAllValues()).flatExtracting(CommitCommand::files)
                .filteredOn(file -> "tests/grading.yml".equals(file.path())).extracting(WorkspaceFile::content)
                .allSatisfy(grading -> assertThat(grading).doesNotContain("id: frontend"));
    }

    private org.mockito.ArgumentCaptor<CommitCommand> runSpringBootBugFixingWithFrontend(FrontendKind kind,
            boolean graded) {
        ChallengeTypeEntity type = ChallengeTypeEntity.builder().id("java-bug-fixing-v1").frontendKind(kind).build();
        challenge = PracticalChallengeEntity.builder().id(CHALLENGE_ID).organizationId(ORGANIZATION)
                .challengeType(type).stackId("spring-boot").courseId("course-1")
                .repositoryUrl("org/challenge-1-template").provisioningStatus(ProvisioningStatus.PROVISIONING)
                .provisioningAttempts(1).creationDatetime(NOW).build();
        when(repository.findByIdWithCatalog(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        StackBaseTemplates stackTemplates = mock(StackBaseTemplates.class);
        when(stackTemplates.require("spring-boot"))
                .thenReturn(new ResolvedBaseTemplate("https://git.test/org/spring-stack", "stack-sha"));
        job.setStackBaseTemplates(stackTemplates);
        var policy = mock(ar.edu.utn.frc.tup.p4.services.ChallengeLanguagePolicy.class);
        when(policy.isGradedFrontendBugFixing(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVA, kind,
                "spring-boot")).thenReturn(graded);
        when(baseTemplateResolver.resolve(any(), any(), any(), any(), eq(ProgrammingLanguage.JAVA), eq(kind)))
                .thenReturn(new ResolvedBaseTemplate("https://git.test/org/frontend-template", "frontend-sha"));
        when(provider.getRepositoryFiles(globalConfig.asCourseConfig(), "https://git.test/org/frontend-template",
                "frontend-sha")).thenReturn(List.of(new WorkspaceFile("frontend/package.json", "{}")));
        job.setLanguagePolicy(policy);
        when(provider.getRepositoryFiles(globalConfig.asCourseConfig(), GENERATED_URL, GENERATED_SHA))
                .thenReturn(List.of(new WorkspaceFile("pom.xml", "<project/>")));
        when(provider.getRepositoryFiles(globalConfig.asCourseConfig(), GENERATED_URL, WorkspaceService.MAIN_BRANCH))
                .thenReturn(List.of(new WorkspaceFile(
                        "components/api/src/main/java/ar/edu/utn/student/StudentService.java", "class S {}")));
        when(provider.getRepositoryFiles(globalConfig.asCourseConfig(), GENERATED_URL, WorkspaceService.TESTS_BRANCH))
                .thenReturn(List.of(new WorkspaceFile(EvaluationDocument.PATH, EvaluationDocumentWriter.write(
                        new EvaluationDocument(CompositionDocument.VERSION, List.of("api"), List.of(
                                new EvaluationDocument.ComponentEvaluation("api", "components/api", List.of())))))));
        when(provider.commitCode(eq(globalConfig.asCourseConfig()), eq(GENERATED_URL), any()))
                .thenReturn(new CommitResult(GENERATED_SHA, "main", NOW));

        job.run(CHALLENGE_ID);

        var commits = org.mockito.ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider, org.mockito.Mockito.atLeastOnce()).commitCode(eq(globalConfig.asCourseConfig()),
                eq(GENERATED_URL), commits.capture());
        return commits;
    }

    @Test
    void aSpringBootSeedInterruptedBetweenItsTwoCommitsIsCompletedByTheRetry() {
        String boundary = "tests/components/api/src/test/java/ar/edu/utn/hidden/ShippingBoundaryTest.java";
        String rules = "tests/components/api/src/test/java/ar/edu/utn/hidden/ShippingRulesTest.java";
        String templateHidden = "tests/components/api/src/test/java/ar/edu/utn/hidden/StudentPrefixHiddenTest.java";
        challenge = PracticalChallengeEntity.builder().id(CHALLENGE_ID).organizationId(ORGANIZATION)
                .challengeType(ChallengeTypeEntity.builder().id("java-bug-fixing-v1").build())
                .stackId("spring-boot").courseId("course-1")
                .repositoryUrl("org/challenge-1-template").provisioningStatus(ProvisioningStatus.PROVISIONING)
                .provisioningAttempts(1).creationDatetime(NOW).build();
        when(repository.findByIdWithCatalog(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        StackBaseTemplates stackTemplates = mock(StackBaseTemplates.class);
        when(stackTemplates.require("spring-boot"))
                .thenReturn(new ResolvedBaseTemplate("https://git.test/org/spring-stack", "stack-sha"));
        job.setStackBaseTemplates(stackTemplates);
        when(provider.getRepositoryFiles(globalConfig.asCourseConfig(), GENERATED_URL, GENERATED_SHA))
                .thenReturn(List.of(new WorkspaceFile("pom.xml", "<project/>")));
        Map<String, List<WorkspaceFile>> branches = new HashMap<>();
        branches.put(WorkspaceService.MAIN_BRANCH, List.of(new WorkspaceFile(
                "components/api/src/main/java/ar/edu/utn/student/StudentService.java", "class S {}")));
        branches.put(WorkspaceService.TESTS_BRANCH, List.of(new WorkspaceFile(templateHidden, "// hidden")));
        AtomicBoolean interrupted = new AtomicBoolean();
        List<CommitCommand> landed = aRepositoryThatDropsOnce(branches, interrupted, boundary);

        job.run(CHALLENGE_ID);

        assertThat(interrupted).isTrue();
        assertThat(branches.get(WorkspaceService.MAIN_BRANCH)).extracting(WorkspaceFile::path)
                .contains(SpringBootBugFixSeed.CALCULATOR);
        assertThat(branches.get(WorkspaceService.TESTS_BRANCH)).extracting(WorkspaceFile::path)
                .as("the tests commit did not land").contains(templateHidden).doesNotContain(boundary);

        job.run(CHALLENGE_ID);

        assertThat(branches.get(WorkspaceService.TESTS_BRANCH)).extracting(WorkspaceFile::path)
                .contains(boundary, rules).doesNotContain(templateHidden);
        assertThat(landed.stream().filter(command -> command.files().stream()
                .anyMatch(file -> SpringBootBugFixSeed.CALCULATOR.equals(file.path()))).count())
                .as("the exercise on main is not written twice").isEqualTo(1);
    }

    @Test
    void aGradedFrontendSeedInterruptedBetweenItsTwoCommitsIsCompletedByTheRetry() {
        String evaluation = "tests/composition-evaluation.json";
        aJavaBugFixingTypeScriptChallenge();
        var policy = mock(ar.edu.utn.frc.tup.p4.services.ChallengeLanguagePolicy.class);
        when(policy.isGradedFrontendBugFixing(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVA,
                FrontendKind.TYPESCRIPT, (String) null)).thenReturn(true);
        job.setLanguagePolicy(policy);
        Map<String, List<WorkspaceFile>> branches = new HashMap<>();
        branches.put(WorkspaceService.MAIN_BRANCH, List.of(
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java",
                        "package ar.edu.utn; public final class Main {}"),
                new WorkspaceFile("frontend/src/main.ts", "const app = 1;")));
        branches.put(WorkspaceService.TESTS_BRANCH, List.of());
        AtomicBoolean interrupted = new AtomicBoolean();
        List<CommitCommand> landed = aRepositoryThatDropsOnce(branches, interrupted, evaluation);

        job.run(CHALLENGE_ID);

        assertThat(interrupted).isTrue();
        assertThat(branches.get(WorkspaceService.MAIN_BRANCH)).extracting(WorkspaceFile::path)
                .contains(".tpi/composition.json");
        assertThat(branches.get(WorkspaceService.TESTS_BRANCH)).extracting(WorkspaceFile::path)
                .as("the tests commit did not land").doesNotContain(evaluation);

        job.run(CHALLENGE_ID);

        assertThat(branches.get(WorkspaceService.TESTS_BRANCH)).extracting(WorkspaceFile::path)
                .contains(evaluation, "tests/components/web/tests/hidden/bug-fix.test.ts")
                .noneMatch(path -> path.startsWith("tests/src/test/java/"));
        assertThat(landed.stream().filter(command -> command.files().stream()
                .anyMatch(file -> ".tpi/composition.json".equals(file.path()))).count())
                .as("the composition is not written twice").isEqualTo(1);
    }

    /**
     * Makes the provider answer like a repository: every commit that lands changes what the next read of its branch
     * answers, and the first commit that writes one given path fails, as a provider that drops the connection.
     * @param branches the files of each branch, changed by the commits that land
     * @param interrupted set when the failing commit was refused
     * @param failingPath the path whose first write fails
     * @return the commits that landed, in order
     */
    private List<CommitCommand> aRepositoryThatDropsOnce(Map<String, List<WorkspaceFile>> branches,
            AtomicBoolean interrupted, String failingPath) {
        when(provider.getRepositoryFiles(globalConfig.asCourseConfig(), GENERATED_URL, WorkspaceService.MAIN_BRANCH))
                .thenAnswer(read -> branches.get(WorkspaceService.MAIN_BRANCH));
        when(provider.getRepositoryFiles(globalConfig.asCourseConfig(), GENERATED_URL, WorkspaceService.TESTS_BRANCH))
                .thenAnswer(read -> branches.get(WorkspaceService.TESTS_BRANCH));
        List<CommitCommand> landed = new ArrayList<>();
        when(provider.commitCode(eq(globalConfig.asCourseConfig()), eq(GENERATED_URL), any())).thenAnswer(call -> {
            CommitCommand command = call.getArgument(2);
            boolean fails = command.files().stream().anyMatch(file -> failingPath.equals(file.path()));
            if (fails && interrupted.compareAndSet(false, true)) {
                throw new IllegalStateException("the provider dropped the connection");
            }
            List<WorkspaceFile> files = new ArrayList<>(branches.getOrDefault(command.branch(), List.of()).stream()
                    .filter(file -> !command.deletedPaths().contains(file.path()))
                    .filter(file -> command.files().stream().noneMatch(written -> written.path().equals(file.path())))
                    .toList());
            files.addAll(command.files());
            branches.put(command.branch(), files);
            landed.add(command);
            return new CommitResult(GENERATED_SHA, command.branch(), NOW);
        });
        return landed;
    }

    @Test
    void aSpringBootAlgorithmsChallengeKeepsTheExerciseOfItsStack() {
        challenge = PracticalChallengeEntity.builder().id(CHALLENGE_ID).organizationId(ORGANIZATION)
                .challengeType(ChallengeTypeEntity.builder().id(TYPE_ID).build())
                .stackId("spring-boot").courseId("course-1")
                .repositoryUrl("org/challenge-1-template").provisioningStatus(ProvisioningStatus.PROVISIONING)
                .provisioningAttempts(1).creationDatetime(NOW).build();
        when(repository.findByIdWithCatalog(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        StackBaseTemplates stackTemplates = mock(StackBaseTemplates.class);
        when(stackTemplates.require("spring-boot"))
                .thenReturn(new ResolvedBaseTemplate("https://git.test/org/spring-stack", "stack-sha"));
        job.setStackBaseTemplates(stackTemplates);
        when(provider.getRepositoryFiles(globalConfig.asCourseConfig(), GENERATED_URL, GENERATED_SHA))
                .thenReturn(List.of(new WorkspaceFile("pom.xml", "<project/>")));
        when(provider.getRepositoryFiles(globalConfig.asCourseConfig(), GENERATED_URL, WorkspaceService.MAIN_BRANCH))
                .thenReturn(List.of(new WorkspaceFile(
                        "components/api/src/main/java/ar/edu/utn/student/StudentService.java", "class S {}")));
        when(provider.commitCode(eq(globalConfig.asCourseConfig()), eq(GENERATED_URL), any()))
                .thenReturn(new CommitResult(GENERATED_SHA, "main", NOW));

        job.run(CHALLENGE_ID);

        var commits = org.mockito.ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider, org.mockito.Mockito.atLeast(0)).commitCode(eq(globalConfig.asCourseConfig()),
                eq(GENERATED_URL), commits.capture());
        assertThat(commits.getAllValues()).flatExtracting(CommitCommand::files).extracting(WorkspaceFile::path)
                .doesNotContain(SpringBootBugFixSeed.CALCULATOR);
    }

    @Test
    void aVariantRecordsTheLayoutItsPoolBaseWasProvisionedWith() {
        asVariant();
        when(copier.copy(eq(challenge), eq(provider), eq(globalConfig.asCourseConfig()), eq(GENERATED_URL), any()))
                .thenReturn(new PoolBaseContentCopier.CopiedRefs("copied-main", "copied-tests", true));
        when(repository.markProvisioned(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.READY), eq(GENERATED_URL), eq("copied-main"), eq(false), eq("copied-tests"),
                anyString(), eq(NOW))).thenReturn(1);

        job.run(CHALLENGE_ID);

        // The variant receives the tree of its base, so it must receive its folder too, not the layout of its own row.
        verify(repository).markComponentsLayout(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                anyString(), eq(true));
    }

    @Test
    void aVariantOfALegacyPoolBaseKeepsTheRootLayout() {
        asVariant();
        when(copier.copy(eq(challenge), eq(provider), eq(globalConfig.asCourseConfig()), eq(GENERATED_URL), any()))
                .thenReturn(new PoolBaseContentCopier.CopiedRefs("copied-main", "copied-tests", false));
        when(repository.markProvisioned(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.READY), eq(GENERATED_URL), eq("copied-main"), eq(false), eq("copied-tests"),
                anyString(), eq(NOW))).thenReturn(1);

        job.run(CHALLENGE_ID);

        verify(repository).markComponentsLayout(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                anyString(), eq(false));
    }

    @Test
    void createsTheTemplateInTheGlobalOrganizationWithTheChallengeMarker() {
        when(repository.markProvisioned(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.READY), eq(GENERATED_URL), eq(GENERATED_SHA), eq(true), eq("tests-sha"),
                anyString(), eq(NOW)))
                .thenReturn(1);

        job.run(CHALLENGE_ID);

        var command = org.mockito.ArgumentCaptor.forClass(
                ar.edu.utn.frc.tup.p4.workspace.domain.CreateTemplateCommand.class);
        verify(provider).createTemplateRepository(eq(globalConfig), command.capture());
        assertThat(command.getValue().organization()).isEqualTo("org");
        assertThat(command.getValue().repositoryName()).isEqualTo("challenge-1-template");
        assertThat(command.getValue().ownershipMarker()).isEqualTo("practical-template:challenge-1");
    }

    @Test
    void theReservedSlugWinsOverTheLegacyRepositoryUrl() {
        challenge.recordRepositorySlug("add-two-numbers-professor");

        assertThat(ChallengeProvisioningJob.templateRepositoryName(challenge))
                .isEqualTo("add-two-numbers-professor");
    }

    @Test
    void aForeignProviderRepositoryAdvancesTheReservedTemplateName() {
        when(provider.createTemplateRepository(eq(globalConfig), any()))
                .thenThrow(new RepositoryConflictException("the repository belongs to another resource"))
                .thenReturn(new WorkspaceRepository("repo-1", GENERATED_URL, "main", GENERATED_SHA));
        when(namingService.reserveNextTemplateName(eq(CHALLENGE_ID), any()))
                .thenReturn("add-two-numbers-professor-2");

        job.run(CHALLENGE_ID);

        var commands = org.mockito.ArgumentCaptor.forClass(
                ar.edu.utn.frc.tup.p4.workspace.domain.CreateTemplateCommand.class);
        verify(provider, org.mockito.Mockito.times(2)).createTemplateRepository(eq(globalConfig), commands.capture());
        assertThat(commands.getAllValues()).extracting(
                ar.edu.utn.frc.tup.p4.workspace.domain.CreateTemplateCommand::repositoryName)
                .containsExactly("challenge-1-template", "add-two-numbers-professor-2");
        verify(namingService).reserveNextTemplateName(eq(CHALLENGE_ID),
                argThat(names -> names.contains("challenge-1-template")));
    }

    @Test
    void protectedMainContentNeverBecomesReady() {
        doThrow(new WorkspaceNotConfiguredException("The main template branch contains protected paths"))
                .when(workspaceService).verifySanitizedTemplateMain(globalConfig.asCourseConfig(), GENERATED_URL,
                        GENERATED_SHA);

        job.run(CHALLENGE_ID);

        verify(repository, never()).markProvisioned(any(), any(), any(), any(), any(), any(), any(), any(), any());
        verify(repository).markFailed(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.FAILED), anyString(), eq("PRACTICAL_WORKSPACE_NOT_CONFIGURED"), eq(NOW));
    }

    @Test
    void aTruncatedTemplateListingNeverBecomesReady() {
        doThrow(new ChallengeTemplateNotReadyException(
                "The repository tree listing is truncated and cannot be read completely"))
                .when(workspaceService).verifySanitizedTemplateMain(globalConfig.asCourseConfig(), GENERATED_URL,
                        GENERATED_SHA);

        job.run(CHALLENGE_ID);

        verify(repository, never()).markProvisioned(any(), any(), any(), any(), any(), any(), any(), any(), any());
        verify(repository).markFailed(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.FAILED), anyString(), eq("PRACTICAL_TEMPLATE_NOT_READY"), eq(NOW));
    }

    @Test
    void aTransientCertificationFailureIsRetriedWithoutMarkingReady() {
        doThrow(new ProviderTransientException("readback timed out"))
                .when(workspaceService).verifySanitizedTemplateMain(globalConfig.asCourseConfig(), GENERATED_URL,
                        GENERATED_SHA);

        job.run(CHALLENGE_ID);

        verify(repository, never()).markProvisioned(any(), any(), any(), any(), any(), any(), any(), any(), any());
        verify(repository).releaseForRetry(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING), anyString(),
                eq("SERVICE_UNAVAILABLE"), eq(NOW.plus(Duration.ofSeconds(2))), eq(NOW));
    }

    @Test
    void losingTheLeaseDuringCertificationCannotPublishTheCertificate() {
        org.mockito.Mockito.doAnswer(invocation -> {
            when(repository.renewClaim(any(), any(), any(), any())).thenReturn(0);
            return null;
        }).when(workspaceService).verifySanitizedTemplateMain(globalConfig.asCourseConfig(), GENERATED_URL,
                        GENERATED_SHA);

        job.run(CHALLENGE_ID);

        verify(repository, never()).markProvisioned(any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void doesNothingWhenTheRowIsNotClaimable() {
        when(repository.claimForProvisioning(any(), any(), any(), any(), any(), anyInt())).thenReturn(0);

        job.run(CHALLENGE_ID);

        verifyNoInteractions(providerFactory);
        verify(repository, never()).markProvisioned(any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void aTransientFailureSchedulesTheNextAttemptWithCappedBackoff() {
        when(provider.createTemplateRepository(eq(globalConfig), any()))
                .thenThrow(new ProviderTransientException("provider is down"));

        job.run(CHALLENGE_ID);

        verify(repository).releaseForRetry(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING), anyString(),
                eq("SERVICE_UNAVAILABLE"), eq(NOW.plus(Duration.ofSeconds(2))), eq(NOW));
        verify(repository, never()).markFailed(any(), any(), any(), any(), any(), any());
    }

    @Test
    void theBackoffNeverExceedsItsCap() {
        properties.setInitialBackoff(Duration.ofSeconds(10));
        properties.setMaxBackoff(Duration.ofSeconds(15));

        assertThat(job.backoff(1, 0)).isEqualTo(Duration.ofSeconds(10));
        assertThat(job.backoff(2, 0)).isEqualTo(Duration.ofSeconds(15));
        assertThat(job.backoff(5, 0)).isEqualTo(Duration.ofSeconds(15));
    }

    @Test
    void theBackoffHonoursARateLimitHintThatIsLongerThanTheCap() {
        assertThat(job.backoff(1, 90)).isEqualTo(Duration.ofSeconds(90));
    }

    @Test
    void runningOutOfAttemptsMarksTheRowFailed() {
        properties.setMaxAttempts(1);
        when(provider.createTemplateRepository(eq(globalConfig), any()))
                .thenThrow(new ProviderTransientException("provider is down"));

        job.run(CHALLENGE_ID);

        verify(repository).markFailed(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.FAILED), anyString(), eq("SERVICE_UNAVAILABLE"), eq(NOW));
        verify(repository, never()).releaseForRetry(any(), any(), any(), any(), any(), any());
    }

    @Test
    void aPermanentFailureMarksTheRowFailedImmediately() {
        when(provider.createTemplateRepository(eq(globalConfig), any()))
                .thenThrow(new ProviderClientException("refused"));

        job.run(CHALLENGE_ID);

        verify(repository).markFailed(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.FAILED), anyString(), eq("BAD_GATEWAY"), eq(NOW));
    }

    @Test
    void aMissingSnapshotLeavesTheBaselineUnknown() {
        when(snapshots.snapshotForType(any(ChallengeType.class), any(ProgrammingLanguage.class),
                nullable(UUID.class)))
                .thenThrow(new TemplateSnapshotNotFoundException("no snapshot"));

        job.run(CHALLENGE_ID);

        verifyMarkedReady(null);
    }

    @Test
    void aDifferentGeneratedTreeReportsTheBaselineAsAMismatch() {
        when(snapshots.snapshotForType(any(ChallengeType.class), any(ProgrammingLanguage.class),
                nullable(UUID.class)))
                .thenReturn(new TemplateSnapshot("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "https://git.test/org/base-template",
                        "other-tree", List.of(new WorkspaceFile("README.md", "# Base"))));

        job.run(CHALLENGE_ID);

        verifyMarkedReady(false);
    }

    @Test
    void anUnknownChallengeTypeLeavesTheBaselineUnknown() {
        challenge = PracticalChallengeEntity.builder()
                .id(CHALLENGE_ID)
                .challengeType(ChallengeTypeEntity.builder().id("not-a-type").build())
                .repositoryUrl("org/unknown-template")
                .courseId("course-1")
                .provisioningStatus(ProvisioningStatus.PROVISIONING)
                .provisioningAttempts(1)
                .build();
        when(repository.findByIdWithCatalog(CHALLENGE_ID)).thenReturn(Optional.of(challenge));

        job.run(CHALLENGE_ID);

        verify(snapshots, never()).snapshotForType(any(ChallengeType.class), any(ProgrammingLanguage.class),
                nullable(UUID.class));
        verifyMarkedReady(null);
    }

    @Test
    void aMissingRepositoryUrlAfterGenerationIsAPermanentFailure() {
        when(provider.createTemplateRepository(eq(globalConfig), any()))
                .thenReturn(new WorkspaceRepository("repo-1", GENERATED_URL, "main", " "));

        job.run(CHALLENGE_ID);

        verify(repository).markFailed(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.FAILED), anyString(), eq("PRACTICAL_WORKSPACE_NOT_CONFIGURED"), eq(NOW));
    }

    @Test
    void anUnexpectedFailureNeverEscapesTheJob() {
        when(repository.claimForProvisioning(any(), any(), any(), any(), any(), anyInt()))
                .thenThrow(new IllegalStateException("database is gone"));

        assertThatCode(() -> job.run(CHALLENGE_ID)).doesNotThrowAnyException();
    }

    @Test
    void aRowThatLeftProvisioningWhileItRanIsLeftAlone() {
        when(repository.markProvisioned(any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(0);

        assertThatCode(() -> job.run(CHALLENGE_ID)).doesNotThrowAnyException();

        verify(repository, never()).releaseForRetry(any(), any(), any(), any(), any(), any());
        verify(repository, never()).markFailed(any(), any(), any(), any(), any(), any());
    }

    @Test
    void aRunThatLostItsLeaseStopsBeforeTouchingTheProviderAndWritesNothing() {
        when(repository.renewClaim(any(), any(), any(), any())).thenReturn(0);

        job.run(CHALLENGE_ID);

        verify(provider, never()).createTemplateRepository(any(OrganizationGitRepositoryConfig.class), any());
        verify(repository, never()).markProvisioned(any(), any(), any(), any(), any(), any(), any(), any(), any());
        verify(repository, never()).markFailed(any(), any(), any(), any(), any(), any());
        verify(repository, never()).releaseForRetry(any(), any(), any(), any(), any(), any());
    }

    @Test
    void aRunThatLostItsLeaseWhileFailingDoesNotRecordTheFailure() {
        when(provider.createTemplateRepository(eq(globalConfig), any()))
                .thenThrow(new ProviderClientException("refused"));
        when(repository.markFailed(any(), any(), any(), any(), any(), any())).thenReturn(0);

        assertThatCode(() -> job.run(CHALLENGE_ID)).doesNotThrowAnyException();

        verify(repository).markFailed(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.FAILED), anyString(), eq("BAD_GATEWAY"), eq(NOW));
    }

    @Test
    void everyFencedWriteCarriesTheTokenOfTheClaim() {
        when(repository.markProvisioned(any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(1);
        org.mockito.ArgumentCaptor<String> claimToken = org.mockito.ArgumentCaptor.forClass(String.class);
        org.mockito.ArgumentCaptor<String> renewToken = org.mockito.ArgumentCaptor.forClass(String.class);
        org.mockito.ArgumentCaptor<String> markToken = org.mockito.ArgumentCaptor.forClass(String.class);

        job.run(CHALLENGE_ID);

        verify(repository).claimForProvisioning(any(), any(), any(), any(), claimToken.capture(), anyInt());
        verify(repository, org.mockito.Mockito.atLeastOnce())
                .renewClaim(any(), any(), renewToken.capture(), any());
        verify(repository).markProvisioned(any(), any(), any(), any(), any(), any(), any(), markToken.capture(), any());
        assertThat(renewToken.getAllValues()).containsOnly(claimToken.getValue());
        assertThat(markToken.getValue()).isEqualTo(claimToken.getValue());
    }

    @Test
    void certifiesAndPersistsTheSanitizedHeadInsteadOfTheGeneratedHead() {
        when(sanitizer.sanitize(eq(provider), eq(globalConfig.asCourseConfig()), eq(GENERATED_URL), any()))
                .thenReturn(new SanitizedTemplate("sanitized-head", "preserved-tests"));
        when(provider.resolveRef(globalConfig.asCourseConfig(), GENERATED_URL, "sanitized-head"))
                .thenReturn(new ResolvedGitRef("sanitized-head", "sanitized-tree"));

        job.run(CHALLENGE_ID);

        verify(workspaceService).verifySanitizedTemplateMain(globalConfig.asCourseConfig(), GENERATED_URL, "sanitized-head");
        verify(workspaceService, never()).verifySanitizedTemplateMain(globalConfig.asCourseConfig(), GENERATED_URL, GENERATED_SHA);
        verify(repository).markProvisioned(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.READY), eq(GENERATED_URL), eq("sanitized-head"), eq(false),
                eq("preserved-tests"), anyString(), eq(NOW));
    }

    @Test
    void failedPreservationCannotCertifyOrMarkReady() {
        when(sanitizer.sanitize(eq(provider), eq(globalConfig.asCourseConfig()), eq(GENERATED_URL), any()))
                .thenThrow(new ProviderTransientException("private tests could not be preserved"));
        job.run(CHALLENGE_ID);
        verifyNoInteractions(workspaceService);
        verify(repository, never()).markProvisioned(any(), any(), any(), any(), any(), any(), any(), any(), any());
        verify(repository).releaseForRetry(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING), anyString(),
                eq("SERVICE_UNAVAILABLE"), any(), eq(NOW));
    }

    private void verifyMarkedReady(Boolean baselineMatches) {
        verify(repository).markProvisioned(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.READY), eq(GENERATED_URL), eq(GENERATED_SHA), eq(baselineMatches),
                eq("tests-sha"), anyString(), eq(NOW));
    }

    @Test
    void javascriptProvisioningUsesItsLanguageBaseAndSnapshot() {
        var language = ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.JAVASCRIPT;
        var row = ar.edu.utn.frc.tup.p4.entities.LanguageEntity.builder().name(language.name()).build();
        var profile = ar.edu.utn.frc.tup.p4.entities.ProfileEntity.builder().language(row).build();
        var type = ChallengeTypeEntity.builder().id("javascript-algorithms-auto-tests-v1").profile(profile).build();
        challenge = PracticalChallengeEntity.builder().id(CHALLENGE_ID).organizationId(ORGANIZATION)
                .challengeType(type).courseId("course-1")
                .repositoryUrl("org/javascript-template").provisioningStatus(ProvisioningStatus.PROVISIONING).provisioningAttempts(1).creationDatetime(NOW).build();
        when(repository.findByIdWithCatalog(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        when(baseTemplateResolver.resolve(null, null, null, null, language,
                ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind.NONE))
                .thenReturn(new ResolvedBaseTemplate("org/base-template-javascript", null));
        when(snapshots.snapshotForType(eq(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS), eq(language),
                eq(ORGANIZATION)))
                .thenReturn(new TemplateSnapshot("js-base", "org/base-template-javascript", "generated-tree", List.of()));

        job.run(CHALLENGE_ID);

        var command = org.mockito.ArgumentCaptor.forClass(ar.edu.utn.frc.tup.p4.workspace.domain.CreateTemplateCommand.class);
        verify(provider).createTemplateRepository(eq(globalConfig), command.capture());
        assertThat(command.getValue().baseTemplateRepository()).isEqualTo("org/base-template-javascript");
        verifyMarkedReady(true);
    }

    @Test
    void javaFrontendProvisioningComparesTheCompositeSnapshot() {
        ChallengeTypeEntity type = ChallengeTypeEntity.builder()
                .id("java-algorithms-auto-tests-angular-v1")
                .frontendKind(FrontendKind.ANGULAR).build();
        challenge = PracticalChallengeEntity.builder().id(CHALLENGE_ID).organizationId(ORGANIZATION)
                .challengeType(type)
                .repositoryUrl("org/challenge-1-template")
                .courseId("course-1").provisioningStatus(ProvisioningStatus.PROVISIONING)
                .provisioningAttempts(1).creationDatetime(NOW).build();
        when(repository.findByIdWithCatalog(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        when(baseTemplateResolver.resolveSelectedFrontend(null, null, null, null, ProgrammingLanguage.JAVA,
                FrontendKind.ANGULAR))
                .thenReturn(new ResolvedBaseTemplate("org/base-template-java-angular", null));
        when(snapshots.snapshotForChallengeType(eq(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS),
                eq(type), eq(ProgrammingLanguage.JAVA), eq(ORGANIZATION)))
                .thenReturn(new TemplateSnapshot("angular-base", "org/base-template-java-angular",
                        "generated-tree", List.of()));

        job.run(CHALLENGE_ID);

        var command = org.mockito.ArgumentCaptor.forClass(
                ar.edu.utn.frc.tup.p4.workspace.domain.CreateTemplateCommand.class);
        verify(provider).createTemplateRepository(eq(globalConfig), command.capture());
        assertThat(command.getValue().baseTemplateRepository()).isEqualTo("org/base-template-java-angular");
        verifyMarkedReady(true);
    }

    private void asAngularComposite() {
        ChallengeTypeEntity type = ChallengeTypeEntity.builder()
                .id("csharp-algorithms-auto-tests-angular-v1")
                .frontendKind(FrontendKind.ANGULAR).build();
        challenge = PracticalChallengeEntity.builder().id(CHALLENGE_ID).organizationId(ORGANIZATION)
                .challengeType(type)
                .repositoryUrl("org/challenge-1-template")
                .courseId("course-1").provisioningStatus(ProvisioningStatus.PROVISIONING)
                .provisioningAttempts(1).creationDatetime(NOW).build();
        when(repository.findByIdWithCatalog(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        when(baseTemplateResolver.resolveSelectedFrontend(null, null, null, null, ProgrammingLanguage.JAVA,
                FrontendKind.ANGULAR))
                .thenReturn(new ResolvedBaseTemplate("org/base-template-csharp-angular", null));
        when(snapshots.snapshotForChallengeType(eq(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS),
                eq(type), eq(ProgrammingLanguage.JAVA), eq(ORGANIZATION)))
                .thenReturn(new TemplateSnapshot("angular-base", "org/base-template-csharp-angular",
                        "generated-tree", List.of()));
    }

    @Test
    void aCompositeWhoseTestsBranchLacksThePrivateFilesFailsInsteadOfBecomingReady() {
        asAngularComposite();
        when(workspaceService.missingContentOf(eq(challenge), any(), any()))
                .thenReturn(List.of("tests/grading.yml", "tests/hidden/HiddenTests.csproj", "src/Main.cs"));

        job.run(CHALLENGE_ID);

        verify(repository).markFailed(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.FAILED), anyString(), eq("PRACTICAL_WORKSPACE_NOT_CONFIGURED"), eq(NOW));
        verify(repository, never()).markProvisioned(any(), any(), any(), any(), any(), any(), any(), any(), any());
        verify(repository, never()).releaseForRetry(any(), any(), any(), any(), any(), any());
    }

    @Test
    void aCompositeWhoseTestsBranchHasThePrivateFilesStaysReady() {
        asAngularComposite();
        when(workspaceService.missingContentOf(eq(challenge), any(), any())).thenReturn(List.of("src/Main.cs"));

        job.run(CHALLENGE_ID);

        verify(repository).markProvisioned(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.READY), eq(GENERATED_URL), eq(GENERATED_SHA), eq(true), eq("tests-sha"),
                anyString(), eq(NOW));
        verify(repository, never()).markFailed(any(), any(), any(), any(), any(), any());
    }

    @Test
    void aTemplateWithoutAFrontendIsNotCheckedForPrivateFiles() {
        job.run(CHALLENGE_ID);

        verify(workspaceService, never()).missingContentOf(any(), any(), any());
    }

    @Test
    void aBaseThatShipsATestsBranchMakesTheAdapterWaitForItsCopy() {
        when(provider.resolveRef(globalConfig.asCourseConfig(), "https://git.test/org/base-template", "tests"))
                .thenReturn(new ResolvedGitRef("base-tests", "base-tests-tree"));

        job.run(CHALLENGE_ID);

        var command = org.mockito.ArgumentCaptor.forClass(
                ar.edu.utn.frc.tup.p4.workspace.domain.CreateTemplateCommand.class);
        verify(provider).createTemplateRepository(eq(globalConfig), command.capture());
        assertThat(command.getValue().awaitTestsBranch()).isTrue();
    }

    @Test
    void aBaseWithoutATestsBranchStillGetsItCreatedFromMain() {
        when(provider.resolveRef(globalConfig.asCourseConfig(), "https://git.test/org/base-template", "tests"))
                .thenThrow(new ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderNotFoundException("no tests"));

        job.run(CHALLENGE_ID);

        var command = org.mockito.ArgumentCaptor.forClass(
                ar.edu.utn.frc.tup.p4.workspace.domain.CreateTemplateCommand.class);
        verify(provider).createTemplateRepository(eq(globalConfig), command.capture());
        assertThat(command.getValue().awaitTestsBranch()).isFalse();
        verify(provider).ensureBranch(globalConfig.asCourseConfig(), GENERATED_URL, "tests", "main");
    }

    @Test
    void aTestsBranchThatNeverAppearsIsRetryableAndNeverCreatedFromMain() {
        when(provider.resolveRef(globalConfig.asCourseConfig(), "https://git.test/org/base-template", "tests"))
                .thenReturn(new ResolvedGitRef("base-tests", "base-tests-tree"));
        when(provider.createTemplateRepository(eq(globalConfig), any())).thenThrow(
                new ProviderTransientException("The tests branch of the base template was not copied in time"));

        job.run(CHALLENGE_ID);

        verify(provider, never()).ensureBranch(any(), any(), any(), any());
        verify(repository).releaseForRetry(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING), anyString(),
                eq("SERVICE_UNAVAILABLE"), any(), eq(NOW));
        verify(repository, never()).markFailed(any(), any(), any(), any(), any(), any());
    }

    @Test
    void aVariantUsesTheHeadsReturnedByThePoolBaseCopier() {
        asVariant();
        when(copier.copy(eq(challenge), eq(provider), eq(globalConfig.asCourseConfig()), eq(GENERATED_URL), any()))
                .thenReturn(new PoolBaseContentCopier.CopiedRefs("copied-main", "copied-tests", false));
        when(repository.markProvisioned(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.READY), eq(GENERATED_URL), eq("copied-main"), eq(false), eq("copied-tests"),
                anyString(), eq(NOW))).thenReturn(1);

        job.run(CHALLENGE_ID);

        verify(copier).copy(eq(challenge), eq(provider), eq(globalConfig.asCourseConfig()), eq(GENERATED_URL), any());
        verifyNoInteractions(snapshots);
        verify(repository).markProvisioned(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.READY), eq(GENERATED_URL), eq("copied-main"), eq(false), eq("copied-tests"),
                anyString(), eq(NOW));
    }

    @Test
    void aPoolBaseRowNeverCallsThePoolBaseCopier() {
        job.run(CHALLENGE_ID);

        verifyNoInteractions(copier);
        verifyMarkedReady(true);
    }

    @Test
    void aCopierThatLostTheLeaseLeavesTheRowUnmarked() {
        asVariant();
        when(copier.copy(any(), any(), any(), any(), any())).thenReturn(null);

        job.run(CHALLENGE_ID);

        verify(repository, never()).markProvisioned(any(), any(), any(), any(), any(), any(), any(), any(), any());
        verify(repository, never()).markFailed(any(), any(), any(), any(), any(), any());
        verify(repository, never()).releaseForRetry(any(), any(), any(), any(), any(), any());
    }

    @Test
    void aVariantReachingReadyRequestsItsBaselinesOnce() {
        asVariant();
        when(copier.copy(eq(challenge), eq(provider), eq(globalConfig.asCourseConfig()), eq(GENERATED_URL), any()))
                .thenReturn(new PoolBaseContentCopier.CopiedRefs("copied-main", "copied-tests", false));
        when(repository.markProvisioned(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.READY), eq(GENERATED_URL), eq("copied-main"), eq(false), eq("copied-tests"),
                anyString(), eq(NOW))).thenReturn(1);

        job.run(CHALLENGE_ID);

        verify(events).publishEvent(new TemplateCommittedEvent(CHALLENGE_ID));
    }

    @Test
    void aPoolBaseReachingReadyRequestsItsBaselinesOnce() {
        when(repository.markProvisioned(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.READY), eq(GENERATED_URL), eq(GENERATED_SHA), eq(true), eq("tests-sha"), anyString(), eq(NOW)))
                .thenReturn(1);
        job.run(CHALLENGE_ID);

        // A bug-fixing or refactoring base has no baseline run until this event; without it attempts stay refused.
        verifyMarkedReady(true);
        verify(events).publishEvent(new TemplateCommittedEvent(CHALLENGE_ID));
        verify(events, times(1)).publishEvent(any(Object.class));
    }

    @Test
    void aFailingBaselineRequestNeverUndoesTheReadyPoolBase() {
        when(repository.markProvisioned(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.READY), eq(GENERATED_URL), eq(GENERATED_SHA), eq(true), eq("tests-sha"), anyString(), eq(NOW)))
                .thenReturn(1);
        doThrow(new IllegalStateException("broker down")).when(events).publishEvent(any(Object.class));

        assertThatCode(() -> job.run(CHALLENGE_ID)).doesNotThrowAnyException();

        verifyMarkedReady(true);
        verify(repository, never()).markFailed(any(), any(), any(), any(), any(), any());
        verify(repository, never()).releaseForRetry(any(), any(), any(), any(), any(), any());
    }

    @Test
    void aVariantWhoseRowMovedOnRequestsNoBaselines() {
        asVariant();
        when(copier.copy(any(), any(), any(), any(), any()))
                .thenReturn(new PoolBaseContentCopier.CopiedRefs("copied-main", "copied-tests", false));
        when(repository.markProvisioned(any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(0);

        job.run(CHALLENGE_ID);

        verifyNoInteractions(events);
    }

    @Test
    void aFailingBaselineRequestNeverUndoesTheReadyVariant() {
        asVariant();
        when(copier.copy(eq(challenge), eq(provider), eq(globalConfig.asCourseConfig()), eq(GENERATED_URL), any()))
                .thenReturn(new PoolBaseContentCopier.CopiedRefs("copied-main", "copied-tests", false));
        when(repository.markProvisioned(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.READY), eq(GENERATED_URL), eq("copied-main"), eq(false), eq("copied-tests"),
                anyString(), eq(NOW))).thenReturn(1);
        doThrow(new IllegalStateException("broker down")).when(events).publishEvent(any(Object.class));

        assertThatCode(() -> job.run(CHALLENGE_ID)).doesNotThrowAnyException();

        verify(repository, never()).markFailed(any(), any(), any(), any(), any(), any());
        verify(repository, never()).releaseForRetry(any(), any(), any(), any(), any(), any());
    }

    @Test
    void aReadyTemplateSeedsItsLedgerBaselineWithItsMainAndTestsShasBeforeItIsAnnounced() {
        certifyHexShas();

        job.run(CHALLENGE_ID);

        // A challenge that is never saved from the editor has no ledger version otherwise, and its freeze is refused.
        var ordered = inOrder(repository, templateWriteCoordinator, workspaceService);
        ordered.verify(repository).markProvisioned(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.READY), eq(GENERATED_URL), eq(MAIN_SHA), any(), eq(TESTS_SHA), anyString(),
                eq(NOW));
        ordered.verify(templateWriteCoordinator).recordProvisionedBaseline(CHALLENGE_ID,
                new TemplateRefMap(Map.of("refs/heads/main", MAIN_SHA, "refs/heads/tests", TESTS_SHA)));
        ordered.verify(workspaceService).announceGeneratedContent(CHALLENGE_ID, MAIN_SHA);
    }

    @Test
    void aReadyTemplateWithoutATestsShaRecordsOnlyItsMainBranch() {
        certifyHexShas();
        when(sanitizer.sanitize(eq(provider), eq(globalConfig.asCourseConfig()), eq(GENERATED_URL), any()))
                .thenReturn(new SanitizedTemplate(MAIN_SHA, null));
        when(repository.markProvisioned(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.READY), eq(GENERATED_URL), eq(MAIN_SHA), any(), isNull(), anyString(), eq(NOW)))
                .thenReturn(1);

        job.run(CHALLENGE_ID);

        verify(templateWriteCoordinator).recordProvisionedBaseline(CHALLENGE_ID,
                new TemplateRefMap(Map.of("refs/heads/main", MAIN_SHA)));
    }

    @Test
    void aFailingLedgerBaselineNeverUndoesTheReadyRow() {
        certifyHexShas();
        doThrow(new IllegalStateException("database unavailable")).when(templateWriteCoordinator)
                .recordProvisionedBaseline(any(), any());

        assertThatCode(() -> job.run(CHALLENGE_ID)).doesNotThrowAnyException();

        // The row is already READY and committed; the announcement still goes out and nothing is released or failed.
        verify(workspaceService).announceGeneratedContent(CHALLENGE_ID, MAIN_SHA);
        verify(repository, never()).releaseForRetry(any(), any(), any(), any(), any(), any());
        verify(repository, never()).markFailed(any(), any(), any(), any(), any(), any());
    }

    /**
     * Certifies the template with full commit shas, which the ledger requires, and marks the row READY with them.
     */
    private void certifyHexShas() {
        when(provider.resolveRef(globalConfig.asCourseConfig(), GENERATED_URL, MAIN_SHA))
                .thenReturn(new ResolvedGitRef(MAIN_SHA, "generated-tree"));
        when(sanitizer.sanitize(eq(provider), eq(globalConfig.asCourseConfig()), eq(GENERATED_URL), any()))
                .thenReturn(new SanitizedTemplate(MAIN_SHA, TESTS_SHA));
        when(repository.markProvisioned(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.READY), eq(GENERATED_URL), eq(MAIN_SHA), any(), eq(TESTS_SHA), anyString(),
                eq(NOW))).thenReturn(1);
    }

    private void asVariant() {
        challenge = PracticalChallengeEntity.builder()
                .id(CHALLENGE_ID)
                .challengeId(BASE_ID)
                .challengeType(ChallengeTypeEntity.builder().id(TYPE_ID).build())
                .repositoryUrl("org/challenge-1-template")
                .courseId("course-1")
                .provisioningStatus(ProvisioningStatus.PROVISIONING)
                .provisioningAttempts(1)
                .creationDatetime(NOW)
                .build();
        when(repository.findByIdWithCatalog(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
    }

}
