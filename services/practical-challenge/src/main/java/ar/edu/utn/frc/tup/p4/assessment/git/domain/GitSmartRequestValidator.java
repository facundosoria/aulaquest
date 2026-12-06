package ar.edu.utn.frc.tup.p4.assessment.git.domain;

import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Strict validator of a Smart HTTP request path and query (GIT-001, CON-207). It
     * canonicalizes and matches exactly the three endpoints of the attempt's own
 * repository under {@code {privatePath}/assessment/git/{sessionId}/repo.git}.
 *
 * <p>The check runs on the RAW servlet path, before any decoding, and the accepted
 * suffix is restricted to the safe ASCII set, so an encoded dot, an encoded slash,
 * a backslash, a NUL or a query the proxy does not know can never reach upstream.
 * Literal dot and dot-dot segments are rejected as well. The session id must be a
 * UUID; the repository is never named by the client.
 */
@SuppressWarnings({"PMD.PreserveStackTrace", "PMD.CommentSize", "PMD.GodClass"})
public final class GitSmartRequestValidator {

    /** Message of a path that is not an exact endpoint. */
    private static final String PATH_NOT_FOUND_MESSAGE = "The requested Git path does not exist";

    /** Segment between the session id and the endpoint. */
    private static final String REPOSITORY_SEGMENT = "repo.git";

    /** Endpoint of the ref advertisement. */
    private static final String INFO_REFS = "info/refs";

    /** Endpoint of a fetch. */
    private static final String UPLOAD_PACK = "git-upload-pack";

    /** Endpoint of a push. */
    private static final String RECEIVE_PACK = "git-receive-pack";

    /** Query parameter of the ref advertisement. */
    private static final String SERVICE_PARAMETER = "service";

    /** Value of the upload advertisement query. */
    private static final String UPLOAD_SERVICE_VALUE = "git-upload-pack";

    /** Value of the push advertisement query. */
    private static final String RECEIVE_SERVICE_VALUE = "git-receive-pack";

    /** Separator of the query parameters. */
    private static final String QUERY_SEPARATOR = "&";

    /** Separator of a query parameter name and value. */
    private static final String QUERY_ASSIGNMENT = "=";

    /** Path separator. */
    private static final String PATH_SEPARATOR = "/";

    /** Current directory segment. */
    private static final String CURRENT_SEGMENT = ".";

    /** Parent directory segment. */
    private static final String PARENT_SEGMENT = "..";

    /** Number of parts before the endpoint: session id, repo.git and one endpoint segment. */
    private static final int MINIMUM_PARTS = 3;

    /** Safe ASCII shape of everything after the fixed private prefix. */
    private static final Pattern SAFE_SUFFIX = Pattern.compile("[A-Za-z0-9._/-]+");

    /** The path this validator accepts, before the session id. */
    private final String prefix;

    /**
     * Creates the validator.
     * @param privatePath configured private prefix of the routes
     */
    public GitSmartRequestValidator(String privatePath) {
        this.prefix = privatePath + "/assessment/git/";
    }

    /**
     * Tells whether a raw path belongs to the Git proxy route family.
     * @param rawPath the raw servlet path
     * @return true when the path starts with the proxy prefix
     */
    public boolean covers(String rawPath) {
        return rawPath != null && rawPath.startsWith(prefix)
                && rawPath.substring(prefix.length()).contains("/repo.git/");
    }

    /**
     * Matches the raw request path and query.
     * @param rawPath the raw servlet path, undecoded
     * @param rawQuery the raw query string, may be null
     * @return the matched session and endpoint
     * @throws GitProxyException when the path or query is not an exact endpoint
     */
    public GitSmartRequest validate(String rawPath, String rawQuery) {
        if (rawPath == null || !rawPath.startsWith(prefix)) {
            throw new GitProxyException(GitProxyFailure.PATH_NOT_FOUND, PATH_NOT_FOUND_MESSAGE);
        }
        String suffix = rawPath.substring(prefix.length());
        if (!SAFE_SUFFIX.matcher(suffix).matches()) {
            throw new GitProxyException(GitProxyFailure.PATH_NOT_FOUND, PATH_NOT_FOUND_MESSAGE);
        }
        String[] parts = suffix.split(PATH_SEPARATOR, -1);
        if (parts.length < MINIMUM_PARTS || !REPOSITORY_SEGMENT.equals(parts[1]) || hasUnsafeSegment(parts)) {
            throw new GitProxyException(GitProxyFailure.PATH_NOT_FOUND, PATH_NOT_FOUND_MESSAGE);
        }
        UUID sessionId = parseSessionId(parts[0]);
        return new GitSmartRequest(sessionId, matchService(endpointOf(parts), rawQuery));
    }

    /**
     * Validates a request's HTTP method and parsed endpoint pair.
     * @param rawPath raw request path
     * @param rawQuery raw request query
     * @param method HTTP method
     */
    public void validateMethod(String rawPath, String rawQuery, String method) {
        GitSmartRequest smart = validate(rawPath, rawQuery);
        if ((smart.service().isInfoRefs() && !"GET".equals(method))
                || (!smart.service().isInfoRefs() && !"POST".equals(method))) {
            throw new GitProxyException(GitProxyFailure.PATH_NOT_FOUND, PATH_NOT_FOUND_MESSAGE);
        }
    }

    private static boolean hasUnsafeSegment(String... parts) {
        for (String part : parts) {
            if (part.isEmpty() || CURRENT_SEGMENT.equals(part) || PARENT_SEGMENT.equals(part)) {
                return true;
            }
        }
        return false;
    }

    private static String endpointOf(String... parts) {
        StringBuilder endpoint = new StringBuilder(parts[2]);
        for (int index = MINIMUM_PARTS; index < parts.length; index++) {
            endpoint.append(PATH_SEPARATOR).append(parts[index]);
        }
        return endpoint.toString();
    }

    private static UUID parseSessionId(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException notUuid) {
            throw new GitProxyException(GitProxyFailure.PATH_NOT_FOUND, PATH_NOT_FOUND_MESSAGE);
        }
    }

    private static GitService matchService(String endpoint, String rawQuery) {
        if (INFO_REFS.equals(endpoint)) {
            return infoRefsService(rawQuery);
        }
        if (UPLOAD_PACK.equals(endpoint) && hasNoQuery(rawQuery)) {
            return GitService.UPLOAD_PACK;
        }
        if (RECEIVE_PACK.equals(endpoint) && hasNoQuery(rawQuery)) {
            return GitService.RECEIVE_PACK;
        }
        throw new GitProxyException(GitProxyFailure.PATH_NOT_FOUND, PATH_NOT_FOUND_MESSAGE);
    }

    private static GitService infoRefsService(String rawQuery) {
        String value = serviceQuery(rawQuery);
        if (UPLOAD_SERVICE_VALUE.equals(value)) {
            return GitService.INFO_REFS_UPLOAD;
        }
        if (RECEIVE_SERVICE_VALUE.equals(value)) {
            return GitService.INFO_REFS_RECEIVE;
        }
        throw new GitProxyException(GitProxyFailure.BAD_REQUEST, "The ref advertisement service is invalid");
    }

    private static boolean hasNoQuery(String rawQuery) {
        return rawQuery == null || rawQuery.isEmpty();
    }

    private static String serviceQuery(String rawQuery) {
        if (rawQuery == null || rawQuery.contains(QUERY_SEPARATOR) || rawQuery.contains("+")) {
            throw new GitProxyException(GitProxyFailure.BAD_REQUEST, "The ref advertisement query is invalid");
        }
        int assignment = rawQuery.indexOf(QUERY_ASSIGNMENT);
        if (assignment < 0) {
            throw new GitProxyException(GitProxyFailure.BAD_REQUEST, "The ref advertisement query is invalid");
        }
        String name = rawQuery.substring(0, assignment);
        String value = rawQuery.substring(assignment + 1);
        if (!SERVICE_PARAMETER.equals(name) || value.isEmpty() || value.contains(QUERY_ASSIGNMENT)) {
            throw new GitProxyException(GitProxyFailure.BAD_REQUEST, "The ref advertisement query is invalid");
        }
        return value;
    }
}
