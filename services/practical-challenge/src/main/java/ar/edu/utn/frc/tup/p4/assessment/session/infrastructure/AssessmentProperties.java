package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.Set;

/**
 * Typed configuration of the assessment session module.
 *
 * <p>The pepper itself is never a property: only the reference the secret store
 * resolves, so no credential is ever committed.
 *
 * @param pairingCodeTtl how long an issued pairing code stays valid (CON-204)
 * @param launchScheme URI scheme of the desktop app launch link (CON-205)
 * @param pairingPepperRef secret store reference of the HMAC pepper of the codes
 * @param maxCodesPerAttempt codes one attempt may be issued inside the limit window
 * @param codeLimitWindow window in which {@code maxCodesPerAttempt} is counted
 * @param mock switches and data of the mocked dependencies
 * @param session settings of the session credential and its exchange
 * @param enabled whether new attempts use assessment environment mode
 */
@ConfigurationProperties(prefix = "app.assessment")
@SuppressWarnings("PMD.CommentSize")
public record AssessmentProperties(
        @DefaultValue("PT5M") Duration pairingCodeTtl,
        @DefaultValue("tpi-assessment") String launchScheme,
        @DefaultValue("env:ASSESSMENT_PAIRING_PEPPER") String pairingPepperRef,
        @DefaultValue("10") int maxCodesPerAttempt,
        @DefaultValue("PT1H") Duration codeLimitWindow,
        @DefaultValue Mock mock,
        @DefaultValue Session session,
        @DefaultValue("false") boolean enabled) {

    /** Smallest allowed value of {@code maxCodesPerAttempt}. */
    private static final int MIN_CODES_PER_ATTEMPT = 1;

    /** Validates every property at startup. */
    @ConstructorBinding
    public AssessmentProperties {
        requirePositive(pairingCodeTtl, "app.assessment.pairing-code-ttl");
        requireText(launchScheme, "app.assessment.launch-scheme");
        requireText(pairingPepperRef, "app.assessment.pairing-pepper-ref");
        if (maxCodesPerAttempt < MIN_CODES_PER_ATTEMPT) {
            throw new IllegalArgumentException("app.assessment.max-codes-per-attempt must be at least 1");
        }
        requirePositive(codeLimitWindow, "app.assessment.code-limit-window");
    }

    /** Compatibility constructor for callers that only configure pairing/session behavior. */
    public AssessmentProperties(Duration pairingCodeTtlValue, String launchSchemeValue, String pairingPepperRefValue,
            int maxCodesPerAttemptValue, Duration codeLimitWindowValue, Mock mockValue, Session sessionValue) {
        this(pairingCodeTtlValue, launchSchemeValue, pairingPepperRefValue, maxCodesPerAttemptValue,
                codeLimitWindowValue, mockValue, sessionValue, false);
    }

    /**
     * Mocked dependencies of the module (M1-M5 and M8), active until the real rules land.
     *
     * @param enabled whether the mock adapters are registered
     * @param ineligibleAttempts attempt ids the eligibility mock answers false for
     * @param attemptDuration duration the deadline mock adds to the attempt creation
     * @param inMemoryEvents whether, with the mocks on, the session events stay in memory (M3)
     *        instead of the PostgreSQL event store; false when the mocks run against PostgreSQL
     */
    public record Mock(
            @DefaultValue("false") boolean enabled,
            @DefaultValue Set<String> ineligibleAttempts,
            @DefaultValue("PT2H") Duration attemptDuration,
            @DefaultValue("true") boolean inMemoryEvents) {

        /** Validates the mock data at startup. */
        @ConstructorBinding
        public Mock {
            requirePositive(attemptDuration, "app.assessment.mock.attempt-duration");
            ineligibleAttempts = Set.copyOf(ineligibleAttempts);
        }

        /**
         * Creates the mock settings with the session events in memory.
         * @param mocksOn whether the mock adapters are registered
         * @param refusedAttempts attempt ids the eligibility mock answers false for
         * @param mockedDuration duration the deadline mock adds to the attempt creation
         */
        public Mock(boolean mocksOn, Set<String> refusedAttempts, Duration mockedDuration) {
            this(mocksOn, refusedAttempts, mockedDuration, true);
        }
    }

    /**
     * Settings of the session credential and of the exchange of a pairing code.
     *
     * @param tokenTtl lifetime of a session token, before the cap of the attempt deadline plus the grace
     * @param flushGrace time after the attempt deadline during which a session may still flush (CON-204)
     * @param heartbeatIntervalSec heartbeat interval the app is told to use, in seconds (CON-204: 15 to 30)
     * @param refreshMaxSkew largest distance between the signing time of a renewal and the server clock
     * @param supportedContractMajors major versions of the contract header the server accepts (CON-900)
     * @param rateLimit per-source limit of the exchange route
     */
    public record Session(
            @DefaultValue("PT30M") Duration tokenTtl,
            @DefaultValue("PT10M") Duration flushGrace,
            @DefaultValue("20") int heartbeatIntervalSec,
            @DefaultValue("PT2M") Duration refreshMaxSkew,
            @DefaultValue("1") Set<Integer> supportedContractMajors,
            @DefaultValue RateLimit rateLimit) {

        /** Smallest allowed heartbeat interval, in seconds. */
        private static final int MIN_HEARTBEAT_SEC = 15;

        /** Largest allowed heartbeat interval, in seconds. */
        private static final int MAX_HEARTBEAT_SEC = 30;

        /** Validates the session settings at startup. */
        public Session {
            requirePositive(tokenTtl, "app.assessment.session.token-ttl");
            requirePositive(flushGrace, "app.assessment.session.flush-grace");
            if (heartbeatIntervalSec < MIN_HEARTBEAT_SEC || heartbeatIntervalSec > MAX_HEARTBEAT_SEC) {
                throw new IllegalArgumentException(
                        "app.assessment.session.heartbeat-interval-sec must be between 15 and 30");
            }
            requirePositive(refreshMaxSkew, "app.assessment.session.refresh-max-skew");
            if (supportedContractMajors == null || supportedContractMajors.isEmpty()) {
                throw new IllegalArgumentException(
                        "app.assessment.session.supported-contract-majors cannot be empty");
            }
            supportedContractMajors = Set.copyOf(supportedContractMajors);
        }
    }

    /**
     * Per-source limit of the exchange route (SES-002): failed exchanges only, since a successful
     * one is given back (S3-HU16).
     *
     * @param maxRequests failed exchanges one source may make inside the window
     * @param window length of the sliding window
     * @param sourceIpHeader header the gateway forwards the source IP in; the rightmost value is used
     */
    public record RateLimit(
            @DefaultValue("30") int maxRequests,
            @DefaultValue("PT1M") Duration window,
            @DefaultValue("X-Forwarded-For") String sourceIpHeader) {

        /** Smallest allowed value of {@code maxRequests}. */
        private static final int MIN_REQUESTS = 1;

        /** Validates the limit at startup. */
        public RateLimit {
            if (maxRequests < MIN_REQUESTS) {
                throw new IllegalArgumentException("app.assessment.session.rate-limit.max-requests must be at least 1");
            }
            requirePositive(window, "app.assessment.session.rate-limit.window");
            requireText(sourceIpHeader, "app.assessment.session.rate-limit.source-ip-header");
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
