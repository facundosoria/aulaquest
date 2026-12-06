package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.models.enums.CreditRetryKind;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.List;

/**
 * Resend policy of the credit commands Accounting answers with
 * {@code TECHNICAL_FAILURE} (tpi-market#427), under
 * {@code market.credit-retry}.
 *
 * <p>Each list holds the wait before each resend: its size is the number of
 * resends. Lives use 1, 5 and 15 minutes, as Accounting proposed. Items use
 * 1 and 2 minutes, because a purchase waiting for its item has only the
 * hold's confirmation deadline (about 3.5 minutes by default); once that
 * deadline passes, the order is rolled back as before.</p>
 */
@Component
@Validated
@ConfigurationProperties(prefix = "market.credit-retry")
@Getter
@Setter
@NoArgsConstructor
public class CreditRetryProperties {

    /** Default waits before each life resend. */
    public static final List<Duration> DEFAULT_LIFE_DELAYS =
            List.of(Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(15));

    /** Default waits before each item resend. */
    public static final List<Duration> DEFAULT_ITEM_DELAYS = List.of(Duration.ofMinutes(1), Duration.ofMinutes(2));

    /** Default number of due resends handled per job tick. */
    public static final int DEFAULT_BATCH_SIZE = 50;

    /** Waits before each {@code LIFE_PURCHASE_CONFIRMED} resend. */
    @NotNull
    private List<Duration> lifeDelays = DEFAULT_LIFE_DELAYS;

    /** Waits before each {@code ITEM_CONFIRMED} resend. */
    @NotNull
    private List<Duration> itemDelays = DEFAULT_ITEM_DELAYS;

    /** Due resends handled per job tick. */
    @Min(1)
    private int batchSize = DEFAULT_BATCH_SIZE;

    /**
     * Waits before each resend of the given kind.
     *
     * @param kind credit command kind
     * @return the configured waits, one per resend
     */
    public List<Duration> delaysFor(CreditRetryKind kind) {
        return kind == CreditRetryKind.LIFE ? lifeDelays : itemDelays;
    }
}
