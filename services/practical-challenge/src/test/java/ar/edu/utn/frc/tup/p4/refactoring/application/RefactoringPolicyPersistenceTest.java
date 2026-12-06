package ar.edu.utn.frc.tup.p4.refactoring.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.engine.Verdict;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.JavaScriptStaticAnalyzer;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.JavaStaticAnalyzer;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.RefactoringStaticAnalysis;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisReport;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineStatus;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringMetrics;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringSourceSet;
import ar.edu.utn.frc.tup.p4.refactoring.infrastructure.RefactoringBaselineEntity;
import ar.edu.utn.frc.tup.p4.refactoring.infrastructure.RefactoringBaselineRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.RequestTeachingMemberships;
import ar.edu.utn.frc.tup.p4.workspace.application.InlineTemplateSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RefactoringPolicyPersistenceTest {

    private static final String CHALLENGE_ID = "challenge-1";
    private static final String TEMPLATE = "a".repeat(40);
    private static final String TESTS = "b".repeat(40);

    private static final String POLICY = """
            schema_version: 1
            type: REFACTORING
            behavior:
              require_all_regression_tests_pass: true
            maintainability:
              require_improvement: true
              complexity:
                min_improvement_pct: 10
              style:
                max_regression_pct: 0
            """;

    @Mock
    private RefactoringBaselineRepository baselines;

    @Mock
    private PracticalChallengeJpaRepository challenges;

    @Mock
    private ObjectProvider<RefactoringBaselineRunner> runners;

    @Mock
    private WorkspaceService workspace;

    @Mock
    private ApplicationEventPublisher events;

    @Mock
    private PlatformTransactionManager transactionManager;

    private RefactoringBaselineService service;

    @BeforeEach
    void setUp() {
        service = new RefactoringBaselineService(baselines, challenges, runners, workspace,
                new RefactoringAnalyzer(new StaticAnalyzerRegistry()), events, transactionManager,
                new ChallengeAccessPolicy(new RequestTeachingMemberships(mock(TeachingMembershipPort.class))));
    }

    @Test
    void storesTheRawManifestAndItsSha256() {
        givenChallengeAndTemplate(POLICY);

        service.requestFor(CHALLENGE_ID);

        RefactoringBaselineEntity saved = savedBaseline();
        assertThat(saved.getPolicyJson()).isEqualTo(POLICY);
        assertThat(saved.getPolicyHash()).hasSize(64).matches("[0-9a-f]{64}");
        assertThat(saved.getLanguage()).isEqualTo("JAVA");
        assertThat(saved.getStyleChecks()).isNotBlank();
        assertThat(saved.getSourceHash()).hasSize(64).matches("[0-9a-f]{64}");
    }

    @Test
    void invalidPolicyProducesAnInvalidBaseline() {
        String invalid = POLICY.replace("type: REFACTORING", "type: BUG_FIXING");
        givenChallengeAndTemplate(invalid);

        service.requestFor(CHALLENGE_ID);

        RefactoringBaselineEntity saved = savedBaseline();
        assertThat(saved.getStatus()).isEqualTo(BaselineStatus.INVALID);
        assertThat(saved.getReason()).contains("policy");
    }

    @Test
    void missingPolicyProducesAnInvalidBaseline() {
        givenChallengeAndTemplate(null);

        service.requestFor(CHALLENGE_ID);

        RefactoringBaselineEntity saved = savedBaseline();
        assertThat(saved.getStatus()).isEqualTo(BaselineStatus.INVALID);
        assertThat(saved.getReason()).contains("policy");
    }

    @Test
    void readsThePolicyFromTheMainBranchWhenTheEditorStoresItThere() {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(challenge()));
        when(baselines.findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaOrderByRequestedAtDesc(CHALLENGE_ID, TEMPLATE, TESTS)).thenReturn(Optional.empty());
        when(baselines.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        // Provisioning copies the protected main files to the tests branch, which is what grading pins.
        when(workspace.readInlineTemplate(CHALLENGE_ID, TEMPLATE, TESTS)).thenReturn(new InlineTemplateSnapshot(
                TEMPLATE,
                List.of(new WorkspaceFile("template/src/main/java/ar/edu/utn/Main.java",
                                "class Main { int add(int a, int b) { return a + b; } }"),
                        new WorkspaceFile("template/src/test/java/ar/edu/utn/hidden/RefactoringTest.java",
                                "class RefactoringTest {}"),
                        new WorkspaceFile("template/tests/refactoring.yml", POLICY)),
                List.of(new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/RefactoringTest.java",
                        "class RefactoringTest {}"))));
        when(workspace.missingContentAt(any(), eq(TEMPLATE), eq(TESTS)))
                .thenReturn(List.of());

        service.requestFor(CHALLENGE_ID);

        RefactoringBaselineEntity saved = savedBaseline();
        assertThat(saved.getStatus()).isEqualTo(BaselineStatus.PENDING);
        assertThat(saved.getPolicyJson()).isEqualTo(POLICY);
    }

    @Test
    void visibleTestsOnMainDoNotCountAsTheHiddenSuite() {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(challenge()));
        when(baselines.findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaOrderByRequestedAtDesc(CHALLENGE_ID, TEMPLATE, TESTS)).thenReturn(Optional.empty());
        when(baselines.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(workspace.readInlineTemplate(CHALLENGE_ID, TEMPLATE, TESTS)).thenReturn(new InlineTemplateSnapshot(
                TEMPLATE,
                List.of(new WorkspaceFile("template/src/main/java/ar/edu/utn/Main.java",
                                "class Main { int add(int a, int b) { return a + b; } }"),
                        new WorkspaceFile("template/src/test/java/ar/edu/utn/visible/FooTest.java",
                                "class FooTest {}"),
                        new WorkspaceFile("template/tests/refactoring.yml", POLICY)),
                List.of()));
        when(workspace.missingContentAt(any(), eq(TEMPLATE), eq(TESTS)))
                .thenReturn(List.of());

        service.requestFor(CHALLENGE_ID);

        RefactoringBaselineEntity saved = savedBaseline();
        assertThat(saved.getStatus()).isEqualTo(BaselineStatus.INVALID);
        assertThat(saved.getReason()).contains("tests");
    }

    @Test
    void readsTheTemplateBeforeOpeningThePersistenceTransaction() {
        givenChallengeAndTemplate(POLICY);

        service.requestFor(CHALLENGE_ID);

        var order = inOrder(workspace, transactionManager);
        order.verify(workspace).readInlineTemplate(CHALLENGE_ID, TEMPLATE, TESTS);
        order.verify(transactionManager).getTransaction(any());
    }

    @Test
    void aConcurrentPendingRunIsReusedInsteadOfFailingTheRequest() {
        RefactoringBaselineEntity existing = RefactoringBaselineEntity.pending(CHALLENGE_ID, TEMPLATE, TESTS,
                Instant.now());
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(challenge()));
        when(baselines.findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaOrderByRequestedAtDesc(
                CHALLENGE_ID, TEMPLATE, TESTS)).thenReturn(Optional.empty());
        when(baselines.findFirstByChallengeIdAndSourceHashAndTestsCommitShaOrderByRequestedAtDesc(
                any(), any(), any())).thenReturn(Optional.empty());
        when(baselines.save(any())).thenThrow(
                new org.springframework.dao.DataIntegrityViolationException("duplicate pending run"));
        when(workspace.readInlineTemplate(CHALLENGE_ID, TEMPLATE, TESTS)).thenReturn(new InlineTemplateSnapshot(
                TEMPLATE,
                List.of(new WorkspaceFile("src/main/java/ar/edu/utn/Main.java",
                        "class Main { int add(int a, int b) { return a + b; } }")),
                List.of(new WorkspaceFile("src/test/java/ar/edu/utn/hidden/RefactoringTest.java",
                                "class RefactoringTest {}"),
                        new WorkspaceFile("refactoring.yml", POLICY))));
        when(workspace.missingContentAt(any(), eq(TEMPLATE), eq(TESTS)))
                .thenReturn(List.of());
        when(baselines.findFirstByChallengeIdAndSourceHashAndTestsCommitShaAndStyleChecksAndStatusOrderByRequestedAtDesc(
                any(), any(), any(), any(), any())).thenReturn(Optional.of(existing));

        service.requestFor(CHALLENGE_ID);

        verify(baselines)
                .findFirstByChallengeIdAndSourceHashAndTestsCommitShaAndStyleChecksAndStatusOrderByRequestedAtDesc(
                        any(), any(), any(), any(), any());
    }

    @Test
    void aStatementOnlyCommitReusesTheReadyBaseline() {
        String newTemplate = "d".repeat(40);
        List<WorkspaceFile> main = List.of(new WorkspaceFile("src/main/java/ar/edu/utn/Main.java",
                "class Main { int add(int a, int b) { return a + b; } }"));
        String sourceHash = RefactoringSourceSet.sourceHash(JavaProjectLayout.INSTANCE, main);
        RefactoringBaselineEntity ready = RefactoringBaselineEntity.pending(CHALLENGE_ID, TEMPLATE, TESTS,
                Instant.now());
        ready.recordSourceHash(sourceHash);
        ready.complete(new BaselineOutcome(BaselineStatus.READY, List.of(), List.of("T#a"), null, null),
                Instant.now());
        PracticalChallengeEntity changed = challengeWith(newTemplate);
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(changed));
        when(baselines.findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaOrderByRequestedAtDesc(
                CHALLENGE_ID, newTemplate, TESTS)).thenReturn(Optional.empty());
        when(baselines.findFirstByChallengeIdAndSourceHashAndTestsCommitShaOrderByRequestedAtDesc(
                CHALLENGE_ID, sourceHash, TESTS)).thenReturn(Optional.of(ready));
        when(workspace.readInlineTemplate(CHALLENGE_ID, newTemplate, TESTS))
                .thenReturn(new InlineTemplateSnapshot(newTemplate, main, List.of(new WorkspaceFile(
                        "tests/src/test/java/ar/edu/utn/hidden/RegressionTest.java", "class RegressionTest {}"))));
        when(workspace.missingContentAt(any(), eq(newTemplate), eq(TESTS)))
                .thenReturn(List.of());

        service.requestFor(CHALLENGE_ID);

        verify(baselines, never()).save(any());
        verify(challenges).recordRefactoringSourceHashIfCurrent(
                CHALLENGE_ID, sourceHash, newTemplate, TESTS);
    }

    @Test
    void aJavaScriptStarterProducesAJavaScriptBaseline() {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(javascriptChallenge()));
        when(baselines.findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaOrderByRequestedAtDesc(
                CHALLENGE_ID, TEMPLATE, TESTS)).thenReturn(Optional.empty());
        when(baselines.findFirstByChallengeIdAndSourceHashAndTestsCommitShaOrderByRequestedAtDesc(
                any(), any(), any())).thenReturn(Optional.empty());
        when(baselines.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(workspace.readInlineTemplate(CHALLENGE_ID, TEMPLATE, TESTS)).thenReturn(new InlineTemplateSnapshot(
                TEMPLATE,
                List.of(new WorkspaceFile("src/index.js",
                                "export function solve() { if (true) { return 1; } return 0; }"),
                        new WorkspaceFile("package.json", "{}"),
                        new WorkspaceFile("README.md", "# Challenge")),
                List.of(new WorkspaceFile("tests/hidden/index.spec.js", "test('x', () => {});"),
                        new WorkspaceFile("tests/refactoring.yml", POLICY))));
        when(workspace.missingContentAt(any(), eq(TEMPLATE), eq(TESTS)))
                .thenReturn(List.of());
        RefactoringBaselineService javascriptService = new RefactoringBaselineService(baselines, challenges,
                runners, workspace, new RefactoringAnalyzer(new RefactoringStaticAnalysis(
                        List.of(new JavaStaticAnalyzer(), new JavaScriptStaticAnalyzer()))), events,
                transactionManager,
                new ChallengeAccessPolicy(new RequestTeachingMemberships(mock(TeachingMembershipPort.class))));
        javascriptService.setToolchains(javascriptToolchains());

        javascriptService.requestFor(CHALLENGE_ID);

        RefactoringBaselineEntity saved = savedBaseline();
        assertThat(saved.getLanguage()).isEqualTo("JAVASCRIPT");
        assertThat(saved.getSourceHash()).hasSize(64).matches("[0-9a-f]{64}");
        assertThat(saved.getComplexityScore()).isNotNull();
        assertThat(saved.getStyleScore()).isNotNull();
    }

    @Test
    void anIncompleteTemplateProducesAnInvalidBaseline() {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(challenge()));
        when(baselines.findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaOrderByRequestedAtDesc(
                CHALLENGE_ID, TEMPLATE, TESTS)).thenReturn(Optional.empty());
        when(baselines.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(workspace.readInlineTemplate(CHALLENGE_ID, TEMPLATE, TESTS))
                .thenReturn(new InlineTemplateSnapshot(TEMPLATE, List.of(), List.of()));
        when(workspace.missingContentAt(any(), eq(TEMPLATE), eq(TESTS)))
                .thenReturn(List.of("pom.xml", "README.md"));

        service.requestFor(CHALLENGE_ID);

        RefactoringBaselineEntity saved = savedBaseline();
        assertThat(saved.getStatus()).isEqualTo(BaselineStatus.INVALID);
        assertThat(saved.getReason()).contains("pom.xml").contains("README.md");
    }

    @Test
    void aTemplateReadFailureLeavesARetryableFailedBaseline() {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(challenge()));
        when(baselines.findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaOrderByRequestedAtDesc(CHALLENGE_ID, TEMPLATE, TESTS)).thenReturn(Optional.empty());
        when(baselines.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(workspace.readInlineTemplate(CHALLENGE_ID, TEMPLATE, TESTS))
                .thenThrow(new IllegalStateException("git down"));

        service.requestFor(CHALLENGE_ID);

        RefactoringBaselineEntity saved = savedBaseline();
        assertThat(saved.getStatus()).isEqualTo(BaselineStatus.FAILED);
        assertThat(saved.getReason()).contains("could not be read");
        verify(transactionManager).getTransaction(any());
    }

    @Test
    void aReadyBaselineCanBeGradedWithItsPersistedPolicy() {
        givenChallengeAndTemplate(POLICY);
        service.requestFor(CHALLENGE_ID);
        RefactoringBaselineEntity saved = savedBaseline();
        RefactoringMetrics metrics = new RefactoringMetrics(BigDecimal.valueOf(50), BigDecimal.valueOf(70),
                5, 2, 1, 1);
        saved.recordMetrics(metrics);
        saved.complete(new BaselineOutcome(BaselineStatus.READY, List.of(), List.of("T#a"), metrics, null),
                Instant.now());
        lenient().when(baselines
                .findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaAndStatusOrderByRequestedAtDesc(
                        CHALLENGE_ID, TEMPLATE, TESTS, BaselineStatus.READY)).thenReturn(Optional.of(saved));

        RefactoringGrading grading = new RefactoringGrading(baselines, new ObjectMapper());
        EngineResult result = grading.apply(challenge(), completed());

        assertThat(result.getVerdict()).isEqualTo(Verdict.PASSED);
        assertThat(result.getRefactoringEvidence()).contains("\"preserved\":true");
        assertThatCode(() -> grading.apply(challenge(), completed())).doesNotThrowAnyException();
    }

    private void givenChallengeAndTemplate(String policy) {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(challenge()));
        when(baselines.findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaOrderByRequestedAtDesc(CHALLENGE_ID, TEMPLATE, TESTS)).thenReturn(Optional.empty());
        when(baselines.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        List<WorkspaceFile> hidden = new java.util.ArrayList<>();
        hidden.add(new WorkspaceFile("src/test/java/ar/edu/utn/hidden/RefactoringTest.java",
                "class RefactoringTest {}"));
        if (policy != null) {
            hidden.add(new WorkspaceFile("refactoring.yml", policy));
        }
        when(workspace.readInlineTemplate(CHALLENGE_ID, TEMPLATE, TESTS)).thenReturn(new InlineTemplateSnapshot(
                TEMPLATE,
                List.of(new WorkspaceFile("src/main/java/ar/edu/utn/Main.java",
                        "class Main { int add(int a, int b) { return a + b; } }")),
                hidden));
        when(workspace.missingContentAt(any(), eq(TEMPLATE), eq(TESTS)))
                .thenReturn(List.of());
    }

    private RefactoringBaselineEntity savedBaseline() {
        ArgumentCaptor<RefactoringBaselineEntity> captor = ArgumentCaptor.forClass(RefactoringBaselineEntity.class);
        verify(baselines).save(captor.capture());
        return captor.getValue();
    }

    private static PracticalChallengeEntity challenge() {
        return challengeWith(TEMPLATE);
    }

    private static PracticalChallengeEntity challengeWith(String templateSha) {
        return PracticalChallengeEntity.builder().id(CHALLENGE_ID).userCreatorId("professor-1")
                .versionCommitSha(templateSha).testsVersionCommitSha(TESTS)
                .challengeType(ChallengeTypeEntity.builder().id("java-refactoring-v1").build()).build();
    }

    private static PracticalChallengeEntity javascriptChallenge() {
        LanguageEntity language = LanguageEntity.builder().id("javascript").name("JAVASCRIPT").build();
        ProfileEntity profile = ProfileEntity.builder().id("io").name("io").language(language).version(1)
                .active(true).build();
        ChallengeTypeEntity type = ChallengeTypeEntity.builder().id("javascript-refactoring-v1")
                .profile(profile).version(1).active(true).build();
        return PracticalChallengeEntity.builder().id(CHALLENGE_ID).userCreatorId("professor-1")
                .versionCommitSha(TEMPLATE).testsVersionCommitSha(TESTS).challengeType(type).build();
    }

    private static ToolchainRegistry javascriptToolchains() {
        return new ToolchainRegistry(List.of(new JavaToolchainModule(), new JavaScriptToolchainModule()),
                ToolchainProperties.from(new MockEnvironment()
                        .withProperty("app.toolchain.javascript.enabled", "true")));
    }

    private static EngineResult completed() {
        StaticAnalysisReport report = StaticAnalysisReport.builder()
                .complexityScore(BigDecimal.valueOf(60)).styleScore(BigDecimal.valueOf(70))
                .complexityFindings(List.of()).styleFindings(List.of()).build();
        return EngineResult.builder().status(EngineResultStatus.COMPLETED)
                .quality(BigDecimal.valueOf(80)).verdict(Verdict.PASSED)
                .runnerResult(RunnerResult.of(null, List.of(
                        CaseResult.builder().caseId("T#a").passed(true).build())))
                .staticReport(report).feedback(List.of()).feedbackItems(List.of())
                .evaluatedTemplateCommitSha(TEMPLATE).evaluatedTestsCommitSha(TESTS).build();
    }
}
