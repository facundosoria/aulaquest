package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.web;

/**
 * HTTP statuses used by the teacher Git route. They are named so the proxy and
 * its refusals stay readable and Checkstyle sees no magic numbers.
 */
public final class TeacherGitHttpStatus {

    /** A successful Git answer. */
    public static final int OK = 200;

    /** First status that is not a successful Git answer, including redirects. */
    public static final int FIRST_NON_SUCCESS = 300;

    /** The push cannot be parsed. */
    public static final int BAD_REQUEST = 400;

    /** The Basic credential is missing or not valid. */
    public static final int UNAUTHORIZED = 401;

    /** The path is not one of the exact Smart HTTP endpoints. */
    public static final int NOT_FOUND = 404;

    /** The credential is not bound to this challenge or repository. */
    public static final int FORBIDDEN = 403;

    /** The challenge is not ready or another writer holds the guard. */
    public static final int CONFLICT = 409;

    /** The staged request exceeds the configured bound. */
    public static final int PAYLOAD_TOO_LARGE = 413;

    /** The Smart HTTP content type is missing. */
    public static final int UNSUPPORTED_MEDIA_TYPE = 415;

    /** The upstream provider could not serve the request. */
    public static final int BAD_GATEWAY = 502;

    /** The challenge repository is not ready or unavailable. */
    public static final int UNAVAILABLE = 503;

    private TeacherGitHttpStatus() {
        // no instances
    }
}
