package ar.edu.utn.frc.tup.p4.configs;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * The single scheduled sweep that renews every {@link Refreshable} source of
 * database-backed gauges, so the scrape only reads memory. Not behind a kill
 * switch: the gauges must keep reporting when the business jobs are off.
 * Fixed delay, so two refreshes never overlap. The delay comes from the typed
 * {@link ObservabilityProperties} bean by SpEL, so the default lives in one
 * place.
 */
@Component
public class ObservabilityRefresher {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(ObservabilityRefresher.class);

    /**
     * Sources to refresh, injected by type.
     */
    private final List<Refreshable> sources;

    /**
     * Creates the refresher.
     *
     * @param refreshables every {@link Refreshable} bean
     */
    public ObservabilityRefresher(List<Refreshable> refreshables) {
        this.sources = List.copyOf(refreshables);
    }

    /**
     * Refreshes every source. A source that throws does not stop the ones
     * after it; each source logs its own failure once per outage, so this
     * only keeps a last-resort DEBUG trace.
     */
    @Scheduled(fixedDelayString = "#{@observabilityProperties.refreshInterval.toMillis()}")
    public void refreshAll() {
        for (Refreshable source : sources) {
            try {
                source.refresh();
            } catch (RuntimeException e) {
                LOGGER.debug("Observability source {} threw out of refresh: error={}",
                        source.getClass().getSimpleName(), e.getClass().getSimpleName());
            }
        }
    }
}
