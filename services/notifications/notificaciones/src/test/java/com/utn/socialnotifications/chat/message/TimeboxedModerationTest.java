package com.utn.socialnotifications.chat.message;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.chat.message.thread.ThreadContext;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class TimeboxedModerationTest {

    private static final Duration BUDGET = Duration.ofMillis(200);

    private final ThreadContext context = ThreadContext.empty();

    private TimeboxedModeration timeboxed;

    @AfterEach
    void tearDown() {
        timeboxed.close();
    }

    @Test
    void anEvaluatorThatAnswersInTimeDecidesTheVerdict() {
        timeboxed = new TimeboxedModeration((id, text, around) -> ModerationVerdict.BLOCKED, BUDGET);

        assertEquals(ModerationVerdict.BLOCKED, timeboxed.moderate(UUID.randomUUID(), "bad", context));
    }

    @Test
    void aPassIsAPass() {
        timeboxed = new TimeboxedModeration((id, text, around) -> ModerationVerdict.PASS, BUDGET);

        assertEquals(ModerationVerdict.PASS, timeboxed.moderate(UUID.randomUUID(), "fine", context));
    }

    @Test
    void theEvaluatorReceivesTheConversationAroundTheMessage() {
        AtomicReference<ThreadContext> received = new AtomicReference<>();
        timeboxed = new TimeboxedModeration((id, text, around) -> {
            received.set(around);
            return ModerationVerdict.PASS;
        }, BUDGET);

        timeboxed.moderate(UUID.randomUUID(), "fine", context);

        assertSame(context, received.get());
    }

    @Test
    void anEvaluatorThatIsTooSlowIsCutAndTheMessageIsDeferredNotLost() throws Exception {
        CountDownLatch interrupted = new CountDownLatch(1);
        timeboxed = new TimeboxedModeration((id, text, around) -> {
            try {
                Thread.sleep(Duration.ofSeconds(10));
            } catch (InterruptedException ex) {
                interrupted.countDown();
                Thread.currentThread().interrupt();
            }
            return ModerationVerdict.PASS;
        }, BUDGET);

        long started = System.nanoTime();
        ModerationVerdict verdict = timeboxed.moderate(UUID.randomUUID(), "hello", context);
        Duration waited = Duration.ofNanos(System.nanoTime() - started);

        assertEquals(ModerationVerdict.DEFERRED, verdict);
        assertTrue(waited.compareTo(BUDGET.multipliedBy(5)) < 0, "the caller waited " + waited);
        assertTrue(interrupted.await(2, TimeUnit.SECONDS), "the slow evaluation was not cancelled");
    }

    @Test
    void aFailureOfTheEvaluatorDefersTheMessage() {
        timeboxed = new TimeboxedModeration((id, text, around) -> {
            throw new IllegalStateException("HTTP 503");
        }, BUDGET);

        assertEquals(ModerationVerdict.DEFERRED, timeboxed.moderate(UUID.randomUUID(), "hello", context));
    }

    @Test
    void aCallerThatIsInterruptedGetsADeferredVerdictAndKeepsItsInterruptFlag() {
        timeboxed = new TimeboxedModeration((id, text, around) -> {
            try {
                Thread.sleep(Duration.ofSeconds(10));
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            return ModerationVerdict.PASS;
        }, Duration.ofSeconds(5));
        AtomicBoolean flagKept = new AtomicBoolean();
        ModerationVerdict[] verdict = new ModerationVerdict[1];
        Thread caller = new Thread(() -> {
            verdict[0] = timeboxed.moderate(UUID.randomUUID(), "hello", context);
            flagKept.set(Thread.currentThread().isInterrupted());
        });

        caller.start();
        caller.interrupt();
        try {
            caller.join(2000);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }

        assertEquals(ModerationVerdict.DEFERRED, verdict[0]);
        assertTrue(flagKept.get());
    }

    @Test
    void persistPendingIncidentDelegatesToEvaluator() {
        AtomicReference<UUID> withIdCalled = new AtomicReference<>();
        ModerationPort underlying = new ModerationPort() {
            @Override
            public ModerationVerdict moderate(UUID id, String text, ThreadContext ctx) {
                return ModerationVerdict.PASS;
            }

            @Override
            public void persistPendingIncident(UUID messageId) {
                withIdCalled.set(messageId);
            }
        };

        timeboxed = new TimeboxedModeration(underlying, BUDGET);
        UUID messageId = UUID.randomUUID();

        timeboxed.persistPendingIncident(messageId);
        assertEquals(messageId, withIdCalled.get());
    }
}
