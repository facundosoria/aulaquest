package ar.edu.utn.frc.tup.p4.configs;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Configuration properties for AI credits integration (market.ai-credits.*).
 */
@Component
@Validated
@ConfigurationProperties(prefix = "market.ai-credits")
@Getter
@Setter
@NoArgsConstructor
public class AiCreditsProperties {

    /**
     * Default Gateway route prefix for LLM credit market.
     */
    public static final String DEFAULT_BASE_PATH = "/api/llm/internal/v1/credit-market";

    /**
     * Default connect timeout in milliseconds.
     */
    public static final int DEFAULT_CONNECT_TIMEOUT_MS = 2000;

    /**
     * Default read timeout in milliseconds.
     */
    public static final int DEFAULT_READ_TIMEOUT_MS = 5000;

    /**
     * Default initial retry delay.
     */
    public static final Duration DEFAULT_RETRY_INITIAL_DELAY = Duration.ofSeconds(5);

    /**
     * Default retry maximum attempts.
     */
    public static final int DEFAULT_RETRY_MAX_ATTEMPTS = 5;

    /**
     * Default wait for a frozen capacity backing, counted from the first
     * {@code delivery_blocked} answer (tpi-accounting#435, tpi-market#375).
     */
    public static final Duration DEFAULT_DELIVERY_BLOCKED_WINDOW = Duration.ofHours(72);

    /** Default longest gap between two delivery attempts of a blocked order. */
    public static final Duration DEFAULT_DELIVERY_BLOCKED_MAX_DELAY = Duration.ofHours(1);

    /** Default wait for an Accounting answer before resending a refund request. */
    public static final Duration DEFAULT_REFUND_REPLY_TIMEOUT = Duration.ofHours(1);

    /**
     * Master feature flag for AI credits in catalog offers.
     */
    private boolean enabled;

    /**
     * Sub-configuration for auctions.
     */
    @Valid
    @NotNull
    private Auctions auctions = new Auctions();

    /**
     * Sub-configuration for chests.
     */
    @Valid
    @NotNull
    private Chests chests = new Chests();

    /**
     * Client selector: {@code mock} (default) or {@code gateway}.
     */
    @Pattern(regexp = "mock|gateway", message = "market.ai-credits.client must be mock or gateway")
    private String client = "mock";

    /**
     * Route base path for LLM credit market service.
     */
    private String basePath = DEFAULT_BASE_PATH;

    /**
     * Connect timeout in milliseconds.
     */
    @Min(1)
    private int connectTimeoutMs = DEFAULT_CONNECT_TIMEOUT_MS;

    /**
     * Read timeout in milliseconds.
     */
    @Min(1)
    private int readTimeoutMs = DEFAULT_READ_TIMEOUT_MS;

    /**
     * Sub-configuration for delivery retry backoff.
     */
    @Valid
    @NotNull
    private Retry retry = new Retry();

    /**
     * Refund of a charged order LLM closed without delivering
     * ({@code PURCHASE_REFUND_REQUESTED}, tpi-market#375).
     */
    @Valid
    @NotNull
    private Refund refund = new Refund();

    /**
     * Closure of an undelivered credit order in LLM (tpi-llm#434).
     */
    @Valid
    @NotNull
    private Closure closure = new Closure();

    /**
     * Service token audience for LLM service.
     */
    private String audience = "";

    /**
     * Service token scope for LLM service.
     */
    private String scope = "";

    /**
     * Nested configuration for AI credits in auctions.
     */
    @Getter
    @Setter
    @NoArgsConstructor
    public static class Auctions {
        /**
         * Whether AI credits are enabled as auction items.
         */
        private boolean enabled;
    }

    /**
     * Nested configuration for AI credits as chest prizes.
     */
    @Getter
    @Setter
    @NoArgsConstructor
    public static class Chests {
        /**
         * Whether AI credits are enabled as chest prizes.
         */
        private boolean enabled;
    }

    /**
     * Nested configuration for delivery retry.
     */
    @Getter
    @Setter
    @NoArgsConstructor
    public static class Retry {
        /**
         * Initial delay before the first retry attempt.
         */
        @NotNull
        private Duration initialDelay = DEFAULT_RETRY_INITIAL_DELAY;

        /**
         * Maximum retry attempts before giving up.
         */
        @Min(1)
        private int maxAttempts = DEFAULT_RETRY_MAX_ATTEMPTS;

        /**
         * How long a {@code delivery_blocked} order keeps being retried,
         * from its first blocked answer, before it is given up and left for
         * LLM to close. These retries do not count as {@link #maxAttempts}.
         */
        @NotNull
        private Duration deliveryBlockedWindow = DEFAULT_DELIVERY_BLOCKED_WINDOW;

        /** Longest gap between two delivery attempts of a blocked order. */
        @NotNull
        private Duration deliveryBlockedMaxDelay = DEFAULT_DELIVERY_BLOCKED_MAX_DELAY;
    }

    /**
     * Refund settings. Off by default: Accounting keeps its side off too
     * ({@code app.coins.purchase-refund.enabled}) until LLM offers the
     * definitive closure without delivery (tpi-llm#434).
     */
    @Getter
    @Setter
    @NoArgsConstructor
    public static class Refund {
        /** Whether Mercado sends {@code PURCHASE_REFUND_REQUESTED}. */
        private boolean enabled;

        /**
         * Wait for {@code PURCHASE_REFUNDED} or {@code
         * PURCHASE_REFUND_REJECTED}
         * before the command is sent again with a new {@code event_id}.
         */
        @NotNull
        private Duration replyTimeout = DEFAULT_REFUND_REPLY_TIMEOUT;
    }

    /**
     * Closure settings. Off by default: gates calling LLM order closure.
     */
    @Getter
    @Setter
    @NoArgsConstructor
    public static class Closure {
        /** Whether Mercado calls LLM order closure for {@code CLOSURE_REQUIRED} orders. */
        private boolean enabled;
    }

    /**
     * Tells whether Mercado may request refunds.
     *
     * @return {@code true} when the refund flag is on
     */
    public boolean isRefundEnabled() {
        return refund != null && refund.isEnabled();
    }

    /**
     * Tells whether Mercado may request LLM order closures.
     *
     * @return {@code true} when the closure flag is on
     */
    public boolean isClosureEnabled() {
        return closure != null && closure.isEnabled();
    }

    /**
     * Checks if AI credits are enabled for auctions.
     *
     * @return true if auctions are enabled, false otherwise
     */
    public boolean isAuctionsEnabled() {
        return auctions != null && auctions.isEnabled();
    }

    /**
     * Checks if AI credits are enabled as chest prizes.
     *
     * @return true if chests are enabled, false otherwise
     */
    public boolean isChestsEnabled() {
        return chests != null && chests.isEnabled();
    }
}
