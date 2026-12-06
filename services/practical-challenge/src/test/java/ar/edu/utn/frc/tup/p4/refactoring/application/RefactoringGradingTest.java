package ar.edu.utn.frc.tup.p4.refactoring.application;

import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.engine.Verdict;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisReport;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineStatus;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringMetrics;
import ar.edu.utn.frc.tup.p4.refactoring.infrastructure.RefactoringBaselineEntity;
import ar.edu.utn.frc.tup.p4.refactoring.infrastructure.RefactoringBaselineRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RefactoringGradingTest {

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

    private RefactoringGrading grading;

    @BeforeEach
    void setUp() {
        grading = new RefactoringGrading(baselines, new ObjectMapper());
    }

    @Test
    void leavesAnotherTypeUntouched() {
        EngineResult result = completed(50, 70, passing("T#a"));

        assertThat(grading.apply(challenge("java-algorithms-auto-tests-v1"), result)).isSameAs(result);
    }

    @Test
    void keepsTheQualityWhenBehaviorAndMaintainabilityPass() throws Exception {
        readyBaseline(50, 70);

        EngineResult result = grading.apply(challenge("java-refactoring-v1"), completed(60, 70, passing("T#a")));

        assertThat(result.getVerdict()).isEqualTo(Verdict.PASSED);
        assertThat(result.getQuality()).isEqualByComparingTo(BigDecimal.valueOf(80));
        var evidence = new ObjectMapper().readTree(result.getRefactoringEvidence());
        assertThat(evidence.has("behavior")).isTrue();
        assertThat(evidence.has("maintainability")).isTrue();
        assertThat(evidence.has("policy_version")).isTrue();
        assertThat(evidence.has("tests_sha")).isTrue();
        assertThat(evidence.has("refactoring")).isFalse();
        assertThat(evidence.path("behavior").path("preserved").asBoolean()).isTrue();
    }

    @Test
    void theEvidenceCarriesTheComplexityAndStyleIssueCounts() throws Exception {
        readyBaseline(50, 70);
        StaticAnalysisReport report = StaticAnalysisReport.builder()
                .complexityScore(BigDecimal.valueOf(60))
                .styleScore(BigDecimal.valueOf(70))
                .complexityFindings(List.of("c1", "c2"))
                .styleFindings(List.of("s1"))
                .build();

        EngineResult result = grading.apply(challenge("java-refactoring-v1"), completed(60, 70, passing("T#a"))
                .toBuilder().staticReport(report).build());

        var maintainability = new ObjectMapper().readTree(result.getRefactoringEvidence())
                .path("maintainability");
        assertThat(maintainability.path("baseline").path("complexity_issue_count").asInt()).isEqualTo(1);
        assertThat(maintainability.path("baseline").path("style_issue_count").asInt()).isEqualTo(1);
        assertThat(maintainability.path("submitted").path("complexity_issue_count").asInt()).isEqualTo(2);
        assertThat(maintainability.path("submitted").path("style_issue_count").asInt()).isEqualTo(1);
    }

    @Test
    void addsStableFeedbackCodesAndArguments() {
        readyBaseline(50, 70);

        EngineResult result = grading.apply(challenge("java-refactoring-v1"), completed(60, 70, passing("T#a")));

        assertThat(result.getFeedbackItems())
                .filteredOn(item -> RefactoringGrading.BEHAVIOR_PRESERVED_KEY.equals(item.messageKey()))
                .singleElement().satisfies(item -> {
                    assertThat(item.code()).isEqualTo("PRACTICAL_FEEDBACK_REFACTORING_BEHAVIOR_PRESERVED");
                    assertThat(item.params()).containsEntry("passed", 1).containsEntry("total", 1);
                });
        assertThat(result.getFeedbackItems())
                .filteredOn(item -> RefactoringGrading.MAINTAINABILITY_IMPROVED_KEY.equals(item.messageKey()))
                .singleElement().satisfies(item -> {
                    assertThat(item.code()).isEqualTo("PRACTICAL_FEEDBACK_REFACTORING_MAINTAINABILITY_IMPROVED");
                    assertThat(item.params()).containsKey("minImprovement");
                });
    }

    @Test
    void failsTheAttemptWhenBehaviorIsBrokenEvenIfMetricsImprove() {
        readyBaseline(50, 70);

        EngineResult result = grading.apply(challenge("java-refactoring-v1"),
                completed(90, 90, failing("T#a")));

        assertThat(result.getVerdict()).isEqualTo(Verdict.NOT_PASSED);
        assertThat(result.getQuality()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void failsTheAttemptWhenMaintainabilityDoesNotImprove() {
        readyBaseline(50, 70);

        EngineResult result = grading.apply(challenge("java-refactoring-v1"),
                completed(52, 60, passing("T#a")));

        assertThat(result.getVerdict()).isEqualTo(Verdict.NOT_PASSED);
        assertThat(result.getQuality()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void aMissingStaticReportIsRefusedInsteadOfScoredAsZero() {
        readyBaseline(50, 70);
        EngineResult result = EngineResult.builder().status(EngineResultStatus.COMPLETED)
                .quality(BigDecimal.valueOf(80)).verdict(Verdict.PASSED)
                .runnerResult(RunnerResult.of(null, List.of(passing("T#a"))))
                .feedback(List.of()).feedbackItems(List.of())
                .evaluatedTemplateCommitSha(TEMPLATE).evaluatedTestsCommitSha(TESTS).build();

        assertThatThrownBy(() -> grading.apply(challenge("java-refactoring-v1"), result))
                .isInstanceOfSatisfying(RefactoringBaselineException.class, unavailable -> assertThat(
                        unavailable.getCode()).isEqualTo(PracticalErrorCode.PRACTICAL_REFACTORING_METRICS_UNAVAILABLE));
    }

    @Test
    void aNonCompletedResultIsLeftUntouched() {
        EngineResult pending = EngineResult.builder().status(EngineResultStatus.PARTIAL_PENDING).build();
        EngineResult noCompile = EngineResult.builder().status(EngineResultStatus.NO_COMPILE).build();

        assertThat(grading.apply(challenge("java-refactoring-v1"), pending)).isSameAs(pending);
        assertThat(grading.apply(challenge("java-refactoring-v1"), noCompile)).isSameAs(noCompile);
    }

    @Test
    void anEmptySuiteCannotPreserveBehavior() {
        readyBaseline(50, 70);

        EngineResult result = grading.apply(challenge("java-refactoring-v1"), completed(90, 90));

        assertThat(result.getVerdict()).isEqualTo(Verdict.NOT_PASSED);
    }

    @Test
    void aPinnedBaselineMustMatchBothCommits() {
        RefactoringBaselineEntity baseline = readyBaselineEntity(50, 70);
        when(baselines.findById(baseline.getId())).thenReturn(Optional.of(baseline));

        assertThat(grading.baselineForAttempt(baseline.getId().toString(), challenge("java-refactoring-v1"),
                TEMPLATE, TESTS, null)).isSameAs(baseline);
        assertThatThrownBy(() -> grading.baselineForAttempt(baseline.getId().toString(),
                challenge("java-refactoring-v1"), TEMPLATE, "c".repeat(40), null))
                .isInstanceOf(RefactoringBaselineException.class);
    }

    @Test
    void theResultRecordsWhetherTheMandatoryGateHeld() {
        readyBaseline(50, 70);

        assertThat(grading.apply(challenge("java-refactoring-v1"), completed(60, 70, passing("T#a")))
                .getTypeGateMet()).isTrue();
        assertThat(grading.apply(challenge("java-refactoring-v1"), completed(60, 70, failing("T#a")))
                .getTypeGateMet()).isFalse();
        assertThat(grading.apply(challenge("java-refactoring-v1"), completed(50, 70, passing("T#a")))
                .getTypeGateMet()).isFalse();
    }

    @Test
    void theComplexityThresholdIsInclusive() {
        readyBaseline(100, 70);

        assertThat(grading.apply(challenge("java-refactoring-v1"), completed(110, 70, passing("T#a"))).getVerdict())
                .isEqualTo(Verdict.PASSED);
        assertThat(grading.apply(challenge("java-refactoring-v1"), completed(109, 70, passing("T#a"))).getVerdict())
                .isEqualTo(Verdict.NOT_PASSED);
    }

    @Test
    void theStyleRegressionLimitIsInclusive() {
        readyBaseline(50, 100);

        assertThat(grading.apply(challenge("java-refactoring-v1"), completed(60, 100, passing("T#a"))).getVerdict())
                .isEqualTo(Verdict.PASSED);
        assertThat(grading.apply(challenge("java-refactoring-v1"), completed(60, 99, passing("T#a"))).getVerdict())
                .isEqualTo(Verdict.NOT_PASSED);
    }

    @Test
    void theThresholdsAreTheOnesOfThePinnedBaselinePolicyNotTheDefaults() {
        RefactoringBaselineEntity baseline = readyBaselineEntity(50, 100);
        baseline.recordPolicy("relaxed", """
                schema_version: 1
                type: REFACTORING
                behavior:
                  require_all_regression_tests_pass: true
                maintainability:
                  require_improvement: true
                  complexity:
                    min_improvement_pct: 0
                  style:
                    max_regression_pct: 5
                """);
        when(baselines.findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaAndStatusOrderByRequestedAtDesc(
                eq(CHALLENGE_ID), eq(TEMPLATE), eq(TESTS), eq(BaselineStatus.READY)))
                .thenReturn(Optional.of(baseline));

        assertThat(grading.apply(challenge("java-refactoring-v1"), completed(50, 96, passing("T#a"))).getVerdict())
                .isEqualTo(Verdict.PASSED);
        assertThat(grading.apply(challenge("java-refactoring-v1"), completed(50, 94, passing("T#a"))).getVerdict())
                .isEqualTo(Verdict.NOT_PASSED);
    }

    @Test
    void anInvalidPinnedPolicyIsRefusedAsANotReadyBaselineInsteadOfBeingIgnored() {
        RefactoringBaselineEntity baseline = readyBaselineEntity(50, 70);
        baseline.recordPolicy("broken", "schema_version: 1\ntype: [unclosed");
        when(baselines.findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaAndStatusOrderByRequestedAtDesc(
                eq(CHALLENGE_ID), eq(TEMPLATE), eq(TESTS), eq(BaselineStatus.READY)))
                .thenReturn(Optional.of(baseline));

        assertThatThrownBy(() -> grading.apply(challenge("java-refactoring-v1"),
                completed(90, 90, passing("T#a"))))
                .isInstanceOfSatisfying(RefactoringBaselineException.class, failure ->
                        assertThat(failure.getCode()).isEqualTo(
                                PracticalErrorCode.PRACTICAL_REFACTORING_BASELINE_NOT_READY));
    }

    @Test
    void aBaselineWithoutFrozenMetricsCanNeverPass() {
        RefactoringBaselineEntity baseline = RefactoringBaselineEntity.pending(CHALLENGE_ID, TEMPLATE, TESTS,
                Instant.now());
        baseline.recordPolicy("policy", POLICY);
        baseline.complete(new BaselineOutcome(BaselineStatus.READY, List.of(), List.of("T#a"), null, null),
                Instant.now());
        when(baselines.findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaAndStatusOrderByRequestedAtDesc(
                eq(CHALLENGE_ID), eq(TEMPLATE), eq(TESTS), eq(BaselineStatus.READY)))
                .thenReturn(Optional.of(baseline));

        EngineResult result = grading.apply(challenge("java-refactoring-v1"), completed(90, 90, passing("T#a")));

        assertThat(result.getVerdict()).isEqualTo(Verdict.NOT_PASSED);
        assertThat(result.getQuality()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void aTestThatDidNotReallyRunNeverPreservesBehaviorWhateverTheMetrics() {
        readyBaseline(50, 70);
        CaseResult skipped = CaseResult.builder().caseId("T#b").passed(true).ignored(true).build();
        CaseResult notRun = CaseResult.builder().caseId("T#c").passed(true).notExecuted(true).build();
        CaseResult timedOut = CaseResult.builder().caseId("T#d").passed(true).timedOut(true).build();

        for (CaseResult unreliable : List.of(skipped, notRun, timedOut)) {
            EngineResult result = grading.apply(challenge("java-refactoring-v1"),
                    completed(90, 90, passing("T#a"), unreliable));
            assertThat(result.getVerdict()).as(unreliable.getCaseId()).isEqualTo(Verdict.NOT_PASSED);
            assertThat(result.getQuality()).isEqualByComparingTo(BigDecimal.ZERO);
        }
    }

    @Test
    void aCompilationFailureNeverPreservesBehavior() {
        readyBaseline(50, 70);
        EngineResult doesNotCompile = completed(90, 90, passing("T#a")).toBuilder()
                .runnerResult(RunnerResult.of("error: cannot find symbol", List.of(passing("T#a")))).build();

        assertThat(grading.apply(challenge("java-refactoring-v1"), doesNotCompile).getVerdict())
                .isEqualTo(Verdict.NOT_PASSED);
    }

    @Test
    void aRetestPicksTheReadyBaselineOfTheStyleChecksOfTheRubric() {
        RefactoringBaselineEntity current = readyBaselineEntity(50, 70);
        current.recordStyleChecks(java.util.Set.of(
                ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck.LONG_METHOD));
        RefactoringBaselineEntity older = readyBaselineEntity(50, 70);
        older.recordStyleChecks(java.util.Set.of(ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck.NAMING));
        when(baselines.findAllByChallengeIdAndTemplateCommitShaAndTestsCommitShaAndStatusOrderByRequestedAtDesc(
                CHALLENGE_ID, TEMPLATE, TESTS, BaselineStatus.READY)).thenReturn(List.of(current, older));
        var challenge = challenge("java-refactoring-v1");

        assertThat(grading.pinBaseline(challenge, TEMPLATE, TESTS, java.util.Set.of(
                ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck.LONG_METHOD)))
                .isEqualTo(current.getId().toString());
        assertThat(grading.pinBaseline(challenge, TEMPLATE, TESTS, java.util.Set.of(
                ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck.NAMING)))
                .isEqualTo(older.getId().toString());
    }

    @Test
    void aRetestIsRefusedWhenNoReadyBaselineWasComputedWithTheStyleChecksOfTheRubric() {
        RefactoringBaselineEntity other = readyBaselineEntity(50, 70);
        other.recordStyleChecks(java.util.Set.of(ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck.NAMING));
        when(baselines.findAllByChallengeIdAndTemplateCommitShaAndTestsCommitShaAndStatusOrderByRequestedAtDesc(
                CHALLENGE_ID, TEMPLATE, TESTS, BaselineStatus.READY)).thenReturn(List.of(other));

        assertThatThrownBy(() -> grading.pinBaseline(challenge("java-refactoring-v1"), TEMPLATE, TESTS,
                java.util.Set.of(ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck.LONG_METHOD)))
                .isInstanceOfSatisfying(RefactoringBaselineException.class, failure ->
                        assertThat(failure.getCode()).isEqualTo(
                                PracticalErrorCode.PRACTICAL_REFACTORING_BASELINE_NOT_READY));
    }

    @Test
    void aBaselineWrittenBeforeStyleChecksWereStoredStillMatchesAnyRubric() {
        RefactoringBaselineEntity legacy = readyBaselineEntity(50, 70);
        when(baselines.findAllByChallengeIdAndTemplateCommitShaAndTestsCommitShaAndStatusOrderByRequestedAtDesc(
                CHALLENGE_ID, TEMPLATE, TESTS, BaselineStatus.READY)).thenReturn(List.of(legacy));

        assertThat(grading.pinBaseline(challenge("java-refactoring-v1"), TEMPLATE, TESTS, java.util.Set.of(
                ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck.NAMING)))
                .isEqualTo(legacy.getId().toString());
    }

    private void readyBaseline(int complexity, int style) {
        RefactoringBaselineEntity baseline = readyBaselineEntity(complexity, style);
        lenient().when(baselines
                .findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaAndStatusOrderByRequestedAtDesc(
                        eq(CHALLENGE_ID), eq(TEMPLATE), eq(TESTS), eq(BaselineStatus.READY)))
                .thenReturn(Optional.of(baseline));
    }

    private static RefactoringBaselineEntity readyBaselineEntity(int complexity, int style) {
        RefactoringBaselineEntity baseline = RefactoringBaselineEntity.pending(CHALLENGE_ID, TEMPLATE, TESTS,
                Instant.now());
        baseline.recordPolicy("policy", POLICY);
        RefactoringMetrics metrics = new RefactoringMetrics(BigDecimal.valueOf(complexity),
                BigDecimal.valueOf(style), 5, 2, 1, 1);
        baseline.recordMetrics(metrics);
        baseline.complete(new BaselineOutcome(BaselineStatus.READY, List.of(), List.of("T#a"), metrics, null),
                Instant.now());
        return baseline;
    }

    private static PracticalChallengeEntity challenge(String typeId) {
        return PracticalChallengeEntity.builder().id(CHALLENGE_ID).versionCommitSha(TEMPLATE)
                .testsVersionCommitSha(TESTS)
                .challengeType(ChallengeTypeEntity.builder().id(typeId).build()).build();
    }

    private static EngineResult completed(int complexity, int style, CaseResult... cases) {
        StaticAnalysisReport report = StaticAnalysisReport.builder()
                .complexityScore(BigDecimal.valueOf(complexity))
                .styleScore(BigDecimal.valueOf(style))
                .complexityFindings(List.of())
                .styleFindings(List.of())
                .build();
        return EngineResult.builder().status(EngineResultStatus.COMPLETED)
                .quality(BigDecimal.valueOf(80)).verdict(Verdict.PASSED)
                .runnerResult(RunnerResult.of(null, List.of(cases))).staticReport(report)
                .feedback(List.of()).feedbackItems(List.of())
                .evaluatedTemplateCommitSha(TEMPLATE).evaluatedTestsCommitSha(TESTS).build();
    }

    private static CaseResult passing(String id) {
        return CaseResult.builder().caseId(id).passed(true).build();
    }

    private static CaseResult failing(String id) {
        return CaseResult.builder().caseId(id).passed(false).build();
    }
}
