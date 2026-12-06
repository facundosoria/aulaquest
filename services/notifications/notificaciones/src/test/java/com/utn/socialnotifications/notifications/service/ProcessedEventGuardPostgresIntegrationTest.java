package com.utn.socialnotifications.notifications.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.notifications.repository.ProcessedEventRepository;
import com.utn.socialnotifications.support.PostgresIntegrationTest;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Verifies that {@link ProcessedEventGuard} guarantees atomic, idempotent event claims
 * against a real PostgreSQL database with the {@code INSERT ... ON CONFLICT DO NOTHING} clause.
 */
@DisplayName("ProcessedEventGuard PostgreSQL Integration")
class ProcessedEventGuardPostgresIntegrationTest extends PostgresIntegrationTest {

    private static final String CONSUMER_GROUP = "notifications-consumer-group";

    @Autowired
    private ProcessedEventGuard guard;

    @Autowired
    private ProcessedEventRepository repository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @AfterEach
    void cleanUp() {
        repository.deleteAll();
    }

    @Test
    @DisplayName("A fresh eventId is successfully claimed and subsequent claims return false without error")
    void sequentialDuplicateClaimsAreIdempotent() {
        final TransactionTemplate tx = new TransactionTemplate(transactionManager);
        final UUID eventId = UUID.randomUUID();

        final Boolean firstClaim = tx.execute(status -> guard.claim(eventId, CONSUMER_GROUP));
        assertThat(firstClaim).isTrue();
        assertTrue(repository.existsById(eventId));

        final Boolean secondClaim = tx.execute(status -> guard.claim(eventId, CONSUMER_GROUP));
        assertThat(secondClaim).isFalse();

        final Boolean differentGroupClaim = tx.execute(status -> guard.claim(eventId, "other-group"));
        assertThat(differentGroupClaim).isFalse();
    }

    @Test
    @DisplayName("Concurrent duplicate deliveries result in exactly one successful claim with zero errors")
    void concurrentDuplicateDeliveriesAreAtomicallyDeduplicated() throws InterruptedException, ExecutionException {
        final int concurrency = 8;
        final UUID eventId = UUID.randomUUID();
        final ExecutorService executor = Executors.newFixedThreadPool(concurrency);
        final CountDownLatch readyLatch = new CountDownLatch(concurrency);
        final CountDownLatch startLatch = new CountDownLatch(1);

        final List<Future<Boolean>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < concurrency; i++) {
                futures.add(executor.submit(() -> {
                    final TransactionTemplate tx = new TransactionTemplate(transactionManager);
                    readyLatch.countDown();
                    if (!startLatch.await(5, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Timeout waiting for start latch");
                    }
                    return tx.execute(status -> guard.claim(eventId, CONSUMER_GROUP));
                }));
            }

            assertTrue(readyLatch.await(5, TimeUnit.SECONDS), "All threads must be ready");
            startLatch.countDown();

            final AtomicInteger successCount = new AtomicInteger(0);
            final AtomicInteger failureCount = new AtomicInteger(0);

            for (final Future<Boolean> future : futures) {
                final Boolean claimed = future.get();
                if (Boolean.TRUE.equals(claimed)) {
                    successCount.incrementAndGet();
                } else {
                    failureCount.incrementAndGet();
                }
            }

            assertThat(successCount.get()).isEqualTo(1);
            assertThat(failureCount.get()).isEqualTo(concurrency - 1);
            assertTrue(repository.existsById(eventId));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("Distinct eventIds can be claimed concurrently without interfering with each other")
    void distinctEventsCanBeClaimedConcurrently() throws InterruptedException, ExecutionException {
        final int totalEvents = 8;
        final ExecutorService executor = Executors.newFixedThreadPool(totalEvents);
        final CountDownLatch readyLatch = new CountDownLatch(totalEvents);
        final CountDownLatch startLatch = new CountDownLatch(1);

        final List<UUID> eventIds = new ArrayList<>();
        for (int i = 0; i < totalEvents; i++) {
            eventIds.add(UUID.randomUUID());
        }

        final List<Future<Boolean>> futures = new ArrayList<>();
        try {
            for (final UUID id : eventIds) {
                futures.add(executor.submit(() -> {
                    final TransactionTemplate tx = new TransactionTemplate(transactionManager);
                    readyLatch.countDown();
                    if (!startLatch.await(5, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Timeout waiting for start latch");
                    }
                    return tx.execute(status -> guard.claim(id, CONSUMER_GROUP));
                }));
            }

            assertTrue(readyLatch.await(5, TimeUnit.SECONDS), "All threads must be ready");
            startLatch.countDown();

            for (final Future<Boolean> future : futures) {
                assertThat(future.get()).isTrue();
            }

            for (final UUID id : eventIds) {
                assertTrue(repository.existsById(id));
            }
        } finally {
            executor.shutdownNow();
        }
    }
}
