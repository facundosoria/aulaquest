package ar.edu.utn.frc.tup.p4.assessment.review.domain;

/**
 * How a teacher reviews the frozen submission of an attempt.
 *
 * <p>The value travels to the web as {@code review_mode}. Only the preview modes can run the
 * submission in the desktop app; the rest are read-only.</p>
 */
@SuppressWarnings({"PMD.CommentSize"})
public enum ReviewMode {

    /** The submission runs and its frontend is reviewed in the desktop app. */
    PREVIEW_FRONT,

    /** The submission runs and its backend is reviewed in the desktop app. */
    PREVIEW_BACK,

    /** Only the tests of the submission can be reviewed; nothing is started. */
    TESTS_ONLY,

    /** The answer is an SQL script, reviewed without a desktop composition. */
    SQL_REVIEW,

    /** The answer is inline code, reviewed as text without running it. */
    STATIC_ONLY;

    /**
     * Tells whether the desktop reviewer mode can run this submission.
     * @return true for the preview modes
     */
    public boolean runsInDesktop() {
        return this == PREVIEW_FRONT || this == PREVIEW_BACK;
    }
}
