package ar.edu.utn.frc.tup.p4.community.posts.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.challenges.services.ChallengeReleaseService;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class FeedReleaseSweepTest {

    private static final Duration TTL = Duration.ofSeconds(5);
    private static final long WAIT_SECONDS = 10;
    private static final UUID COHORT = UUID.fromString("0a1b2c3d-0000-4000-8000-000000000001");
    private static final UUID OTHER_COHORT = UUID.fromString("0a1b2c3d-0000-4000-8000-000000000002");
    private static final UUID CHALLENGE = UUID.fromString("b3e34b1a-85d8-4a92-93cb-33d31fc3a9b2");

    private final AtomicLong nanos = new AtomicLong();
    private final AtomicInteger pendingReads = new AtomicInteger();
    private final ExecutorService executor = Executors.newFixedThreadPool(8);
    private ChallengeReleaseService releases;
    private FeedReleaseSweep sweep;

    @BeforeEach
    void setUp() {
        releases = mock(ChallengeReleaseService.class);
        when(releases.evaluateAll(any(), anyCollection())).thenReturn(true);
        sweep = new FeedReleaseSweep(releases, TTL, nanos::get);
    }

    @AfterEach
    void tearDown() {
        executor.shutdownNow();
    }

    private List<UUID> pending() {
        pendingReads.incrementAndGet();
        return List.of(CHALLENGE);
    }

    @Test
    @DisplayName("Two sweeps of the same cohort inside the window query and evaluate once")
    void sweep_withinWindow_runsOnce() {
        sweep.sweep(COHORT, this::pending);
        nanos.addAndGet(TTL.toNanos() - 1);
        sweep.sweep(COHORT, this::pending);

        assertThat(pendingReads).hasValue(1);
        verify(releases, times(1)).evaluateAll(COHORT, List.of(CHALLENGE));
    }

    @Test
    @DisplayName("After the window the sweep runs again")
    void sweep_afterWindow_runsAgain() {
        sweep.sweep(COHORT, this::pending);
        nanos.addAndGet(TTL.toNanos() + 1);
        sweep.sweep(COHORT, this::pending);

        assertThat(pendingReads).hasValue(2);
        verify(releases, times(2)).evaluateAll(COHORT, List.of(CHALLENGE));
    }

    @Test
    @DisplayName("Each cohort has its own window")
    void sweep_otherCohort_isIndependent() {
        sweep.sweep(COHORT, this::pending);
        sweep.sweep(OTHER_COHORT, this::pending);

        verify(releases).evaluateAll(COHORT, List.of(CHALLENGE));
        verify(releases).evaluateAll(OTHER_COHORT, List.of(CHALLENGE));
    }

    @Test
    @DisplayName("A sweep with an isolated evaluation failure is throttled until the next window")
    void sweep_whenEvaluationFails_isCached() {
        when(releases.evaluateAll(any(), anyCollection())).thenReturn(false);

        sweep.sweep(COHORT, this::pending);
        sweep.sweep(COHORT, this::pending);
        sweep.sweep(COHORT, this::pending);

        assertThat(pendingReads).hasValue(1);
        verify(releases).evaluateAll(COHORT, List.of(CHALLENGE));
    }

    @Test
    @DisplayName("A failing pending query is contained and throttled")
    void sweep_whenPendingQueryFails_isContainedAndCached() {
        sweep.sweep(COHORT, () -> {
            throw new IllegalStateException("database down");
        });

        sweep.sweep(COHORT, this::pending);

        assertThat(pendingReads).hasValue(0);
        verify(releases, times(0)).evaluateAll(COHORT, List.of(CHALLENGE));
    }

    @Test
    @DisplayName("Concurrent sweeps of one cohort run a single evaluation; other cohorts are not blocked")
    void sweep_concurrently_evaluatesOncePerCohort() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch finish = new CountDownLatch(1);
        doAnswer(call -> {
            entered.countDown();
            finish.await(WAIT_SECONDS, TimeUnit.SECONDS);
            return true;
        }).when(releases).evaluateAll(eq(COHORT), anyCollection());

        final List<Future<?>> callers = new ArrayList<>();
        callers.add(executor.submit(() -> sweep.sweep(COHORT, this::pending)));
        assertThat(entered.await(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
        for (int i = 0; i < 5; i++) {
            callers.add(executor.submit(() -> sweep.sweep(COHORT, this::pending)));
        }

        executor.submit(() -> sweep.sweep(OTHER_COHORT, this::pending)).get(WAIT_SECONDS, TimeUnit.SECONDS);
        verify(releases).evaluateAll(OTHER_COHORT, List.of(CHALLENGE));

        finish.countDown();
        for (final Future<?> caller : callers) {
            caller.get(WAIT_SECONDS, TimeUnit.SECONDS);
        }

        verify(releases, times(1)).evaluateAll(eq(COHORT), anyCollection());
        assertThat(pendingReads).hasValue(2);
    }

    @Test
    @DisplayName("Callers stop waiting after the configured timeout")
    void sweep_slowConcurrentEvaluation_boundsWaiters() throws Exception {
        sweep = new FeedReleaseSweep(releases, TTL, Duration.ofMillis(20), nanos::get);
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch finish = new CountDownLatch(1);
        doAnswer(call -> {
            entered.countDown();
            finish.await(WAIT_SECONDS, TimeUnit.SECONDS);
            return true;
        }).when(releases).evaluateAll(eq(COHORT), anyCollection());

        final Future<?> first = executor.submit(() -> sweep.sweep(COHORT, this::pending));
        assertThat(entered.await(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
        final Future<?> waiter = executor.submit(() -> sweep.sweep(COHORT, this::pending));
        waiter.get(1, TimeUnit.SECONDS);
        finish.countDown();

        first.get(WAIT_SECONDS, TimeUnit.SECONDS);
        verify(releases).evaluateAll(eq(COHORT), anyCollection());
    }

    @Test
    @DisplayName("Zero TTL disables caching and concurrent-call coalescing")
    void sweep_zeroTtl_runsEveryTime() {
        sweep = new FeedReleaseSweep(releases, Duration.ZERO, nanos::get);

        sweep.sweep(COHORT, this::pending);
        sweep.sweep(COHORT, this::pending);

        assertThat(pendingReads).hasValue(2);
        verify(releases, times(2)).evaluateAll(COHORT, List.of(CHALLENGE));
    }

    @Test
    @DisplayName("Negative TTL is rejected with a clear configuration error")
    void constructor_negativeTtl_rejectsConfiguration() {
        assertThatThrownBy(() -> new FeedReleaseSweep(releases, Duration.ofMillis(-1), nanos::get))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must not be negative");
    }
}
