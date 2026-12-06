package ar.edu.utn.frc.tup.p4.assessment.git.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Typed configuration of the local Git proxy.
 *
 * @param upstreamBaseUrl base URL of the upstream Git host for Smart HTTP
 * @param challengeTtl how long a device proof challenge stays valid (CON-209)
 * @param maxPackBytes maximum size of a pack upload in bytes (GIT-016)
 * @param observationBytes bytes of a push kept to read its ref commands
 * @param connectTimeout how long the proxy waits to connect upstream
 * @param requestTimeout how long the proxy waits for upstream headers
 */
@ConfigurationProperties(prefix = "app.assessment.git")
@SuppressWarnings("PMD.CommentSize")
public record AssessmentGitProperties(
        @DefaultValue("https://github.com") String upstreamBaseUrl,
        @DefaultValue("PT60S") Duration challengeTtl,
        @DefaultValue("20971520") long maxPackBytes,
        @DefaultValue("65536") int observationBytes,
        @DefaultValue("PT2S") Duration connectTimeout,
        @DefaultValue("PT120S") Duration requestTimeout) {

    /** Validates the configuration at startup. */
    @ConstructorBinding
    public AssessmentGitProperties {
        requireText(upstreamBaseUrl, "app.assessment.git.upstream-base-url");
        requirePositive(challengeTtl, "app.assessment.git.challenge-ttl");
        requirePositive(connectTimeout, "app.assessment.git.connect-timeout");
        requirePositive(requestTimeout, "app.assessment.git.request-timeout");
        if (maxPackBytes <= 0) {
            throw new IllegalArgumentException("app.assessment.git.max-pack-bytes must be positive");
        }
        if (observationBytes <= 0) {
            throw new IllegalArgumentException("app.assessment.git.observation-bytes must be positive");
        }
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
