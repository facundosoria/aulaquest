package ar.edu.utn.frc.tup.p4.configs;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The last result of a refresh, shared between the refresher thread (writer)
 * and the scrape threads (readers), so a scrape reads memory and never waits
 * for the database. The value is readable only while it is fresh: not before
 * the first refresh, not after a failed one, not older than
 * {@code ObservabilityProperties.staleness} and not from the future (a
 * clock stepped back counts as stale).
 *
 * @param <T> the type of the published value
 */
public final class RefreshedSnapshot<T> {

    /**
     * Current state, null until the first refresh.
     */
    private final AtomicReference<State<T>> state = new AtomicReference<>();

    /**
     * Application clock.
     */
    private final Clock clock;

    /**
     * Source of the staleness limit, read on every access.
     */
    private final ObservabilityProperties properties;

    /**
     * Creates an empty snapshot.
     *
     * @param applicationClock clock that stamps and ages the value
     * @param observabilityProperties holder of the staleness limit
     */
    public RefreshedSnapshot(Clock applicationClock, ObservabilityProperties observabilityProperties) {
        this.clock = applicationClock;
        this.properties = observabilityProperties;
    }

    /**
     * Publishes a successful refresh.
     *
     * @param value what the refresh loaded
     */
    public void publish(T value) {
        state.set(new State<>(value, Instant.now(clock)));
    }

    /**
     * Records a failed refresh: readers see no value until the next success.
     */
    public void fail() {
        state.set(new State<>(null, Instant.now(clock)));
    }

    /**
     * Reads the value when it is fresh.
     *
     * @return the value, or empty before the first refresh, after a failed
     *     refresh, when stale or when the clock went back
     */
    public Optional<T> read() {
        State<T> current = state.get();
        if (current == null || current.value() == null) {
            return Optional.empty();
        }
        Duration age = Duration.between(current.loadedAt(), Instant.now(clock));
        if (age.isNegative() || age.compareTo(properties.getStaleness()) > 0) {
            return Optional.empty();
        }
        return Optional.of(current.value());
    }

    /**
     * One published state.
     *
     * @param <T> the type of the published value
     * @param value what the refresh loaded, null for a failed refresh
     * @param loadedAt when the refresh finished
     */
    private record State<T>(T value, Instant loadedAt) {
    }
}
