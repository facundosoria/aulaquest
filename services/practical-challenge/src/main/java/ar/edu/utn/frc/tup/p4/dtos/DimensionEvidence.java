package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionResult;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionState;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.ComponentOutcome;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerMetrics;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.engine.runner.SuiteOutcome;
import ar.edu.utn.frc.tup.p4.engine.runner.SuiteVisibility;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisReport;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * What backs the score of one dimension, restricted to what a student may
 * see. It is a whitelist: the only things in it are the findings of the
 * student's own code (file, method, line, category, message), the names of the
 * cases that failed, and counts and timings. It has no field for an expected
 * value, an actual value or any code of the tests, so none can leak through
 * it. The same record is what the engine stores as the evidence of a
 * dimension.
 *
 * @param findings the static findings as plain messages (kept for the stored form; not sent to the front)
 * @param issues the findings with their location and category
 * @param testsPassed how many cases passed (correctness)
 * @param testsTotal how many cases there were (correctness)
 * @param failedCases display names of the cases that did not pass (correctness)
 * @param avgExecutionTimeMs average time of a case, in milliseconds (performance)
 * @param avgRamKb average peak memory of a case, in kilobytes (performance)
 * @param timedOutCount how many cases exceeded the time budget (performance)
 * @param hiddenFailedCases names of the failed cases a suite asked to hide from the
 *        student; a professor still reads every name in {@code failedCases}
 * @param hiddenResultCounts set when a suite asked for the score only, so the student
 *        must not read the counts either
 * @param suites outcome of every suite of the run, so the state and the score of a
 *        suite can be shown without reading the sandbox again
 * @param components result of every selected component of a multi-component run; closed codes
 *        and amounts only, so it reads the same for a student and a professor
 * @param cyclomaticComplexity average cyclomatic complexity per analyzed function, truncated; it is
 *        present only when a static analyzer produced a trustworthy report (complexity dimension)
 * @param maxNestingDepth deepest nesting level found in the analyzed functions; it is present only
 *        when a static analyzer produced a trustworthy report (complexity dimension)
 * @param issueCount how many structured findings the dimension produced, {@code 0} when the code is
 *        clean; a clean result still carries it so a reader can tell "nothing found" from "not measured"
 */
@SuppressWarnings("PMD.CommentSize")
@JsonInclude(JsonInclude.Include.NON_EMPTY)
@JsonIgnoreProperties(ignoreUnknown = true)
@Schema(description = "Student-safe evidence behind the score of a dimension")
public record DimensionEvidence(List<String> findings, List<FeedbackItem> issues,
        @JsonProperty("tests_passed") @JsonAlias("testsPassed") Integer testsPassed,
        @JsonProperty("tests_total") @JsonAlias("testsTotal") Integer testsTotal,
        @JsonProperty("failed_cases") @JsonAlias("failedCases") List<String> failedCases,
        @JsonProperty("avg_execution_time_ms") @JsonAlias("avgExecutionTimeMs") BigDecimal avgExecutionTimeMs,
        @JsonProperty("avg_ram_kb") @JsonAlias("avgRamKb") BigDecimal avgRamKb,
        @JsonProperty("timed_out_count") @JsonAlias("timedOutCount") Integer timedOutCount,
        @JsonProperty("hidden_failed_cases") @JsonAlias("hiddenFailedCases") List<String> hiddenFailedCases,
        @JsonProperty("hidden_result_counts") @JsonAlias("hiddenResultCounts") Boolean hiddenResultCounts,
        @JsonProperty("suites") List<SuiteOutcome> suites,
        @JsonProperty("components") List<ComponentOutcome> components,
        @JsonProperty("cyclomatic_complexity") @JsonAlias("cyclomaticComplexity")
        @Schema(description = "Average cyclomatic complexity per analyzed function (extra branches plus 1,"
                + " truncated); present only when the static report is trustworthy")
        Integer cyclomaticComplexity,
        @JsonProperty("max_nesting_depth") @JsonAlias("maxNestingDepth")
        @Schema(description = "Deepest nesting level of the analyzed functions; present only when the static"
                + " report is trustworthy")
        Integer maxNestingDepth,
        @JsonProperty("issue_count") @JsonAlias("issueCount")
        @Schema(description = "How many structured findings the dimension produced, 0 when the code is clean")
        Integer issueCount) {

    /**
     * Most failed case names kept in the evidence.
     */
    private static final int MAX_FAILED_CASES = 50;

    /**
     * Builds the evidence of one dimension of an evaluation.
     * @param dimension the dimension
     * @param result the evaluation
     * @return the evidence, or {@code null} when there is nothing to show for the dimension
     */
    public static DimensionEvidence of(DimensionType dimension, EngineResult result) {
        DimensionEvidence evidence = switch (dimension) {
            case COMPLEXITY -> staticEvidence(result.getStaticReport(), true);
            case STYLE -> staticEvidence(result.getStaticReport(), false);
            case CORRECTNESS -> correctnessEvidence(result);
            case PERFORMANCE -> performanceEvidence(result);
            case CUSTOM_CRITERIA -> CriteriaEvidence.of(result.getCriteriaReport());
        };
        return evidence == null || evidence.isEmpty() ? null : evidence;
    }

    /**
     * Builds the evidence of a completed dimension. A static dimension without a score (a source the
     * analyzer could not parse) has nothing to back, even when the raw report carries findings, so the
     * metrics are only attached when it has one. The other dimensions keep their own rules.
     * @param dimension the domain result of the dimension
     * @param result the evaluation it belongs to
     * @return the evidence, or {@code null} when the dimension is not completed or a static one has no score
     */
    public static DimensionEvidence of(DimensionResult dimension, EngineResult result) {
        if (dimension == null || dimension.getState() != DimensionState.COMPLETED) {
            return null;
        }
        boolean staticDimension = dimension.getDimensionType() == DimensionType.COMPLEXITY
                || dimension.getDimensionType() == DimensionType.STYLE;
        if (staticDimension && dimension.getSubScore() == null) {
            return null;
        }
        return of(dimension.getDimensionType(), result);
    }

    /**
     * The evidence as the student may read it: without the plain-message copy of
     * the findings, and without what a suite asked to hide. A suite whose
     * visibility hides its individual tests loses its cases and, when it asked
     * for the score alone, the counts too, and no suite tells the student which
     * visibility it declared nor whether it was approved when that is what it
     * hid. A professor reads {@link #forProfessor()} instead.
     * @return the projected evidence
     */
    public DimensionEvidence forStudent() {
        return forStudent(null);
    }

    /**
     * The student view of the evidence of a given dimension. The criterion summaries of the criteria block are
     * student-safe (state, score, weight, tool and reason), so they are kept for that dimension only.
     * @param dimension the dimension the evidence belongs to, may be null
     * @return the projected evidence
     */
    public DimensionEvidence forStudent(DimensionType dimension) {
        boolean hidesTheCounts = Boolean.TRUE.equals(hiddenResultCounts);
        // The technical summary and all findings are for the professor; the student receives their own.
        List<FeedbackItem> shownIssues = dimension == DimensionType.CUSTOM_CRITERIA
                ? StudentCriteriaFeedback.issues(findings, issues) : issues;
        List<String> shownFindings = dimension == DimensionType.CUSTOM_CRITERIA
                ? StudentCriteriaFeedback.summaries(findings) : summariesOf(dimension);
        return new DimensionEvidence(shownFindings, shownIssues, hidesTheCounts ? null : testsPassed,
                hidesTheCounts ? null : testsTotal, studentVisibleCases(), avgExecutionTimeMs, avgRamKb,
                timedOutCount, null, null, studentVisibleSuites(), components, cyclomaticComplexity,
                maxNestingDepth, issueCount);
    }

    /**
     * The evidence as a professor reads it: without the plain-message copy of
     * the findings, and with everything a suite hid, because it is the record
     * they correct with. This is the only view that carries what was hidden.
     * @return the stored evidence without the plain findings
     */
    public DimensionEvidence forProfessor() {
        return forProfessor(null);
    }

    /**
     * The professor view of the evidence of a given dimension, which keeps the criterion summaries of the
     * criteria block.
     * @param dimension the dimension the evidence belongs to, may be null
     * @return the projected evidence
     */
    public DimensionEvidence forProfessor(DimensionType dimension) {
        return new DimensionEvidence(summariesOf(dimension), issues, testsPassed, testsTotal, failedCases, avgExecutionTimeMs,
                avgRamKb, timedOutCount, hiddenFailedCases, hiddenResultCounts, suites, components,
                cyclomaticComplexity, maxNestingDepth, issueCount);
    }

    /**
     * The suites as the student may read them: without the visibility, which is
     * the professor's setting and says nothing a student needs, and without the
     * approval of a suite whose visibility is the score alone, because that
     * value hides whether the suite was approved.
     * @return the projected suites
     */
    private List<SuiteOutcome> studentVisibleSuites() {
        if (suites == null) {
            return List.of();
        }
        return suites.stream().map(suite -> new SuiteOutcome(suite.id(), null,
                suite.visibility() == SuiteVisibility.SCORE ? null : suite.approved(),
                suite.earned(), suite.max(), suite.completed(), suite.componentId())).toList();
    }

    private List<String> summariesOf(DimensionType dimension) {
        return dimension == DimensionType.CUSTOM_CRITERIA ? findings : null;
    }

    private List<String> studentVisibleCases() {
        if (failedCases == null || hiddenFailedCases == null || hiddenFailedCases.isEmpty()) {
            return failedCases;
        }
        return failedCases.stream().filter(name -> !hiddenFailedCases.contains(name)).toList();
    }

    /**
     * Whether there is nothing in the evidence.
     * @return true when no field has content
     */
    @JsonIgnore
    public boolean isEmpty() {
        return (findings == null || findings.isEmpty()) && (issues == null || issues.isEmpty())
                && testsPassed == null && testsTotal == null && (failedCases == null || failedCases.isEmpty())
                && avgExecutionTimeMs == null && avgRamKb == null && timedOutCount == null
                && (suites == null || suites.isEmpty()) && (components == null || components.isEmpty())
                && cyclomaticComplexity == null && maxNestingDepth == null && issueCount == null;
    }

    /**
     * The evidence of a static dimension. An analyzer that could not run (or no report at all) is no evidence:
     * the metrics would be invented. A source that could not be parsed, wholly or in part, still scores from
     * the files that were read, so the findings of those files stay, as they always did; but nothing is
     * attached that claims to describe the whole source (the metrics and the finding count), because
     * "no findings" would read as clean code. A trustworthy report always produces the metrics, even when
     * the code is clean and there is no finding.
     * @param report the report, may be null
     * @param complexity true for the complexity dimension, false for style
     * @return the evidence, or null when the report is missing or the analyzer could not run
     */
    private static DimensionEvidence staticEvidence(StaticAnalysisReport report, boolean complexity) {
        if (report == null || report.getUnavailableReason() != null) {
            return null;
        }
        List<FeedbackItem> issues = complexity ? report.getComplexityIssues() : report.getStyleIssues();
        List<String> findings = complexity ? report.getComplexityFindings() : report.getStyleFindings();
        if (report.isParseFailure()) {
            return new DimensionEvidence(findings, issues, null, null, null, null, null, null, null, null, null,
                    null, null, null, null);
        }
        return new DimensionEvidence(findings, issues, null, null, null, null, null, null, null, null, null, null,
                complexity ? Integer.valueOf(report.getCyclomaticComplexity()) : null,
                complexity ? Integer.valueOf(report.getMaxNestingDepth()) : null,
                countOf(issues, findings));
    }

    /**
     * Number of structured findings, with the plain messages as the fallback for a report built without them.
     * @param issues the structured findings, may be null
     * @param findings the plain messages, may be null
     * @return the count, 0 when neither list has content
     */
    private static Integer countOf(List<FeedbackItem> issues, List<String> findings) {
        if (issues != null) {
            return issues.size();
        }
        return findings == null ? 0 : findings.size();
    }

    private static DimensionEvidence correctnessEvidence(EngineResult result) {
        if (result.getTestsPassed() == null) {
            return null;
        }
        RunnerResult runnerResult = result.getRunnerResult();
        return new DimensionEvidence(null, itemsOf(result, DimensionType.CORRECTNESS), result.getTestsPassed(),
                result.getTestsTotal(), failedCasesOf(runnerResult), null, null, null,
                hiddenFailedCasesOf(runnerResult), hidesTheCounts(runnerResult), suitesOf(runnerResult),
                runnerResult == null ? List.of() : runnerResult.getComponents(), null, null, null);
    }

    private static List<SuiteOutcome> suitesOf(RunnerResult runnerResult) {
        return runnerResult == null ? List.of() : runnerResult.getSuites();
    }

    /**
     * Names of the failed cases a suite asked to hide from the student. A
     * professor reads them in {@code failedCases} anyway.
     * @param runnerResult the raw outcome of the run, may be null
     * @return the hidden names, empty when every case may be shown
     */
    private static List<String> hiddenFailedCasesOf(RunnerResult runnerResult) {
        if (runnerResult == null) {
            return List.of();
        }
        return runnerResult.getCases().stream()
                .filter(testCase -> !testCase.isPassed())
                .filter(testCase -> testCase.getVisibility() != null && testCase.getVisibility().hidesIndividualTests())
                .map(DimensionEvidence::nameOf)
                .limit(MAX_FAILED_CASES)
                .toList();
    }

    /**
     * Whether a suite asked for the score only, which hides the counts too: a
     * count says how many cases passed, which is the state of the suite.
     * @param runnerResult the raw outcome of the run, may be null
     * @return {@code true} when the counts must stay hidden, null otherwise
     */
    private static Boolean hidesTheCounts(RunnerResult runnerResult) {
        boolean hides = runnerResult != null && runnerResult.getCases().stream()
                .anyMatch(testCase -> testCase.getVisibility() == SuiteVisibility.SCORE);
        return hides ? Boolean.TRUE : null;
    }

    private static DimensionEvidence performanceEvidence(EngineResult result) {
        RunnerResult runnerResult = result.getRunnerResult();
        if (runnerResult == null) {
            return null;
        }
        RunnerMetrics metrics = runnerResult.getMetrics();
        return new DimensionEvidence(null, itemsOf(result, DimensionType.PERFORMANCE), null, null, null,
                metrics.getAvgExecutionTimeMs(), metrics.getAvgRamKb(), metrics.getTimedOutCount(), null, null, null,
                null, null, null, null);
    }

    private static List<FeedbackItem> itemsOf(EngineResult result, DimensionType dimension) {
        return result.getFeedbackItems().stream()
                .filter(item -> item.dimension() == dimension)
                .toList();
    }

    private static List<String> failedCasesOf(RunnerResult runnerResult) {
        if (runnerResult == null) {
            return List.of();
        }
        return runnerResult.getCases().stream()
                .filter(testCase -> !testCase.isPassed())
                .map(DimensionEvidence::nameOf)
                .limit(MAX_FAILED_CASES)
                .toList();
    }

    private static String nameOf(CaseResult testCase) {
        return testCase.getDisplayName() == null || testCase.getDisplayName().isBlank()
                ? Objects.toString(testCase.getCaseId(), "sin nombre")
                : testCase.getDisplayName();
    }
}
