package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.ToDoubleFunction;

/**
 * Gauges of the unresolved auction settlement steps (US #8397, Task #12132):
 * how many require action per step type and how old the oldest one is.
 * Intentionally unexecuted winner steps of terminal cancellations are excluded;
 * unresolved releases always remain visible.
 *
 * <p>The only tag is the step type, so the metrics never carry amounts,
 * bids or student identities. The queries run on every scrape over the
 * partial indexes of V18. While they fail the gauges report {@code NaN};
 * the failure is logged once per outage, as in {@link OutboxMetrics}.</p>
 */
@Component
public class AuctionSettlementMetrics {

    /** Unresolved steps per type. */
    public static final String PENDING = "market.auctions.settlement.pending";

    /** Age in seconds of the oldest unresolved step per type. */
    public static final String OLDEST_AGE = "market.auctions.settlement.oldest_pending_age_seconds";

    /** Tag naming the step type. */
    private static final String STEP_TYPE_TAG = "step_type";

    /** The only resolved status. */
    private static final AuctionSettlementStepStatus RESOLVED = AuctionSettlementStepStatus.CONFIRMED;

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AuctionSettlementMetrics.class);

    /** Settlement step persistence. */
    private final AuctionSettlementStepRepository steps;

    /** Registry exposing the gauges. */
    private final MeterRegistry meterRegistry;

    /** Application clock, for the age. */
    private final Clock clock;

    /** Whether the last query failed; limits the log to one per outage. */
    private final AtomicBoolean queryFailing = new AtomicBoolean();

    /**
     * Creates the metrics.
     * @param repository settlement step persistence
     * @param registry Micrometer registry
     * @param applicationClock application clock
     */
    public AuctionSettlementMetrics(AuctionSettlementStepRepository repository, MeterRegistry registry,
            Clock applicationClock) {
        this.steps = repository;
        this.meterRegistry = registry;
        this.clock = applicationClock;
    }

    /** Registers both gauges for every step type. */
    @PostConstruct
    public void registerMetrics() {
        for (AuctionSettlementStepType type : AuctionSettlementStepType.values()) {
            register(PENDING, "Unresolved auction settlement steps", type, this::pendingCount);
            register(OLDEST_AGE, "Age in seconds of the oldest unresolved auction settlement step",
                    type, this::oldestAgeSeconds);
        }
    }

    /**
     * Registers one gauge for a step type.
     * @param name gauge name
     * @param description gauge description
     * @param type step type tag
     * @param value value function
     */
    private void register(String name, String description, AuctionSettlementStepType type,
            ToDoubleFunction<AuctionSettlementStepType> value) {
        Gauge.builder(name, type, current -> safely(value, current))
                .description(description)
                .tag(STEP_TYPE_TAG, type.name())
                .register(meterRegistry);
    }

    /**
     * Counts the unresolved steps of a type.
     * @param type step type
     * @return the count
     */
    private double pendingCount(AuctionSettlementStepType type) {
        return steps.countPendingForOperations(type, RESOLVED);
    }

    /**
     * Age of the oldest unresolved step of a type.
     * @param type step type
     * @return seconds since its registration, or zero when none is pending
     */
    private double oldestAgeSeconds(AuctionSettlementStepType type) {
        LocalDateTime oldest = steps.findOldestPendingForOperations(type, RESOLVED);
        if (oldest == null) {
            return 0;
        }
        return Math.max(0, Duration.between(oldest, LocalDateTime.now(clock)).toSeconds());
    }

    /**
     * Runs a query for the scrape, turning a failure into {@code NaN}. The
     * log carries only the class of the cause: its message can hold SQL.
     * @param value value function
     * @param type step type
     * @return the value, or {@code NaN} when the query fails
     */
    private double safely(ToDoubleFunction<AuctionSettlementStepType> value, AuctionSettlementStepType type) {
        try {
            double result = value.applyAsDouble(type);
            if (queryFailing.compareAndSet(true, false)) {
                LOGGER.info("Auction settlement step metrics are available again");
            }
            return result;
        } catch (RuntimeException e) {
            if (queryFailing.compareAndSet(false, true)) {
                LOGGER.warn("Auction settlement step metrics report NaN until the query recovers: error={}",
                        e.getClass().getSimpleName());
            }
            return Double.NaN;
        }
    }
}
