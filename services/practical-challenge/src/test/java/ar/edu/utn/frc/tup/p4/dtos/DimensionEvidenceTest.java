package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.ComponentOutcome;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerMetrics;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.engine.runner.SuiteOutcome;
import ar.edu.utn.frc.tup.p4.engine.runner.SuiteVisibility;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisReport;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Unit tests for {@link DimensionEvidence} student-safe projection logic. */
class DimensionEvidenceTest {

    @Test
    void forStudentReturnsEvidenceWithoutFindings() {
        var evidence = new DimensionEvidence(
                List.of("finding1"), List.of(), 5, 10, List.of("case1"),
                new BigDecimal("100.00"), new BigDecimal("2048"), 0, null, null, null, null, null, null, null);

        var studentView = evidence.forStudent();

        assertThat(studentView.findings()).isNull();
        assertThat(studentView.issues()).isEmpty();
        assertThat(studentView.testsPassed()).isEqualTo(5);
    }

    @Test
    void isEmptyReturnsTrueWhenAllFieldsNull() {
        var evidence = new DimensionEvidence(null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);

        assertThat(evidence.isEmpty()).isTrue();
    }

    @Test
    void isEmptyReturnsTrueWhenAllFieldsEmpty() {
        var evidence = new DimensionEvidence(List.of(), List.of(), null, null, List.of(), null, null, null, null, null, null, null, null, null, null);

        assertThat(evidence.isEmpty()).isTrue();
    }

    @Test
    void isEmptyReturnsFalseWhenFindingsPresent() {
        var evidence = new DimensionEvidence(List.of("f"), null, null, null, null, null, null, null, null, null, null, null, null, null, null);

        assertThat(evidence.isEmpty()).isFalse();
    }

    @Test
    void isEmptyReturnsFalseWhenTestsPassedPresent() {
        var evidence = new DimensionEvidence(null, null, 1, null, null, null, null, null, null, null, null, null, null, null, null);

        assertThat(evidence.isEmpty()).isFalse();
    }

    @Test
    void isEmptyReturnsFalseWhenFailedCasesPresent() {
        var evidence = new DimensionEvidence(null, null, null, null, List.of("case1"), null, null, null, null, null, null, null, null, null, null);

        assertThat(evidence.isEmpty()).isFalse();
    }

    @Test
    void ofReturnsNullWhenStaticReportNull() {
        var result = mock(EngineResult.class);
        when(result.getStaticReport()).thenReturn(null);

        assertThat(DimensionEvidence.of(DimensionType.COMPLEXITY, result)).isNull();
    }

    @Test
    void ofReturnsNullWhenCorrectnessTestsPassedNull() {
        var result = mock(EngineResult.class);
        when(result.getTestsPassed()).thenReturn(null);

        assertThat(DimensionEvidence.of(DimensionType.CORRECTNESS, result)).isNull();
    }

    @Test
    void ofReturnsNullWhenPerformanceRunnerResultNull() {
        var result = mock(EngineResult.class);
        when(result.getRunnerResult()).thenReturn(null);

        assertThat(DimensionEvidence.of(DimensionType.PERFORMANCE, result)).isNull();
    }

    @Test
    void ofReturnsComplexityEvidenceWithFindings() {
        var report = mock(StaticAnalysisReport.class);
        when(report.getComplexityFindings()).thenReturn(List.of("complexity finding"));
        when(report.getComplexityIssues()).thenReturn(List.of(mock(FeedbackItem.class)));

        var result = mock(EngineResult.class);
        when(result.getStaticReport()).thenReturn(report);

        var evidence = DimensionEvidence.of(DimensionType.COMPLEXITY, result);

        assertThat(evidence).isNotNull();
        assertThat(evidence.findings()).containsExactly("complexity finding");
        assertThat(evidence.issues()).hasSize(1);
    }

    @Test
    void ofReturnsStyleEvidenceWithFindings() {
        var report = mock(StaticAnalysisReport.class);
        when(report.getStyleFindings()).thenReturn(List.of("style finding"));
        when(report.getStyleIssues()).thenReturn(List.of());

        var result = mock(EngineResult.class);
        when(result.getStaticReport()).thenReturn(report);

        var evidence = DimensionEvidence.of(DimensionType.STYLE, result);

        assertThat(evidence).isNotNull();
        assertThat(evidence.findings()).containsExactly("style finding");
    }

    @Test
    void ofReturnsCorrectnessEvidenceWithFailedCases() {
        var case1 = mock(CaseResult.class);
        when(case1.isPassed()).thenReturn(false);
        when(case1.getDisplayName()).thenReturn("test addition");
        var case2 = mock(CaseResult.class);
        when(case2.isPassed()).thenReturn(true);

        var runnerResult = mock(RunnerResult.class);
        when(runnerResult.getCases()).thenReturn(List.of(case1, case2));

        var result = mock(EngineResult.class);
        when(result.getTestsPassed()).thenReturn(1);
        when(result.getTestsTotal()).thenReturn(2);
        when(result.getRunnerResult()).thenReturn(runnerResult);
        when(result.getFeedbackItems()).thenReturn(List.of());

        var evidence = DimensionEvidence.of(DimensionType.CORRECTNESS, result);

        assertThat(evidence).isNotNull();
        assertThat(evidence.testsPassed()).isEqualTo(1);
        assertThat(evidence.testsTotal()).isEqualTo(2);
        assertThat(evidence.failedCases()).containsExactly("test addition");
    }

    @Test
    void ofReturnsPerformanceEvidenceWithMetrics() {
        var metrics = mock(RunnerMetrics.class);
        when(metrics.getAvgExecutionTimeMs()).thenReturn(new BigDecimal("250.50"));
        when(metrics.getAvgRamKb()).thenReturn(new BigDecimal("4096"));
        when(metrics.getTimedOutCount()).thenReturn(2);

        var runnerResult = mock(RunnerResult.class);
        when(runnerResult.getMetrics()).thenReturn(metrics);

        var result = mock(EngineResult.class);
        when(result.getRunnerResult()).thenReturn(runnerResult);
        when(result.getFeedbackItems()).thenReturn(List.of());

        var evidence = DimensionEvidence.of(DimensionType.PERFORMANCE, result);

        assertThat(evidence).isNotNull();
        assertThat(evidence.avgExecutionTimeMs()).isEqualByComparingTo("250.50");
        assertThat(evidence.avgRamKb()).isEqualByComparingTo("4096");
        assertThat(evidence.timedOutCount()).isEqualTo(2);
    }

    @Test
    void ofReturnsNullWhenTheReportCouldNotBeParsedOrIsUnavailable() {
        var parseFailure = mock(StaticAnalysisReport.class);
        when(parseFailure.isParseFailure()).thenReturn(true);
        var unavailable = mock(StaticAnalysisReport.class);
        when(unavailable.getUnavailableReason()).thenReturn("static-analysis-unavailable");

        var result = mock(EngineResult.class);
        when(result.getStaticReport()).thenReturn(parseFailure);
        assertThat(DimensionEvidence.of(DimensionType.COMPLEXITY, result)).isNull();

        when(result.getStaticReport()).thenReturn(unavailable);
        assertThat(DimensionEvidence.of(DimensionType.STYLE, result)).isNull();
    }

    @Test
    void aCleanReportStillCarriesItsZeroIssueCountAndItsMetrics() {
        var report = StaticAnalysisReport.builder()
                .complexityScore(new BigDecimal("100"))
                .complexityFindings(List.of())
                .complexityIssues(List.of())
                .cyclomaticComplexity(1)
                .maxNestingDepth(0)
                .build();
        var result = mock(EngineResult.class);
        when(result.getStaticReport()).thenReturn(report);

        var evidence = DimensionEvidence.of(DimensionType.COMPLEXITY, result);

        assertThat(evidence).isNotNull();
        assertThat(evidence.issueCount()).isZero();
        assertThat(evidence.cyclomaticComplexity()).isEqualTo(1);
        assertThat(evidence.maxNestingDepth()).isZero();
        assertThat(evidence.findings()).isEmpty();
    }

    @Test
    void styleEvidenceCarriesItsIssueCountWithoutComplexityMetrics() {
        var report = StaticAnalysisReport.builder()
                .styleScore(new BigDecimal("70"))
                .styleFindings(List.of("one", "two"))
                .styleIssues(List.of(mock(FeedbackItem.class), mock(FeedbackItem.class)))
                .cyclomaticComplexity(4)
                .maxNestingDepth(3)
                .build();
        var result = mock(EngineResult.class);
        when(result.getStaticReport()).thenReturn(report);

        var evidence = DimensionEvidence.of(DimensionType.STYLE, result);

        assertThat(evidence.issueCount()).isEqualTo(2);
        assertThat(evidence.cyclomaticComplexity()).isNull();
        assertThat(evidence.maxNestingDepth()).isNull();
    }

    @Test
    void anUnscoredDimensionHasNoEvidenceEvenWhenTheReportHasFindings() {
        var report = StaticAnalysisReport.builder()
                .complexityFindings(List.of("one"))
                .complexityIssues(List.of(mock(FeedbackItem.class)))
                .build();
        var result = mock(EngineResult.class);
        when(result.getStaticReport()).thenReturn(report);
        var dimension = ar.edu.utn.frc.tup.p4.engine.dimension.DimensionResult.builder()
                .dimensionType(DimensionType.COMPLEXITY)
                .state(ar.edu.utn.frc.tup.p4.engine.dimension.DimensionState.COMPLETED)
                .build();

        assertThat(DimensionEvidence.of(dimension, result)).isNull();
    }

    @Test
    void issueCountZeroSurvivesTheWireAndIsNotConfusedWithAbsent() {
        var mapper = tools.jackson.databind.json.JsonMapper.builder().build();
        var evidence = new DimensionEvidence(null, null, null, null, null, null, null, null, null, null, null, null,
                3, 2, 0);

        String json = mapper.writeValueAsString(evidence);

        assertThat(json).contains("\"issue_count\":0");
        assertThat(mapper.readValue(json, DimensionEvidence.class).issueCount()).isZero();
    }

    @Test
    void evidenceWithoutMetricsOmitsTheNewKeysAndReadsTheLegacyForm() {
        var mapper = tools.jackson.databind.json.JsonMapper.builder().build();
        var evidence = new DimensionEvidence(null, null, 1, 2, null, null, null, null, null, null, null, null,
                null, null, null);

        String json = mapper.writeValueAsString(evidence);

        assertThat(json).doesNotContain("cyclomatic_complexity", "max_nesting_depth", "issue_count");
        assertThat(mapper.readValue(json, DimensionEvidence.class).issueCount()).isNull();
        assertThat(mapper.readValue("{\"issueCount\":4}", DimensionEvidence.class).issueCount()).isEqualTo(4);
    }

    @Test
    void forStudentHidesTheCasesAndTheCountsASuiteAskedToHide() {
        var evidence = new DimensionEvidence(null, List.of(), 8, 10, List.of("visible", "hidden"),
                null, null, null, List.of("hidden"), Boolean.TRUE, null, null, null, null, null);

        var studentView = evidence.forStudent();

        assertThat(studentView.failedCases()).containsExactly("visible");
        assertThat(studentView.testsPassed()).isNull();
        assertThat(studentView.testsTotal()).isNull();
    }

    @Test
    void forStudentNeverCarriesTheListOfWhatWasHidden() {
        var evidence = new DimensionEvidence(null, List.of(), 8, 10, List.of("visible", "hidden"),
                null, null, null, List.of("hidden"), null, null, null, null, null, null);

        var studentView = evidence.forStudent();

        assertThat(studentView.hiddenFailedCases()).isNull();
        assertThat(studentView.hiddenResultCounts()).isNull();
    }

    @Test
    void forStudentKeepsEverythingWhenNoSuiteHidesAnything() {
        var evidence = new DimensionEvidence(null, List.of(), 8, 10, List.of("visible"),
                null, null, null, null, null, null, null, null, null, null);

        var studentView = evidence.forStudent();

        assertThat(studentView.failedCases()).containsExactly("visible");
        assertThat(studentView.testsPassed()).isEqualTo(8);
        assertThat(studentView.testsTotal()).isEqualTo(10);
    }

    @Test
    void forStudentNeverCarriesTheVisibilityNorTheApprovalOfAScoreOnlySuite() {
        List<SuiteOutcome> suites = List.of(
                new SuiteOutcome("basicos", SuiteVisibility.TESTS, true, new BigDecimal("1"), new BigDecimal("2"), true),
                new SuiteOutcome("bordes", SuiteVisibility.SCORE, false, new BigDecimal("3"), new BigDecimal("4"), true));
        var evidence = new DimensionEvidence(null, List.of(), null, null, null, null, null, null, null, null, suites, null, null, null, null);

        var studentView = evidence.forStudent();

        assertThat(studentView.suites()).hasSize(2);
        assertThat(studentView.suites().get(0).visibility()).isNull();
        assertThat(studentView.suites().get(0).approved()).isTrue();
        assertThat(studentView.suites().get(1).visibility()).isNull();
        assertThat(studentView.suites().get(1).approved()).isNull();
        assertThat(studentView.suites().get(1).earned()).isEqualByComparingTo("3");
    }

    @Test
    void forProfessorKeepsWhatTheSuitesHid() {
        List<SuiteOutcome> suites = List.of(new SuiteOutcome("bordes", SuiteVisibility.SCORE, false,
                new BigDecimal("3"), new BigDecimal("4"), true));
        var evidence = new DimensionEvidence(null, List.of(), 8, 10, List.of("visible", "hidden"),
                null, null, null, List.of("hidden"), Boolean.TRUE, suites, null, null, null, null);

        var professorView = evidence.forProfessor();

        assertThat(professorView.findings()).isNull();
        assertThat(professorView.failedCases()).containsExactly("visible", "hidden");
        assertThat(professorView.testsPassed()).isEqualTo(8);
        assertThat(professorView.hiddenFailedCases()).containsExactly("hidden");
        assertThat(professorView.suites().get(0).visibility()).isEqualTo(SuiteVisibility.SCORE);
        assertThat(professorView.suites().get(0).approved()).isFalse();
    }

    @Test
    void studentAndProfessorReadTheComponentsAndTheComponentOfEverySuite() {
        var evidence = multiComponentEvidence();

        for (var view : List.of(evidence.forStudent(), evidence.forProfessor())) {
            assertThat(view.components()).extracting(ComponentOutcome::componentId).containsExactly("api", "web");
            assertThat(view.suites().get(0).componentId()).isEqualTo("api");
        }
        assertThat(evidence.forStudent().suites().get(0).visibility()).isNull();
    }

    @Test
    void componentsAloneMakeTheEvidenceNonEmpty() {
        var evidence = new DimensionEvidence(null, null, null, null, null, null, null, null, null, null, null,
                multiComponentEvidence().components(), null, null, null);

        assertThat(evidence.isEmpty()).isFalse();
    }

    @Test
    void anEvidenceWithoutComponentsKeepsItsWireExactly() {
        var evidence = new DimensionEvidence(null, null, 1, 2, null, null, null, null, null, null,
                List.of(new SuiteOutcome("basic", SuiteVisibility.TESTS, false, BigDecimal.ONE, BigDecimal.TWO)), null, null, null, null);

        assertThat(tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(evidence.forProfessor()))
                .isEqualTo("{\"tests_passed\":1,\"tests_total\":2,\"suites\":"
                        + "[{\"id\":\"basic\",\"visibility\":\"TESTS\",\"approved\":false,\"earned\":1,\"max\":2}]}");
    }

    @Test
    void theStoredEvidenceReadsItsComponentsBack() {
        var mapper = tools.jackson.databind.json.JsonMapper.builder().build();

        var read = mapper.readValue(mapper.writeValueAsString(multiComponentEvidence()), DimensionEvidence.class);

        assertThat(read.components().get(1).compilationStatus()).isEqualTo(ComponentOutcome.COMPILATION_FAILED);
        assertThat(read.suites().get(0).componentId()).isEqualTo("api");
    }

    private static DimensionEvidence multiComponentEvidence() {
        return new DimensionEvidence(null, null, 1, 1, null, null, null, null, null, null,
                List.of(new SuiteOutcome("basic", SuiteVisibility.TESTS, true, BigDecimal.TEN, BigDecimal.TEN, true, "api")),
                List.of(new ComponentOutcome("api", "COMPLETED", ComponentOutcome.COMPILATION_OK, null, BigDecimal.TEN,
                                BigDecimal.TEN),
                        new ComponentOutcome("web", "COMPLETED", ComponentOutcome.COMPILATION_FAILED,
                                ComponentOutcome.REASON_COMPILATION_FAILED, BigDecimal.ZERO, BigDecimal.ZERO)), null, null, null);
    }

    @Test
    void forStudentAndForProfessorKeepTheCriterionSummariesOfTheCriteriaBlockOnly() {
        var evidence = new DimensionEvidence(List.of("Rule [rule]: PENDING_REVIEW: tool down"), List.of(),
                null, null, null, null, null, null, null, null, null, null, null, null, null);

        // El alumno lee su propio resumen, sin el detalle de la herramienta; el profesor conserva el técnico.
        assertThat(evidence.forStudent(DimensionType.CUSTOM_CRITERIA).findings())
                .containsExactly("Rule: todavía no se pudo medir; lo revisa un docente.");
        assertThat(evidence.forProfessor(DimensionType.CUSTOM_CRITERIA).findings())
                .containsExactly("Rule [rule]: PENDING_REVIEW: tool down");
        assertThat(evidence.forStudent(DimensionType.STYLE).findings()).isNull();
        assertThat(evidence.forProfessor(DimensionType.STYLE).findings()).isNull();
        assertThat(evidence.forStudent(DimensionType.CUSTOM_CRITERIA).isEmpty()).isFalse();
    }
}
