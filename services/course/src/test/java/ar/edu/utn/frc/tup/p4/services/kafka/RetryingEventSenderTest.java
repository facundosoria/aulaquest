package ar.edu.utn.frc.tup.p4.services.kafka;

import ar.edu.utn.frc.tup.p4.configs.KafkaIntegrationProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Covers the retry policy shared by every integration event dispatcher. */
class RetryingEventSenderTest {

    private RetryingEventSender sender;

    @BeforeEach
    void setUp() {
        KafkaIntegrationProperties properties = new KafkaIntegrationProperties();
        properties.setRetryAttempts(3);
        properties.setRetryBackoffMs(0);
        sender = new RetryingEventSender(properties);
    }

    @Test
    void stopsAtTheFirstAttemptTheBrokerAccepts() {
        AtomicInteger calls = new AtomicInteger();

        boolean accepted = sender.send(() -> {
            calls.incrementAndGet();
            return CompletableFuture.completedFuture(null);
        }, "event");

        assertTrue(accepted);
        assertEquals(1, calls.get());
    }

    @Test
    void retriesAFailedFutureUntilTheBrokerAccepts() {
        AtomicInteger calls = new AtomicInteger();

        boolean accepted = sender.send(() -> calls.incrementAndGet() < 3
                ? CompletableFuture.failedFuture(new IllegalStateException("caido"))
                : CompletableFuture.completedFuture(null), "event");

        assertTrue(accepted);
        assertEquals(3, calls.get());
    }

    @Test
    void retriesWhenTheSendThrowsInsteadOfFailingTheFuture() {
        AtomicInteger calls = new AtomicInteger();

        boolean accepted = sender.send(() -> {
            if (calls.incrementAndGet() == 1) {
                throw new IllegalStateException("buffer lleno");
            }
            return CompletableFuture.completedFuture(null);
        }, "event");

        assertTrue(accepted);
        assertEquals(2, calls.get());
    }

    @Test
    void givesUpAfterTheConfiguredAttempts() {
        AtomicInteger calls = new AtomicInteger();

        boolean accepted = sender.send(() -> {
            calls.incrementAndGet();
            return CompletableFuture.failedFuture(new IllegalStateException("caido"));
        }, "event");

        assertFalse(accepted);
        assertEquals(3, calls.get());
    }

    @Test
    void stopsRetryingWhenTheThreadIsInterrupted() {
        AtomicInteger calls = new AtomicInteger();
        Thread.currentThread().interrupt();

        boolean accepted = sender.send(() -> {
            calls.incrementAndGet();
            return new CompletableFuture<>();
        }, "event");

        assertFalse(accepted);
        assertEquals(1, calls.get());
        assertTrue(Thread.interrupted(), "the interrupt must stay visible to the caller");
    }

    @Test
    void stopsRetryingWhenInterruptedDuringBackoff() {
        KafkaIntegrationProperties properties = new KafkaIntegrationProperties();
        properties.setRetryAttempts(3);
        properties.setRetryBackoffMs(5000);
        RetryingEventSender backoffSender = new RetryingEventSender(properties);

        Thread testThread = Thread.currentThread();
        new Thread(() -> {
            try {
                Thread.sleep(50);
                testThread.interrupt();
            } catch (InterruptedException ignored) {
            }
        }).start();

        boolean accepted = backoffSender.send(() ->
                CompletableFuture.failedFuture(new RuntimeException("fail")), "event");

        assertFalse(accepted);
        assertTrue(Thread.interrupted());
    }
}
