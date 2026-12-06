package ar.edu.utn.frc.tup.p4.assessment.regrade.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.regrade.application.EngineRegradeMapper;
import ar.edu.utn.frc.tup.p4.assessment.regrade.application.RegradeEvidenceRecorder;
import ar.edu.utn.frc.tup.p4.assessment.regrade.application.RegradeRequest;
import ar.edu.utn.frc.tup.p4.assessment.regrade.application.RegradeRunner;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixGrading;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringGrading;
import org.springframework.beans.factory.annotation.Autowired;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeOutcome;
import ar.edu.utn.frc.tup.p4.criteria.eval.CriteriaReport;
import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.engine.EngineService;
import ar.edu.utn.frc.tup.p4.engine.completion.EvaluationCompletionService;
import ar.edu.utn.frc.tup.p4.engine.dispatch.DispatchOutcome;
import ar.edu.utn.frc.tup.p4.engine.dispatch.LocalSandboxDispatcher;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisReport;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/**
 * Phase-1 regrade runner: runs the copy synchronously in this process through the local sandbox
 * dispatcher, with the same activation as that dispatcher. It keeps no state and writes nothing,
 * so it cannot change the attempt. A copy whose runner gives no result is an ERROR, never a pass.
 */
@SuppressWarnings("PMD.CommentSize")
@Component
@Profile("!prod")
@ConditionalOnProperty(prefix = "app.engine.sandbox", name = "mode", havingValue = "local", matchIfMissing = true)
public class LocalRegradeRunner implements RegradeRunner {

    /** Engine facade that yields the static and criteria reports of the copy. */
    private final EngineService engine;

    /** Synchronous dispatcher that runs the copy through the local runner. */
    private final LocalSandboxDispatcher dispatcher;

    /** Pure completion that turns the reports and the run into quality, verdict and feedback. */
    private final EvaluationCompletionService completion;

    /** Applies the bug-fixing rule after a successful test run. */
    private final BugFixGrading bugFixGrading;

    /** Applies the refactoring rule after a successful test run; null when absent. */
    private RefactoringGrading refactoringGrading;

    /** Keeps what the run measured for a consumer that needs more than the quality; null when absent. */
    private RegradeEvidenceRecorder evidenceRecorder;

    /**
     * Wires the refactoring rule.
     * @param grading the refactoring rule
     */
    @Autowired(required = false)
    public void setRefactoringGrading(RefactoringGrading grading) {
        this.refactoringGrading = grading;
    }

    /**
     * Wires the recorder of what the run measured, absent when no consumer needs it.
     * @param recorder the recorder
     */
    @Autowired(required = false)
    public void setEvidenceRecorder(RegradeEvidenceRecorder recorder) {
        this.evidenceRecorder = recorder;
    }

    /**
     * Creates the runner.
     * @param engineService the engine facade
     * @param localDispatcher the synchronous local dispatcher
     * @param completionService the pure completion of an evaluation
     * @param grading the bug-fixing grading rule
     */
    public LocalRegradeRunner(EngineService engineService, LocalSandboxDispatcher localDispatcher,
            EvaluationCompletionService completionService, BugFixGrading grading) {
        this.engine = engineService;
        this.dispatcher = localDispatcher;
        this.completion = completionService;
        this.bugFixGrading = grading;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public RegradeOutcome run(RegradeRequest request) {
        EvaluationProfile profile = request.profile();
        StaticAnalysisReport staticReport = engine.staticPhase(request.files(), profile);
        CriteriaReport criteriaReport = engine.criteriaPhase(request.files(), profile);
        DispatchOutcome outcome = dispatcher.dispatch(UUID.randomUUID().toString(), request.files(),
                request.testFiles(), profile);
        Optional<RunnerResult> runnerResult = outcome.getRunnerResult();
        if (runnerResult.isEmpty()) {
            return RegradeOutcome.failed();
        }
        RunnerResult result = runnerResult.get();
        if (evidenceRecorder != null) {
            evidenceRecorder.record(request.regradeId(), request.attempt(), request.files(), result);
        }
        EngineResult engineResult = completion.complete(staticReport, criteriaReport, profile, result,
                result.getCases().size());
        if (request.bugFixReferences() != null) {
            engineResult = engineResult.toBuilder()
                    .evaluatedTemplateCommitSha(request.bugFixReferences().templateSha())
                    .evaluatedTestsCommitSha(request.bugFixReferences().testsSha())
                    .evaluatedBaselineId(request.bugFixReferences().baselineId()).build();
        }
        if (request.refactoringReferences() != null) {
            engineResult = engineResult.toBuilder()
                    .evaluatedTemplateCommitSha(request.refactoringReferences().templateSha())
                    .evaluatedTestsCommitSha(request.refactoringReferences().testsSha())
                    .evaluatedRefactoringBaselineId(request.refactoringReferences().baselineId()).build();
        }
        engineResult = bugFixGrading.apply(request.attempt().getPracticalChallenge(), engineResult,
                request.bugFixReferences() == null ? null : request.bugFixReferences().typeRuleVersion());
        if (refactoringGrading != null) {
            engineResult = refactoringGrading.apply(request.attempt().getPracticalChallenge(), engineResult);
        }
        RegradeOutcome finished = EngineRegradeMapper.finished(engineResult);
        if (evidenceRecorder != null && finished.typeGateMet() != null) {
            evidenceRecorder.recordTypeGate(request.regradeId(), finished.typeGateMet());
        }
        return finished;
    }
}
