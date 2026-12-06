package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

/** A frozen submission exceeds the configured permanent review limits. */
public class SubmissionReviewTooLargeException extends WorkspaceException {
    /** Serialization identity. */
    private static final long serialVersionUID = 1L;

    /** Creates a safe error without filenames, provider URLs or student content. */
    public SubmissionReviewTooLargeException() {
        super("The frozen submission exceeds the configured review limits");
    }
}
