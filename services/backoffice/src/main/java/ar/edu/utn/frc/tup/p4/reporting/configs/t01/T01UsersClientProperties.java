package ar.edu.utn.frc.tup.p4.reporting.configs.t01;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Settings shared by every HTTP client of reporting to users-service (T01)
 * (app.integration.t01): where it lives behind the Gateway, the audience of
 * its service token, and the timeouts and retries of a read. Each use keeps
 * only its own scope and route: the organization name of the reports
 * ({@link T01OrganizationClientProperties}) and the names of the exports
 * (app.integration.export-names), as app.integration.t02 does for Courses.
 */
@Getter
@Setter
@NoArgsConstructor
@Validated
@ConfigurationProperties(prefix = "app.integration.t01")
public class T01UsersClientProperties {

    /** Default connect timeout, in ms: a report waits for these calls. */
    private static final long DEFAULT_CONNECT_TIMEOUT_MS = 2_000L;

    /** Default read timeout, in ms: the 3 s of the service-token skill. */
    private static final long DEFAULT_READ_TIMEOUT_MS = 3_000L;

    /** Default attempts of a read: the first one plus one retry. */
    private static final int DEFAULT_MAX_READ_ATTEMPTS = 2;

    /** Default pause between read attempts, in ms. */
    private static final long DEFAULT_RETRY_BACKOFF_MS = 200L;

    /** users-service base path behind the Gateway. */
    @NotBlank
    private String basePath = "/api/users";

    /** Audience of the service token: the Eureka id of users-service. */
    @NotBlank
    private String audience = "users-service";

    /** Connect timeout, in ms. */
    @Positive
    private long connectTimeoutMs = DEFAULT_CONNECT_TIMEOUT_MS;

    /** Read timeout, in ms. */
    @Positive
    private long readTimeoutMs = DEFAULT_READ_TIMEOUT_MS;

    /** Total attempts of a GET, the first one included; writes are never retried. */
    @Min(1)
    private int maxReadAttempts = DEFAULT_MAX_READ_ATTEMPTS;

    /** Pause between attempts, in ms. */
    @Positive
    private long retryBackoffMs = DEFAULT_RETRY_BACKOFF_MS;
}
