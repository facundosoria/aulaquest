package ar.edu.utn.frc.tup.p4.sql.git;

/**
 * The SQL routes of the assessment namespace, which the desktop calls with the token of its attempt.
 */
@SuppressWarnings("PMD.CommentSize")
public final class SqlAssessmentRoutes {

    /**
     * Start of every attempt route of the assessment namespace, after the private path.
     */
    private static final String ATTEMPTS_PREFIX = "/assessment/attempts/";

    /** Name of the SQL segment of the route. */
    private static final String SQL = "sql";

    /**
     * Position of the {@code sql} segment after the attempt id.
     */
    private static final int SQL_SEGMENT = 1;

    /**
     * Number of segments of {@code {id}/sql}.
     */
    private static final int VIEW_SEGMENTS = 2;

    /**
     * Number of segments of {@code {id}/sql/run} and {@code {id}/sql/cancel}.
     */
    private static final int ACTION_SEGMENTS = 3;

    private SqlAssessmentRoutes() {
    }

    /**
     * Tells whether a path is one of the SQL routes of an attempt: {@code /assessment/attempts/{id}/sql},
     * {@code /sql/run} or {@code /sql/cancel}.
     * @param path the request path without the private path prefix
     * @return true for an SQL route
     */
    public static boolean matches(String path) {
        if (path == null || !path.startsWith(ATTEMPTS_PREFIX)) {
            return false;
        }
        String[] segments = path.substring(ATTEMPTS_PREFIX.length()).split("/", -1);
        if (segments.length < VIEW_SEGMENTS || segments.length > ACTION_SEGMENTS || segments[0].isEmpty()
                || !SQL.equals(segments[SQL_SEGMENT])) {
            return false;
        }
        return segments.length == VIEW_SEGMENTS || "run".equals(segments[2]) || "cancel".equals(segments[2]);
    }
}
