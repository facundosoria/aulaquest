package ar.edu.utn.frc.tup.p4.refactoring.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingMembership;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingRole;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.refactoring.infrastructure.RefactoringBaselineEntity;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.RequestTeachingMemberships;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeEditForbiddenException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineStatus;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringMetrics;
import ar.edu.utn.frc.tup.p4.refactoring.infrastructure.RefactoringBaselineRepository;
import ar.edu.utn.frc.tup.p4.refactoring.infrastructure.RefactoringPreviewEntity;
import ar.edu.utn.frc.tup.p4.refactoring.infrastructure.RefactoringPreviewRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RefactoringPreviewServiceTest {

    private static final String PREVIEW = "00000000-0000-0000-0000-000000000001";
    private static final String EXECUTION = "exec-1";
    /** Public composition of a challenge whose backend runs as a web service. */
    private static final String COMPOSITION = """
            {"composition_version":2,"catalog_version":1,"components":[{"id":"api","technology_id":"java","runtime_ref":"java21","function":"BACKEND","mode":"HTTP_SERVICE","root":".","tasks":[],"depends_on":[],"tests":[],"stack_id":"spring-boot"}]}
            """;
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
    private RefactoringPreviewRepository previews;
    @Mock
    private PracticalChallengeJpaRepository challenges;
    @Mock
    private WorkspaceService workspace;
    @Mock
    private RefactoringBaselineRepository baselines;
    @Mock
    private ObjectProvider<RefactoringPreviewRunner> runners;
    @Mock
    private RefactoringPreviewRunner runner;
    @Mock
    private ApplicationEventPublisher events;
    @Mock
    private PlatformTransactionManager transactionManager;

    @Mock
    private TeachingMembershipPort memberships;

    private RefactoringPreviewService service;

    @BeforeEach
    void setUp() {
        service = new RefactoringPreviewService(previews, challenges, runners, events, new ObjectMapper(),
                new RefactoringAnalyzer(new ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry()),
                transactionManager, new ChallengeAccessPolicy(new RequestTeachingMemberships(memberships)));
        service.setBaselines(baselines);
    }

    @Test
    void aPassingSandboxPreviewBecomesReady() {
        RefactoringPreviewEntity preview = preview();
        lenient().when(previews.findById(preview.getId())).thenReturn(Optional.of(preview));

        boolean accepted = service.recordSandboxAnswerByCorrelation(
                RefactoringPreviewRunner.CORRELATION_PREFIX + PREVIEW,
                RunnerResult.of(null, List.of(passing())));

        assertThat(accepted).isTrue();
        assertThat(preview.getStatus()).isEqualTo(BaselineStatus.READY);
        assertThat(preview.metrics()).isNotNull();
    }

    @Test
    void aPassingExecutionIdFallbackBecomesReady() {
        RefactoringPreviewEntity preview = preview();
        when(previews.findBySandboxExecutionId(EXECUTION)).thenReturn(Optional.of(preview));

        service.recordAnswer(EXECUTION, RunnerResult.of(null, List.of(passing())));

        assertThat(preview.getStatus()).isEqualTo(BaselineStatus.READY);
    }

    @Test
    void aFailingSandboxPreviewBecomesInvalid() {
        RefactoringPreviewEntity preview = preview();
        lenient().when(previews.findById(preview.getId())).thenReturn(Optional.of(preview));

        service.recordSandboxAnswerByCorrelation(RefactoringPreviewRunner.CORRELATION_PREFIX + PREVIEW,
                RunnerResult.of(null, List.of(CaseResult.builder().caseId("T#a").passed(false).build())));

        assertThat(preview.getStatus()).isEqualTo(BaselineStatus.INVALID);
    }

    @Test
    void aTimeoutCorrelationEndsFailed() {
        RefactoringPreviewEntity preview = preview();
        lenient().when(previews.findById(preview.getId())).thenReturn(Optional.of(preview));

        service.recordOutcomeByCorrelation(RefactoringPreviewRunner.CORRELATION_PREFIX + PREVIEW,
                BaselineOutcome.failed("timeout"));

        assertThat(preview.getStatus()).isEqualTo(BaselineStatus.FAILED);
    }

    @Test
    void aPreviewExposesTheBaselineDeltaAndThresholds() {
        String starterHash = "f".repeat(64);
        PracticalChallengeEntity challenge = challenge();
        challenge.recordRefactoringSourceHash(starterHash);
        when(challenges.findByIdWithType("challenge-1")).thenReturn(Optional.of(challenge));
        when(previews.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        RefactoringBaselineEntity baseline = readyBaseline("a".repeat(40), "b".repeat(40));
        when(baselines.findFirstByChallengeIdAndSourceHashAndTestsCommitShaAndStyleChecksAndStatusOrderByRequestedAtDesc(
                eq("challenge-1"), eq(starterHash), eq("b".repeat(40)),
                eq("NAMING,LONG_METHOD,DUPLICATE_LITERAL"), eq(BaselineStatus.READY)))
                .thenReturn(Optional.of(baseline));

        RefactoringPreviewView view = service.request("challenge-1", "professor-1",
                List.of(new WorkspaceFile("src/main/java/ar/edu/utn/Main.java",
                        "class Main { int add(int a, int b) { return a + b; } }")));

        assertThat(view.getBaselineMetrics()).isNotNull();
        assertThat(view.getMinComplexityImprovementPct()).isEqualByComparingTo("10");
        assertThat(view.getMaxStyleRegressionPct()).isEqualByComparingTo("0");
    }

    @Test
    void aSavedPreviewRejectsAnIncompletePinnedTemplate() {
        PracticalChallengeEntity challenge = challenge();
        when(challenges.findByIdWithType("challenge-1")).thenReturn(Optional.of(challenge));
        service.setWorkspace(workspace);
        when(workspace.missingContentAt(challenge, "a".repeat(40), "b".repeat(40)))
                .thenReturn(List.of("tests/refactoring.yml"));

        assertThatThrownBy(() -> service.request("challenge-1", "professor-1",
                List.of(new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"))))
                .isInstanceOf(RefactoringBaselineException.class)
                .hasMessageContaining("incomplete");
        verify(previews, never()).save(any());
    }

    @Test
    void aSavedPreviewRejectsDuplicatePaths() {
        PracticalChallengeEntity challenge = challenge();
        when(challenges.findByIdWithType("challenge-1")).thenReturn(Optional.of(challenge));

        assertThatThrownBy(() -> service.request("challenge-1", "professor-1", List.of(
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Other {}"))))
                .isInstanceOf(RefactoringBaselineException.class)
                .hasMessageContaining("unique");
        verify(previews, never()).save(any());
    }

    @Test
    void aPreviewOfARefactoredDraftComparesAgainstTheStarter() {
        String starterHash = "e".repeat(64);
        PracticalChallengeEntity challenge = challenge();
        challenge.recordRefactoringSourceHash(starterHash);
        when(challenges.findByIdWithType("challenge-1")).thenReturn(Optional.of(challenge));
        when(previews.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        RefactoringBaselineEntity baseline = readyBaseline("a".repeat(40), "b".repeat(40));
        when(baselines.findFirstByChallengeIdAndSourceHashAndTestsCommitShaAndStyleChecksAndStatusOrderByRequestedAtDesc(
                eq("challenge-1"), eq(starterHash), eq("b".repeat(40)),
                eq("NAMING,LONG_METHOD,DUPLICATE_LITERAL"), eq(BaselineStatus.READY)))
                .thenReturn(Optional.of(baseline));

        RefactoringPreviewView view = service.request("challenge-1", "professor-1",
                List.of(new WorkspaceFile("src/main/java/ar/edu/utn/Main.java",
                        "class Main { int improved() { return 1; } }")));

        assertThat(view.getBaselineMetrics()).isNotNull();
        assertThat(view.getComplexityImprovementPct()).isNotNull();
    }

    @Test
    void anUnsavedDraftIsComparedAgainstItsOwnPolicyNotTheSavedOne() {
        String starterHash = "e".repeat(64);
        PracticalChallengeEntity challenge = challenge();
        challenge.recordRefactoringSourceHash(starterHash);
        when(challenges.findByIdWithType("challenge-1")).thenReturn(Optional.of(challenge));
        when(previews.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(baselines.findFirstByChallengeIdAndSourceHashAndTestsCommitShaAndStyleChecksAndStatusOrderByRequestedAtDesc(
                eq("challenge-1"), eq(starterHash), eq("b".repeat(40)),
                eq("NAMING,LONG_METHOD,DUPLICATE_LITERAL"), eq(BaselineStatus.READY)))
                .thenReturn(Optional.of(readyBaseline("a".repeat(40), "b".repeat(40))));
        var layout = ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout.INSTANCE;
        String stricter = POLICY.replace("min_improvement_pct: 10", "min_improvement_pct: 40")
                .replace("max_regression_pct: 0", "max_regression_pct: 7");

        RefactoringPreviewView view = service.request("challenge-1", "professor-1", List.of(
                new WorkspaceFile(layout.projectDescriptor(), "descriptor"),
                new WorkspaceFile(layout.mainSource(), "class Main { }"),
                new WorkspaceFile(layout.hiddenTestsRoot() + "/PrivateTest.java", "class PrivateTest { }"),
                new WorkspaceFile("tests/grading.yml", "grading"),
                new WorkspaceFile("tests/refactoring.yml", stricter)),
                ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource.DRAFT);

        assertThat(view.getMinComplexityImprovementPct()).isEqualByComparingTo("40");
        assertThat(view.getMaxStyleRegressionPct()).isEqualByComparingTo("7");
    }

    @Test
    void aSavedPreviewKeepsUsingThePolicyOfTheSavedBaseline() {
        String pinnedTemplate = "a".repeat(40);
        String pinnedTests = "b".repeat(40);
        when(challenges.findByIdWithType("challenge-1"))
                .thenReturn(Optional.of(challenge("c".repeat(40), "d".repeat(40))));
        RefactoringPreviewEntity preview = preview(pinnedTemplate, pinnedTests);
        when(previews.findByIdAndChallengeId(preview.getId(), "challenge-1")).thenReturn(Optional.of(preview));
        when(baselines.findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaAndStatusOrderByRequestedAtDesc(
                "challenge-1", pinnedTemplate, pinnedTests, BaselineStatus.READY))
                .thenReturn(Optional.of(readyBaseline(pinnedTemplate, pinnedTests)));

        RefactoringPreviewView view = service.get("challenge-1", PREVIEW, "professor-1");

        assertThat(view.getMinComplexityImprovementPct()).isEqualByComparingTo("10");
    }

    @Test
    void aPreviewComparesAgainstItsOwnCapturedCommits() {
        String pinnedTemplate = "a".repeat(40);
        String pinnedTests = "b".repeat(40);
        when(challenges.findByIdWithType("challenge-1"))
                .thenReturn(Optional.of(challenge("c".repeat(40), "d".repeat(40))));
        RefactoringPreviewEntity preview = preview(pinnedTemplate, pinnedTests);
        when(previews.findByIdAndChallengeId(preview.getId(), "challenge-1")).thenReturn(Optional.of(preview));
        RefactoringBaselineEntity baseline = readyBaseline(pinnedTemplate, pinnedTests);
        when(baselines.findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaAndStatusOrderByRequestedAtDesc(
                "challenge-1", pinnedTemplate, pinnedTests, BaselineStatus.READY))
                .thenReturn(Optional.of(baseline));

        RefactoringPreviewView view = service.get("challenge-1", PREVIEW, "professor-1");

        assertThat(view.getBaselineMetrics()).isNotNull();
        verify(baselines).findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaAndStatusOrderByRequestedAtDesc(
                "challenge-1", pinnedTemplate, pinnedTests, BaselineStatus.READY);
        verify(baselines, never())
                .findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaAndStatusOrderByRequestedAtDesc(
                        "challenge-1", "c".repeat(40), "d".repeat(40), BaselineStatus.READY);
    }

    @Test
    void aDocumentationOnlySaveComparesBySourceHash() {
        String sourceHash = "f".repeat(64);
        String checks = "NAMING,LONG_METHOD,DUPLICATE_LITERAL";
        when(challenges.findByIdWithType("challenge-1"))
                .thenReturn(Optional.of(challenge("b".repeat(40), "b".repeat(40))));
        RefactoringPreviewEntity preview = preview("b".repeat(40), "b".repeat(40), sourceHash, checks,
                Instant.now());
        when(previews.findByIdAndChallengeId(preview.getId(), "challenge-1")).thenReturn(Optional.of(preview));
        RefactoringBaselineEntity baseline = readyBaseline("a".repeat(40), "b".repeat(40));
        baseline.recordSourceHash(sourceHash);
        baseline.recordStyleChecks(ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck.defaults());
        when(baselines.findFirstByChallengeIdAndSourceHashAndTestsCommitShaAndStyleChecksAndStatusOrderByRequestedAtDesc(
                "challenge-1", sourceHash, "b".repeat(40), checks, BaselineStatus.READY))
                .thenReturn(Optional.of(baseline));

        RefactoringPreviewView view = service.get("challenge-1", PREVIEW, "professor-1");

        assertThat(view.getBaselineMetrics()).isNotNull();
        verify(baselines, never())
                .findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaAndStatusOrderByRequestedAtDesc(
                        "challenge-1", "b".repeat(40), "b".repeat(40), BaselineStatus.READY);
    }

    @Test
    void aRubricChangeDoesNotReuseThePreviousBaseline() {
        String sourceHash = "f".repeat(64);
        String checks = "NAMING";
        when(challenges.findByIdWithType("challenge-1"))
                .thenReturn(Optional.of(challenge("b".repeat(40), "b".repeat(40))));
        RefactoringPreviewEntity preview = preview("b".repeat(40), "b".repeat(40), sourceHash, checks,
                Instant.now());
        when(previews.findByIdAndChallengeId(preview.getId(), "challenge-1")).thenReturn(Optional.of(preview));
        when(baselines.findFirstByChallengeIdAndSourceHashAndTestsCommitShaAndStyleChecksAndStatusOrderByRequestedAtDesc(
                "challenge-1", sourceHash, "b".repeat(40), checks, BaselineStatus.READY))
                .thenReturn(Optional.empty());

        RefactoringPreviewView view = service.get("challenge-1", PREVIEW, "professor-1");

        assertThat(view.getBaselineMetrics()).isNull();
        verify(baselines, never())
                .findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaAndStatusOrderByRequestedAtDesc(
                        "challenge-1", "b".repeat(40), "b".repeat(40), BaselineStatus.READY);
    }

    @Test
    void rejectsAnUnsafeOrEmptyPreviewRequest() {
        when(challenges.findByIdWithType("challenge-1")).thenReturn(Optional.of(challenge()));

        assertThatThrownBy(() -> service.request("challenge-1", "professor-1", List.of()))
                .isInstanceOf(RefactoringBaselineException.class)
                .hasFieldOrPropertyWithValue("code", PracticalErrorCode.PRACTICAL_REFACTORING_PREVIEW_INVALID);
        assertThatThrownBy(() -> service.request("challenge-1", "professor-1",
                List.of(new WorkspaceFile("tests/src/test/java/A.java", "class A {}"))))
                .isInstanceOf(RefactoringBaselineException.class)
                .hasFieldOrPropertyWithValue("code", PracticalErrorCode.PRACTICAL_REFACTORING_PREVIEW_INVALID);
    }

    @Test
    void aDraftPreviewMustBeACompleteSnapshot() {
        when(challenges.findByIdWithType("challenge-1")).thenReturn(Optional.of(challenge()));

        assertThatThrownBy(() -> service.request("challenge-1", "professor-1", sourceFiles(),
                ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource.DRAFT))
                .isInstanceOf(RefactoringBaselineException.class)
                .hasFieldOrPropertyWithValue("code", PracticalErrorCode.PRACTICAL_REFACTORING_PREVIEW_INVALID);
    }

    @Test
    void aStackDraftKeepsItsPrivateTestUnderTheBackendComponent() {
        when(challenges.findByIdWithType("challenge-1")).thenReturn(Optional.of(stackChallenge()));
        when(previews.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        var layout = ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout.INSTANCE;

        RefactoringPreviewView view = service.request("challenge-1", "professor-1", List.of(
                new WorkspaceFile("components/api/" + layout.projectDescriptor(), "descriptor"),
                new WorkspaceFile("components/api/" + layout.mainSource(), "class Main { }"),
                new WorkspaceFile("tests/components/api/src/test/java/ar/edu/utn/hidden/PrivateTest.java",
                        "class PrivateTest { }"),
                new WorkspaceFile("tests/grading.yml", "grading"),
                new WorkspaceFile("tests/refactoring.yml", POLICY)),
                ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource.DRAFT);

        assertThat(view).isNotNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "schema_version: 1\ntype: [unclosed",
            "schema_version: 1\ntype: REFACTORING\nmaintainability:\n  complexity:\n    min_improvement_pct: 150\n",
            "just text, not a manifest"})
    void aDraftWithAnInvalidRefactoringPolicyIsABadRequestNotAServerError(String policy) {
        when(challenges.findByIdWithType("challenge-1")).thenReturn(Optional.of(challenge()));
        var layout = ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout.INSTANCE;
        List<WorkspaceFile> files = List.of(
                new WorkspaceFile(layout.projectDescriptor(), "descriptor"),
                new WorkspaceFile(layout.mainSource(), "class Main { }"),
                new WorkspaceFile(layout.hiddenTestsRoot() + "/PrivateTest.java", "class PrivateTest { }"),
                new WorkspaceFile("tests/grading.yml", "grading"),
                new WorkspaceFile("tests/refactoring.yml", policy));

        assertThatThrownBy(() -> service.request("challenge-1", "professor-1", files,
                ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource.DRAFT))
                .isInstanceOfSatisfying(RefactoringBaselineException.class, failure -> {
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(failure.getCode())
                            .isEqualTo(PracticalErrorCode.PRACTICAL_REFACTORING_PREVIEW_INVALID);
                });
    }

    @Test
    void anOversizedDraftIsRejected() {
        when(challenges.findByIdWithType("challenge-1")).thenReturn(Optional.of(challenge()));
        List<WorkspaceFile> huge = List.of(new WorkspaceFile("src/main/java/A.java", "x".repeat(600 * 1024)));

        assertThatThrownBy(() -> service.request("challenge-1", "professor-1", huge,
                ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource.DRAFT))
                .isInstanceOf(RefactoringBaselineException.class)
                .hasMessageContaining("512 KiB");
    }

    @Test
    void aPreviewWithoutTestSourceIsSaved() {
        when(challenges.findByIdWithType("challenge-1")).thenReturn(Optional.of(challenge()));
        when(previews.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        service.request("challenge-1", "professor-1", sourceFiles(), null);

        org.mockito.ArgumentCaptor<RefactoringPreviewEntity> saved =
                org.mockito.ArgumentCaptor.forClass(RefactoringPreviewEntity.class);
        org.mockito.Mockito.verify(previews).save(saved.capture());
        assertThat(saved.getValue().getTestSource())
                .isEqualTo(ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource.SAVED);
    }

    @Test
    void rejectsAnOversizedJavaPreview() {
        when(challenges.findByIdWithType("challenge-1")).thenReturn(Optional.of(challenge()));

        assertThatThrownBy(() -> service.request("challenge-1", "professor-1",
                List.of(new WorkspaceFile("src/main/java/ar/edu/utn/Main.java",
                        "a".repeat(512 * 1024 + 1)))))
                .isInstanceOf(RefactoringBaselineException.class)
                .hasFieldOrPropertyWithValue("code", PracticalErrorCode.PRACTICAL_REFACTORING_PREVIEW_INVALID)
                .hasMessageContaining("512");
    }

    @Test
    void rejectsAPreviewWithoutSourceFiles() {
        when(challenges.findByIdWithType("challenge-1")).thenReturn(Optional.of(challenge()));

        assertThatThrownBy(() -> service.request("challenge-1", "professor-1",
                List.of(new WorkspaceFile("README.md", "# Statement"))))
                .isInstanceOf(RefactoringBaselineException.class)
                .hasFieldOrPropertyWithValue("code", PracticalErrorCode.PRACTICAL_REFACTORING_PREVIEW_INVALID)
                .hasMessageContaining("challenge language");
    }

    @Test
    void rejectsAPreviewBeforeTheTemplateWasSaved() {
        when(challenges.findByIdWithType("challenge-1")).thenReturn(Optional.of(challengeWithoutTemplate()));

        assertThatThrownBy(() -> service.request("challenge-1", "professor-1",
                List.of(new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"))))
                .isInstanceOf(RefactoringBaselineException.class)
                .hasFieldOrPropertyWithValue("code",
                        PracticalErrorCode.PRACTICAL_REFACTORING_BASELINE_NOT_READY);
    }

    @Test
    void aDuplicatePreviewDispatchStopsAtTheClaim() {
        when(previews.claimDispatch(any(), any(), any())).thenReturn(0);

        service.dispatch(PREVIEW);

        verify(previews, never()).findById(any());
        verify(runners, never()).getIfAvailable();
    }

    @Test
    void theRunnerIsToldTheWebStackOfTheChallenge() {
        RefactoringPreviewEntity preview = preview();
        when(previews.claimDispatch(eq(preview.getId()), eq(BaselineStatus.PENDING), any())).thenReturn(1);
        when(previews.findById(preview.getId())).thenReturn(Optional.of(preview));
        when(challenges.findById(any())).thenReturn(Optional.of(
                ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity.builder().stackId("spring-boot").build()));
        when(runners.getIfAvailable()).thenReturn(runner);
        when(runner.start(any())).thenReturn(RefactoringPreviewHandoff.inFlight("execution-1"));

        service.dispatch(PREVIEW);

        var run = org.mockito.ArgumentCaptor.forClass(RefactoringPreviewRun.class);
        org.mockito.Mockito.verify(runner).start(run.capture());
        assertThat(run.getValue().getChallengeStackId()).isEqualTo("spring-boot");
    }

    @Test
    void theStoredCommitsGiveTheCompositionOfTheRun() {
        String template = "a".repeat(40);
        String tests = "b".repeat(40);
        RefactoringPreviewEntity preview = preview(template, tests);
        when(previews.claimDispatch(eq(preview.getId()), eq(BaselineStatus.PENDING), any())).thenReturn(1);
        when(previews.findById(preview.getId())).thenReturn(Optional.of(preview));
        when(challenges.findById(any())).thenReturn(Optional.of(
                ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity.builder().stackId("spring-boot").build()));
        when(runners.getIfAvailable()).thenReturn(runner);
        when(runner.start(any())).thenReturn(RefactoringPreviewHandoff.inFlight("execution-1"));
        service.setWorkspace(workspace);
        when(workspace.readInlineTemplate("challenge-1", template, tests))
                .thenReturn(new ar.edu.utn.frc.tup.p4.workspace.application.InlineTemplateSnapshot(template,
                        List.of(new WorkspaceFile(ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.PATH,
                                COMPOSITION)), List.of(), null));

        service.dispatch(PREVIEW);

        var run = org.mockito.ArgumentCaptor.forClass(RefactoringPreviewRun.class);
        org.mockito.Mockito.verify(runner).start(run.capture());
        assertThat(run.getValue().getComposition()).isNotNull();
        assertThat(run.getValue().getComposition().components())
                .extracting(ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component::stackId)
                .containsExactly("spring-boot");
    }

    @Test
    void aNullExecutionIdFailsThePreviewInsteadOfErasingIt() {
        RefactoringPreviewEntity preview = preview();
        when(previews.claimDispatch(eq(preview.getId()), eq(BaselineStatus.PENDING), any())).thenReturn(1);
        when(previews.findById(preview.getId())).thenReturn(Optional.of(preview));
        when(runners.getIfAvailable()).thenReturn(runner);
        when(runner.start(any())).thenReturn(RefactoringPreviewHandoff.inFlight(null));

        service.dispatch(PREVIEW);

        assertThat(preview.getStatus()).isEqualTo(BaselineStatus.FAILED);
        assertThat(preview.getReason()).contains("no execution id");
    }

    @Test
    void oneFailingExpiryDoesNotAbortTheNextPreview() {
        Instant old = Instant.now().minusSeconds(3600);
        RefactoringPreviewEntity first = preview(old);
        RefactoringPreviewEntity second = preview(old);
        setId(second, java.util.UUID.fromString("00000000-0000-0000-0000-000000000002"));
        when(previews.findAllByStatusAndRequestedAtBefore(any(), any(), any())).thenReturn(List.of(first, second));
        when(previews.findById(first.getId())).thenThrow(new IllegalStateException("db down"));
        when(previews.findById(second.getId())).thenReturn(Optional.of(second));

        service.failInterruptedPreviews();

        assertThat(second.getStatus()).isEqualTo(BaselineStatus.FAILED);
    }

    @Test
    void anOldInFlightPreviewRequestsRecovery() {
        RefactoringPreviewEntity preview = preview(Instant.now().minusSeconds(120));
        preview.recordExecutionId(EXECUTION);
        when(previews.findAllByStatusAndSandboxExecutionIdIsNotNull(any(), any())).thenReturn(List.of(preview));
        when(previews.claimRecovery(any(), any(), any(), any())).thenReturn(1);
        when(previews.findById(preview.getId())).thenReturn(Optional.of(preview));
        when(previews.findAllByStatusAndRequestedAtBefore(any(), any(), any())).thenReturn(List.of());

        service.sweep();

        verify(events).publishEvent(any(RefactoringPreviewRecoveryRequested.class));
    }

    @Test
    void anInterruptedPreviewExpires() {
        RefactoringPreviewEntity preview = preview(Instant.now().minusSeconds(3600));
        when(previews.findAllByStatusAndRequestedAtBefore(any(), any(), any())).thenReturn(List.of(preview));
        when(previews.findById(preview.getId())).thenReturn(Optional.of(preview));

        service.failInterruptedPreviews();

        assertThat(preview.getStatus()).isEqualTo(BaselineStatus.FAILED);
    }

    @Test
    void aCohortProfessorReadsAndRunsPreviewsOfAnotherTeacher() {
        when(challenges.findByIdWithType("challenge-1")).thenReturn(Optional.of(cohortChallenge()));
        when(memberships.teachingMembershipOf("cohort-1", "co-teacher"))
                .thenReturn(Optional.of(new TeachingMembership("cohort-1", "co-teacher", TeachingRole.PROFESSOR)));
        when(previews.save(any())).thenAnswer(invocation -> {
            RefactoringPreviewEntity saved = invocation.getArgument(0);
            setId(saved, UUID.randomUUID());
            return saved;
        });

        assertThat(service.request("challenge-1", "co-teacher", sourceFiles())).isNotNull();
    }

    @Test
    void aReadOnlyTeacherReadsPreviewsButCannotRunThem() {
        when(challenges.findByIdWithType("challenge-1")).thenReturn(Optional.of(cohortChallenge()));
        when(memberships.teachingMembershipOf("cohort-1", "read-only"))
                .thenReturn(Optional.of(new TeachingMembership("cohort-1", "read-only",
                        TeachingRole.PROFESSOR_READ_ONLY)));
        UUID previewId = UUID.randomUUID();
        RefactoringPreviewEntity stored = preview();
        setId(stored, previewId);
        when(previews.findByIdAndChallengeId(previewId, "challenge-1")).thenReturn(Optional.of(stored));

        assertThatCode(() -> service.get("challenge-1", previewId.toString(), "read-only"))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> service.request("challenge-1", "read-only", sourceFiles()))
                .isInstanceOf(PracticalChallengeEditForbiddenException.class);
        verify(previews, never()).save(any());
    }

    @Test
    void aTeacherWithoutTheCohortRoleGetsNotFoundForPreviews() {
        when(challenges.findByIdWithType("challenge-1")).thenReturn(Optional.of(cohortChallenge()));

        assertThatThrownBy(() -> service.request("challenge-1", "stranger", sourceFiles()))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
        assertThatThrownBy(() -> service.get("challenge-1", UUID.randomUUID().toString(), "stranger"))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
    }

    @Test
    void aChallengeWithoutCohortKeepsTheCreatorRule() {
        when(challenges.findByIdWithType("challenge-1")).thenReturn(Optional.of(challenge()));

        assertThatThrownBy(() -> service.request("challenge-1", "stranger", sourceFiles()))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
    }

    private static List<WorkspaceFile> sourceFiles() {
        return List.of(new WorkspaceFile("src/main/java/ar/edu/utn/Main.java",
                "class Main { int add(int a, int b) { return a + b; } }"));
    }

    private static PracticalChallengeEntity cohortChallenge() {
        return PracticalChallengeEntity.builder().id("challenge-1").userCreatorId("professor-1")
                .courseId("course-1").courseCohortId("cohort-1").repositoryUrl("org/repo")
                .versionCommitSha("a".repeat(40)).testsVersionCommitSha("b".repeat(40))
                .challengeType(ChallengeTypeEntity.builder().id("java-refactoring-v1")
                        .profile(ProfileEntity.builder()
                                .language(LanguageEntity.builder().name("JAVA").build()).build())
                        .build())
                .build();
    }

    private static PracticalChallengeEntity challenge() {
        return challenge("a".repeat(40), "b".repeat(40));
    }

    private static PracticalChallengeEntity stackChallenge() {
        return PracticalChallengeEntity.builder().id("challenge-1").userCreatorId("professor-1")
                .courseId("course-1").repositoryUrl("org/repo")
                .versionCommitSha("a".repeat(40)).testsVersionCommitSha("b".repeat(40))
                .stackId("spring-boot").componentsLayout(true)
                .challengeType(ChallengeTypeEntity.builder().id("java-refactoring-v1")
                        .profile(ProfileEntity.builder()
                                .language(LanguageEntity.builder().name("JAVA").build()).build())
                        .build())
                .build();
    }

    private static PracticalChallengeEntity challengeWithoutTemplate() {
        return PracticalChallengeEntity.builder().id("challenge-1").userCreatorId("professor-1")
                .courseId("course-1")
                .challengeType(ChallengeTypeEntity.builder().id("java-refactoring-v1")
                        .profile(ProfileEntity.builder()
                                .language(LanguageEntity.builder().name("JAVA").build()).build())
                        .build())
                .build();
    }

    private static PracticalChallengeEntity challenge(String template, String tests) {
        return PracticalChallengeEntity.builder().id("challenge-1").userCreatorId("professor-1")
                .courseId("course-1").repositoryUrl("org/repo").versionCommitSha(template)
                .testsVersionCommitSha(tests)
                .challengeType(ChallengeTypeEntity.builder().id("java-refactoring-v1")
                        .profile(ProfileEntity.builder()
                                .language(LanguageEntity.builder().name("JAVA").build()).build())
                        .build())
                .build();
    }

    private static RefactoringPreviewEntity preview() {
        return preview(null, "b".repeat(40));
    }

    private static RefactoringPreviewEntity preview(String template, String tests) {
        return preview(template, tests, Instant.now());
    }

    private static RefactoringPreviewEntity preview(Instant requestedAt) {
        return preview(null, "b".repeat(40), requestedAt);
    }

    private static RefactoringPreviewEntity preview(String template, String tests, Instant requestedAt) {
        RefactoringPreviewEntity preview = RefactoringPreviewEntity.pending(RefactoringPreviewRun.builder()
                .challengeId("challenge-1").repositoryUrl("org/repo").courseId("course-1")
                .creatorId("professor-1").language(ProgrammingLanguage.JAVA)
                .templateCommitSha(template).testsCommitSha(tests)
                .build(), "[]", null, null, requestedAt);
        setId(preview, java.util.UUID.fromString(PREVIEW));
        preview.recordMetrics(new RefactoringMetrics(BigDecimal.valueOf(50), BigDecimal.valueOf(70),
                5, 2, 1, 1));
        return preview;
    }

    private static RefactoringPreviewEntity preview(String template, String tests, String sourceHash,
            String styleChecks, Instant requestedAt) {
        RefactoringPreviewEntity preview = RefactoringPreviewEntity.pending(RefactoringPreviewRun.builder()
                .challengeId("challenge-1").repositoryUrl("org/repo").courseId("course-1")
                .creatorId("professor-1").language(ProgrammingLanguage.JAVA)
                .templateCommitSha(template).testsCommitSha(tests)
                .build(), "[]", sourceHash, styleChecks, requestedAt);
        setId(preview, java.util.UUID.fromString(PREVIEW));
        preview.recordMetrics(new RefactoringMetrics(BigDecimal.valueOf(50), BigDecimal.valueOf(70),
                5, 2, 1, 1));
        return preview;
    }

    private static RefactoringBaselineEntity readyBaseline(String template, String tests) {
        RefactoringBaselineEntity baseline = RefactoringBaselineEntity.pending("challenge-1", template, tests,
                Instant.now());
        baseline.recordPolicy("policy", POLICY);
        baseline.recordMetrics(new RefactoringMetrics(BigDecimal.valueOf(50), BigDecimal.valueOf(70), 5, 2, 1, 1));
        baseline.complete(new BaselineOutcome(BaselineStatus.READY, List.of(), List.of("T#a"),
                baseline.metrics(), null), Instant.now());
        return baseline;
    }

    private static void setId(RefactoringPreviewEntity preview, java.util.UUID id) {
        try {
            var field = RefactoringPreviewEntity.class.getDeclaredField("id");
            field.setAccessible(true);
            field.set(preview, id);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static CaseResult passing() {
        return CaseResult.builder().caseId("T#a").passed(true).build();
    }
}
