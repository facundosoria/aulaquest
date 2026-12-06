package ar.edu.utn.frc.tup.p4.clients.impl;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreaker.State;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig.SlidingWindowType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Library contract of Resilience4j 2.3.0 for the Cursos circuit breaker (US-8067 T02, AD11, AD12, AD13).
 *
 * <p>These rows pin the library facts that the design relies on, so a version bump that changes any of them fails here
 * and not in a production behaviour test: the builder API compiles and builds, the open duration is measured with the
 * injected clock and admits the first trial only strictly after the deadline, a CLOSED window opens at a
 * failure rate equal to the threshold, the half-open decision is taken after {@code min(minimum-calls,
 * half-open-calls)} outcomes, the recorded throwable is logged at DEBUG, the rejection exception names the breaker and
 * carries no stack trace, and a full open, half-open, close cycle works on the dependency tree as declared in the
 * {@code pom.xml} (including the exclusion of {@code kotlin-stdlib-jdk8}).
 *
 * <p>The rows exercise the library only, not the production wrapper, so they are expected to pass as soon as the
 * dependency is on the classpath. Time comes from a {@link MutableClock}; no test here sleeps.
 */
class Resilience4jContractTest {

    private static final String BREAKER_NAME = "course-membership";
    private static final String LIBRARY_CATEGORY = "io.github.resilience4j";
    private static final String FAILURE_MARKER = "recorded-failure-marker";
    private static final int WINDOW = 2;
    private static final int MINIMUM_CALLS = 2;
    private static final int HALF_OPEN_CALLS = 2;
    private static final int LARGER_HALF_OPEN_CALLS = 3;
    private static final float THRESHOLD = 50F;
    private static final Duration OPEN_FOR = Duration.ofSeconds(10);
    private static final Duration ONE_MILLI = Duration.ofMillis(1);

    private final MutableClock clock = new MutableClock();
    private final Logger libraryLogger = (Logger) LoggerFactory.getLogger(LIBRARY_CATEGORY);
    private final ListAppender<ILoggingEvent> libraryLogs = new ListAppender<>();
    private Level originalLevel;
    private boolean originalAdditive;

    @BeforeEach
    void captureLibraryLogs() {
        originalLevel = libraryLogger.getLevel();
        originalAdditive = libraryLogger.isAdditive();
        libraryLogger.setLevel(Level.DEBUG);
        libraryLogger.setAdditive(false);
        libraryLogs.start();
        libraryLogger.addAppender(libraryLogs);
    }

    @AfterEach
    void releaseLibraryLogs() {
        libraryLogger.detachAppender(libraryLogs);
        libraryLogs.stop();
        libraryLogger.setAdditive(originalAdditive);
        libraryLogger.setLevel(originalLevel);
    }

    private CircuitBreaker breaker(int halfOpenCalls) {
        CircuitBreakerConfig config = CircuitBreakerConfig.custom()
                .clock(clock)
                .slidingWindowType(SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(WINDOW)
                .minimumNumberOfCalls(MINIMUM_CALLS)
                .failureRateThreshold(THRESHOLD)
                .waitDurationInOpenState(OPEN_FOR)
                .permittedNumberOfCallsInHalfOpenState(halfOpenCalls)
                .automaticTransitionFromOpenToHalfOpenEnabled(false)
                .writableStackTraceEnabled(false)
                .build();
        return CircuitBreaker.of(BREAKER_NAME, config);
    }

    private static void recordSuccess(CircuitBreaker breaker) {
        assertThat(breaker.tryAcquirePermission()).as("permission for a success").isTrue();
        breaker.onSuccess(0, TimeUnit.NANOSECONDS);
    }

    private static void recordFailure(CircuitBreaker breaker) {
        assertThat(breaker.tryAcquirePermission()).as("permission for a failure").isTrue();
        breaker.onError(0, TimeUnit.NANOSECONDS, new IllegalStateException(FAILURE_MARKER));
    }

    private CircuitBreaker openBreaker(int halfOpenCalls) {
        CircuitBreaker breaker = breaker(halfOpenCalls);
        recordFailure(breaker);
        recordFailure(breaker);
        assertThat(breaker.getState()).isEqualTo(State.OPEN);
        return breaker;
    }

    @Test
    @DisplayName("The 2.3.0 builder API of the AD11 configuration compiles and builds, with the injected clock")
    void builder_compilesAndBuildsWithTheInjectedClock() {
        CircuitBreaker breaker = breaker(HALF_OPEN_CALLS);

        assertThat(breaker.getName()).isEqualTo(BREAKER_NAME);
        assertThat(breaker.getState()).isEqualTo(State.CLOSED);
        assertThat(breaker.getCircuitBreakerConfig().getClock()).isSameAs(clock);
    }

    @ParameterizedTest(name = "the clock at open + {0} ms: first trial admitted = {1}")
    @CsvSource({"-1, false", "0, false", "1, true"})
    @DisplayName("The open duration is exclusive: only a request strictly after the deadline becomes the first trial")
    void open_admitsTheFirstTrialOnlyStrictlyAfterTheDeadline(long offsetMillis, boolean admitted) {
        CircuitBreaker breaker = openBreaker(HALF_OPEN_CALLS);

        clock.advance(OPEN_FOR.plusMillis(offsetMillis));

        assertThat(breaker.tryAcquirePermission()).isEqualTo(admitted);
        assertThat(breaker.getState()).isEqualTo(admitted ? State.HALF_OPEN : State.OPEN);
    }

    @ParameterizedTest(name = "{0} success(es) then {1} failure(s): {2}")
    @CsvSource({"1, 1, OPEN", "0, 2, OPEN", "2, 0, CLOSED", "0, 1, CLOSED"})
    @DisplayName("A CLOSED window opens at a failure rate equal to the threshold, and never below the minimum calls")
    void closed_opensWhenTheFailureRateReachesTheThreshold(int successes, int failures, State expected) {
        CircuitBreaker breaker = breaker(HALF_OPEN_CALLS);

        for (int i = 0; i < successes; i++) {
            recordSuccess(breaker);
        }
        for (int i = 0; i < failures; i++) {
            recordFailure(breaker);
        }

        assertThat(breaker.getState()).isEqualTo(expected);
    }

    @Test
    @DisplayName("The half-open decision is taken after min(minimum-calls, half-open-calls) outcomes, not after all "
            + "the permitted trials")
    void halfOpen_decidesAfterTheSmallerOfMinimumCallsAndPermittedCalls() {
        CircuitBreaker breaker = openBreaker(LARGER_HALF_OPEN_CALLS);
        clock.advance(OPEN_FOR.plus(ONE_MILLI));

        assertThat(breaker.tryAcquirePermission()).isTrue();
        assertThat(breaker.tryAcquirePermission()).isTrue();
        assertThat(breaker.tryAcquirePermission()).isTrue();
        breaker.onSuccess(0, TimeUnit.NANOSECONDS);
        assertThat(breaker.getState()).as("one outcome of three").isEqualTo(State.HALF_OPEN);
        breaker.onError(0, TimeUnit.NANOSECONDS, new IllegalStateException(FAILURE_MARKER));

        assertThat(breaker.getState()).as("two outcomes decide, the third trial is still running")
                .isEqualTo(State.OPEN);
    }

    @Test
    @DisplayName("The library logs the recorded throwable at DEBUG, which is why only a sanitized one is recorded")
    void onError_logsTheRecordedThrowableAtDebug() {
        CircuitBreaker breaker = breaker(HALF_OPEN_CALLS);

        recordFailure(breaker);

        assertThat(libraryLogs.list)
                .filteredOn(event -> event.getThrowableProxy() != null
                        && FAILURE_MARKER.equals(event.getThrowableProxy().getMessage()))
                .singleElement()
                .satisfies(event -> {
                    assertThat(event.getLevel()).isEqualTo(Level.DEBUG);
                    assertThat(event.getFormattedMessage()).contains(BREAKER_NAME);
                    assertThat(event.getLoggerName()).startsWith(LIBRARY_CATEGORY);
                });
    }

    @Test
    @DisplayName("The rejection exception names the breaker and carries no stack trace")
    void rejection_namesTheBreakerAndHasNoStackTrace() {
        CircuitBreaker breaker = openBreaker(HALF_OPEN_CALLS);

        CallNotPermittedException rejection = CallNotPermittedException.createCallNotPermittedException(breaker);

        assertThat(rejection).hasMessageContaining(BREAKER_NAME);
        assertThat(rejection.getStackTrace()).isEmpty();
    }

    @Test
    @DisplayName("A full cycle works: open, half-open with a bounded number of trials, then closed with a fresh window")
    void cycle_opensHalfOpensAndCloses() {
        CircuitBreaker breaker = openBreaker(HALF_OPEN_CALLS);

        clock.advance(OPEN_FOR.plus(ONE_MILLI));
        assertThat(breaker.tryAcquirePermission()).as("first trial").isTrue();
        assertThat(breaker.tryAcquirePermission()).as("second trial").isTrue();
        assertThat(breaker.tryAcquirePermission()).as("no permit beyond the trials in flight").isFalse();
        breaker.onSuccess(0, TimeUnit.NANOSECONDS);
        breaker.onSuccess(0, TimeUnit.NANOSECONDS);

        assertThat(breaker.getState()).isEqualTo(State.CLOSED);
        recordFailure(breaker);
        assertThat(breaker.getState()).as("the failures that opened it no longer count").isEqualTo(State.CLOSED);
    }
}
