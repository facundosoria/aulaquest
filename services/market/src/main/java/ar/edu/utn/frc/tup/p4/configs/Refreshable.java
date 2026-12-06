package ar.edu.utn.frc.tup.p4.configs;

/**
 * A source of database-backed gauges that renews its own snapshot on demand.
 * Spring injects every implementation into {@link ObservabilityRefresher},
 * so adding a source needs no change to the refresher.
 */
public interface Refreshable {

    /**
     * Runs the source's queries and publishes the result as its new
     * snapshot. Must not throw: a failure marks the snapshot failed instead.
     */
    void refresh();
}
