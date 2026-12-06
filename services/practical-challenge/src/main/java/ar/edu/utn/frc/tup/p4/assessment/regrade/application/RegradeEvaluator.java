package ar.edu.utn.frc.tup.p4.assessment.regrade.application;

import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeOutcome;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixEvaluationReferences;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringGrading;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringEvaluationReferences;
import org.springframework.beans.factory.annotation.Autowired;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixGrading;
import ar.edu.utn.frc.tup.p4.assessment.regrade.infrastructure.AttemptRegradeRepository;
import ar.edu.utn.frc.tup.p4.criteria.eval.CriteriaReport;
import ar.edu.utn.frc.tup.p4.engine.EngineService;
import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.completion.EvaluationCompletionService;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisReport;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

/**
 * Grades a copy that the sandbox ran, with the engine's pure completion, and closes its row. It writes
 * only {@code attempt_regrades}: the correction and the grade of the attempt are never touched.
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class RegradeEvaluator {

    /** Engine facade that yields the static and criteria reports of the copy. */
    private final EngineService engine;

    /** Pure completion that turns the reports and the run into quality, verdict and feedback. */
    private final EvaluationCompletionService completion;

    /** Applies bug-fixing rules using the attempt's pinned baseline. */
    private final BugFixGrading bugFixGrading;

    /** Re-corrections, to close the row. */
    private final AttemptRegradeRepository regrades;

    /** Time source for the completion instant. */
    private final Clock clock;

    /** Applies refactoring rules using the attempt's pinned baseline. */
    private RefactoringGrading refactoringGrading;

    /** Told when a re-correction closes, or null when nobody follows them. */
    private RegradeCompletionListener completionListener;

    /**
     * Wires the refactoring rule.
     * @param grading the refactoring rule
     */
    @Autowired(required = false)
    public void setRefactoringGrading(RefactoringGrading grading) {
        this.refactoringGrading = grading;
    }

    /**
     * Wires the listener of the rows that close, absent when nobody follows them.
     * @param listener the listener
     */
    @Autowired(required = false)
    public void setCompletionListener(RegradeCompletionListener listener) {
        this.completionListener = listener;
    }

    /**
     * Grades the copy from the run the sandbox reported.
     * @param copy the copy the sandbox ran
     * @param profile the rubric pinned to the attempt
     * @param runnerResult the run, as the sandbox reported it
     * @param testsTotal the number of tests the run had
     * @param challenge the challenge of the attempt
     * @param references the pinned bug-fixing inputs, or null for another type
     * @param refactoringReferences the pinned refactoring inputs, or null for another type
     * @return the finished outcome
     */
    public RegradeOutcome evaluate(List<SourceFile> copy, EvaluationProfile profile, RunnerResult runnerResult,
            int testsTotal, PracticalChallengeEntity challenge, BugFixEvaluationReferences references,
            RefactoringEvaluationReferences refactoringReferences) {
        StaticAnalysisReport staticReport = engine.staticPhase(copy, profile);
        CriteriaReport criteriaReport = engine.criteriaPhase(copy, profile);
        EngineResult result = completion.complete(staticReport, criteriaReport, profile, runnerResult, testsTotal);
        if (references != null) {
            result = result.toBuilder().evaluatedTemplateCommitSha(references.templateSha())
                    .evaluatedTestsCommitSha(references.testsSha()).evaluatedBaselineId(references.baselineId()).build();
        }
        if (refactoringReferences != null) {
            result = result.toBuilder().evaluatedTemplateCommitSha(refactoringReferences.templateSha())
                    .evaluatedTestsCommitSha(refactoringReferences.testsSha())
                    .evaluatedRefactoringBaselineId(refactoringReferences.baselineId()).build();
        }
        EngineResult graded = bugFixGrading.apply(challenge, result,
                references == null ? null : references.typeRuleVersion());
        if (refactoringGrading != null) {
            graded = refactoringGrading.apply(challenge, graded);
        }
        return EngineRegradeMapper.finished(graded);
    }

    /**
     * Closes a re-correction that is still pending, so a repeated event changes nothing.
     * @param regradeId the re-correction
     * @param outcome the final outcome
     * @return true if this call closed it
     */
    public boolean finish(UUID regradeId, RegradeOutcome outcome) {
        boolean closed = regrades.completeIfPending(regradeId, outcome, clock.instant());
        if (closed && completionListener != null) {
            completionListener.completed(regradeId);
        }
        return closed;
    }
}
