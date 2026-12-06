package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.infrastructure;

import java.time.Duration;
import java.nio.file.Path;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Typed configuration of the teacher Smart HTTP proxy.
 *
 * @param upstreamBaseUrl base URL of the upstream Git host
 * @param maxRequestBytes maximum staged push body
 * @param maxCommandBytes maximum command-section prefix
 * @param maxRefs maximum ref commands in one push
 * @param maxReportBytes maximum buffered receive-pack report
 * @param connectTimeout upstream connect timeout
 * @param requestTimeout upstream request timeout
 * @param spoolDirectory directory of the staged request files
 */
@ConfigurationProperties(prefix = "app.authoring.git")
@SuppressWarnings("PMD.CommentSize")
public record TeacherGitProperties(
        @DefaultValue("https://github.com") String upstreamBaseUrl,
        @DefaultValue("52428800") long maxRequestBytes,
        @DefaultValue("65536") int maxCommandBytes,
        @DefaultValue("256") int maxRefs,
        @DefaultValue("1048576") int maxReportBytes,
        @DefaultValue("PT2S") Duration connectTimeout,
        @DefaultValue("PT120S") Duration requestTimeout,
        @DefaultValue("") String spoolDirectory) {

    /** Validates the configuration at startup. */
    public TeacherGitProperties {
        requireText(upstreamBaseUrl, "app.authoring.git.upstream-base-url");
        requirePositive(connectTimeout, "app.authoring.git.connect-timeout");
        requirePositive(requestTimeout, "app.authoring.git.request-timeout");
        if (maxRequestBytes <= 0 || maxCommandBytes <= 0 || maxRefs <= 0 || maxReportBytes <= 0) {
            throw new IllegalArgumentException("The teacher Git bounds must be positive");
        }
        if (spoolDirectory == null || spoolDirectory.isBlank()) {
            spoolDirectory = System.getProperty("java.io.tmpdir") + "/p4-authoring-git";
        }
    }

    /**
     * Gives the spool directory as a path.
     * @return the configured directory
     */
    public Path spoolPath() {
        return Path.of(spoolDirectory);
    }

    private static void requireText(String value, String property) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(property + " cannot be blank");
        }
    }

    private static void requirePositive(Duration value, String property) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(property + " must be positive");
        }
    }
}
