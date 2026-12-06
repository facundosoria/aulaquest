package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Exposes the outbox pending events count as a Micrometer gauge (US-5219 T07).
 *
 * <p>The count runs on every scrape. While it fails the gauge reports
 * {@code NaN}; the failure is logged once when it starts and once when the
 * count recovers, so a database outage does not write a warning on every
 * scrape.</p>
 */
@Component
public class OutboxMetrics {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(OutboxMetrics.class);

    /**
     * Repository used to fetch the pending events count.
     */
    private final OutboxEventRepository outboxEventRepository;

    /**
     * Micrometer registry used to expose the gauge.
     */
    private final MeterRegistry meterRegistry;

    /**
     * Whether the last count failed; it limits the log to one line per
     * outage.
     */
    private final AtomicBoolean countFailing = new AtomicBoolean();

    /**
     * Instantiates the outbox metrics configuration.
     *
     * @param repository the repository to query pending events
     * @param registry the Micrometer registry
     */
    public OutboxMetrics(OutboxEventRepository repository, MeterRegistry registry) {
        this.outboxEventRepository = repository;
        this.meterRegistry = registry;
    }

    /**
     * Registers the gauge 'market.outbox.pending' upon bean initialization.
     */
    @PostConstruct
    public void registerMetrics() {
        Gauge.builder("market.outbox.pending", this, OutboxMetrics::getPendingEventsCount)
                .description("Number of pending events in the transactional outbox")
                .register(meterRegistry);
    }

    /**
     * Safe retrieval of the pending events count for the scrape phase. The
     * log carries only the simple class name of the cause: its message can
     * embed SQL or connection details.
     *
     * @return the count, or Double.NaN if the database query fails
     */
    private double getPendingEventsCount() {
        try {
            long pending = outboxEventRepository.countByProcessedFalseAndFailedFalse();
            if (countFailing.compareAndSet(true, false)) {
                LOGGER.info("Pending outbox count is available again for the metric scrape");
            }
            return pending;
        } catch (RuntimeException e) {
            if (countFailing.compareAndSet(false, true)) {
                LOGGER.warn("Pending outbox count failed, market.outbox.pending reports NaN until it recovers: "
                        + "error={}", e.getClass().getSimpleName());
            } else {
                LOGGER.debug("Pending outbox count still failing: error={}", e.getClass().getSimpleName());
            }
            return Double.NaN;
        }
    }
}
