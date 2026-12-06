package ar.edu.utn.frc.tup.p4.engine.rubric;

/**
 * Immutable evaluator decision for a repository attempt, independent of environment and tutor modes.
 * This internal value is not a wire DTO or a persistence mapping.
 * @param attemptId attempt whose evaluator was selected
 * @param challengeId owning challenge
 * @param mode evaluator selected at attempt creation
 * @param rubric exact LLM content, absent for internal grading
 */
@SuppressWarnings("PMD.CommentSize")
public record RepositoryGradingSelection(String attemptId, String challengeId, Mode mode, GradingRubricVersion rubric) {

    /**
     * Prevents incomplete or cross-challenge selections from reaching inference preparation.
     * @param attemptId attempt identity
     * @param challengeId owning challenge identity
     * @param mode selected evaluator
     * @param rubric exact LLM content or null for the internal evaluator
     */
    public RepositoryGradingSelection {
        if (attemptId == null || attemptId.isBlank() || challengeId == null || challengeId.isBlank() || mode == null) {
            throw new IllegalArgumentException("Attempt, challenge and grading mode are required");
        }
        if (mode == Mode.LLM && (rubric == null || !challengeId.equals(rubric.challengeId()))) {
            throw new IllegalArgumentException("LLM grading requires an exact rubric owned by the challenge");
        }
        if (mode == Mode.INTERNAL && rubric != null) {
            throw new IllegalArgumentException("Internal grading must not carry an LLM rubric");
        }
    }

    /** Evaluator identity, not the assessment environment mode or the tutor permission. */
    public enum Mode {
        /** Existing deterministic evaluator. */
        INTERNAL,
        /** Practical-owned grading with controlled model inference. */
        LLM
    }
}
