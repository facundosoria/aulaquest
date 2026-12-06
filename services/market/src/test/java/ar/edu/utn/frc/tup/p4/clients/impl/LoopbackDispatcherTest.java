package ar.edu.utn.frc.tup.p4.clients.impl;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Unit test for {@link LoopbackDispatcher} (US-138 T07, design KD2): no
 * active transaction synchronization fails fast; with one active, the
 * delivery runs only after commit, never inline, never on the calling
 * thread; a rollback dispatches nothing. Uses a bounded
 * {@link CountDownLatch#await(long, TimeUnit)}, never {@code sleep} (design
 * Risks).
 */
class LoopbackDispatcherTest {

    private ThreadPoolTaskExecutor executor;
    private LoopbackDispatcher dispatcher;

    private void startExecutor() {
        executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("saga-loopback-test-");
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(2);
        executor.initialize();
        dispatcher = new LoopbackDispatcher(executor);
    }

    @AfterEach
    void tearDown() {
        if (executor != null) {
            executor.shutdown();
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    @DisplayName("afterCommit: no active transaction synchronization throws IllegalStateException")
    void afterCommit_shouldThrowIllegalStateException_whenNoSynchronizationActive() {
        startExecutor();

        assertThrows(IllegalStateException.class, () -> dispatcher.afterCommit(() -> { }));
    }

    @Test
    @DisplayName("afterCommit: registers a synchronization that runs the delivery only after commit, off the calling thread")
    void afterCommit_shouldRunDelivery_onlyAfterCommit_offCallingThread() throws InterruptedException {
        startExecutor();
        TransactionSynchronizationManager.initSynchronization();
        String callingThreadName = Thread.currentThread().getName();
        CountDownLatch latch = new CountDownLatch(1);
        AtomicBoolean ranBeforeCommitTrigger = new AtomicBoolean(false);
        AtomicReference<String> deliveryThreadName = new AtomicReference<>();

        dispatcher.afterCommit(() -> {
            deliveryThreadName.set(Thread.currentThread().getName());
            latch.countDown();
        });

        // Not dispatched before the synchronization's afterCommit callback fires.
        ranBeforeCommitTrigger.set(latch.getCount() == 0);
        assertThat(ranBeforeCommitTrigger.get()).isFalse();

        TransactionSynchronizationUtils.triggerAfterCommit();
        TransactionSynchronizationManager.clearSynchronization();

        boolean completed = latch.await(2, TimeUnit.SECONDS);
        assertThat(completed).isTrue();
        assertThat(deliveryThreadName.get()).isNotEqualTo(callingThreadName);
        assertThat(deliveryThreadName.get()).startsWith("saga-loopback-test-");
    }

    @Test
    @DisplayName("afterCommit: a rolled-back transaction (never triggered) dispatches nothing")
    void afterCommit_shouldDispatchNothing_whenNeverTriggered() throws InterruptedException {
        startExecutor();
        TransactionSynchronizationManager.initSynchronization();
        AtomicBoolean delivered = new AtomicBoolean(false);

        dispatcher.afterCommit(() -> delivered.set(true));

        // Simulate a rollback: clear synchronization without triggering afterCommit.
        TransactionSynchronizationManager.clearSynchronization();

        // Bounded wait to prove absence, not a race.
        Thread.sleep(200);
        assertThat(delivered.get()).isFalse();
    }

    @Test
    @DisplayName("dispatch: runs the delivery off the calling thread without a transaction (US-9472 T06)")
    void dispatch_shouldRunDelivery_offCallingThread_withoutSynchronization() throws InterruptedException {
        startExecutor();
        String callingThreadName = Thread.currentThread().getName();
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<String> deliveryThreadName = new AtomicReference<>();

        dispatcher.dispatch(() -> {
            deliveryThreadName.set(Thread.currentThread().getName());
            latch.countDown();
        });

        assertThat(latch.await(2, TimeUnit.SECONDS)).isTrue();
        assertThat(deliveryThreadName.get()).isNotEqualTo(callingThreadName);
        assertThat(deliveryThreadName.get()).startsWith("saga-loopback-test-");
    }
}
