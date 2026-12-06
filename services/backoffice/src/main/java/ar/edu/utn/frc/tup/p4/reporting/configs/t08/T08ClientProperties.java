package ar.edu.utn.frc.tup.p4.reporting.configs.t08;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

// Short timeouts and a single attempt: the call runs in the background seed,
// one student after the other, and the next run of the seed is the retry.
/**
 * Settings of the HTTP client to accounting-service (T08, Banco)
 * (app.integration.t08): the lives of one student, only with
 * reporting.t08-lives.enabled.
 */
@Getter
@Setter
@NoArgsConstructor
@Validated
@ConfigurationProperties(prefix = "app.integration.t08")
public class T08ClientProperties {

    /** Default connect timeout, in ms. */
    private static final long DEFAULT_CONNECT_TIMEOUT_MS = 1_000L;

    /** Default read timeout, in ms. */
    private static final long DEFAULT_READ_TIMEOUT_MS = 1_500L;

    /** Default attempts of a read: the first one only. */
    private static final int DEFAULT_MAX_READ_ATTEMPTS = 1;

    /** Default pause between read attempts, in ms. */
    private static final long DEFAULT_RETRY_BACKOFF_MS = 200L;

    /** accounting-service base path behind the Gateway. */
    @NotBlank
    private String basePath = "/api/accounting";

    /** Audience of the service token: the Eureka id of accounting-service. */
    @NotBlank
    private String audience = "accounting-service";

    /**
     * Lives of a student, relative to the base path; the variables are the
     * cohort and the student, in that order.
     */
    @NotBlank
    private String livesPath = "/courses/{courseId}/accounts/{studentId}/lives-availability";

    /** Scope that accounting-service checks on the lives read. */
    @NotBlank
    private String livesScope = "accounting.account.read";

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
