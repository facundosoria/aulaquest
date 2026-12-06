package ar.edu.utn.frc.tup.p4.config;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LogThrottleTest {

    private final AtomicLong now = new AtomicLong();

    @Test
    void allowsAKeyOncePerWindow() {
        LogThrottle throttle = new LogThrottle(Duration.ofMinutes(1), 8, now::get);

        assertThat(throttle.allow("a")).isTrue();
        assertThat(throttle.allow("a")).isFalse();
        now.addAndGet(Duration.ofSeconds(59).toNanos());
        assertThat(throttle.allow("a")).isFalse();
        now.addAndGet(Duration.ofSeconds(1).toNanos());
        assertThat(throttle.allow("a")).isTrue();
    }

    @Test
    void keysDoNotShareAWindow() {
        LogThrottle throttle = new LogThrottle(Duration.ofMinutes(1), 8, now::get);

        assertThat(throttle.allow("a")).isTrue();
        assertThat(throttle.allow("b")).isTrue();
        assertThat(throttle.allow("a")).isFalse();
        assertThat(throttle.allow("b")).isFalse();
    }

    @Test
    void theNumberOfRememberedKeysIsBounded() {
        LogThrottle throttle = new LogThrottle(Duration.ofHours(1), 2, now::get);

        throttle.allow("a");
        throttle.allow("b");
        throttle.allow("c");

        // "a" was forgotten to make room, so it is allowed again; "c" is still inside its window.
        assertThat(throttle.allow("a")).isTrue();
        assertThat(throttle.allow("c")).isFalse();
    }

    @Test
    void refusesAnEmptyBound() {
        assertThatThrownBy(() -> new LogThrottle(Duration.ofMinutes(1), 0)).isInstanceOf(
                IllegalArgumentException.class);
    }

    @Test
    void isSafeUnderConcurrentUse() throws InterruptedException {
        LogThrottle throttle = new LogThrottle(Duration.ofHours(1), 4);
        AtomicLong allowed = new AtomicLong();
        Thread[] threads = new Thread[8];
        for (int i = 0; i < threads.length; i++) {
            threads[i] = new Thread(() -> {
                for (int n = 0; n < 200; n++) {
                    if (throttle.allow("same")) {
                        allowed.incrementAndGet();
                    }
                }
            });
            threads[i].start();
        }
        for (Thread thread : threads) {
            thread.join();
        }

        assertThat(allowed.get()).isEqualTo(1);
    }
}
