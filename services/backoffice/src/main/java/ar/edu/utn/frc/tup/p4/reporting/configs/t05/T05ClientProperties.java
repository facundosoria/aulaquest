package ar.edu.utn.frc.tup.p4.reporting.configs.t05;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Settings of the HTTP client to practical-challenge-service (T05,
 * Practicos) (app.integration.t05): the attempt summary of a course, only
 * with reporting.practice.sync-enabled.
 */
@Getter
@Setter
@NoArgsConstructor
@Validated
@ConfigurationProperties(prefix = "app.integration.t05")
public class T05ClientProperties {

    /** Default connect timeout, in ms. */
    private static final long DEFAULT_CONNECT_TIMEOUT_MS = 2_000L;

    /** Default read timeout, in ms: the summary is aggregated by the database. */
    private static final long DEFAULT_READ_TIMEOUT_MS = 5_000L;

    /** Default attempts of a read: the first one plus one retry. */
    private static final int DEFAULT_MAX_READ_ATTEMPTS = 2;

    /** Default pause between read attempts, in ms. */
    private static final long DEFAULT_RETRY_BACKOFF_MS = 200L;

    /** practical-challenge-service base path behind the Gateway. */
    @NotBlank
    private String basePath = "/api/practical-challenge";

    /** Audience of the service token: the Eureka id of practical-challenge-service. */
    @NotBlank
    private String audience = "practical-challenge-service";

    /**
     * Scope of the token for the course summary. It differs from the person
     * permission on purpose: the registry rejects a scope with the same text
     * (tpi-system-compose#387).
     */
    @NotBlank
    private String summaryScope = "practical-challenge.course-attempt-summaries.read";

    /**
     * Attempt summary of a course, relative to the base path; the {courseId}
     * variable is the course cohort (tpi-practical-challenge#293).
     */
    @NotBlank
    private String summaryPath = "/courses/{courseId}/attempts/summary";

    /** Connect timeout, in ms. */
    @Positive
    private long connectTimeoutMs = DEFAULT_CONNECT_TIMEOUT_MS;

    /** Read timeout, in ms. */
    @Positive
    private long readTimeoutMs = DEFAULT_READ_TIMEOUT_MS;

    /** Total attempts of a GET, the first one included. */
    @Min(1)
    private int maxReadAttempts = DEFAULT_MAX_READ_ATTEMPTS;

    /** Pause between read attempts, in ms. */
    @Min(0)
    private long retryBackoffMs = DEFAULT_RETRY_BACKOFF_MS;
}
