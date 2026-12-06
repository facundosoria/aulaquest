package com.utn.socialnotifications.chat.live;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Skips Redis after repeated failures, then allows one trial.
 * Callers keep their own fallback. The rejected counter has no
 * user or channel label.
 */
@Component
public final class ChatRedisGuard {

    /** Failures in a row that open the guard. */
    static final int FAILURES_TO_OPEN = 3;

    /** How long Redis is skipped after it has failed. */
    static final Duration OPEN_FOR = Duration.ofSeconds(5);

    /** Calls skipped because the guard is open. */
    private final Counter rejected;

    /** Clock, so a test can move the cooldown without sleeping. */
    private final LongSupplier clock;

    /** Failures since the last success. */
    private final AtomicInteger consecutiveFailures = new AtomicInteger();

    /** Epoch millis until which Redis is skipped. */
    private final AtomicLong openUntilMillis = new AtomicLong();

    /** Closed allows every call. Open skips them. Half-open allows a single trial. */
    private final AtomicReference<State> state = new AtomicReference<>(State.CLOSED);

    /**
     * Creates the guard.
     *
     * @param meters metric registry.
     */
    @Autowired
    public ChatRedisGuard(final MeterRegistry meters) {
        this(meters, System::currentTimeMillis);
    }

    /**
     * Creates the guard with a clock a test controls.
     *
     * @param meters metric registry.
     * @param timeClock epoch millis.
     */
    ChatRedisGuard(final MeterRegistry meters, final LongSupplier timeClock) {
        this.rejected = meters.counter("chat.redis.circuit.rejected");
        this.clock = timeClock;
    }

    /**
     * Says whether the caller may touch Redis now.
     *
     * @return false when Redis is being skipped.
     */
    public boolean allow() {
        final State current = state.get();
        if (current == State.CLOSED) {
            return true;
        }
        if (current == State.OPEN && clock.getAsLong() >= openUntilMillis.get()
                && state.compareAndSet(State.OPEN, State.HALF_OPEN)) {
            return true;
        }
        rejected.increment();
        return false;
    }

    /** A Redis call answered. The guard closes. */
    public void success() {
        consecutiveFailures.set(0);
        state.set(State.CLOSED);
    }

    /** A Redis call failed. Enough failures, or a failed trial, open the guard. */
    public void failure() {
        if (state.get() == State.HALF_OPEN) {
            open();
            return;
        }
        if (consecutiveFailures.incrementAndGet() >= FAILURES_TO_OPEN) {
            open();
        }
    }

    private void open() {
        consecutiveFailures.set(0);
        openUntilMillis.set(clock.getAsLong() + OPEN_FOR.toMillis());
        state.set(State.OPEN);
    }

    /** Whether a Redis call may run. */
    private enum State {

        /** Redis calls go through. */
        CLOSED,

        /** Redis calls are skipped. */
        OPEN,

        /** One call may try Redis again. */
        HALF_OPEN
    }
}
