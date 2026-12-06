package ar.edu.utn.frc.tup.p4.bugfix.application;

import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineStatus;
import ar.edu.utn.frc.tup.p4.bugfix.domain.BugFixVerdict;
import ar.edu.utn.frc.tup.p4.bugfix.infrastructure.BugFixBaselineEntity;
import ar.edu.utn.frc.tup.p4.bugfix.infrastructure.BugFixBaselineRepository;
import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.engine.Verdict;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackMessages;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSeverity;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSource;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCatalog;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Applies the rule of a bug-fixing challenge to a completed evaluation: the
 * student passes only when every test that failed with the original code passes
 * now. When that is not met the quality is zero, so no approval threshold is
 * reached. A challenge of any other type, or an evaluation that is not
 * completed, is returned untouched.
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class BugFixGrading {

    /**
     * First version of the rule that also fails a fix breaking a test that passed with the original code. An
     * attempt without a pinned version keeps the historical rule.
     */
    public static final int NO_REGRESSION_RULE_VERSION = 1;

    /** Category of the items this rule adds. */
    public static final String CATEGORY = "BUG_FIX";

    /** Key of the message of a fixed bug. */
    static final String FIXED_KEY = "feedback.bugFix.fixed";

    /** Key of the message of a bug that is not fixed. */
    static final String NOT_FIXED_KEY = "feedback.bugFix.notFixed";

    /** Key of the message of the tests the fix broke. */
    static final String REGRESSIONS_KEY = "feedback.bugFix.regressions";

    /** Runs against the original code. */
    private final BugFixBaselineRepository baselines;

    /**
     * Applies the rule to an evaluation of an attempt of the challenge. Without
     * a ready run against the original code for the tests that graded it, every
     * test must pass: that is never weaker than the rule.
     * @param challenge the challenge of the attempt, with its catalog row
     * @param result the evaluation, as the engine computed it
     * @return the evaluation with the rule applied
     */
    public EngineResult apply(PracticalChallengeEntity challenge, EngineResult result) {
        return apply(challenge, result, null);
    }

    /**
     * Applies the rule the attempt was started under. Without a pinned version the historical rule applies: only the
     * originally failing tests have to pass. From {@link #NO_REGRESSION_RULE_VERSION} on, a test that passed with the
     * original code must still run and pass.
     * @param challenge the challenge of the attempt, with its catalog row
     * @param result the evaluation, as the engine computed it
     * @param ruleVersion the rule version pinned to the attempt, or null for the historical rule
     * @return the evaluation with the rule applied
     */
    public EngineResult apply(PracticalChallengeEntity challenge, EngineResult result, Integer ruleVersion) {
        if (result == null || result.getStatus() != EngineResultStatus.COMPLETED || !isBugFixing(challenge)) {
            return result;
        }
        boolean strict = ruleVersion != null && ruleVersion >= NO_REGRESSION_RULE_VERSION;
        BugFixVerdict verdict = verdictOf(challenge, result, strict);
        List<FeedbackItem> added = itemsOf(verdict, strict);
        List<FeedbackItem> items = new ArrayList<>(result.getFeedbackItems());
        items.addAll(added);
        List<String> texts = new ArrayList<>(result.getFeedback() == null ? List.of() : result.getFeedback());
        added.forEach(item -> texts.add(item.message()));
        EngineResult.EngineResultBuilder graded = result.toBuilder().feedbackItems(items).feedback(texts);
        boolean met = strict ? verdict.metWithoutRegressions() : verdict.met();
        if (strict) {
            // Only the versioned rule records its gate; an attempt under the historical rule keeps no gate on file.
            graded.typeGateMet(met);
        }
        if (!met) {
            graded.quality(BigDecimal.ZERO).verdict(Verdict.NOT_PASSED);
        }
        return graded.build();
    }

    /**
     * Whether a challenge is a bug-fixing one.
     * @param challenge the challenge, with its catalog row
     * @return true for a bug-fixing challenge
     */
    public static boolean isBugFixing(PracticalChallengeEntity challenge) {
        return challenge != null && challenge.getChallengeType() != null
                && PracticalChallengeCatalog.typeOfId(challenge.getChallengeType().getId())
                        .filter(type -> type == ChallengeType.BUG_FIXING).isPresent();
    }

    /**
     * The rule version a new attempt of the challenge is pinned to. Decided only by the persisted catalog type, never
     * by anything the client sent.
     * @param challenge the challenge of the new attempt, with its catalog row
     * @return the current version for a bug-fixing challenge, null for any other type
     */
    public static Integer ruleVersionForNewAttempt(PracticalChallengeEntity challenge) {
        return isBugFixing(challenge) ? NO_REGRESSION_RULE_VERSION : null;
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
            throw new BugFixBaselineException(HttpStatus.CONFLICT,
                    PracticalErrorCode.PRACTICAL_BUG_FIX_BASELINE_NOT_READY,
                    "Bug-fixing evaluations require immutable template and tests commits");
        }
        return baselines
                .findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaAndStatusOrderByRequestedAtDesc(
                        challenge.getId(), templateSha, testsSha, BaselineStatus.READY)
                .map(baseline -> baseline.getId().toString())
                .orElseThrow(() -> new BugFixBaselineException(HttpStatus.CONFLICT,
                        PracticalErrorCode.PRACTICAL_BUG_FIX_BASELINE_NOT_READY,
                        "No ready baseline matches the attempt template and evaluation tests"));
    }

    /**
     * Resolves the reference already bound to an attempt, even after teacher edits.
     * @param baselineId stored reference identifier
     * @param challenge attempt challenge
     * @param templateSha verified starting commit
     * @return immutable reference facts
     */
    public BugFixBaselineView baselineForAttempt(String baselineId, PracticalChallengeEntity challenge,
            String templateSha) {
        return baselines.findById(UUID.fromString(baselineId))
                .filter(value -> value.getStatus() == BaselineStatus.READY
                        && java.util.Objects.equals(value.getChallengeId(), challenge.getId())
                        && java.util.Objects.equals(value.getTemplateCommitSha(), templateSha))
                .map(BugFixBaselineView::of)
                .orElseThrow(() -> new BugFixBaselineException(HttpStatus.CONFLICT,
                        PracticalErrorCode.PRACTICAL_BUG_FIX_BASELINE_NOT_READY,
                        "The attempt baseline is not available"));
    }

    private BugFixVerdict verdictOf(PracticalChallengeEntity challenge, EngineResult result, boolean strict) {
        RunnerResult run = result.getRunnerResult();
        String templateSha = result.getEvaluatedTemplateCommitSha();
        String testsSha = result.getEvaluatedTestsCommitSha();
        Optional<BugFixBaselineEntity> baseline = Optional.empty();
        if (result.getEvaluatedBaselineId() != null) {
            baseline = baselines.findById(UUID.fromString(result.getEvaluatedBaselineId()))
                    .filter(value -> value.getStatus() == BaselineStatus.READY
                            && java.util.Objects.equals(value.getChallengeId(), challenge.getId())
                            && java.util.Objects.equals(value.getTemplateCommitSha(), templateSha)
                            && java.util.Objects.equals(value.getTestsCommitSha(), testsSha));
        } else if (templateSha != null && testsSha != null) {
            baseline = baselines
                    .findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaAndStatusOrderByRequestedAtDesc(
                            challenge.getId(), templateSha, testsSha, BaselineStatus.READY);
        }
        if (baseline.isPresent()) {
            return compare(baseline.get().failingTestIds(), baseline.get().passingTestIds(), run, strict);
        }
        if (result.getEvaluatedBaselineId() != null) {
            throw new BugFixBaselineException(HttpStatus.CONFLICT,
                    PracticalErrorCode.PRACTICAL_BUG_FIX_BASELINE_NOT_READY,
                    "The evaluated attempt references a baseline that does not match its pinned commits");
        }
        List<String> every = run == null || run.getCases() == null ? List.of()
                : run.getCases().stream().map(CaseResult::getCaseId).toList();
        return compare(every, List.of(), run, strict);
    }

    private static BugFixVerdict compare(List<String> failing, List<String> passing, RunnerResult run,
            boolean strict) {
        return strict ? BugFixVerdict.ofExecutedTests(failing, passing, run) : BugFixVerdict.of(failing, passing, run);
    }

    /**
     * The findings of the verdict. Under the no-regression rule a fix that breaks a test that passed does not pass,
     * so it is not announced as fixed: the regressions finding alone tells what is left. Under the previous rule the
     * regressions are only a warning and the fix still passes, so it is announced.
     * @param verdict the comparison with the original code
     * @param strict whether the no-regression rule applies
     * @return the findings, in reading order
     */
    private static List<FeedbackItem> itemsOf(BugFixVerdict verdict, boolean strict) {
        List<FeedbackItem> items = new ArrayList<>();
        boolean passes = strict ? verdict.metWithoutRegressions() : verdict.met();
        if (passes) {
            items.add(item(FeedbackSeverity.INFO, FIXED_KEY, verdict.required()));
        } else if (!verdict.met()) {
            items.add(item(FeedbackSeverity.ERROR, NOT_FIXED_KEY, verdict.required(), verdict.fixed()));
        }
        if (!verdict.regressions().isEmpty()) {
            items.add(item(strict ? FeedbackSeverity.ERROR : FeedbackSeverity.WARNING, REGRESSIONS_KEY,
                    verdict.regressions().size()));
        }
        return items;
    }

    private static FeedbackItem item(FeedbackSeverity severity, String key, Object... arguments) {
        return FeedbackItem.general(FeedbackSource.CASE, CATEGORY, severity, DimensionType.CORRECTNESS,
                FeedbackMessages.forStudent().get(key, arguments)).withMessage(key, arguments);
    }
}
