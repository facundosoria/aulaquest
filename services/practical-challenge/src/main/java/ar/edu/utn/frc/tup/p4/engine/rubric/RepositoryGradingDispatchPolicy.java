package ar.edu.utn.frc.tup.p4.engine.rubric;

import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResult;

/**
 * Combines the pinned evaluator with trusted current authority and execution evidence.
 * Produces actions only: no evaluator, network call, publication or fallback occurs here.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public final class RepositoryGradingDispatchPolicy {

    /** Existing LLM pre-inference execution policy. */
    private final RepositoryGradingPolicy execution = new RepositoryGradingPolicy();

    /**
     * Never reselects an evaluator after creation, even when course permission changes.
     * @param selection original recorded evaluator and exact rubric
     * @param sandbox trusted sandbox result, or null while pending
     * @param teacherCorrected whether a teacher has already corrected the attempt
     * @param permission latest authoritative course permission
     * @return next permitted action, not authorization to publish
     */
    public Action decide(RepositoryGradingSelection selection, SandboxResult sandbox, boolean teacherCorrected,
            RepositoryGradingSelectionPolicy.AiPermission permission) {
        if (selection == null) {
            throw new IllegalArgumentException("A recorded evaluator selection is required");
        }
        if (teacherCorrected) {
            return Action.TEACHER_CORRECTED;
        }
        if (selection.mode() == RepositoryGradingSelection.Mode.INTERNAL) {
            return Action.INTERNAL_EVALUATION;
        }
        if (permission == null || permission == RepositoryGradingSelectionPolicy.AiPermission.UNAVAILABLE) {
            return Action.WAIT_FOR_PERMISSION;
        }
        return switch (execution.decide(sandbox, false, permission == RepositoryGradingSelectionPolicy.AiPermission.ENABLED)) {
            case TEACHER_CORRECTED -> Action.TEACHER_CORRECTED;
            case AI_DISABLED -> Action.TEACHER_REVIEW;
            case WAIT_FOR_SANDBOX -> Action.WAIT_FOR_SANDBOX;
            case WAIT_FOR_RECOVERY -> Action.WAIT_FOR_RECOVERY;
            case EXECUTION_REVIEW -> Action.TEACHER_REVIEW;
            case INFERENCE_ELIGIBLE -> Action.PREPARE_INFERENCE;
            case COMPILATION_FAILED -> Action.COMPILATION_ZERO;
        };
    }

    /** Actions deliberately distinguish waiting, review and a genuine student compilation zero. */
    public enum Action {
        /** Preserve the existing teacher correction. */
        TEACHER_CORRECTED,
        /** Continue the existing internal pipeline, which still requires sandbox execution. */
        INTERNAL_EVALUATION,
        /** Resolve operational permission unavailability without changing evaluators. */
        WAIT_FOR_PERMISSION,
        /** Obtain trusted execution evidence before inference or deterministic grading. */
        WAIT_FOR_SANDBOX,
        /** Recover infrastructure without assigning a student zero. */
        WAIT_FOR_RECOVERY,
        /** Leave this LLM-mode attempt for teacher review, with no internal fallback. */
        TEACHER_REVIEW,
        /** Prepare controlled inference; model output is not automatically trusted. */
        PREPARE_INFERENCE,
        /** The original plan owns the attempt and its durable run was allocated. */
        PLAN_RUN,
        /** The original plan owns the attempt and its frozen delivery does not compile. */
        PLAN_COMPILATION_FAILED,
        /** Publish deterministic compilation feedback only after atomic authority checks. */
        COMPILATION_ZERO
    }
}
