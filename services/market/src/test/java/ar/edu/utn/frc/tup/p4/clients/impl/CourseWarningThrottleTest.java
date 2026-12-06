package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.clients.impl.CourseWarningThrottle.Kind;
import ar.edu.utn.frc.tup.p4.configs.CourseClientProperties;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Behaviour of {@link CourseWarningThrottle} (US-8067 T02): the first occurrence of a deterministic WARN is written as
 * a WARN, the following ones inside the interval at DEBUG, and the next WARN reports how many were suppressed. Time
 * comes from a manual ticker, so no test here sleeps; the logger is captured at DEBUG.
 */
class CourseWarningThrottleTest {

    private static final String GATEWAY_FORMAT =
            "Gateway rejected the Cursos membership call: status={}, type={}, courseId={}";
    private static final String SCOPE_FORMAT = "Cursos refused the membership call: status={}, courseId={}; check that "
            + "market-service holds the scope course.enrollment.read";
    private static final String GATEWAY_LINE =
            "Gateway rejected the Cursos membership call: status=403, type=pending-account, courseId=C1";
    private static final String SCOPE_LINE = "Cursos refused the membership call: status=403, courseId=C1; check that "
            + "market-service holds the scope course.enrollment.read";
    private static final String SUPPRESSED = ", suppressed=";
    private static final int THREADS = 8;
    private static final int CALLS_PER_THREAD = 50;
    private static final int ROUNDS = 60;
    private static final long RACE_TIMEOUT_SECONDS = 30;

    private final AtomicLong ticker = new AtomicLong();
    private final Logger logger = (Logger) LoggerFactory.getLogger(CourseWarningThrottleTest.class);
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
    private Level originalLevel;

    @BeforeEach
    void captureAtDebug() {
        originalLevel = logger.getLevel();
        logger.setLevel(Level.DEBUG);
        logger.setAdditive(false);
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void releaseLogger() {
        logger.detachAppender(logs);
        logs.stop();
        logger.setAdditive(true);
        logger.setLevel(originalLevel);
    }

    private CourseWarningThrottle throttle(int intervalMinutes) {
        CourseClientProperties properties = new CourseClientProperties();
        properties.setWarnIntervalMinutes(intervalMinutes);
        return new CourseWarningThrottle(properties, ticker::get, logger);
    }

    private static void gateway(CourseWarningThrottle throttle) {
        throttle.warn(Kind.GATEWAY_REJECTION, GATEWAY_FORMAT, 403, "pending-account", "C1");
    }

    private static void scope(CourseWarningThrottle throttle) {
        throttle.warn(Kind.SCOPE_REFUSAL, SCOPE_FORMAT, 403, "C1");
    }

    private void at(Duration offset) {
        ticker.set(offset.toNanos());
    }

    @ParameterizedTest(name = "interval {0} min")
    @ValueSource(ints = {1, 5})
    @DisplayName("Given a throttle, when a kind occurs over the timeline of an interval, then it is WARN, DEBUG, "
            + "DEBUG, WARN with suppressed=2 exactly one interval later, DEBUG and WARN with suppressed=1")
    void warn_overTheIntervalTimeline_writesOneWarnPerInterval(int minutes) {
        Duration interval = Duration.ofMinutes(minutes);
        CourseWarningThrottle throttle = throttle(minutes);

        for (Duration offset : List.of(Duration.ZERO, interval.dividedBy(5), interval.minusSeconds(1), interval,
                interval.plus(interval.dividedBy(5)), interval.multipliedBy(2))) {
            at(offset);
            gateway(throttle);
        }

        assertThat(logs.list).extracting(ILoggingEvent::getLevel)
                .containsExactly(Level.WARN, Level.DEBUG, Level.DEBUG, Level.WARN, Level.DEBUG, Level.WARN);
        assertThat(logs.list).extracting(ILoggingEvent::getFormattedMessage).containsExactly(
                GATEWAY_LINE, GATEWAY_LINE, GATEWAY_LINE, GATEWAY_LINE + SUPPRESSED + 2, GATEWAY_LINE,
                GATEWAY_LINE + SUPPRESSED + 1);
    }

    @Test
    @DisplayName("Given nothing was suppressed, when the next interval starts, then the WARN has no suppressed field")
    void warn_nothingSuppressed_omitsTheSuffix() {
        CourseWarningThrottle throttle = throttle(CourseClientProperties.DEFAULT_WARN_INTERVAL_MINUTES);
        Duration interval = Duration.ofMinutes(CourseClientProperties.DEFAULT_WARN_INTERVAL_MINUTES);

        for (int window = 0; window < 3; window++) {
            at(interval.multipliedBy(window));
            gateway(throttle);
        }

        assertThat(logs.list).extracting(ILoggingEvent::getLevel).containsOnly(Level.WARN).hasSize(3);
        assertThat(logs.list).extracting(ILoggingEvent::getFormattedMessage).containsOnly(GATEWAY_LINE);
    }

    @Test
    @DisplayName("Given two kinds, when each occurs more than once, then each has its own window and count, shared by "
            + "every status, type and course of that kind")
    void warn_kinds_doNotAffectEachOtherAndShareOneWindowEach() {
        CourseWarningThrottle throttle = throttle(CourseClientProperties.DEFAULT_WARN_INTERVAL_MINUTES);
        Duration interval = Duration.ofMinutes(CourseClientProperties.DEFAULT_WARN_INTERVAL_MINUTES);

        gateway(throttle);
        scope(throttle);
        at(Duration.ofMinutes(1));
        throttle.warn(Kind.GATEWAY_REJECTION, GATEWAY_FORMAT, 404, "invalid-audience", "C2");
        gateway(throttle);
        throttle.warn(Kind.SCOPE_REFUSAL, SCOPE_FORMAT, 403, "C3");
        at(interval);
        gateway(throttle);
        scope(throttle);

        assertThat(logs.list).extracting(ILoggingEvent::getLevel).containsExactly(Level.WARN, Level.WARN,
                Level.DEBUG, Level.DEBUG, Level.DEBUG, Level.WARN, Level.WARN);
        assertThat(logs.list).extracting(ILoggingEvent::getFormattedMessage).containsExactly(
                GATEWAY_LINE, SCOPE_LINE,
                "Gateway rejected the Cursos membership call: status=404, type=invalid-audience, courseId=C2",
                GATEWAY_LINE,
                "Cursos refused the membership call: status=403, courseId=C3; check that market-service holds the "
                        + "scope course.enrollment.read",
                GATEWAY_LINE + SUPPRESSED + 2, SCOPE_LINE + SUPPRESSED + 1);
    }

    @Test
    @DisplayName("Given threads that race on one kind with a frozen ticker, when each round ends, then exactly one "
            + "WARN opened the window, it carries the whole count of the previous window and the others are DEBUG")
    void warn_concurrentOccurrences_areCountedOnceAndNeverLeakIntoTheNextWarn() throws Exception {
        CourseWarningThrottle throttle = throttle(CourseClientProperties.DEFAULT_WARN_INTERVAL_MINUTES);
        Duration interval = Duration.ofMinutes(CourseClientProperties.DEFAULT_WARN_INTERVAL_MINUTES);
        int occurrences = THREADS * CALLS_PER_THREAD;
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        try {
            for (int round = 0; round < ROUNDS; round++) {
                at(interval.multipliedBy(round));
                logs.list.clear();

                raceOnTheGatewayKind(pool, throttle);

                List<ILoggingEvent> warns = logs.list.stream().filter(event -> event.getLevel() == Level.WARN).toList();
                assertThat(warns).as("round %d", round).singleElement().extracting(ILoggingEvent::getFormattedMessage)
                        .isEqualTo(round == 0 ? GATEWAY_LINE : GATEWAY_LINE + SUPPRESSED + (occurrences - 1));
                assertThat(logs.list).as("round %d", round).filteredOn(event -> event.getLevel() == Level.DEBUG)
                        .hasSize(occurrences - 1).extracting(ILoggingEvent::getFormattedMessage)
                        .containsOnly(GATEWAY_LINE);
            }
        } finally {
            pool.shutdownNow();
        }

        at(interval.multipliedBy(ROUNDS));
        logs.list.clear();
        gateway(throttle);

        assertThat(logs.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage()).isEqualTo(GATEWAY_LINE + SUPPRESSED + (occurrences - 1));
        });
    }

    /**
     * Releases all threads at once with a latch and waits for them; each thread keeps calling, so the losers are
     * busy exactly while the winner of the window finishes its swap.
     */
    private static void raceOnTheGatewayKind(ExecutorService pool, CourseWarningThrottle throttle) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Void>> finished = new ArrayList<>();
        for (int thread = 0; thread < THREADS; thread++) {
            finished.add(pool.submit(() -> {
                start.await();
                for (int call = 0; call < CALLS_PER_THREAD; call++) {
                    gateway(throttle);
                }
                return null;
            }));
        }
        start.countDown();
        for (Future<Void> done : finished) {
            done.get(RACE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }
    }
}
