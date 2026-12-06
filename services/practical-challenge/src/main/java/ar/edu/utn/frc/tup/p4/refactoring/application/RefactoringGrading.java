package ar.edu.utn.frc.tup.p4.refactoring.application;

import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.engine.Verdict;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackMessages;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSeverity;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSource;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineStatus;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringComparison;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringMetrics;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringPolicy;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringPolicyParser;
import ar.edu.utn.frc.tup.p4.refactoring.infrastructure.RefactoringBaselineEntity;
import ar.edu.utn.frc.tup.p4.refactoring.infrastructure.RefactoringBaselineRepository;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCatalog;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Applies the rule of a refactoring challenge to a completed evaluation:
 * behavior must be preserved and maintainability must meet the frozen policy
 * against the pinned baseline. A challenge of another type, or an evaluation
 * that is not completed, is returned untouched.
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class RefactoringGrading {

    /** Category of the items this rule adds. */
    public static final String CATEGORY = "REFACTORING";

    /** Key of the message of preserved behavior. */
    static final String BEHAVIOR_PRESERVED_KEY = "feedback.refactoring.behaviorPreserved";

    /** Key of the message of broken behavior. */
    static final String BEHAVIOR_BROKEN_KEY = "feedback.refactoring.behaviorBroken";

    /** Key of the message of improved maintainability. */
    static final String MAINTAINABILITY_IMPROVED_KEY = "feedback.refactoring.maintainabilityImproved";

    /** Key of the message of insufficient maintainability. */
    static final String MAINTAINABILITY_NOT_IMPROVED_KEY = "feedback.refactoring.maintainabilityNotImproved";


    /** Runs against the starter. */
    private final RefactoringBaselineRepository baselines;

    /** Writes the evidence block. */
    private final ObjectMapper objectMapper;

    /**
     * Applies the refactoring rule to an evaluation.
     * @param challenge the challenge of the attempt
     * @param result the evaluation, as the engine computed it
     * @return the evaluation with the rule applied
     */
    public EngineResult apply(PracticalChallengeEntity challenge, EngineResult result) {
        if (result == null || result.getStatus() != EngineResultStatus.COMPLETED || !isRefactoring(challenge)) {
            return result;
        }
        RefactoringBaselineEntity baseline = pinnedBaseline(challenge, result);
        if (baseline == null) {
            throw new RefactoringBaselineException(HttpStatus.CONFLICT,
                    PracticalErrorCode.PRACTICAL_REFACTORING_BASELINE_NOT_READY,
                    "No ready refactoring baseline matches the attempt template and tests commits");
        }
        RefactoringMetrics submitted = RefactoringMetrics.from(result.getStaticReport()).orElse(null);
        if (submitted == null) {
            throw new RefactoringBaselineException(HttpStatus.CONFLICT,
                    PracticalErrorCode.PRACTICAL_REFACTORING_METRICS_UNAVAILABLE,
                    "The submitted solution has no deterministic static analysis to compare");
        }
        boolean behaviorPreserved = behaviorPreserved(result.getRunnerResult());
        RefactoringVerdict verdict = verdictOf(baseline, submitted, behaviorPreserved);
        List<FeedbackItem> added = itemsOf(verdict, result.getRunnerResult());
        List<FeedbackItem> items = new ArrayList<>(result.getFeedbackItems());
        items.addAll(added);
        List<String> texts = new ArrayList<>(result.getFeedback() == null ? List.of() : result.getFeedback());
        added.forEach(item -> texts.add(item.message()));
        EngineResult.EngineResultBuilder graded = result.toBuilder()
                .evaluatedRefactoringBaselineId(baseline.getId().toString())
                .evaluatedTemplateCommitSha(baseline.getTemplateCommitSha())
                .evaluatedTestsCommitSha(baseline.getTestsCommitSha())
                .refactoringEvidence(evidenceOf(baseline, submitted, verdict, result.getRunnerResult()))
                .typeGateMet(verdict.passed())
                .feedbackItems(items).feedback(texts);
        if (!verdict.passed()) {
            graded.quality(BigDecimal.ZERO).verdict(Verdict.NOT_PASSED);
        }
        return graded.build();
    }

    /**
     * Whether a challenge is a refactoring one.
     * @param challenge the challenge, with its catalog row
     * @return true for a refactoring challenge
     */
    public static boolean isRefactoring(PracticalChallengeEntity challenge) {
        return challenge != null && challenge.getChallengeType() != null
                && PracticalChallengeCatalog.typeOfId(challenge.getChallengeType().getId())
                        .filter(type -> type == ChallengeType.REFACTORING).isPresent();
    }

    /**
     * Selects a usable reference before any external I/O.
     * @param challenge the evaluated challenge
     * @param templateSha the immutable attempt starting commit
     * @param testsSha the captured tests commit
     * @return exact baseline identifier
     */
    public String pinBaseline(PracticalChallengeEntity challenge, String templateSha, String testsSha) {
        if (templateSha == null || templateSha.isBlank() || testsSha == null || testsSha.isBlank()) {
            throw new RefactoringBaselineException(HttpStatus.CONFLICT,
                    PracticalErrorCode.PRACTICAL_REFACTORING_BASELINE_NOT_READY,
                    "Refactoring evaluations require immutable template and tests commits");
        }
        return baselines
                .findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaAndStatusOrderByRequestedAtDesc(
                        challenge.getId(), templateSha, testsSha, BaselineStatus.READY)
                .map(baseline -> baseline.getId().toString())
                .orElseThrow(() -> new RefactoringBaselineException(HttpStatus.CONFLICT,
                        PracticalErrorCode.PRACTICAL_REFACTORING_BASELINE_NOT_READY,
                        "No ready baseline matches the attempt template and evaluation tests"));
    }

    /**
     * Selects a usable reference for a run that is graded with a given set of style checks: the newest ready run for
     * the commits whose style score was computed with exactly those checks. Comparing a style score with one computed
     * under other checks would make the style gate meaningless, so no match is a refusal, not a fallback.
     * @param challenge the evaluated challenge
     * @param templateSha the immutable attempt starting commit
     * @param testsSha the captured tests commit
     * @param styleChecks the style checks of the rubric the run is graded with
     * @return exact baseline identifier
     */
    public String pinBaseline(PracticalChallengeEntity challenge, String templateSha, String testsSha,
            Set<StyleCheck> styleChecks) {
        if (templateSha == null || templateSha.isBlank() || testsSha == null || testsSha.isBlank()) {
            throw new RefactoringBaselineException(HttpStatus.CONFLICT,
                    PracticalErrorCode.PRACTICAL_REFACTORING_BASELINE_NOT_READY,
                    "Refactoring evaluations require immutable template and tests commits");
        }
        return baselines
                .findAllByChallengeIdAndTemplateCommitShaAndTestsCommitShaAndStatusOrderByRequestedAtDesc(
                        challenge.getId(), templateSha, testsSha, BaselineStatus.READY).stream()
                .filter(baseline -> usesStyleChecks(baseline, styleChecks))
                .findFirst().map(baseline -> baseline.getId().toString())
                .orElseThrow(() -> new RefactoringBaselineException(HttpStatus.CONFLICT,
                        PracticalErrorCode.PRACTICAL_REFACTORING_BASELINE_NOT_READY,
                        "No ready baseline matches the attempt template, the evaluation tests and the style checks"
                                + " of the rubric"));
    }

    private static boolean usesStyleChecks(RefactoringBaselineEntity baseline, Set<StyleCheck> styleChecks) {
        // Rows written before the style checks were stored keep the permissive behavior they always had.
        String stored = baseline.getStyleChecks();
        return stored == null || stored.isBlank() || StyleCheck.fromStored(stored).equals(styleChecks);
    }

    /**
     * Resolves the reference already bound to an attempt.
     * @param baselineId stored reference identifier
     * @param challenge attempt challenge
     * @param templateSha verified starting commit
     * @param testsSha verified tests commit
     * @param sourceHash verified starter identity hash, or null for a legacy attempt
     * @return the baseline
     */
    public RefactoringBaselineEntity baselineForAttempt(String baselineId, PracticalChallengeEntity challenge,
            String templateSha, String testsSha, String sourceHash) {
        return baselines.findById(UUID.fromString(baselineId))
                .filter(value -> value.getStatus() == BaselineStatus.READY
                        && Objects.equals(value.getChallengeId(), challenge.getId())
                        && matchesStarter(value, templateSha, sourceHash)
                        && Objects.equals(value.getTestsCommitSha(), testsSha))
                .orElseThrow(() -> new RefactoringBaselineException(HttpStatus.CONFLICT,
                        PracticalErrorCode.PRACTICAL_REFACTORING_BASELINE_NOT_READY,
                        "The attempt baseline is not available"));
    }

    private static boolean matchesStarter(RefactoringBaselineEntity baseline, String templateSha, String sourceHash) {
        if (baseline.getSourceHash() == null) {
            return Objects.equals(baseline.getTemplateCommitSha(), templateSha);
        }
        return Objects.equals(baseline.getSourceHash(), sourceHash);
    }

    private RefactoringBaselineEntity pinnedBaseline(PracticalChallengeEntity challenge, EngineResult result) {
        String template = result.getEvaluatedTemplateCommitSha();
        String tests = result.getEvaluatedTestsCommitSha();
        if (result.getEvaluatedRefactoringBaselineId() != null) {
            return baselines.findById(UUID.fromString(result.getEvaluatedRefactoringBaselineId()))
                    .filter(value -> value.getStatus() == BaselineStatus.READY
                            && Objects.equals(value.getChallengeId(), challenge.getId())
                            && (value.getSourceHash() != null
                                    || Objects.equals(value.getTemplateCommitSha(), template))
                            && Objects.equals(value.getTestsCommitSha(), tests))
                    .orElseThrow(() -> new RefactoringBaselineException(HttpStatus.CONFLICT,
                            PracticalErrorCode.PRACTICAL_REFACTORING_BASELINE_NOT_READY,
                            "The evaluated attempt references a baseline that does not match its pinned commits"));
        }
        if (template == null || tests == null) {
            throw new RefactoringBaselineException(HttpStatus.CONFLICT,
                    PracticalErrorCode.PRACTICAL_REFACTORING_BASELINE_NOT_READY,
                    "The refactoring attempt has no pinned template and tests commits");
        }
        return baselines.findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaAndStatusOrderByRequestedAtDesc(
                        challenge.getId(), template, tests, BaselineStatus.READY)
                .orElseThrow(() -> new RefactoringBaselineException(HttpStatus.CONFLICT,
                        PracticalErrorCode.PRACTICAL_REFACTORING_BASELINE_NOT_READY,
                        "No ready baseline matches the attempt template and tests commits"));
    }

    private RefactoringVerdict verdictOf(RefactoringBaselineEntity baseline, RefactoringMetrics submitted,
            boolean behaviorPreserved) {
        RefactoringMetrics frozen = baseline.metrics();
        RefactoringPolicy policy = policyOf(baseline);
        boolean maintainabilityImproved = frozen != null && submitted != null
                && meetsPolicy(frozen, submitted, policy);
        return new RefactoringVerdict(behaviorPreserved, maintainabilityImproved, frozen, submitted, policy);
    }

    private static boolean meetsPolicy(RefactoringMetrics baseline, RefactoringMetrics submitted,
            RefactoringPolicy policy) {
        BigDecimal improvement = RefactoringComparison.complexityImprovementPct(
                baseline.complexityScore(), submitted.complexityScore());
        BigDecimal regression = RefactoringComparison.styleRegressionPct(
                baseline.styleScore(), submitted.styleScore());
        return improvement.compareTo(policy.minComplexityImprovementPct()) >= 0
                && regression.compareTo(policy.maxStyleRegressionPct()) <= 0;
    }


    private static RefactoringPolicy policyOf(RefactoringBaselineEntity baseline) {
        try {
            return RefactoringPolicyParser.parse(baseline.getPolicyJson());
        } catch (RuntimeException invalid) {
            throw new RefactoringBaselineException(HttpStatus.CONFLICT,
                    PracticalErrorCode.PRACTICAL_REFACTORING_BASELINE_NOT_READY,
                    "The pinned refactoring policy is not valid", invalid);
        }
    }

    private static boolean behaviorPreserved(RunnerResult run) {
        if (run == null || run.getCases() == null || run.getCases().isEmpty() || run.getCompilationError() != null) {
            return false;
        }
        if (run.getSuites() != null && run.getSuites().stream().anyMatch(suite -> !suite.completed())) {
            return false;
        }
        return run.getCases().stream().allMatch(RefactoringGrading::executedAndPassed);
    }

    private static boolean executedAndPassed(CaseResult test) {
        return !test.isIgnored() && !test.isTimedOut() && !test.isNotExecuted() && test.isPassed();
    }

    private static List<FeedbackItem> itemsOf(RefactoringVerdict verdict, RunnerResult run) {
        List<FeedbackItem> items = new ArrayList<>();
        if (verdict.behaviorPreserved()) {
            items.add(item(FeedbackSeverity.INFO, BEHAVIOR_PRESERVED_KEY, passed(run), total(run)));
        } else {
            items.add(item(FeedbackSeverity.ERROR, BEHAVIOR_BROKEN_KEY, passed(run), total(run)));
        }
        if (verdict.maintainabilityImproved()) {
            items.add(item(FeedbackSeverity.INFO, MAINTAINABILITY_IMPROVED_KEY,
                    verdict.policy().minComplexityImprovementPct()));
        } else {
            items.add(item(FeedbackSeverity.WARNING, MAINTAINABILITY_NOT_IMPROVED_KEY,
                    verdict.policy().minComplexityImprovementPct()));
        }
        return items;
    }

    private static int passed(RunnerResult run) {
        return run == null || run.getCases() == null ? 0
                : (int) run.getCases().stream().filter(RefactoringGrading::executedAndPassed).count();
    }

    private static int total(RunnerResult run) {
        return run == null || run.getCases() == null ? 0 : run.getCases().size();
    }

    private static FeedbackItem item(FeedbackSeverity severity, String key, Object... arguments) {
        return FeedbackItem.general(FeedbackSource.CASE, CATEGORY, severity, DimensionType.CORRECTNESS,
                FeedbackMessages.forStudent().get(key, arguments)).withMessage(key, arguments);
    }

    private String evidenceOf(RefactoringBaselineEntity baseline, RefactoringMetrics submitted,
            RefactoringVerdict verdict, RunnerResult run) {
        Map<String, Object> behavior = new LinkedHashMap<>();
        behavior.put("preserved", verdict.behaviorPreserved());
        behavior.put("tests_passed", passed(run));
        behavior.put("tests_total", total(run));
        Map<String, Object> maintainability = new LinkedHashMap<>();
        maintainability.put("baseline", metricsMap(verdict.baseline()));
        maintainability.put("submitted", metricsMap(submitted));
        maintainability.put("delta", deltaMap(verdict.baseline(), submitted));
        maintainability.put("thresholds", Map.of(
                "min_complexity_improvement_pct", verdict.policy().minComplexityImprovementPct(),
                "max_style_regression_pct", verdict.policy().maxStyleRegressionPct()));
        maintainability.put("improved", verdict.maintainabilityImproved());
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("behavior", behavior);
        evidence.put("maintainability", maintainability);
        evidence.put("policy_version", RefactoringPolicy.SCHEMA_VERSION);
        evidence.put("tests_sha", baseline.getTestsCommitSha());
        try {
            return objectMapper.writeValueAsString(evidence);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("The refactoring evidence could not be serialized", failure);
        }
    }

    private static Map<String, Object> metricsMap(RefactoringMetrics metrics) {
        if (metrics == null) {
            return Map.of();
        }
        return Map.of(
                "complexity_score", metrics.complexityScore(),
                "style_score", metrics.styleScore(),
                "cyclomatic_complexity", metrics.cyclomaticComplexity(),
                "max_nesting_depth", metrics.maxNestingDepth(),
                "complexity_issue_count", metrics.complexityIssueCount(),
                "style_issue_count", metrics.styleIssueCount());
    }

    private static Map<String, Object> deltaMap(RefactoringMetrics baseline, RefactoringMetrics submitted) {
        if (baseline == null || submitted == null) {
            return Map.of();
        }
        return Map.of(
                "complexity_improvement_pct", RefactoringComparison.complexityImprovementPct(
                        baseline.complexityScore(), submitted.complexityScore()),
                "style_regression_pct", RefactoringComparison.styleRegressionPct(
                        baseline.styleScore(), submitted.styleScore()));
    }

    /**
     * The outcome of the two refactoring gates.
     * @param behaviorPreserved whether every executable test passed
     * @param maintainabilityImproved whether the policy thresholds are met
     * @param baseline frozen metrics
     * @param submitted submitted metrics
     * @param policy frozen policy
     */
    private record RefactoringVerdict(boolean behaviorPreserved, boolean maintainabilityImproved,
            RefactoringMetrics baseline, RefactoringMetrics submitted, RefactoringPolicy policy) {

        boolean passed() {
            return behaviorPreserved && maintainabilityImproved;
        }
    }
}
