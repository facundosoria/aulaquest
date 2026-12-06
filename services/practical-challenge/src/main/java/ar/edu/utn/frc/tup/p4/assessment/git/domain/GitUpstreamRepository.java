package ar.edu.utn.frc.tup.p4.assessment.git.domain;

/**
 * Where the proxy pushes the work of an attempt (GIT-002, GIT-011): the upstream
 * repository URL and the server-side credential header. Both are derived from the
 * trusted session and attempt state, never from the client path.
 *
 * <p>The type is not a record on purpose: its {@link #toString()} never prints the
 * credential, so a log line or an exception that mentions the repository cannot
 * leak the GitHub App token (GIT-003).
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidFieldNameMatchingMethodName"})
public final class GitUpstreamRepository {

    /** Upstream repository URL, never returned to the client. */
    private final String gitUrl;

    /** Full Authorization header value, never returned, logged or evented. */
    private final String authorization;

    /**
     * Creates the repository binding.
     * @param repositoryUrl the upstream repository URL
     * @param credential the server-side Authorization header value
     */
    public GitUpstreamRepository(String repositoryUrl, String credential) {
        this.gitUrl = repositoryUrl;
        this.authorization = credential;
    }

    /**
     * Gives the upstream repository URL.
     * @return the URL
     */
    public String gitUrl() {
        return gitUrl;
    }

    /**
     * Gives the server-side Authorization header value.
     * @return the credential header, never log it
     */
    public String authorization() {
        return authorization;
    }

    /**
     * Masked text form, safe for logs and exceptions.
     * @return a form without the URL or the credential
     */
    @Override
    public String toString() {
        return "GitUpstreamRepository[redacted]";
    }
}
