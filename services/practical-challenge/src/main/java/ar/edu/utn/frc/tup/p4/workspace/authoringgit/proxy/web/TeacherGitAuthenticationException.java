package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.web;

/**
 * Authentication refusal of the teacher Git route. The body is plain text and
 * the 401 answer carries the Basic challenge, so a Git client can prompt for or
 * reuse its credential.
 */
public class TeacherGitAuthenticationException extends RuntimeException {

    /** Serial form of the error. */
    private static final long serialVersionUID = 1L;

    /** HTTP status of the refusal. */
    private final int httpStatus;

    /**
     * Creates the refusal.
     * @param statusCode HTTP status: 401 or 403, or 404 or 400 for a rejected route
     * @param message safe explanation
     */
    public TeacherGitAuthenticationException(int statusCode, String message) {
        super(message);
        this.httpStatus = statusCode;
    }

    /**
     * Gives the HTTP status.
     * @return 401 or 403
     */
    public int status() {
        return httpStatus;
    }
}
