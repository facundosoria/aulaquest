package ar.edu.utn.frc.tup.p4.configs;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.validator.constraints.time.DurationMax;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

/**
 * Configuration for the purchase saga's messaging transport (US-138 T07,
 * design KD1). {@code transport} selects between {@code mock} (default) and
 * {@code kafka}; no business-logic branches on it, only
 * {@code @ConditionalOnProperty} bean registration. The relay retry settings
 * are validated at startup: a non-positive value stops the context
 * (US-5219 T06).
 */
@Component
@Validated
@ConfigurationProperties(prefix = "market.messaging")
@Getter
@Setter
@NoArgsConstructor
public class MessagingProperties {

    /**
     * Default relay tick interval, in milliseconds.
     */
    public static final long DEFAULT_RELAY_INTERVAL_MS = 2000L;

    /**
     * Default relay batch size.
     */
    public static final int DEFAULT_RELAY_BATCH_SIZE = 20;

    /**
     * Default wait between two tries of the cluster relay lock, in
     * milliseconds (Task #14249).
     */
    public static final long DEFAULT_RELAY_LOCK_RETRY_DELAY_MS = 50L;

    /**
     * Default further tries of the cluster relay lock after a miss
     * (Task #14249).
     */
    public static final int DEFAULT_RELAY_LOCK_MAX_RETRIES = 3;

    /**
     * Default maximum number of send attempts per outbox row before it is
     * left in the failure state (US-5219 T06).
     */
    public static final int DEFAULT_RELAY_MAX_ATTEMPTS = 10;

    /**
     * Default wait after the first failed send, in milliseconds; it doubles
     * with every further failure (US-5219 T06).
     */
    public static final long DEFAULT_RELAY_BACKOFF_BASE_MS = 2000L;

    /**
     * Default upper bound of the wait between two attempts, in milliseconds
     * (US-5219 T06).
     */
    public static final long DEFAULT_RELAY_BACKOFF_MAX_MS = 300_000L;

    /**
     * Default mock loopback executor pool size (KD2).
     */
    public static final int DEFAULT_LOOPBACK_POOL_SIZE = 4;

    /**
     * Default number of consumer threads for Accounting answers
     * (one per partition of {@code accounting.events}).
     */
    public static final int DEFAULT_ACCOUNTING_HOLDS_CONCURRENCY = 3;

    /**
     * Number of consumer threads for {@code accounting.events} (one per
     * partition).
     */
    @Min(1)
    private int accountingHoldsConcurrency = DEFAULT_ACCOUNTING_HOLDS_CONCURRENCY;

    /**
     * Transport selector: {@code mock} (default) or {@code kafka}.
     */
    private String transport = "mock";

    /**
     * Default producer identifier advertised across all outbound envelopes
     * (DEC-008, US-5193 T04).
     */
    public static final String DEFAULT_PRODUCER = "market-service";

    /**
     * Producing service identifier for outbound envelopes (DEC-008,
     * US-5193 T04).
     */
    private String producer = DEFAULT_PRODUCER;

    /**
     * Kafka-only relay tuning (KD6).
     */
    @Valid
    private Relay relay = new Relay();

    /**
     * Backoff of the {@code accounting.events} consumer (transient
     * database failures).
     */
    @Valid
    @NotNull
    private AccountingEventsRetry accountingEventsRetry = new AccountingEventsRetry();

    /**
     * Mock-only loopback executor tuning (KD2).
     */
    private Loopback loopback = new Loopback();

    /**
     * Saga topic map (saga-messaging spec: "Topic map").
     */
    private Topics topics = new Topics();

    /**
     * Mock-transport test doubles (US-1013).
     */
    private Mock mock = new Mock();

    /**
     * Relay scheduling and batching configuration.
     */
    @Getter
    @Setter
    public static class Relay {

        /**
         * Scheduled relay tick interval, in milliseconds.
         */
        private long intervalMs = DEFAULT_RELAY_INTERVAL_MS;

        /**
         * Maximum number of outbox rows read per relay tick (KD6).
         */
        private int batchSize = DEFAULT_RELAY_BATCH_SIZE;

        /**
         * Maximum number of send attempts per outbox row; the row that fails
         * this many times is left in the failure state (US-5219 T06).
         */
        @Min(1)
        private int maxAttempts = DEFAULT_RELAY_MAX_ATTEMPTS;

        /**
         * Wait after the first failed send, in milliseconds; each further
         * failure doubles it, up to {@link #backoffMaxMs} (US-5219 T06).
         */
        @Min(1)
        private long backoffBaseMs = DEFAULT_RELAY_BACKOFF_BASE_MS;

        /**
         * Upper bound of the wait between two attempts, in milliseconds. When
         * it is below {@link #backoffBaseMs}, it wins (US-5219 T06).
         */
        @Min(1)
        private long backoffMaxMs = DEFAULT_RELAY_BACKOFF_MAX_MS;

        /**
         * Whether a committed outbox row wakes the relay right away instead
         * of waiting for the tick (GitHub #358 / Task #14241). Off, rows wait
         * for the tick as before; it is also the kill switch of the wake.
         */
        private boolean wakeOnCommit = true;

        /**
         * Wait before trying the cluster relay lock again after it was held
         * by another instance, in milliseconds (Task #14249).
         */
        @Min(0)
        private long lockRetryDelayMs = DEFAULT_RELAY_LOCK_RETRY_DELAY_MS;

        /**
         * Further tries of the cluster relay lock after the first miss; then
         * the run gives up and the rows wait for a later run (Task #14249).
         */
        @Min(0)
        private int lockMaxRetries = DEFAULT_RELAY_LOCK_MAX_RETRIES;
    }

    /**
     * Exponential backoff of the {@code accounting.events} listener for
     * transient database failures: initial
     * 1 s, doubling, up to 16 s per delay, 120 s of elapsed time (a soft
     * cap: the next interval is granted while the elapsed sleep is below
     * it). On by default, a deliberate deviation from "the default
     * reproduces the previous behaviour"; off, the shared handler (2
     * retries 1 s apart) applies.
     */
    @Getter
    @Setter
    public static class AccountingEventsRetry {

        /** Default initial interval (1 s). */
        public static final Duration DEFAULT_INITIAL_INTERVAL = Duration.ofSeconds(1);

        /** Default multiplier between two intervals. */
        public static final double DEFAULT_MULTIPLIER = 2.0;

        /** Default cap of one interval (16 s). */
        public static final Duration DEFAULT_MAX_INTERVAL = Duration.ofSeconds(16);

        /** Default soft cap of the elapsed sleep (120 s). */
        public static final Duration DEFAULT_MAX_ELAPSED = Duration.ofSeconds(120);

        /** Highest accepted cap of one interval, in seconds. */
        public static final long MAX_INTERVAL_LIMIT_SECONDS = 60L;

        /** Highest accepted soft cap of the elapsed sleep, in minutes. */
        public static final long MAX_ELAPSED_LIMIT_MINUTES = 5L;

        /** Whether the dedicated handler with the exponential backoff is used. */
        private boolean enabled = true;

        /** Wait before the first retry. */
        @NotNull
        @DurationMin(millis = 1)
        private Duration initialInterval = DEFAULT_INITIAL_INTERVAL;

        /** Factor applied to the interval after each retry. */
        @DecimalMin("1.0")
        private double multiplier = DEFAULT_MULTIPLIER;

        /** Cap of one interval: keeps each attempt far below max.poll.interval.ms. */
        @NotNull
        @DurationMin(millis = 1)
        @DurationMax(seconds = MAX_INTERVAL_LIMIT_SECONDS)
        private Duration maxInterval = DEFAULT_MAX_INTERVAL;

        /** Soft cap of the elapsed sleep before the record is dead-lettered. */
        @NotNull
        @DurationMin(millis = 1)
        @DurationMax(minutes = MAX_ELAPSED_LIMIT_MINUTES)
        private Duration maxElapsed = DEFAULT_MAX_ELAPSED;

        /**
         * Cross-field rule: the first wait cannot exceed the cap of one wait.
         *
         * @return {@code true} when {@code initialInterval} is within
         *     {@code maxInterval}
         */
        @AssertTrue(message = "market.messaging.accounting-events-retry.initial-interval must not exceed max-interval")
        public boolean isInitialIntervalWithinMaxInterval() {
            return initialInterval == null || maxInterval == null || initialInterval.compareTo(maxInterval) <= 0;
        }
    }

    /**
     * Mock-transport loopback executor configuration.
     */
    @Getter
    @Setter
    public static class Loopback {

        /**
         * Core and max size of the {@code sagaLoopbackExecutor} pool (KD2).
         */
        private int poolSize = DEFAULT_LOOPBACK_POOL_SIZE;
    }

    /**
     * Mock-transport test doubles; ignored under the {@code kafka} transport.
     */
    @Getter
    @Setter
    public static class Mock {

        /**
         * Simulated Banco.
         */
        private Bank bank = new Bank();
    }

    /**
     * Simulated Banco balances (US-1013 T01).
     */
    @Getter
    @Setter
    public static class Bank {

        /**
         * Coins per student and course without an override in {@link #balances};
         * unset means unlimited.
         */
        private BigDecimal defaultBalance;

        /**
         * Balance overrides keyed {@code "studentId:courseId"}, e.g.
         * {@code market.messaging.mock.bank.balances[42:COURSE_PROG4_2026]=100}.
         */
        private Map<String, BigDecimal> balances = new HashMap<>();

        /**
         * Default hold expiry extension maximum duration in seconds
         * (16 days = 16 * 86400).
         */
        public static final long DEFAULT_MAX_HOLD_EXPIRY_EXTENSION_SECONDS = 1_382_400L;

        /**
         * Maximum duration allowed from the request time for a hold expiry
         * extension, in seconds (US-9477 T01 / Task-9551).
         */
        private long maxHoldExpiryExtensionSeconds = DEFAULT_MAX_HOLD_EXPIRY_EXTENSION_SECONDS;
    }

    /**
     * Saga topic names (saga-messaging spec: "Topic map"). Inventario topic
     * names are a documented gap-fill (proposal Q3), overridable here
     * without a code change.
     */
    @Getter
    @Setter
    public static class Topics {

        /**
         * Accounting hold command topic (DEC-008, US-5193 T02).
         */
        private String accountingHoldsCommands = "accounting.events";

        /**
         * Accounting hold result-event topic (DEC-008, US-5193 T02).
         */
        private String accountingHoldsEvents = "accounting.events";

        /**
         * Market domain-event topic (DEC-008, US-5193 T02).
         * Defaults to {@link #marketEvents} to avoid configuration divergence.
         */
        private String orderEvents;

        /**
         * Market platform domain-event topic (contratos-kafka v5).
         */
        private String marketEvents = "market.events";

        /**
         * Courses platform domain-event topic (DEC-029 D24, US-9476 T02).
         */
        private String coursesEvents = "courses.events";

        /**
         * Returns the order events topic, defaulting to
         * {@link #marketEvents} if not explicitly configured.
         *
         * @return effective topic name for order domain events
         */
        public String getOrderEvents() {
            return orderEvents != null ? orderEvents : marketEvents;
        }
    }
}
