package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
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
import java.util.function.DoubleSupplier;

/**
 * Gauges that back the auction operation alerts (US #8397, Task #11469): the
 * auctions parked in {@code FAILED_SETTLEMENT} and how long the oldest open
 * auction has been waiting past its {@code ends_at} to be closed.
 *
 * <p>The closing lag timer only records when a closing happens, so a dead job
 * would stay silent; the overdue gauge keeps growing instead. No tags: the
 * metrics never carry amounts, bids or student identities. While the queries
 * fail the gauges report {@code NaN}, logged once per outage as in
 * {@link AuctionSettlementMetrics}.</p>
 */
@Component
public class AuctionOperationMetrics {

    /** Auctions whose settlement failed and wait for an administrator. */
    public static final String FAILED_AUCTIONS = "market.auctions.settlement.failed_auctions";

    /** Seconds the oldest open auction has been past its end without being closed. */
    public static final String CLOSURE_OVERDUE = "market.auctions.closure.overdue_seconds";

    /** Age of the oldest active settlement since the auction end. */
    public static final String COMPLETION_AGE = "market.auctions.settlement.completion_age_seconds";

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AuctionOperationMetrics.class);

    /** Auction persistence. */
    private final AuctionRepository auctions;

    /** Prometheus registry. */
    private final MeterRegistry meterRegistry;

    /** Application clock. */
    private final Clock clock;

    /** Limits warnings to one per query outage. */
    private final AtomicBoolean queryFailing = new AtomicBoolean();

    /**
     * Creates the operational gauges.
     * @param repository auction persistence
     * @param registry metrics registry
     * @param applicationClock application time source
     */
    public AuctionOperationMetrics(AuctionRepository repository, MeterRegistry registry, Clock applicationClock) {
        this.auctions = repository;
        this.meterRegistry = registry;
        this.clock = applicationClock;
    }

    /** Registers gauges without participant or auction labels. */
    @PostConstruct
    public void registerMetrics() {
        register(FAILED_AUCTIONS, "Auctions in FAILED_SETTLEMENT waiting for an administrator",
                () -> auctions.countByStatus(AuctionStatus.FAILED_SETTLEMENT));
        register(CLOSURE_OVERDUE, "Age in seconds of the oldest open auction past its end",
                this::overdueSeconds);
        register(COMPLETION_AGE, "Age in seconds of the oldest active auction settlement",
                () -> ageSeconds(auctions.findOldestIncompleteEndsAt()));
    }

    private void register(String name, String description, DoubleSupplier value) {
        Gauge.builder(name, () -> safely(value)).description(description).register(meterRegistry);
    }

    private double overdueSeconds() {
        return ageSeconds(auctions.findOldestOverdueEndsAt(LocalDateTime.now(clock)));
    }

    private double ageSeconds(LocalDateTime oldest) {
        if (oldest == null) {
            return 0;
        }
        return Math.max(0, Duration.between(oldest, LocalDateTime.now(clock)).toSeconds());
    }

    private double safely(DoubleSupplier value) {
        try {
            double result = value.getAsDouble();
            if (queryFailing.compareAndSet(true, false)) {
                LOGGER.info("Auction operation metrics are available again");
            }
            return result;
        } catch (RuntimeException e) {
            if (queryFailing.compareAndSet(false, true)) {
                LOGGER.warn("Auction operation metrics report NaN until the query recovers: error={}",
                        e.getClass().getSimpleName());
            }
            return Double.NaN;
        }
    }
}
