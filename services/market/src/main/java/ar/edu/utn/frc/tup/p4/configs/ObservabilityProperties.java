package ar.edu.utn.frc.tup.p4.configs;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Settings of the operational metrics, under
 * {@code market.observability}. The database-backed gauges are read from a
 * snapshot that {@link ObservabilityRefresher} renews every
 * {@code refreshInterval}; a snapshot older than {@code staleness} reports
 * {@code NaN}. A plain bean with in-class defaults.
 */
@Component
@Validated
@ConfigurationProperties(prefix = "market.observability")
@Getter
@Setter
@NoArgsConstructor
public class ObservabilityProperties {

    /** Default time between two snapshot refreshes (15 s). */
    public static final Duration DEFAULT_REFRESH_INTERVAL = Duration.ofSeconds(15);

    /** Default age after which a snapshot is stale (45 s). */
    public static final Duration DEFAULT_STALENESS = Duration.ofSeconds(45);

    /** Lowest accepted query timeout, in milliseconds. */
    public static final long MIN_QUERY_TIMEOUT_MILLIS = 100L;

    /** Default timeout of each refresh query (2 s). */
    public static final Duration DEFAULT_QUERY_TIMEOUT = Duration.ofSeconds(2);

    /** Fixed delay between two refreshes of the DB-backed gauges. */
    @NotNull
    @DurationMin(seconds = 1)
    private Duration refreshInterval = DEFAULT_REFRESH_INTERVAL;

    /** Snapshot age after which its gauges report NaN; above refresh. */
    @NotNull
    private Duration staleness = DEFAULT_STALENESS;

    /** Timeout applied to each refresh query. */
    @NotNull
    @DurationMin(millis = MIN_QUERY_TIMEOUT_MILLIS)
    private Duration queryTimeout = DEFAULT_QUERY_TIMEOUT;

    /**
     * Cross-field rule: a snapshot must be allowed to live longer than the
     * time between two refreshes, or every gauge would flap to {@code NaN}.
     *
     * @return {@code true} when {@code staleness} exceeds {@code refreshInterval}
     */
    @AssertTrue(message = "market.observability.staleness must exceed market.observability.refresh-interval")
    public boolean isStalenessAfterRefreshInterval() {
        return staleness == null || refreshInterval == null || staleness.compareTo(refreshInterval) > 0;
    }
}
