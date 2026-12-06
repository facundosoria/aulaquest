package ar.edu.utn.frc.tup.p4.reporting.configs;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

// The seed runs in the background, never on the thread of the panel request:
// these limits bound what one run asks and how often T08 is asked again. The
// pool and the event clock tolerance are constants (LivesSeedExecutorConfig,
// StudentLivesEventProjection).
/**
 * Background seed of the current lives from accounting-service (T08)
 * (prefix {@code reporting.t08-lives}).
 */
@Getter
@Setter
@NoArgsConstructor
@Validated
@Component
@ConfigurationProperties(prefix = "reporting.t08-lives")
public class StudentLivesProperties {

    /** Default students asked to T08 per run. */
    private static final int DEFAULT_MAX_SEEDS_PER_RUN = 10;

    /** Default age after which a seed or a rejected student is asked again. */
    private static final Duration DEFAULT_RESEED_AFTER = Duration.ofHours(6);

    /** Default age after which a student without account is asked again. */
    private static final Duration DEFAULT_NO_ACCOUNT_RETRY_AFTER = Duration.ofMinutes(10);

    /** Default pause of a course after T08 failed as a service. */
    private static final Duration DEFAULT_SERVICE_FAILURE_BACKOFF = Duration.ofMinutes(5);

    /**
     * Whether the seed is on. The T08 client and its adapter only exist with
     * it, so the seeder reads it through the adapter being present.
     */
    private boolean enabled;

    /** Students asked to T08 per run, at most. */
    @Min(1)
    private int maxSeedsPerRun = DEFAULT_MAX_SEEDS_PER_RUN;

    /** Age after which a SEED or LOOKUP_FAILED row is asked again. */
    @NotNull
    private Duration reseedAfter = DEFAULT_RESEED_AFTER;

    /** Age after which a NO_ACCOUNT row is asked again. */
    @NotNull
    private Duration noAccountRetryAfter = DEFAULT_NO_ACCOUNT_RETRY_AFTER;

    /** Time a course is not seeded after T08 failed as a service. */
    @NotNull
    private Duration serviceFailureBackoff = DEFAULT_SERVICE_FAILURE_BACKOFF;
}
