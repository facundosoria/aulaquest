package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.web;

/**
 * A teacher Git request whose path is not one of the exact Smart HTTP
 * endpoints. The message is safe for the client.
 */
public class TeacherGitRouteException extends RuntimeException {

    /** Serial form of the error. */
    private static final long serialVersionUID = 1L;

    /** HTTP status the filter answers with. */
    private final int httpStatus;

    /**
     * Creates the exception for a path that is not an endpoint (404).
     * @param message safe explanation
     */
    public TeacherGitRouteException(String message) {
        this(TeacherGitHttpStatus.NOT_FOUND, message);
    }

    /**
     * Creates the exception with an explicit status.
     * @param statusCode HTTP status, 404 (path) or 400 (query)
     * @param message safe explanation
     */
    public TeacherGitRouteException(int statusCode, String message) {
        super(message);
        this.httpStatus = statusCode;
    }

    /**
     * Gives the HTTP status.
     * @return 404 or 400
     */
    public int status() {
        return httpStatus;
    }
}
