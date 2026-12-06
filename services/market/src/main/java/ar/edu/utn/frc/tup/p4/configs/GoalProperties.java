package ar.edu.utn.frc.tup.p4.configs;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.time.Period;

/**
 * Configuration properties for collective goals (US-9465, D23).
 *
 * <p>Exposes the maximum allowed lifetime of a collective goal from its
 * publication timestamp, configured via {@code market.goals.max-duration},
 * the margin added to a collective hold's {@code ttl_seconds} after
 * {@code closes_at}, configured via {@code market.goals.hold-ttl-margin}
 * (US-9473 T03, Q-026 #4), the item delivery timeout and batch of its deadline
 * job (US-9474 T04, Q-026 #9), and asynchronous notification dispatch
 * settings configured via {@code market.goals.notifications.dispatch.*}
 * (US-9479 T02 / Task-9560).</p>
 */
@Component
@Validated
@ConfigurationProperties(prefix = "market.goals")
@Getter
@Setter
@NoArgsConstructor
public class GoalProperties {

    /**
     * Default maximum duration for collective goals (2 months, ISO-8601 {@code P2M}).
     */
    public static final Period DEFAULT_MAX_DURATION = Period.ofMonths(2);

    /**
     * Default margin added to a collective hold's lifetime (1 hour, {@code PT1H}).
     */
    public static final Duration DEFAULT_HOLD_TTL_MARGIN = Duration.ofHours(1);

    /**
     * Default maximum hold TTL allowed by Accounting for goal contributions
     * (63 days, ISO-8601 {@code P63D}).
     */
    public static final Duration DEFAULT_HOLD_MAX_TTL = Duration.ofDays(63);

    /**
     * Default window before goal closing time during which the closing soon
     * notification is sent (24 hours, {@code PT24H}).
     */
    public static final Duration DEFAULT_CLOSING_SOON_WINDOW = Duration.ofHours(24);

    /**
     * Default timeout for collective purchase settlement response before retrying
     * (5 minutes, ISO-8601 {@code PT5M}).
     */
    public static final Duration DEFAULT_SETTLEMENT_RETRY_AFTER = Duration.ofMinutes(5);

    /**
    /**
     * Default timeout for collective goal closes_at extension request
     * (10 minutes, ISO-8601 {@code PT10M}).
     */
    public static final Duration DEFAULT_EXTENSION_TIMEOUT = Duration.ofMinutes(10);

    /**
     * Default number of collective charges a reached goal may request
     * before a rejection stops being retried (US-9474 T02).
     */
    public static final int DEFAULT_SETTLEMENT_MAX_ATTEMPTS = 3;

    /**
     * Default item delivery timeout (1 hour, {@code PT1H}; US-9474 T04).
     */
    public static final Duration DEFAULT_ITEM_CREDIT_TIMEOUT = Duration.ofHours(1);

    /**
     * Default batch of the item delivery deadline job.
     */
    public static final int DEFAULT_ITEM_CREDIT_CHECK_BATCH_SIZE = 50;

    /**
     * Maximum duration permitted for a collective goal (D23).
     */
    @NotNull
    private Period maxDuration = DEFAULT_MAX_DURATION;

    /**
     * Time a contribution hold outlives the goal's {@code closes_at}, so the
     * settlement or refund at closing still finds it alive (Q-026 #4). It is
     * not a timeout of the contribution itself.
     */
    @NotNull
    @DurationMin(seconds = 0)
    private Duration holdTtlMargin = DEFAULT_HOLD_TTL_MARGIN;

    /**
     * Maximum hold TTL allowed by Accounting for goal contributions.
     */
    @NotNull
    @DurationMin(seconds = 1)
    private Duration holdMaxTtl = DEFAULT_HOLD_MAX_TTL;

    /**
     * Window before {@code closes_at} during which closing-soon notifications
     * are evaluated and dispatched (default 24 hours, ISO-8601 {@code PT24H},
     * US-9479 T03 / Task-9561).
     */
    @NotNull
    @DurationMin(seconds = 0)
    private Duration closingSoonWindow = DEFAULT_CLOSING_SOON_WINDOW;

    /**
     * Duration after which an unacknowledged collective settlement or forfeit
     * command is resent by the recovery sweep (US-9475 T05, Task #9545).
     */
    @NotNull
    @DurationMin(seconds = 1)
    private Duration settlementRetryAfter = DEFAULT_SETTLEMENT_RETRY_AFTER;

    /**
     * Duration after which an unacknowledged closes_at extension request
     * times out and the goal is closed with its original closes_at
     * (US-9477 T03 / Task-9553).
     */
    @NotNull
    @DurationMin(seconds = 1)
    private Duration extensionTimeout = DEFAULT_EXTENSION_TIMEOUT;

    /**
     * Goal closure settings (US-9475 T01, US-9477 T03).
     */
    @Valid
    private Closure closure = new Closure();

    /**
     * Collective charges a reached goal may request, the first one included,
     * before a rejection is handled like {@code HOLD_SET_MISMATCH}: the goal
     * reopens before {@code closes_at} or fails after it (US-9474 T02).
     */
    @Min(1)
    private int settlementMaxAttempts = DEFAULT_SETTLEMENT_MAX_ATTEMPTS;

    /**
     * Time a contribution may stay in {@code ITEM_REQUESTED}, from
     * {@code item_requested_at}, before its delivery counts as failed. It
     * covers the outbox relay retries and Accounting's own.
     */
    @NotNull
    @DurationMin(seconds = 1)
    private Duration itemCreditTimeout = DEFAULT_ITEM_CREDIT_TIMEOUT;

    /**
     * Maximum contributions the deadline job fails per tick.
     */
    @Min(1)
    private int itemCreditCheckBatchSize = DEFAULT_ITEM_CREDIT_CHECK_BATCH_SIZE;

    /**
     * Notification settings for collective goals (US-9479 T02 / Task-9560).
     */
    @Valid
    private Notifications notifications = new Notifications();

    /**
     * Notification configuration grouping.
     */
    @Getter
    @Setter
    public static class Notifications {

        /**
         * Asynchronous dispatch job settings.
         */
        @Valid
        private Dispatch dispatch = new Dispatch();
    }

    /**
     * Dispatch job configuration parameters.
     */
    @Getter
    @Setter
    public static class Dispatch {

        /**
         * Default interval for the dispatch job in milliseconds.
         */
        public static final long DEFAULT_INTERVAL_MS = 5000L;

        /**
         * Default batch size for pending notification sweeps.
         */
        public static final int DEFAULT_BATCH_SIZE = 50;

        /**
         * Default maximum retry attempts before marking an intent as FAILED.
         */
        public static final int DEFAULT_MAX_ATTEMPTS = 20;

        /**
         * Whether the scheduled dispatch job is enabled.
         */
        private boolean enabled = true;

        /**
         * Polling delay between consecutive dispatch sweeps, in milliseconds.
         */
        @Min(1)
        private long intervalMs = DEFAULT_INTERVAL_MS;

        /**
         * Maximum number of pending notifications processed per tick.
         */
        @Min(1)
        private int batchSize = DEFAULT_BATCH_SIZE;

        /**
         * Maximum retry attempts before abandoning a notification as FAILED.
         */
        @Min(1)
        private int maxAttempts = DEFAULT_MAX_ATTEMPTS;
    }

    /**
     * Goal closure configuration grouping (US-9475 T01, US-9477 T03).
     */
    @Getter
    @Setter
    public static class Closure {

        /**
         * Default batch size for overdue goals closure sweeps.
         */
        public static final int DEFAULT_BATCH_SIZE = 50;

        /**
         * Maximum number of overdue goals closed per tick.
         */
        @Min(1)
        private int batchSize = DEFAULT_BATCH_SIZE;
    }
}
