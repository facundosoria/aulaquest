package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineException;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixGrading;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringGrading;
import ar.edu.utn.frc.tup.p4.services.AttemptTemplateBindingService;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineException;
import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.engine.NotGradedMetrics;
import ar.edu.utn.frc.tup.p4.engine.completion.EvaluationCompletionService;
import ar.edu.utn.frc.tup.p4.engine.completion.UnchangedSubmissionGrading;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionResult;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSeverity;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSource;
import ar.edu.utn.frc.tup.p4.engine.motor.MotorCorrectionPublisher;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisReport;
import ar.edu.utn.frc.tup.p4.entities.CorrectionDimensionEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.entities.ExecutionEntity;
import ar.edu.utn.frc.tup.p4.enums.CorrectionReason;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.repositories.CorrectionDimensionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ExecutionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileDimensionWeightJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.TestExecutionJpaRepository;
import ar.edu.utn.frc.tup.p4.services.EngineCorrectionMapper;
import ar.edu.utn.frc.tup.p4.services.EvaluationProfileMapper;
import ar.edu.utn.frc.tup.p4.services.ExecutionMapper;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import io.micrometer.core.instrument.MeterRegistry;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Finalizes a partial correction when the sandbox's result arrives: it loads
 * the {@code PARTIAL} correction whose execution carries the id of the run
 * ({@code sandboxExecutionId}), aggregates the static dimensions it stored
 * with what the sandbox reported (through the same
 * {@link EvaluationCompletionService} as the synchronous mode), and updates
 * the correction in place. The component that sends the code to the sandbox
 * has to write the id of the run in that execution before the notice can
 * arrive; without it nothing matches. It is idempotent: a result for a run
 * that has no partial correction, because it was already completed or was
 * never stored, is ignored. Two deliveries racing for the same correction
 * cannot both win, because the correction carries an optimistic lock version.
 * Finishing a correction is announced through the {@link MotorCorrectionPublisher}, which is
 * how Motor is told: this is the single place that finalizes, shared by the
 * listener and the sweeper.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class SandboxResultProcessor {

    /**
     * Category of the feedback item of a run that was not graded because of the environment.
     */
    private static final String ENVIRONMENT_CATEGORY = "ENVIRONMENT";

    /**
     * Feedback of a bug-fixing run whose pinned baseline can no longer grade it.
     */
    static final String BASELINE_UNAVAILABLE_FEEDBACK = "The reference run of this bug-fixing challenge is not"
            + " available, so this attempt could not be graded; the teacher will review it";

    /**
     * Stored executions, where the id of the sandbox's run is recorded.
     */
    private final ExecutionJpaRepository executionRepository;

    /**
     * Stored engine corrections.
     */
    private final EngineCorrectionJpaRepository correctionRepository;

    /**
     * Stored correction dimensions.
     */
    private final CorrectionDimensionJpaRepository dimensionRepository;

    /**
     * Stored test results.
     */
    private final TestExecutionJpaRepository testExecutionRepository;

    /**
     * Stored weights of the evaluation profiles.
     */
    private final ProfileDimensionWeightJpaRepository weightRepository;

    /**
     * Aggregates the data into the domain result.
     */
    private final EvaluationCompletionService completionService;

    /**
     * Maps the domain result to the correction entities.
     */
    private final EngineCorrectionMapper correctionMapper;

    /**
     * Maps the sandbox run to the execution entities.
     */
    private final ExecutionMapper executionMapper;

    /**
     * Rebuilds the engine's rubric from the stored profile.
     */
    private final EvaluationProfileMapper profileMapper;

    /**
     * Tells Motor the correction is final.
     */
    private final MotorCorrectionPublisher motorPublisher;

    /**
     * Registry the not-graded corrections are counted in, if the application has one.
     */
    private final ObjectProvider<MeterRegistry> meterRegistry;

    /** Routes committed evidence without reading uncommitted execution rows. */
    private final org.springframework.context.ApplicationEventPublisher events;

    /**
     * Rule of the bug-fixing challenges. Unit-built instances have none and
     * grade every challenge as the engine computed it.
     */
    private BugFixGrading bugFixGrading;

    /** Rule of the refactoring challenges. Unit-built instances have none. */
    private RefactoringGrading refactoringGrading;

    /** Rule that fails a submission equal to the starting tree. Unit-built instances have none. */
    private UnchangedSubmissionGrading unchangedSubmissionGrading;

    /** Writes the grading in one transaction. Unit-built instances have none and run the grading directly. */
    private TransactionTemplate writeTransaction;

    /** Reads the attempt of a run in a short transaction. Unit-built instances have none. */
    private TransactionTemplate readTransaction;

    /** Rule version pinned to each attempt. Unit-built instances have none and grade with the historical rule. */
    private AttemptTemplateBindingService templateBindings;

    /**
     * Wires the reader of the per-attempt pinned grading rule.
     * @param bindings attempt binding reader
     */
    @Autowired(required = false)
    public void setTemplateBindings(AttemptTemplateBindingService bindings) {
        this.templateBindings = bindings;
    }

    /**
     * Wires the transaction manager that lets the Git reads of the grading run before its transaction opens.
     * @param transactionManager the transaction manager
     */
    @Autowired(required = false)
    public void setTransactionManager(PlatformTransactionManager transactionManager) {
        this.writeTransaction = new TransactionTemplate(transactionManager);
        this.readTransaction = new TransactionTemplate(transactionManager);
        this.readTransaction.setReadOnly(true);
    }

    /**
     * Wires the rule that fails a submission without changes.
     * @param grading the rule
     */
    @Autowired(required = false)
    public void setUnchangedSubmissionGrading(UnchangedSubmissionGrading grading) {
        this.unchangedSubmissionGrading = grading;
    }

    /**
     * Wires the rule of the refactoring challenges.
     * @param grading the refactoring rule
     */
    @Autowired(required = false)
    public void setRefactoringGrading(RefactoringGrading grading) {
        this.refactoringGrading = grading;
    }

    /**
     * Wires the rule of the bug-fixing challenges.
     * @param grading the rule
     */
    @Autowired(required = false)
    public void setBugFixGrading(BugFixGrading grading) {
        this.bugFixGrading = grading;
    }

    /**
     * Whether a run has a partial correction waiting for it. It lets the
     * caller skip fetching the result of a run that was already completed.
     * @param sandboxExecutionId the id of the run within the sandbox
     * @return {@code true} if there is a partial correction to complete
     */
    @Transactional(readOnly = true)
    public boolean hasPending(String sandboxExecutionId) {
        return !pendingCorrections(sandboxExecutionId).isEmpty();
    }

    /**
     * Completes the partial correction the result belongs to.
     * @param sandboxResult the result, already in the engine's terms
     * @return the completed evaluation, or empty if there was no partial correction to complete
     */
    public Optional<EngineResult> process(SandboxResult sandboxResult) {
        Optional<Boolean> unchanged = unchangedBeforeTransaction(sandboxResult);
        return inTransaction(writeTransaction, () -> complete(sandboxResult, unchanged));
    }

    /**
     * Compares the submission with the starting commit before the grading transaction opens, so the two Git reads
     * (with their retries) never hold a database connection. It is only needed by a graded result.
     * @param sandboxResult the result, already in the engine's terms
     * @return whether the submission equals the starting tree, empty when unknown or not needed
     */
    private Optional<Boolean> unchangedBeforeTransaction(SandboxResult sandboxResult) {
        if (unchangedSubmissionGrading == null || !sandboxResult.isGraded()) {
            return Optional.empty();
        }
        String attemptId = inTransaction(readTransaction, () -> {
            List<EngineCorrectionEntity> pending = pendingCorrections(sandboxResult.getSandboxExecutionId());
            return pending.isEmpty() ? null : pending.getLast().getAttempt().getId();
        });
        return attemptId == null ? Optional.empty() : unchangedSubmissionGrading.unchanged(attemptId);
    }

    private static <T> T inTransaction(TransactionTemplate template, Supplier<T> work) {
        return template == null ? work.get() : template.execute(status -> work.get());
    }

    private Optional<EngineResult> complete(SandboxResult sandboxResult, Optional<Boolean> unchanged) {
        List<EngineCorrectionEntity> pending = pendingCorrections(sandboxResult.getSandboxExecutionId());
        if (pending.isEmpty()) {
            log.info("Sandbox result ignored: run {} has no partial correction", sandboxResult.getSandboxExecutionId());
            return Optional.empty();
        }
        EngineCorrectionEntity correction = pending.getLast();
        closeDuplicates(pending, correction);
        if (correction.getAttempt().getGradingEvaluator() == ar.edu.utn.frc.tup.p4.enums.GradingEvaluator.LLM) {
            correction.markEvidenceOnly();
        }
        if (!sandboxResult.isGraded()) {
            return Optional.of(referToTeacher(correction, sandboxResult.getSandboxExecutionId(),
                    sandboxResult.getUngradedFeedback(), sandboxResult.getUngradedReason()));
        }
        List<CorrectionDimensionEntity> rows = dimensionRepository.findAllByEngineCorrectionId(correction.getId());

        StaticAnalysisReport staticReport = correctionMapper.toStaticReport(rows).orElse(null);
        EvaluationProfile profile = profileMapper.toProfile(correction.getEvaluationProfile(),
                weightRepository.findAllByEvaluationProfileId(correction.getEvaluationProfile().getId()));
        ar.edu.utn.frc.tup.p4.criteria.eval.CriteriaReport criteriaReport = correctionMapper.toCriteriaReport(rows)
                .orElse(null);
        EngineResult computed = completionService.complete(staticReport, criteriaReport, profile,
                sandboxResult.getRunnerResult(),
                sandboxResult.getTestsTotal());
        computed = computed.toBuilder()
                .evaluatedTemplateCommitSha(correction.getEvaluatedTemplateCommitSha())
                .evaluatedTestsCommitSha(correction.getEvaluatedTestsCommitSha())
                .evaluatedBaselineId(correction.getEvaluatedBaselineId() == null ? null
                        : correction.getEvaluatedBaselineId().toString())
                .evaluatedRefactoringBaselineId(correction.getEvaluatedRefactoringBaselineId() == null ? null
                        : correction.getEvaluatedRefactoringBaselineId().toString())
                .refactoringEvidence(correction.getRefactoringEvidence()).build();
        EngineResult result;
        try {
            result = bugFixGrading == null ? computed
                    : bugFixGrading.apply(correction.getAttempt().getPracticalChallenge(), computed,
                            templateBindings == null ? null : templateBindings.typeRuleVersion(correction.getAttempt()));
            if (refactoringGrading != null) {
                result = refactoringGrading.apply(correction.getAttempt().getPracticalChallenge(), result);
            }
            if (unchangedSubmissionGrading != null) {
                result = unchangedSubmissionGrading.apply(unchanged, result);
            }
        } catch (BugFixBaselineException unavailable) {
            // Deterministic: retrying the same answer would fail again, so it is closed, not left PARTIAL.
            log.warn("Run {} cannot be graded against its bug-fixing baseline: {}",
                    sandboxResult.getSandboxExecutionId(), unavailable.getMessage());
            return Optional.of(referToTeacher(correction, sandboxResult.getSandboxExecutionId(),
                    BASELINE_UNAVAILABLE_FEEDBACK, CorrectionReason.BUG_FIX_BASELINE_UNAVAILABLE));
        } catch (RefactoringBaselineException unavailable) {
            return Optional.of(referRefactoringUnavailable(correction, sandboxResult, unavailable));
        }

        finishCorrection(correction, rows, result, sandboxResult);
        log.info("Correction of run {} completed as {}", sandboxResult.getSandboxExecutionId(), result.getStatus());
        return Optional.of(result);
    }

    /**
     * Persists the completed result and routes it to the repository-grading
     * listener or the Motor.
     * @param correction the correction being finished
     * @param rows the stored dimension rows
     * @param result the graded result
     * @param sandboxResult the sandbox answer
     */
    private void finishCorrection(EngineCorrectionEntity correction, List<CorrectionDimensionEntity> rows,
            EngineResult result, SandboxResult sandboxResult) {
        applyToDimensions(rows, result);
        executionMapper.applyRunnerResult(correction.getExecution(), sandboxResult.getRunnerResult(),
                sandboxResult.getSandboxExecutionId());
        testExecutionRepository.saveAll(
                executionMapper.toTestExecutions(correction.getExecution(), sandboxResult.getRunnerResult()));
        EngineCorrectionStatus finalStatus = correctionMapper.toEntityStatus(result.getStatus());
        correction.applyOutcome(finalStatus, result.getQuality(),
                result.getVerdict() == null ? null : result.getVerdict().name(), correction.getExecution());
        correction.applyFeedback(correctionMapper.feedbackText(result.getFeedback()),
                correctionMapper.feedbackItemsJson(result.getFeedbackItems()), correctionMapper.reasonOf(result));
        correction.applyRefactoringEvidence(
                result.getEvaluatedRefactoringBaselineId() == null ? null
                        : java.util.UUID.fromString(result.getEvaluatedRefactoringBaselineId()),
                result.getRefactoringEvidence());
        correction.applyTypeGate(result.getTypeGateMet());
        if (finalStatus == EngineCorrectionStatus.NO_COMPILE && correction.isEvidenceOnly()) {
            correction.exposeCompilationFailure();
        }
        if (correction.isEvidenceOnly() || finalStatus == EngineCorrectionStatus.NO_COMPILE) {
            events.publishEvent(new ar.edu.utn.frc.tup.p4.services.RepositoryGradingRouteTrigger.EvidenceReady(
                    sandboxResult.getSandboxExecutionId()));
        }
        if (!correction.isEvidenceOnly()) {
            motorPublisher.publish(correction.getAttempt().getId(), finalStatus, result.getQuality(),
                    correction.getId());
        }
    }

    /**
     * Refers a refactoring correction the rule cannot grade to the teacher.
     * @param correction the correction being closed
     * @param sandboxResult the sandbox answer
     * @param unavailable why the rule refused it
     * @return the error result
     */
    private EngineResult referRefactoringUnavailable(EngineCorrectionEntity correction, SandboxResult sandboxResult,
            RefactoringBaselineException unavailable) {
        log.warn("Run {} cannot be graded against its refactoring baseline: {}",
                sandboxResult.getSandboxExecutionId(), unavailable.getMessage());
        boolean metricsUnavailable = unavailable.getCode()
                == PracticalErrorCode.PRACTICAL_REFACTORING_METRICS_UNAVAILABLE;
        return referToTeacher(correction, sandboxResult.getSandboxExecutionId(),
                metricsUnavailable
                        ? "The submitted solution could not be analyzed, so this attempt could not be graded;"
                                + " the teacher will review it"
                        : "The reference run of this refactoring challenge is not available, so this attempt"
                                + " could not be graded; the teacher will review it",
                metricsUnavailable ? CorrectionReason.REFACTORING_METRICS_UNAVAILABLE
                        : CorrectionReason.REFACTORING_BASELINE_UNAVAILABLE);
    }

    /**
     * Closes a correction the sandbox ran but that cannot be graded (the test suite does not
     * compile, the student's code ended the JVM, or a bug-fixing baseline can no longer grade
     * it). The cause is deterministic, so it is not left {@code PARTIAL} for the sweeper to
     * retry: it goes to {@code ERROR}, the state that means "no quality, the teacher resolves
     * it", and Motor is told so it stops waiting. Its execution is closed and its waiting
     * dimensions become {@code NOT_GRADED}, so nothing is left waiting for a result that will
     * not come.
     * @param correction the partial correction
     * @param sandboxExecutionId the id of the run within the sandbox
     * @param feedback the feedback for the student
     * @param reason why it was not graded
     * @return an {@code ERROR} evaluation with the feedback for the student
     */
    private EngineResult referToTeacher(EngineCorrectionEntity correction, String sandboxExecutionId,
            String feedback, CorrectionReason reason) {
        correction.markError();
        List<FeedbackItem> ungradedItems = List.of(FeedbackItem.general(FeedbackSource.CASE, ENVIRONMENT_CATEGORY,
                FeedbackSeverity.ERROR, DimensionType.CORRECTNESS, feedback));
        correction.applyFeedback(feedback, correctionMapper.feedbackItemsJson(ungradedItems), reason);
        correctionMapper.markNotGraded(dimensionRepository.findAllByEngineCorrectionId(correction.getId()));
        executionMapper.closeNotGraded(correction.getExecution());
        String attemptId = correction.getAttempt().getId();
        motorPublisher.publish(attemptId, EngineCorrectionStatus.ERROR, null, correction.getId());
        NotGradedMetrics.record(meterRegistry, reason);
        log.warn("Run {} of attempt {} was not graded ({}) and goes to the teacher: {}",
                sandboxExecutionId, attemptId, reason, feedback);
        return EngineResult.builder()
                .status(EngineResultStatus.ERROR)
                .dimensionResults(List.of())
                .feedback(List.of(feedback))
                .feedbackItems(ungradedItems)
                .build();
    }

    /**
     * A run id can own several executions (the same hand-over stored twice by a race). The
     * partial corrections that wait for it, oldest first by their execution, with the execution
     * id as the tie-break so the order is deterministic. The last one is the effective one: the
     * readers of an attempt take its newest finished correction, so the effective one must be
     * the newest of the group.
     * @param sandboxExecutionId the id of the run within the sandbox
     * @return the partial corrections to settle, empty if there is none
     */
    private List<EngineCorrectionEntity> pendingCorrections(String sandboxExecutionId) {
        return executionRepository.findAllBySandboxExecutionIdOrderByCreationDatetimeAsc(sandboxExecutionId)
                .stream()
                .sorted(Comparator.comparing(ExecutionEntity::getCreationDatetime,
                                Comparator.nullsFirst(Comparator.naturalOrder()))
                        .thenComparing(ExecutionEntity::getId))
                .map(execution -> correctionRepository.findByExecutionId(execution.getId()))
                .flatMap(Optional::stream)
                .filter(correction -> correction.getStatus() == EngineCorrectionStatus.PARTIAL)
                .toList();
    }

    /**
     * Closes the older partial corrections of the same attempt that share the run with the
     * effective one. They are repeats of the same hand-over, so they must not grade, publish to
     * Motor or reach the LLM a second time: each goes to {@code ERROR} as evidence only (no
     * reader of a grade shows an evidence-only row, and it is older than the effective one, so
     * "newest finished correction" reads still find the effective one), its dimensions become
     * {@code NOT_GRADED} and its execution is closed. Rows are never deleted.
     * @param pending the partial corrections of the run, oldest first
     * @param effective the correction that receives the result
     */
    private void closeDuplicates(List<EngineCorrectionEntity> pending, EngineCorrectionEntity effective) {
        for (EngineCorrectionEntity duplicate : pending) {
            if (!duplicate.getId().equals(effective.getId())
                    && duplicate.getAttempt().getId().equals(effective.getAttempt().getId())) {
                duplicate.markError();
                duplicate.markEvidenceOnly();
                correctionMapper.markNotGraded(dimensionRepository.findAllByEngineCorrectionId(duplicate.getId()));
                executionMapper.closeNotGraded(duplicate.getExecution());
                log.info("Correction {} repeats run {} of attempt {} and was closed as a duplicate of {}",
                        duplicate.getId(), duplicate.getExecution() == null ? null
                                : duplicate.getExecution().getSandboxExecutionId(),
                        effective.getAttempt().getId(), effective.getId());
            }
        }
    }

    private void applyToDimensions(List<CorrectionDimensionEntity> rows, EngineResult result) {
        List<CorrectionDimensionEntity> withoutResult = new ArrayList<>();
        for (CorrectionDimensionEntity row : rows) {
            Optional<DimensionResult> scored = result.getDimensionResults().stream()
                    .filter(dimension -> dimension.getDimensionType().name().equals(row.getDimension()))
                    .findFirst();
            if (scored.isPresent()) {
                correctionMapper.updateDimension(row, scored.get(), result);
            } else {
                withoutResult.add(row);
            }
        }
        dimensionRepository.deleteAll(withoutResult);
    }
}
