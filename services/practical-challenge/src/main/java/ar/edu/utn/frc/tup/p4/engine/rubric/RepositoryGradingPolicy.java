package ar.edu.utn.frc.tup.p4.engine.rubric;

import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResult;
import ar.edu.utn.frc.tup.p4.enums.CorrectionReason;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * Pure pre-inference policy for repository attempts already assigned to LLM grading.
 * This does not select a grading mode, invoke a model, schedule recovery or publish a correction.
 * Callers must supply trusted sandbox outcomes and recheck teacher authority atomically when publishing.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public final class RepositoryGradingPolicy {

    /**
     * Determines the next allowed action without treating infrastructure failures as student errors.
     * @param sandbox trusted execution outcome, or null while waiting
     * @param teacherCorrected whether a teacher has already corrected the attempt
     * @param aiEnabled whether the course currently allows AI
     * @return next action; only a confirmed student compilation failure has a deterministic grade
     */
    public Decision decide(SandboxResult sandbox, boolean teacherCorrected, boolean aiEnabled) {
        if (teacherCorrected) {
            return Decision.TEACHER_CORRECTED;
        }
        if (!aiEnabled) {
            return Decision.AI_DISABLED;
        }
        if (sandbox == null) {
            return Decision.WAIT_FOR_SANDBOX;
        }
        CorrectionReason reason = sandbox.getUngradedReason();
        if (reason == CorrectionReason.ENVIRONMENT_COMPILE_ERROR || reason == CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT) {
            return Decision.WAIT_FOR_RECOVERY;
        }
        if (reason == CorrectionReason.STUDENT_NO_COMPILE) {
            return Decision.COMPILATION_FAILED;
        }
        if (reason != null || !sandbox.isGraded()) {
            return Decision.EXECUTION_REVIEW;
        }
        if (sandbox.getRunnerResult() == null) {
            return Decision.WAIT_FOR_SANDBOX;
        }
        return sandbox.getRunnerResult().hasCompilationError() ? Decision.COMPILATION_FAILED : Decision.INFERENCE_ELIGIBLE;
    }

    /** Mutually exclusive next actions; none implies successful publication. */
    public enum Decision {

        /** Preserve the teacher correction and stop automatic work. */
        TEACHER_CORRECTED,

        /** Leave the attempt for teacher review, without internal-grader fallback. */
        AI_DISABLED,

        /** Wait for required execution evidence. */
        WAIT_FOR_SANDBOX,

        /** Recover infrastructure before attempting grading. */
        WAIT_FOR_RECOVERY,

        /** The execution cannot be graded automatically under this policy. */
        EXECUTION_REVIEW,

        /** Compilation succeeded, even if tests failed; model evaluation may proceed. */
        INFERENCE_ELIGIBLE,

        /** Student compilation failed; use deterministic zero without calling a model. */
        COMPILATION_FAILED;

        /**
         * Supplies only the deterministic compilation grade, never a placeholder for a pending outcome.
         * @return zero for a student compilation failure, otherwise empty
         */
        public Optional<BigDecimal> grade() {
            return this == COMPILATION_FAILED ? Optional.of(new BigDecimal("0.00")) : Optional.empty();
        }

        /**
         * Supplies feedback without leaking raw compiler output or protected test material.
         * @return deterministic compilation feedback, otherwise empty
         */
        public Optional<String> feedback() {
            return this == COMPILATION_FAILED
                    ? Optional.of("The submitted solution did not compile. The final grade is 0.") : Optional.empty();
        }
    }
}
