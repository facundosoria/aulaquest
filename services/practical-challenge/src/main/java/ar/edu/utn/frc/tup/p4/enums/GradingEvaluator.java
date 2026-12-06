package ar.edu.utn.frc.tup.p4.enums;

/**
 * Which evaluator grades a repository attempt.
 *
 * <p>This choice is independent of the assessment environment mode and of the Tutor's
 * AI-usage evaluation. Configuring rubric content does not by itself select {@link #LLM}:
 * the creator has to select it explicitly, and every attempt pins the value that was
 * configured when it was inserted.
 */
@SuppressWarnings("PMD.CommentSize")
public enum GradingEvaluator {

    /** Existing deterministic Practical evaluator; the default for every legacy row. */
    INTERNAL,

    /** Practical-owned grading with controlled model inference. */
    LLM
}
