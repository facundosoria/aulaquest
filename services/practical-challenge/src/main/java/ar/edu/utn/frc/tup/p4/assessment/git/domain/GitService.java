package ar.edu.utn.frc.tup.p4.assessment.git.domain;

/**
 * One of the exact Smart HTTP endpoints the proxy matches (GIT-001, CON-207). The
 * suffix is what is appended to the upstream repository URL, so the client never
 * dictates the upstream path: the proxy rebuilds it from the matched endpoint.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidFieldNameMatchingMethodName"})
public enum GitService {

    /** Advertisement of the refs for a fetch, requested with {@code service=git-upload-pack}. */
    INFO_REFS_UPLOAD("/info/refs?service=git-upload-pack", true, false, "GET"),

    /** Advertisement of the refs for a push, requested with {@code service=git-receive-pack}. */
    INFO_REFS_RECEIVE("/info/refs?service=git-receive-pack", true, true, "GET"),

    /** The upload-pack endpoint that serves a clone or fetch. */
    UPLOAD_PACK("/git-upload-pack", false, false, "POST"),

    /** The receive-pack endpoint that accepts a push. */
    RECEIVE_PACK("/git-receive-pack", false, true, "POST");

    /** Path and query appended to the upstream repository URL. */
    private final String smartSuffix;

    /** Whether this endpoint advertises the refs instead of transferring a pack. */
    private final boolean infoRefs;

    /** Whether the request may push data upstream. */
    private final boolean receive;

    /** HTTP method of the endpoint. */
    private final String httpMethod;

    GitService(String suffix, boolean advertisesRefs, boolean acceptsPush, String method) {
        this.smartSuffix = suffix;
        this.infoRefs = advertisesRefs;
        this.receive = acceptsPush;
        this.httpMethod = method;
    }

    /**
     * Gives the Smart HTTP suffix to append to the upstream repository URL.
     * @return the path and query of the endpoint
     */
    public String smartSuffix() {
        return smartSuffix;
    }

    /**
     * Tells whether the endpoint advertises the refs.
     * @return true for the two {@code info/refs} services
     */
    public boolean isInfoRefs() {
        return infoRefs;
    }

    /**
     * Tells whether the endpoint can push data upstream.
     * @return true for the receive-pack services
     */
    public boolean isReceive() {
        return receive;
    }

    /**
     * Gives the HTTP method of the endpoint.
     * @return the method
     */
    public String httpMethod() {
        return httpMethod;
    }
}
