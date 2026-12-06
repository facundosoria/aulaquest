package ar.edu.utn.frc.tup.p4.assessment.session.domain.exception;

/** A deadline upload claim was refused; nothing was reserved. */
@SuppressWarnings("PMD.CommentSize")
public class DeadlineUploadRefusedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Why the claim was refused. */
    public enum Reason {

        /** The feature is off, or the attempt or session does not qualify for a deadline upload. */
        NOT_ELIGIBLE,

        /** The request came before the deadline or after the upload window. */
        OUTSIDE_WINDOW,

        /** The session is not the current paired session of the attempt. */
        SESSION_NOT_CURRENT,

        /** The attempt already holds a claim for another commit or another session. */
        ALREADY_CLAIMED,

        /** The fallback head could not be read from the provider; nothing was reserved, retrying may work. */
        HEAD_UNAVAILABLE
    }

    /** Why the claim was refused. */
    private final Reason refusal;

    /**
     * Creates the refusal.
     * @param why why the claim was refused
     */
    public DeadlineUploadRefusedException(Reason why) {
        super("The deadline upload was refused: " + why);
        this.refusal = why;
    }

    /**
     * Creates the refusal with the failure that caused it.
     * @param why why the claim was refused
     * @param cause the underlying failure
     */
    public DeadlineUploadRefusedException(Reason why, Throwable cause) {
        super("The deadline upload was refused: " + why, cause);
        this.refusal = why;
    }

    /**
     * Gives why the claim was refused.
     * @return the reason
     */
    public Reason reason() {
        return refusal;
    }
}
