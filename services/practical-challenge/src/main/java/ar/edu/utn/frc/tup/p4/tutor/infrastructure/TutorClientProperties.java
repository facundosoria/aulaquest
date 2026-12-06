package ar.edu.utn.frc.tup.p4.tutor.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Typed configuration of the LLM tutor boundary.
 *
 * @param interactionsPath Gateway path of the tutor interaction
 * @param conversationsPath Gateway path that opens a tutor conversation
 * @param materialsPath Gateway path that lists the selectable tutor material
 * @param audience service-token audience
 * @param scope service-token scope
 * @param connectTimeout TCP connection timeout
 * @param readTimeout maximum interaction response time
 */
@ConfigurationProperties(prefix = "app.tutor.http")
@SuppressWarnings("PMD.CommentSize")
public record TutorClientProperties(String interactionsPath, String conversationsPath,
                                    String materialsPath, String audience, String scope,
                                    Duration connectTimeout,
                                    Duration readTimeout) {

    /** Gateway path of the material list when none is configured. */
    public static final String DEFAULT_MATERIALS_PATH = "/api/llm/tutor/materials";

    /** Validates every operational property at startup. */
    public TutorClientProperties {
        requireText(interactionsPath, "app.tutor.http.interactions-path");
        requireText(conversationsPath, "app.tutor.http.conversations-path");
        requireText(audience, "app.tutor.http.audience");
        requireText(scope, "app.tutor.http.scope");
        requirePositive(connectTimeout, "app.tutor.http.connect-timeout");
        requirePositive(readTimeout, "app.tutor.http.read-timeout");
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

    /** @return the configured material path, or the default when blank */
    public String materialsPath() {
        return materialsPath == null || materialsPath.isBlank() ? DEFAULT_MATERIALS_PATH : materialsPath;
    }
}
