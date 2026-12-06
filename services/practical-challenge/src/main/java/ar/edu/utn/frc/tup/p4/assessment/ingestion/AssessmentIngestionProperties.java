package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Tunable limits of the batch ingestion route (CON-204, ING-007, ING-008). The defaults
 * are the agreed CON-204 values; an environment may lower or raise them without a code
 * change.
 *
 * @param maxBatchBytes largest request body accepted before parsing
 * @param maxEvents largest number of events accepted in one batch
 * @param maxEventBytes largest canonical payload accepted per event
 * @param rateLimit per-session request limit of the batch route
 */
@ConfigurationProperties(prefix = "app.assessment.ingestion")
@SuppressWarnings("PMD.CommentSize")
public record AssessmentIngestionProperties(
        @DefaultValue("1048576") long maxBatchBytes,
        @DefaultValue("500") int maxEvents,
        @DefaultValue("262144") long maxEventBytes,
        @DefaultValue RateLimit rateLimit) {

    /** Default batches one session may send inside the window. */
    public static final int DEFAULT_RATE_MAX_REQUESTS = 30;

    /** Default window of the per-session rate limit. */
    public static final Duration DEFAULT_RATE_WINDOW = Duration.ofMinutes(1);

    /** Validates the limits at startup. */
    @ConstructorBinding
    public AssessmentIngestionProperties {
        if (maxBatchBytes < 1 || maxEvents < 1 || maxEventBytes < 1) {
            throw new IllegalArgumentException("app.assessment.ingestion limits must be positive");
        }
        if (maxEventBytes > maxBatchBytes) {
            throw new IllegalArgumentException(
                    "app.assessment.ingestion.max-event-bytes cannot exceed max-batch-bytes");
        }
    }

    /**
     * Creates the limits with the default per-session rate limit.
     *
     * @param batchBytes largest request body accepted before parsing
     * @param events largest number of events accepted in one batch
     * @param eventBytes largest canonical payload accepted per event
     */
    public AssessmentIngestionProperties(long batchBytes, int events, long eventBytes) {
        this(batchBytes, events, eventBytes,
                new RateLimit(DEFAULT_RATE_MAX_REQUESTS, DEFAULT_RATE_WINDOW));
    }

    /**
     * Per-session request rate limit of the batch route (ING-008). The default allows
     * a legitimate batch cadence of one per ten seconds with wide headroom.
     *
     * @param maxRequests batches one session may send inside the window
     * @param window length of the window
     */
    public record RateLimit(@DefaultValue("30") int maxRequests, @DefaultValue("PT1M") Duration window) {

        /** Validates the rate limit at startup. */
        public RateLimit {
            if (maxRequests < 1 || window.isZero() || window.isNegative()) {
                throw new IllegalArgumentException("app.assessment.ingestion.rate-limit must be positive");
            }
        }
    }
}
