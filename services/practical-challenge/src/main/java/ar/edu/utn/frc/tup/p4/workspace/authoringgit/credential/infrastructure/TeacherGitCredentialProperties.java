package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Configuration of the teacher Git credential module.
 *
 * <p>The long-lived credential TTL is 180 days by default, as approved. It is
 * configurable and there is no automatic refresh: the professor reauthorizes
 * manually once it expires, and revocation is immediate.
 *
 * @param bootstrapTtl how long a one-use bootstrap stays valid
 * @param credentialTtl how long a device credential stays valid
 * @param baseUrl canonical external HTTPS origin used to render the command; empty refuses creation with a 503
 * @param exchange limits of the bootstrap exchange
 */
@ConfigurationProperties(prefix = "app.teacher-git")
@SuppressWarnings("PMD.CommentSize")
public record TeacherGitCredentialProperties(
        @DefaultValue("PT5M") Duration bootstrapTtl,
        @DefaultValue("P180D") Duration credentialTtl,
        @DefaultValue("") String baseUrl,
        @DefaultValue Exchange exchange) {

    /** Default bootstrap lifetime, short by design. */
    private static final Duration DEFAULT_BOOTSTRAP_TTL = Duration.ofMinutes(5);

    /** Approved default credential lifetime. */
    private static final Duration DEFAULT_CREDENTIAL_TTL = Duration.ofDays(180);

    /**
     * Validates the configuration at startup and applies the defaults to a
     * programmatically built instance.
     */
    @SuppressWarnings("PMD.UnusedAssignment") // Compact record parameters initialize their implicit fields.
    public TeacherGitCredentialProperties {
        bootstrapTtl = bootstrapTtl == null ? DEFAULT_BOOTSTRAP_TTL : bootstrapTtl;
        credentialTtl = credentialTtl == null ? DEFAULT_CREDENTIAL_TTL : credentialTtl;
        baseUrl = baseUrl == null ? "" : baseUrl.trim();
        exchange = exchange == null ? new Exchange() : exchange;
        requirePositive(bootstrapTtl, "app.teacher-git.bootstrap-ttl");
        requirePositive(credentialTtl, "app.teacher-git.credential-ttl");
    }

    private static void requirePositive(Duration value, String property) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(property + " must be a positive duration");
        }
    }

    /**
     * Bounded attempt protection of the bootstrap exchange.
     *
     * @param maxAttemptsPerSource attempts one source may make inside the window
     * @param maxAttemptsGlobal attempts every source together may make inside the window
     * @param window length of the sliding window
     * @param sourceHeader header the gateway forwards the source in
     */
    public record Exchange(
            @DefaultValue("10") int maxAttemptsPerSource,
            @DefaultValue("100") int maxAttemptsGlobal,
            @DefaultValue("PT1M") Duration window,
            @DefaultValue("X-Forwarded-For") String sourceHeader) {

        /** Minimum allowed attempt count. */
        private static final int MIN_ATTEMPTS = 1;

        /** Default attempts of one source inside the window. */
        private static final int DEFAULT_MAX_ATTEMPTS_PER_SOURCE = 10;

        /** Default attempts of every source together inside the window. */
        private static final int DEFAULT_MAX_ATTEMPTS_GLOBAL = 100;

        /** Default window length. */
        private static final Duration DEFAULT_WINDOW = Duration.ofMinutes(1);

        /** Default forwarded header. */
        private static final String DEFAULT_SOURCE_HEADER = "X-Forwarded-For";

        /**
         * Creates the default exchange configuration.
         */
        public Exchange() {
            this(DEFAULT_MAX_ATTEMPTS_PER_SOURCE, DEFAULT_MAX_ATTEMPTS_GLOBAL, DEFAULT_WINDOW, DEFAULT_SOURCE_HEADER);
        }

        /**
         * Validates the exchange limits at startup.
         */
        @SuppressWarnings("PMD.UnusedAssignment") // Compact record parameters initialize their implicit fields.
    public Exchange {
            window = window == null ? DEFAULT_WINDOW : window;
            sourceHeader = sourceHeader == null || sourceHeader.isBlank()
                    ? DEFAULT_SOURCE_HEADER : sourceHeader.trim();
            if (maxAttemptsPerSource < MIN_ATTEMPTS) {
                throw new IllegalArgumentException("app.teacher-git.exchange.max-attempts-per-source must be at least 1");
            }
            if (maxAttemptsGlobal < MIN_ATTEMPTS) {
                throw new IllegalArgumentException("app.teacher-git.exchange.max-attempts-global must be at least 1");
            }
            if (window.isZero() || window.isNegative()) {
                throw new IllegalArgumentException("app.teacher-git.exchange.window must be a positive duration");
            }
        }
    }
}
