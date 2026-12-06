package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.web;

import java.util.regex.Pattern;

/**
 * Strict validator of the teacher Git Smart HTTP path. It matches only the
 * canonical route family
 * {@code {privatePath}/challenges/{challengeId}/git-local/repository.git}
 * and the four Git endpoint combinations, on the raw servlet path before any
 * decoding. The repository is never named by the client.
 */
public final class TeacherGitRouteValidator {

    /** Message returned for every path that is not an exact endpoint. */
    private static final String NOT_FOUND = "The requested teacher Git path does not exist";

    /** Repository segment that closes the route. */
    private static final String REPOSITORY_SEGMENT = "repository.git";

    /** Endpoint of the ref advertisement. */
    private static final String INFO_REFS = "info/refs";

    /** Endpoint of a fetch. */
    private static final String UPLOAD_PACK = "git-upload-pack";

    /** Endpoint of a push. */
    private static final String RECEIVE_PACK = "git-receive-pack";

    /** Query parameter of the advertisement. */
    private static final String SERVICE_PARAMETER = "service";

    /** Upload advertisement value. */
    private static final String UPLOAD_SERVICE = "git-upload-pack";

    /** Push advertisement value. */
    private static final String RECEIVE_SERVICE = "git-receive-pack";

    /** Separator between path segments. */
    private static final String PATH_SEPARATOR = "/";

    /** Separator between query parameters. */
    private static final String QUERY_SEPARATOR = "&";

    /** Query name/value separator. */
    private static final char QUERY_ASSIGNMENT = '=';

    /** Fixed number of leading path parts: challenge, git-local, repository.git. */
    private static final int FIXED_PARTS = 3;

    /** Minimum parts including a one-segment endpoint. */
    private static final int MINIMUM_PARTS = FIXED_PARTS + 1;

    /** Safe ASCII shape of a challenge id. */
    private static final Pattern CHALLENGE_ID = Pattern.compile("[A-Za-z0-9_-]+");

    /** Safe ASCII suffix shape. */
    private static final Pattern SAFE_PATH = Pattern.compile("[A-Za-z0-9._/-]+");

    /** Private route prefix. */
    private final String prefix;

    /**
     * Creates the validator.
     * @param privatePath configured private route prefix
     */
    public TeacherGitRouteValidator(String privatePath) {
        this.prefix = privatePath + "/challenges/";
    }

    /**
     * Tells whether a raw path belongs to the teacher Git route family.
     * @param rawPath raw servlet path
     * @return true when the path starts with the route and names repository.git
     */
    public boolean covers(String rawPath) {
        return rawPath != null && rawPath.startsWith(prefix)
                && rawPath.contains("/git-local/" + REPOSITORY_SEGMENT + "/");
    }

    /**
     * Matches a raw path and query.
     * @param rawPath raw servlet path
     * @param rawQuery raw query string, may be null
     * @return the challenge and endpoint
     * @throws TeacherGitRouteException when the path is not an exact endpoint
     */
    public TeacherGitSmartRequest validate(String rawPath, String rawQuery) {
        if (rawPath == null || !rawPath.startsWith(prefix)) {
            throw new TeacherGitRouteException(NOT_FOUND);
        }
        String rest = rawPath.substring(prefix.length());
        if (!SAFE_PATH.matcher(rest).matches()) {
            throw new TeacherGitRouteException(NOT_FOUND);
        }
        String[] parts = rest.split(PATH_SEPARATOR, -1);
        if (parts.length < MINIMUM_PARTS || !CHALLENGE_ID.matcher(parts[0]).matches()
                || !"git-local".equals(parts[1]) || !REPOSITORY_SEGMENT.equals(parts[2])) {
            throw new TeacherGitRouteException(NOT_FOUND);
        }
        StringBuilder endpoint = new StringBuilder(parts[FIXED_PARTS]);
        for (int index = FIXED_PARTS + 1; index < parts.length; index++) {
            endpoint.append(PATH_SEPARATOR).append(parts[index]);
        }
        TeacherGitService service = serviceOf(endpoint.toString(), rawQuery);
        return new TeacherGitSmartRequest(parts[0], service);
    }

    /**
     * Validates the HTTP method for a matched path.
     * @param rawPath raw servlet path
     * @param rawQuery raw query string
     * @param method HTTP method
     * @throws TeacherGitRouteException when the method does not match the endpoint
     */
    public void validateMethod(String rawPath, String rawQuery, String method) {
        TeacherGitService service = validate(rawPath, rawQuery).service();
        if (!service.httpMethod().equals(method)) {
            throw new TeacherGitRouteException(NOT_FOUND);
        }
    }

    private static TeacherGitService serviceOf(String endpoint, String rawQuery) {
        if (INFO_REFS.equals(endpoint)) {
            return infoRefsService(rawQuery);
        }
        if (UPLOAD_PACK.equals(endpoint) && noQuery(rawQuery)) {
            return TeacherGitService.UPLOAD_PACK;
        }
        if (RECEIVE_PACK.equals(endpoint) && noQuery(rawQuery)) {
            return TeacherGitService.RECEIVE_PACK;
        }
        throw new TeacherGitRouteException(NOT_FOUND);
    }

    private static TeacherGitService infoRefsService(String rawQuery) {
        if (rawQuery == null || rawQuery.isEmpty() || rawQuery.contains(QUERY_SEPARATOR)
                || rawQuery.contains("+") || rawQuery.contains("%")) {
            throw new TeacherGitRouteException(TeacherGitHttpStatus.BAD_REQUEST,
                    "The ref advertisement query is invalid");
        }
        int assignment = rawQuery.indexOf(QUERY_ASSIGNMENT);
        if (assignment < 0 || rawQuery.indexOf(QUERY_ASSIGNMENT, assignment + 1) >= 0) {
            throw new TeacherGitRouteException(TeacherGitHttpStatus.BAD_REQUEST,
                    "The ref advertisement query is invalid");
        }
        String name = rawQuery.substring(0, assignment);
        String value = rawQuery.substring(assignment + 1);
        if (!SERVICE_PARAMETER.equals(name) || value.isEmpty()) {
            throw new TeacherGitRouteException(TeacherGitHttpStatus.BAD_REQUEST,
                    "The ref advertisement query is invalid");
        }
        if (UPLOAD_SERVICE.equals(value)) {
            return TeacherGitService.INFO_REFS_UPLOAD;
        }
        if (RECEIVE_SERVICE.equals(value)) {
            return TeacherGitService.INFO_REFS_RECEIVE;
        }
        throw new TeacherGitRouteException("The ref advertisement service is invalid");
    }

    private static boolean noQuery(String rawQuery) {
        return rawQuery == null || rawQuery.isEmpty();
    }
}
