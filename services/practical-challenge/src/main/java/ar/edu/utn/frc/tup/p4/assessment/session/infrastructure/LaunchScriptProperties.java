package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Settings of the launch script routes ({@code run.ps1} and {@code run.sh}) that let a student start the
 * desktop app with a short one-liner.
 *
 * @param rateLimit per-source limit of the launch script routes
 */
@ConfigurationProperties(prefix = "app.assessment.launch-script")
@SuppressWarnings("PMD.CommentSize")
public record LaunchScriptProperties(@DefaultValue RateLimit rateLimit) {

    /**
     * Per-source limit of the launch script routes, counted apart from the exchange route.
     *
     * @param maxRequests requests one source may make inside the window
     * @param window length of the sliding window
     */
    public record RateLimit(@DefaultValue("120") int maxRequests, @DefaultValue("PT1M") Duration window) {

        /** Smallest allowed value of {@code maxRequests}. */
        private static final int MIN_REQUESTS = 1;

        /** Validates the limit at startup. */
        public RateLimit {
            if (maxRequests < MIN_REQUESTS) {
                throw new IllegalArgumentException(
                        "app.assessment.launch-script.rate-limit.max-requests must be at least 1");
            }
            if (window == null || window.isZero() || window.isNegative()) {
                throw new IllegalArgumentException("app.assessment.launch-script.rate-limit.window must be positive");
            }
        }
    }
}
