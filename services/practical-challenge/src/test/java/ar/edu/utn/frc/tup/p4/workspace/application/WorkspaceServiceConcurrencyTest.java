package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.dtos.AttemptCreateRequest;
import ar.edu.utn.frc.tup.p4.dtos.AttemptResponse;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeRequest;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeResponse;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enginestub.EngineStubDataResolver;
import ar.edu.utn.frc.tup.p4.enginestub.StubChallengeEngineClient;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.Difficulty;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.events.kafka.PlatformEventBusProperties;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptFreezeService;
import ar.edu.utn.frc.tup.p4.services.AttemptService;
import ar.edu.utn.frc.tup.p4.services.AttemptTemplateBindingService;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCatalog;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeService;
import ar.edu.utn.frc.tup.p4.workspace.application.port.BaseTemplateResolver;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ResolvedBaseTemplate;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitResult;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.users.StudentIdentityProviderConfiguration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Proves {@link WorkspaceService#sync} cannot lose a concurrent
 * {@link AttemptFreezeService#freeze}: both read the attempt row through a
 * pessimistic write lock, so the two transitions serialize instead of
 * interleaving. Before the fix, {@code sync()} read the row unlocked; a
 * freeze that committed between that read and {@code sync()}'s own
 * {@code save()} was silently overwritten by Hibernate's full-row
 * {@code UPDATE}, reopening the race {@code FREEZE_STATE_ISSUE.md} closed
 * for the {@code submit()} pathway.
 */
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@Import({ar.edu.utn.frc.tup.p4.services.ChallengeLanguagePolicy.class, ar.edu.utn.frc.tup.p4.workspace.support.InlineProvisioningConfiguration.class, PracticalChallengeService.class, PracticalChallengeCatalog.class, ar.edu.utn.frc.tup.p4.services.ChallengeCompositionAvailability.class, AttemptService.class, ar.edu.utn.frc.tup.p4.services.ChallengePoolDrawService.class,
        ar.edu.utn.frc.tup.p4.services.AttemptReadAccessPolicy.class,
        AttemptTemplateBindingService.class,
        AttemptFreezeService.class, StubChallengeEngineClient.class, EngineStubDataResolver.class,
        WorkspaceGitProperties.class, EventPublisher.class, PlatformEventBusProperties.class,
        WorkspaceAttemptGuard.class, WorkspaceRetryPolicy.class, WorkspaceService.class,
        TeachingCourseAccessPolicy.class, ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy.class, ar.edu.utn.frc.tup.p4.services.RequestTeachingMemberships.class, StudentIdentityProviderConfiguration.class,
        ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry.class,
        ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule.class})
class WorkspaceServiceConcurrencyTest {

    @MockitoBean
    private ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewSaveGuard previewGuard;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineService bugFixBaselines;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private ar.edu.utn.frc.tup.p4.services.EvaluationRubricService rubrics;

    @MockitoBean
    private ar.edu.utn.frc.tup.p4.events.kafka.PlatformEventOutboxService platformEventOutbox;

    @MockitoBean
    private TeachingMembershipPort teachingMembership;

    @MockitoBean
    private ar.edu.utn.frc.tup.p4.services.RepositoryNamingService namingService;

    @MockitoBean
    private ar.edu.utn.frc.tup.p4.workspace.application.port.ProfessorIdentityProvider professorIdentityProvider;


    private static final long TIMEOUT_SECONDS = 10L;

    private static final UUID TEST_ORGANIZATION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");

    private static final String STUDENT_ID = "student-1";

    @Autowired
    private PracticalChallengeService challengeService;

    @Autowired
    private AttemptService attemptService;

    @Autowired
    private AttemptFreezeService freezeService;

    @Autowired
    private WorkspaceService workspaceService;

    @Autowired
    private AttemptJpaRepository attemptRepository;

    @MockitoBean
    private GitProviderFactory providerFactory;

    @MockitoBean
    private ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCoordinator templateWriteCoordinator;

    @MockitoBean
    private ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefReader templateRefReader;

    @MockitoBean
    private CourseGitConfigPort courseGitConfigPort;

    @MockitoBean
    private OrganizationAccess organizationAccess;

    @MockitoBean
    private ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort
            organizationGitRepositoryConfigPort;

    @MockitoBean
    private ar.edu.utn.frc.tup.p4.services.PoolVariantEvaluationConfigCopier poolVariantEvaluationConfigCopier;

    @MockitoBean
    private BaseTemplateResolver baseTemplateResolver;

    @MockitoBean
    private ar.edu.utn.frc.tup.p4.motor.MotorAuthoringVerificationPort motorAuthoringVerifier;

    @MockitoBean
    private ar.edu.utn.frc.tup.p4.motor.MotorAuthoringContextPort motorAuthoringContext;

    private GitProviderPort provider;

    private String certifiedTemplateCommitSha;

    @BeforeEach
    void stubsTheWorkspaceSeams() {
        when(organizationAccess.organizationForNewChallenge()).thenReturn(TEST_ORGANIZATION_ID);
        when(professorIdentityProvider.professorIdentityFor(any())).thenReturn(
                new ar.edu.utn.frc.tup.p4.workspace.domain.ProfessorIdentity(
                        "teacher-login", "teacher@example.edu"));
        when(professorIdentityProvider.professorIdentityFor(any(), any())).thenReturn(
                new ar.edu.utn.frc.tup.p4.workspace.domain.ProfessorIdentity(
                        "teacher-login", "teacher@example.edu"));
        when(namingService.reserveTemplateName(any(), any(), any()))
                .thenReturn("add-two-numbers-teacher-login");
        when(namingService.reserveAttemptName(any(), any(), any(), any()))
                .thenAnswer(invocation -> new ar.edu.utn.frc.tup.p4.workspace.domain.AttemptRepositoryName(
                        "add-two-numbers-teacher-login-" + invocation.getArgument(3) + "-1", 1));
        provider = mock(GitProviderPort.class);
        when(templateRefReader.readBranchRefs(any())).thenReturn(
                ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefMap.empty());
        when(templateWriteCoordinator.acquire(any(), any(), any())).thenAnswer(invocation ->
                new ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteLease(
                        java.util.UUID.randomUUID(), invocation.getArgument(0), invocation.getArgument(1),
                        "token", Instant.now().plusSeconds(300)));
        when(templateWriteCoordinator.renew(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(provider.resolveRef(any(), any(), any())).thenAnswer(invocation ->
                new ar.edu.utn.frc.tup.p4.workspace.domain.ResolvedGitRef(
                        "main".equals(invocation.getArgument(2)) ? "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
                                : invocation.getArgument(2), "fixture-tree"));
        when(providerFactory.getProvider(any())).thenReturn(provider);
        when(provider.createTemplateRepository(
                any(ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig.class), any()))
                .thenReturn(new WorkspaceRepository("template-1", "https://git.test/org/template", "main", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"));
        when(provider.getFiles(any(), any(), any(), anyBoolean())).thenReturn(List.of());
        when(provider.getRepositoryFiles(any(), any(), any())).thenReturn(List.of());
        when(provider.getRepositoryFiles(any(), any(), eq("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")))
                .thenReturn(List.of(new WorkspaceFile("README.md", "Public template scaffold")));
        org.mockito.Mockito.doNothing().when(provider).ensureBranch(any(), any(), any(), any());
        when(provider.commitCode(any(), any(), any())).thenAnswer(invocation -> {
            CommitCommand command = invocation.getArgument(2, CommitCommand.class);
            return command == null ? null : commitResult(command);
        });
        when(provider.getOrCreateStudentRepository(any(), any()))
                .thenReturn(new WorkspaceRepository("student-1", "https://git.test/org/student", "main",
                        "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"));
        when(provider.getOrCreateStudentRepository(any(), any(), any(), any()))
                .thenReturn(new WorkspaceRepository("student-1", "https://git.test/org/student", "main",
                        "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"));
        when(provider.verifyTemplateSnapshot(any(), any(), any(), any())).thenAnswer(invocation ->
                new ar.edu.utn.frc.tup.p4.workspace.domain.VerifiedTemplateSnapshot(
                        invocation.getArgument(3), invocation.getArgument(3), "fixture-tree"));
        when(provider.verifyTemplateSnapshot(any(), any(), any(), any(), any())).thenAnswer(invocation ->
                new ar.edu.utn.frc.tup.p4.workspace.domain.VerifiedTemplateSnapshot(
                        invocation.getArgument(4), invocation.getArgument(4), "fixture-tree"));
        when(courseGitConfigPort.findByCourseId(any())).thenReturn(Optional.of(
                new GitCourseConfig(GitProviderType.GITHUB, "org", "https://api.github.com")));
        when(courseGitConfigPort.findByCohortId(any())).thenReturn(Optional.of(
                new GitCourseConfig(GitProviderType.GITHUB, "org", "https://api.github.com")));
        when(courseGitConfigPort.findByCohortId(any(), any())).thenReturn(Optional.of(
                new GitCourseConfig(GitProviderType.GITHUB, "org", "https://api.github.com")));
        when(baseTemplateResolver.resolve(any(), any(), any(), any(), any(), any()))
                .thenAnswer(invocation -> new ResolvedBaseTemplate(
                        invocation.getArgument(0), invocation.getArgument(1)));
        when(organizationGitRepositoryConfigPort.resolve(any())).thenReturn(
                new ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig(GitProviderType.GITHUB,
                        "org", java.net.URI.create("https://api.github.com"), 42L));
        when(baseTemplateResolver.resolve(any(), any(), any(), any(), any())).thenAnswer(invocation ->
                new ResolvedBaseTemplate(invocation.getArgument(0), certifiedTemplateCommitSha));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void syncCannotOverwriteAConcurrentFreeze() throws Exception {
        String attemptId = startAnAttempt();
        when(provider.commitCode(any(), any(), any())).thenAnswer(invocation ->
                commitResult(invocation.getArgument(2, CommitCommand.class), "sync-sha"));

        CyclicBarrier bothReady = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<String> syncCall = () -> {
                bothReady.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
                try {
                    workspaceService.sync(attemptId, STUDENT_ID,
                            List.of(new WorkspaceFile("template/Main.java", "code")));
                    return "synced";
                } catch (RepositoryConflictException ex) {
                    return "sync-rejected";
                }
            };
            Callable<String> freezeCall = () -> {
                bothReady.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
                freezeService.freeze(attemptId, "frozen-sha");
                return "frozen";
            };

            Future<String> syncOutcome = pool.submit(syncCall);
            Future<String> freezeOutcome = pool.submit(freezeCall);

            assertThat(freezeOutcome.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo("frozen");
            assertThat(syncOutcome.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isIn("synced", "sync-rejected");

            // Regardless of which transaction won the row lock first, the freeze
            // must never be silently reverted by sync()'s own save: this is the
            // exact lost-update this test guards against.
            AttemptEntity persisted = attemptRepository.findById(attemptId).orElseThrow();
            assertThat(persisted.getSubmissionDatetime()).isNotNull();
            assertThat(persisted.getSubmittedSha()).isEqualTo("frozen-sha");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentSyncsNeverInterleaveTheirCommitAndWriteBack() throws Exception {
        String attemptId = startAnAttempt();
        List<String> timeline = new CopyOnWriteArrayList<>();
        AtomicInteger commitCalls = new AtomicInteger();
        when(provider.commitCode(any(), any(), any())).thenAnswer(invocation -> {
            List<WorkspaceFile> files = invocation.getArgument(2, CommitCommand.class).files();
            String label = files.get(0).content().endsWith("A") ? "A" : "B";
            timeline.add("commit:" + label);
            return commitResult(invocation.getArgument(2, CommitCommand.class),
                    "sha-" + label + "-" + commitCalls.incrementAndGet());
        });

        CyclicBarrier bothReady = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Void> syncA = syncTask(attemptId, "code-A", "A", bothReady, timeline);
            Callable<Void> syncB = syncTask(attemptId, "code-B", "B", bothReady, timeline);

            Future<Void> outcomeA = pool.submit(syncA);
            Future<Void> outcomeB = pool.submit(syncB);
            outcomeA.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            outcomeB.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);

            // Whichever thread's commit runs second, it must start only after the
            // other thread's sync() has fully returned (commit AND write-back).
            // Before the fix, the in-process lock was released as soon as the
            // commit itself returned, so this could interleave as
            // [commit:A, commit:B, done:A, done:B] instead.
            int firstDone = Math.min(timeline.indexOf("done:A"), timeline.indexOf("done:B"));
            int secondCommit = Math.max(timeline.indexOf("commit:A"), timeline.indexOf("commit:B"));
            assertThat(timeline).containsExactlyInAnyOrder("commit:A", "done:A", "commit:B", "done:B");
            assertThat(secondCommit).isGreaterThan(firstDone);

            AttemptEntity persisted = attemptRepository.findById(attemptId).orElseThrow();
            assertThat(persisted.getHeadSha()).isIn("sha-A-1", "sha-A-2", "sha-B-1", "sha-B-2");
        } finally {
            pool.shutdownNow();
        }
    }

    private Callable<Void> syncTask(String attemptId, String content, String label, CyclicBarrier bothReady,
            List<String> timeline) {
        return () -> {
            bothReady.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            workspaceService.sync(attemptId, STUDENT_ID, List.of(new WorkspaceFile("template/Main.java", content)));
            timeline.add("done:" + label);
            return null;
        };
    }

    private String startAnAttempt() {
        certifiedTemplateCommitSha = "certified-template-sha";
        PracticalChallengeRequest challengeRequest = new PracticalChallengeRequest(
                UUID.randomUUID().toString(),
                "Add two numbers",
                "Read two numbers and print their sum.",
                Difficulty.BASIC,
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS,
                ProgrammingLanguage.JAVA,
                UUID.randomUUID().toString()
        );
        PracticalChallengeResponse challenge = challengeService.create(challengeRequest, "teacher-1");
        List<WorkspaceFile> completeTemplate = List.of(
                new WorkspaceFile("template/starter/Main.java", "class Main {}"),
                new WorkspaceFile("template/tests/public/SumaParesTest.java", "class SumaParesTest {}"));
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(List.of());
        when(provider.getRepositoryFiles(any(), any(), eq(certifiedTemplateCommitSha))).thenReturn(List.of(
                new WorkspaceFile("template/starter/Main.java", "class Main {}")));
        when(provider.getRepositoryFiles(any(), any(), eq("tests-sha"))).thenReturn(List.of(
                new WorkspaceFile("template/tests/public/SumaParesTest.java", "class SumaParesTest {}")));
        when(provider.getRepositoryFiles(any(), any(), eq("main"))).thenReturn(List.of());
        workspaceService.syncTemplate(challenge.getId(), "teacher-1", completeTemplate, List.of(), "Save content", null,
                java.util.Map.of("refs/heads/main", "0".repeat(40),
                        "refs/heads/tests", "0".repeat(40)));
        PracticalChallengeResponse certifiedChallenge = challengeService.findById(challenge.getId(), "teacher-1", false);
        assertThat(certifiedChallenge.getVersionCommitSha()).isEqualTo(certifiedTemplateCommitSha);
        AttemptResponse started = attemptService.start(
                new AttemptCreateRequest(UUID.randomUUID().toString(), challenge.getId(), STUDENT_ID, "0d4680bb-8249-4c33-b468-307b55bd0031", certifiedTemplateCommitSha),
                STUDENT_ID);
        attemptRepository.flush();
        return started.getId();
    }

    private CommitResult commitResult(CommitCommand command) {
        String sha = command.branch().equals("main") ? certifiedTemplateCommitSha : "tests-sha";
        return commitResult(command, sha);
    }

    private CommitResult commitResult(CommitCommand command, String sha) {
        return new CommitResult(sha, command.branch(), Instant.now());
    }
}
