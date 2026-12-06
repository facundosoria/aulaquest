package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.web;

/**
 * One of the exact Smart HTTP endpoints of the teacher Git route.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidFieldNameMatchingMethodName"})
public enum TeacherGitService {

    /** Advertisement of the refs for a fetch. */
    INFO_REFS_UPLOAD("/info/refs?service=git-upload-pack", true, false, "GET"),

    /** Advertisement of the refs for a push. */
    INFO_REFS_RECEIVE("/info/refs?service=git-receive-pack", true, true, "GET"),

    /** The upload-pack endpoint that serves a clone or fetch. */
    UPLOAD_PACK("/git-upload-pack", false, false, "POST"),

    /** The receive-pack endpoint that accepts a push. */
    RECEIVE_PACK("/git-receive-pack", false, true, "POST");

    /** Path and query appended to the canonical upstream repository URL. */
    private final String upstreamSuffix;

    /** Whether the endpoint advertises refs. */
    private final boolean infoRefs;

    /** Whether the endpoint may write upstream. */
    private final boolean receive;

    /** HTTP method of the endpoint. */
    private final String verb;

    TeacherGitService(String suffix, boolean advertisesRefs, boolean acceptsPush, String method) {
        this.upstreamSuffix = suffix;
        this.infoRefs = advertisesRefs;
        this.receive = acceptsPush;
        this.verb = method;
    }

    /**
     * Gives the upstream Smart HTTP suffix.
     * @return path and query
     */
    public String smartSuffix() {
        return upstreamSuffix;
    }

    /**
     * Tells whether the endpoint advertises refs.
     * @return true for the two info/refs services
     */
    public boolean isInfoRefs() {
        return infoRefs;
    }

    /**
     * Tells whether the endpoint may write upstream.
     * @return true for receive-pack
     */
    public boolean isReceive() {
        return receive;
    }

    /**
     * Gives the HTTP method of the endpoint.
     * @return the method
     */
    public String httpMethod() {
        return verb;
    }
}
