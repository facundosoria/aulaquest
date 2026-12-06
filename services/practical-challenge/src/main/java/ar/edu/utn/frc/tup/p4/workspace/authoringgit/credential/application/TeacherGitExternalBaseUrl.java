package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

import java.net.URI;
import java.net.URISyntaxException;

/**
 * Validates the canonical external origin used by the clone command.
 *
 * <p>The origin is configuration, never a request header: a missing, plain
 * HTTP, user-info, query, fragment or path-bearing value is refused, so a
 * poisoned {@code Host} or {@code X-Forwarded-Host} can never bend the command
 * toward an attacker.
 */
@SuppressWarnings("PMD.CommentSize")
public final class TeacherGitExternalBaseUrl {

    /** Safe scheme of the canonical origin. */
    private static final String HTTPS = "https";

    /** Root path, the only path an origin may carry. */
    private static final String ROOT_PATH = "/";

    private TeacherGitExternalBaseUrl() {
    }

    /**
     * Validates and normalizes the configured origin.
     * @param configured the configured value
     * @return the origin without a trailing slash
     * @throws TeacherGitBaseUrlNotConfiguredException when the value is missing or unsafe
     */
    @SuppressWarnings("PMD.PreserveStackTrace")
    public static String require(String configured) {
        if (configured == null || configured.isBlank()) {
            throw new TeacherGitBaseUrlNotConfiguredException();
        }
        String value = configured.trim();
        try {
            URI uri = new URI(value);
            if (!isSafeOrigin(uri)) {
                throw new TeacherGitBaseUrlNotConfiguredException();
            }
        } catch (URISyntaxException exception) {
            // URI errors embed the configured value, which may include rejected credential material.
            throw new TeacherGitBaseUrlNotConfiguredException();
        }
        return value.endsWith(ROOT_PATH) ? value.substring(0, value.length() - 1) : value;
    }

    private static boolean isSafeOrigin(URI uri) {
        return HTTPS.equalsIgnoreCase(uri.getScheme())
                && uri.getHost() != null && !uri.getHost().isBlank()
                && uri.getUserInfo() == null
                && uri.getQuery() == null
                && uri.getFragment() == null
                && (uri.getPath() == null || uri.getPath().isEmpty() || ROOT_PATH.equals(uri.getPath()));
    }
}
