package ar.edu.utn.frc.tup.p4.sql.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.sql.engine.SqlProperties;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

class SqlRunRateLimiterTest {

    private static final class MovableClock extends Clock {

        private Instant now = Instant.parse("2026-10-22T10:00:00Z");

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    private static SqlProperties perMinute(int runs) {
        return new SqlProperties(true, 4, 16, 5000, 3000, 10_000, 300, 512, 200, 1000, 20_000, 1000, runs, 8,
                2);
    }

    @Test
    void allowsTheConfiguredRunsPerMinuteAndTellsHowLongToWait() {
        MovableClock clock = new MovableClock();
        SqlRunRateLimiter limiter = new SqlRunRateLimiter(perMinute(3), clock);

        limiter.acquire("ana");
        clock.advance(Duration.ofSeconds(10));
        limiter.acquire("ana");
        limiter.acquire("ana");

        assertThatThrownBy(() -> limiter.acquire("ana")).isInstanceOfSatisfying(SqlRateLimitedException.class,
                limit -> {
                    assertThat(limit.getRetryAfterSeconds()).isEqualTo(50);
                    assertThat(limit.getMessage()).contains("3 scripts per minute");
                });
    }

    @Test
    void theWindowSlidesAndEachStudentHasTheirOwn() {
        MovableClock clock = new MovableClock();
        SqlRunRateLimiter limiter = new SqlRunRateLimiter(perMinute(1), clock);

        limiter.acquire("ana");
        limiter.acquire("bruno");
        assertThatThrownBy(() -> limiter.acquire("ana")).isInstanceOf(SqlRateLimitedException.class);

        clock.advance(Duration.ofSeconds(59));
        assertThatThrownBy(() -> limiter.acquire("ana")).isInstanceOf(SqlRateLimitedException.class);
        clock.advance(Duration.ofSeconds(1));
        limiter.acquire("ana");
    }

    @Test
    void aStudentHasAFewExecutionsInFlightAndGetsThePlaceBackWhenOneEnds() {
        SqlRunRateLimiter limiter = new SqlRunRateLimiter(perMinute(30), new MovableClock());

        SqlRunRateLimiter.Permit first = limiter.enter("ana");
        SqlRunRateLimiter.Permit second = limiter.enter("ana");
        assertThatThrownBy(() -> limiter.enter("ana")).isInstanceOfSatisfying(SqlRateLimitedException.class,
                limit -> assertThat(limit.getMessage()).contains("2 scripts running"));
        limiter.enter("bruno").close();

        first.close();
        first.close();
        SqlRunRateLimiter.Permit third = limiter.enter("ana");
        assertThatThrownBy(() -> limiter.enter("ana")).isInstanceOf(SqlRateLimitedException.class);
        second.close();
        third.close();
        limiter.enter("ana").close();
    }

    @Test
    void manyThreadsNeverGoOverTheLimitsOfOneStudent() throws Exception {
        SqlRunRateLimiter limiter = new SqlRunRateLimiter(perMinute(50), new MovableClock());
        AtomicInteger counted = new AtomicInteger();
        AtomicInteger inFlight = new AtomicInteger();
        AtomicInteger highest = new AtomicInteger();
        ExecutorService threads = Executors.newFixedThreadPool(16);
        try {
            List<Future<?>> done = new ArrayList<>();
            for (int thread = 0; thread < 16; thread++) {
                done.add(threads.submit(() -> {
                    for (int run = 0; run < 100; run++) {
                        try {
                            limiter.acquire("ana");
                            counted.incrementAndGet();
                        } catch (SqlRateLimitedException limited) {
                            continue;
                        }
                        try (SqlRunRateLimiter.Permit running = limiter.enter("ana")) {
                            highest.accumulateAndGet(inFlight.incrementAndGet(), Math::max);
                            inFlight.decrementAndGet();
                        } catch (SqlRateLimitedException busy) {
                            continue;
                        }
                    }
                }));
            }
            for (Future<?> thread : done) {
                thread.get(30, TimeUnit.SECONDS);
            }
        } finally {
            threads.shutdownNow();
        }

        assertThat(counted.get()).isEqualTo(50);
        assertThat(highest.get()).isLessThanOrEqualTo(2);
    }
}
