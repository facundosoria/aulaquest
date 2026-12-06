package ar.edu.utn.frc.tup.p4.reporting.services.lives.impl;

import ar.edu.utn.frc.tup.p4.configs.GatewayAuthenticationFilter;
import ar.edu.utn.frc.tup.p4.reporting.configs.LivesSeedExecutorConfig;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests of the queue of the background seeds over the Spring executor: one
 * run per course at a time, a rejected run frees its course and says whether
 * the queue was full or the executor stopped, and the run carries the MDC of
 * the request that asked for it.
 */
@Tag("unit")
@DisplayName("LivesSeedQueue")
class LivesSeedQueueTest {

    private ThreadPoolTaskExecutor executor;
    private ListAppender<ILoggingEvent> logs;
    private Logger queueLogger;
    private Level previousLevel;

    @BeforeEach
    void setUp() {
        queueLogger = (Logger) LoggerFactory.getLogger(LivesSeedQueue.class);
        previousLevel = queueLogger.getLevel();
        queueLogger.setLevel(Level.ALL);
        logs = new ListAppender<>();
        logs.start();
        queueLogger.addAppender(logs);
    }

    @AfterEach
    void tearDown() {
        queueLogger.detachAppender(logs);
        queueLogger.setLevel(previousLevel);
        MDC.clear();
        if (executor != null) {
            executor.shutdown();
        }
    }

    private LivesSeedQueue newQueue(int threads, int capacity) {
        executor = LivesSeedExecutorConfig.newExecutor(threads, capacity);
        return new LivesSeedQueue(executor);
    }

    private static Runnable blockUntil(CountDownLatch started, CountDownLatch release) {
        return () -> {
            started.countDown();
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        };
    }

    private boolean logged(Level level, String text) {
        return logs.list.stream()
                .anyMatch(event -> event.getLevel() == level && event.getFormattedMessage().contains(text));
    }

    @Test
    @DisplayName("A course with a run queued or running gets no second one")
    void submit_courseAlreadyInFlight_isNotQueuedAgain() throws InterruptedException {
        // GIVEN
        LivesSeedQueue seeds = newQueue(1, 5);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger seconds = new AtomicInteger();
        assertTrue(seeds.submit("C-1", blockUntil(started, release)));
        assertTrue(started.await(5, TimeUnit.SECONDS));

        // WHEN
        boolean again = seeds.submit("C-1", seconds::incrementAndGet);
        release.countDown();

        // THEN
        assertFalse(again);
        await().atMost(5, TimeUnit.SECONDS).until(() -> !seeds.isInFlight("C-1"));
        assertEquals(0, seconds.get());
    }

    @Test
    @DisplayName("Another course is queued while the first one runs, on a lives-seed thread")
    void submit_otherCourse_isQueued() throws InterruptedException {
        // GIVEN
        LivesSeedQueue seeds = newQueue(1, 5);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch otherRan = new CountDownLatch(1);
        AtomicReference<String> thread = new AtomicReference<>();
        seeds.submit("C-1", blockUntil(started, release));
        assertTrue(started.await(5, TimeUnit.SECONDS));

        // WHEN
        boolean queued = seeds.submit("C-2", () -> {
            thread.set(Thread.currentThread().getName());
            otherRan.countDown();
        });
        release.countDown();

        // THEN
        assertTrue(queued);
        assertTrue(otherRan.await(5, TimeUnit.SECONDS));
        assertTrue(thread.get().startsWith(LivesSeedExecutorConfig.THREAD_PREFIX));
    }

    @Test
    @DisplayName("With the queue full the run is dropped, its course freed and the log says the queue is full")
    void submit_queueFull_dropsTheRunAndFreesTheCourse() throws InterruptedException {
        // GIVEN: one thread busy and the only queue slot taken
        LivesSeedQueue seeds = newQueue(1, 1);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        seeds.submit("C-1", blockUntil(started, release));
        assertTrue(started.await(5, TimeUnit.SECONDS));
        assertTrue(seeds.submit("C-2", () -> { }));

        // WHEN
        boolean dropped = seeds.submit("C-3", () -> { });

        // THEN
        assertFalse(dropped);
        assertFalse(seeds.isInFlight("C-3"));
        assertTrue(logged(Level.WARN, "queue is full"));
        release.countDown();
    }

    @Test
    @DisplayName("With the executor stopped the run is dropped and the log says so, not that the queue is full")
    void submit_executorStopped_dropsTheRunWithoutBlamingTheQueue() {
        // GIVEN
        LivesSeedQueue seeds = newQueue(1, 5);
        executor.shutdown();

        // WHEN
        boolean dropped = seeds.submit("C-1", () -> { });

        // THEN
        assertFalse(dropped);
        assertFalse(seeds.isInFlight("C-1"));
        assertTrue(logged(Level.INFO, "executor is stopped"));
        assertFalse(logged(Level.WARN, "queue is full"));
    }

    @Test
    @DisplayName("A run that throws frees its course and the thread keeps working")
    void submit_runThrows_freesTheCourse() throws InterruptedException {
        // GIVEN
        LivesSeedQueue seeds = newQueue(1, 5);
        CountDownLatch next = new CountDownLatch(1);

        // WHEN
        seeds.submit("C-1", () -> {
            throw new IllegalStateException("boom");
        });
        await().atMost(5, TimeUnit.SECONDS).until(() -> !seeds.isInFlight("C-1"));
        boolean again = seeds.submit("C-1", next::countDown);

        // THEN
        assertTrue(again);
        assertTrue(next.await(5, TimeUnit.SECONDS));
    }

    @Test
    @DisplayName("The run sees the X-Request-Id and traceparent of the request that asked for it, and leaves no MDC")
    void submit_callerMdc_isCopiedIntoTheRun() throws InterruptedException {
        // GIVEN
        LivesSeedQueue seeds = newQueue(1, 5);
        MDC.put(GatewayAuthenticationFilter.MDC_REQUEST_ID, "req-123");
        MDC.put(GatewayAuthenticationFilter.MDC_TRACEPARENT, "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01");
        AtomicReference<String> requestId = new AtomicReference<>();
        AtomicReference<String> traceparent = new AtomicReference<>();
        AtomicReference<String> leftover = new AtomicReference<>("unset");
        CountDownLatch ran = new CountDownLatch(1);
        CountDownLatch checked = new CountDownLatch(1);

        // WHEN
        seeds.submit("C-1", () -> {
            requestId.set(MDC.get(GatewayAuthenticationFilter.MDC_REQUEST_ID));
            traceparent.set(MDC.get(GatewayAuthenticationFilter.MDC_TRACEPARENT));
            ran.countDown();
        });
        assertTrue(ran.await(5, TimeUnit.SECONDS));
        await().atMost(5, TimeUnit.SECONDS).until(() -> !seeds.isInFlight("C-1"));
        MDC.clear();
        seeds.submit("C-2", () -> {
            leftover.set(MDC.get(GatewayAuthenticationFilter.MDC_REQUEST_ID));
            checked.countDown();
        });

        // THEN
        assertEquals("req-123", requestId.get());
        assertEquals("00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01", traceparent.get());
        assertTrue(checked.await(5, TimeUnit.SECONDS));
        assertNull(leftover.get(), "a run without caller MDC sees none from the previous run");
    }
}
