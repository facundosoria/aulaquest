package ar.edu.utn.frc.tup.p4.configs;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Settings of the auction notice dispatcher (US-8395 / Task-11471),
 * configured via {@code market.auctions.notices.*}. The kill switch
 * ({@code enabled}) and the interval ({@code interval-ms}) are read by
 * {@code AuctionNoticeDispatchJob} itself.
 */
@Component
@Validated
@ConfigurationProperties(prefix = "market.auctions.notices")
@Getter
@Setter
@NoArgsConstructor
public class AuctionNoticeProperties {

    /** Default rows handled per tick. */
    private static final int DEFAULT_BATCH_SIZE = 50;

    /** Default attempts before a pending opening notice fails. */
    private static final int DEFAULT_MAX_ATTEMPTS = 20;

    /** Default look-back of the terminal sweep (24 hours). */
    private static final Duration DEFAULT_TERMINAL_LOOKBACK = Duration.ofHours(24);

    /** Maximum notices or terminal auctions handled per tick. */
    @Min(1)
    private int batchSize = DEFAULT_BATCH_SIZE;

    /** Attempts after which a pending opening notice is marked {@code FAILED}. */
    @Min(1)
    private int maxAttempts = DEFAULT_MAX_ATTEMPTS;

    /**
     * How far back, by {@code updated_at}, the terminal sweep looks, so a
     * deploy never announces auctions that ended long ago.
     */
    @NotNull
    private Duration terminalLookback = DEFAULT_TERMINAL_LOOKBACK;
}
