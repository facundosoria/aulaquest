package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

/**
 * The rendered grading prompt exceeds {@link GradingInputProperties#maxPromptChars()}.
 *
 * <p>It is deterministic over the frozen delivery, so it is never retried: a plan item goes to teacher review with
 * {@code REQUEST_TOO_LARGE} instead of sending a request the provider cannot take or a silently shortened one. The
 * message carries sizes only, never source or prompt text.
 */
@SuppressWarnings("PMD.CommentSize")
public final class GradingInputTooLargeException extends IllegalStateException {

    @java.io.Serial
    private static final long serialVersionUID = 1L;

    /** Size of the rendered prompt, in characters. */
    private final int promptChars;
    /** Configured maximum, in characters. */
    private final int maxPromptChars;

    /**
     * Creates the exception.
     * @param actualChars size of the rendered prompt
     * @param limitChars configured maximum
     */
    public GradingInputTooLargeException(int actualChars, int limitChars) {
        super("The grading prompt has " + actualChars + " characters, above the maximum of " + limitChars);
        this.promptChars = actualChars;
        this.maxPromptChars = limitChars;
    }

    /**
     * Size of the rendered prompt.
     * @return characters
     */
    public int getPromptChars() {
        return promptChars;
    }

    /**
     * Configured maximum.
     * @return characters
     */
    public int getMaxPromptChars() {
        return maxPromptChars;
    }
}
