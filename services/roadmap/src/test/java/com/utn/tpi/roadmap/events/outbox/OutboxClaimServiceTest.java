package com.utn.tpi.roadmap.events.outbox;

import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pruebas de las transacciones cortas de reclamo, marcado y redrive del outbox.
 */
@SpringBootTest
class OutboxClaimServiceTest {

    private static final String TOPIC = "roadmap.events";

    private static final OutboxProperties PROPERTIES = new OutboxProperties(
            3000L, 5, 50, Duration.ofSeconds(10),
            Duration.ofSeconds(3), Duration.ofMinutes(5), Duration.ofMinutes(10));

    private static final Duration LOCK = Duration.ofSeconds(30);

    @Autowired
    private OutboxEventRepository repository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private OutboxClaimService claimService;

    @BeforeEach
    void setUp() {
        repository.deleteAll();
        claimService = service(50);
    }

    @Test
    void twoConcurrentClaimersGetDisjointBatches() throws Exception {
        for (int i = 0; i < 4; i++) {
            repository.save(event(OutboxStatus.PENDING, 0));
        }
        OutboxClaimService concurrent = service(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<List<UUID>> first = pool.submit(() -> claimAfterSignal(concurrent, ready, start));
            Future<List<UUID>> second = pool.submit(() -> claimAfterSignal(concurrent, ready, start));
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            List<UUID> firstBatch = first.get(10, TimeUnit.SECONDS);
            List<UUID> secondBatch = second.get(10, TimeUnit.SECONDS);
            List<UUID> ids = new ArrayList<>(firstBatch);
            ids.addAll(secondBatch);

            // H2 aplica LIMIT antes de descartar filas bloqueadas: una instancia puede
            // quedarse sin lote en esta ronda, pero nunca se repiten filas entre instancias.
            assertThat(firstBatch).hasSizeLessThanOrEqualTo(2);
            assertThat(secondBatch).hasSizeLessThanOrEqualTo(2);
            assertThat(ids).doesNotHaveDuplicates();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void expiredProcessingLockIsReclaimed() {
        OutboxEventEntity event = event(OutboxStatus.PROCESSING, 1);
        event.markProcessing(Instant.now().minusSeconds(5), "crashed-instance");
        repository.save(event);

        List<OutboxEventEntity> claimed = claimService.claimBatch();

        assertThat(claimed).extracting(OutboxEventEntity::getId).containsExactly(event.getId());
        OutboxEventEntity reloaded = repository.findById(event.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(OutboxStatus.PROCESSING);
        assertThat(reloaded.getLockedUntil()).isAfter(Instant.now());
        assertThat(reloaded.getLockedBy()).isEqualTo("test-instance");
    }

    @Test
    void markPublishedMarksAClaimedEvent() {
        OutboxEventEntity event = repository.save(event(OutboxStatus.PENDING, 0));
        claimService.claimBatch();

        boolean published = claimService.markPublished(event.getId(), TOPIC);

        assertThat(published).isTrue();
        OutboxEventEntity reloaded = repository.findById(event.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        assertThat(reloaded.getDestinationTopic()).isEqualTo(TOPIC);
        assertThat(reloaded.getPublishedAt()).isNotNull();
        assertThat(reloaded.getLockedUntil()).isNull();
        assertThat(reloaded.getLockedBy()).isNull();
    }

    @Test
    void retryableFailureSchedulesNextAttemptAndClearsLock() {
        OutboxEventEntity event = repository.save(event(OutboxStatus.PENDING, 0));
        claimService.claimBatch();

        OutboxClaimService.DeliveryResult result = claimService.markFailed(event.getId(), "broker down");

        assertThat(result.updated()).isTrue();
        assertThat(result.terminal()).isFalse();
        OutboxEventEntity reloaded = repository.findById(event.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(reloaded.getAttempts()).isEqualTo(1);
        assertThat(reloaded.getLastError()).contains("broker down");
        assertThat(reloaded.getNextAttemptAt()).isAfter(Instant.now());
        assertThat(reloaded.getLockedUntil()).isNull();
        assertThat(reloaded.getLockedBy()).isNull();
    }

    @Test
    void terminalFailureMarksFailedAndClearsLock() {
        OutboxEventEntity event = repository.save(event(OutboxStatus.PENDING, 4));
        claimService.claimBatch();

        OutboxClaimService.DeliveryResult result = claimService.markFailed(event.getId(), "down");

        assertThat(result.updated()).isTrue();
        assertThat(result.terminal()).isTrue();
        OutboxEventEntity reloaded = repository.findById(event.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(OutboxStatus.FAILED);
        assertThat(reloaded.getAttempts()).isEqualTo(5);
        assertThat(reloaded.getNextAttemptAt()).isNull();
        assertThat(reloaded.getLockedUntil()).isNull();
        assertThat(reloaded.getLockedBy()).isNull();
    }

    @Test
    void anOldOwnerCannotFinalizeAnEventReclaimedByAnotherInstance() {
        OutboxEventEntity event = event(OutboxStatus.PROCESSING, 1);
        event.markProcessing(Instant.now().plusSeconds(30), "another-instance");
        repository.save(event);

        assertThat(claimService.markPublished(event.getId(), TOPIC)).isFalse();
        OutboxClaimService.DeliveryResult result = claimService.markFailed(event.getId(), "late");
        assertThat(result.updated()).isFalse();
        assertThat(repository.findById(event.getId()).orElseThrow().getLockedBy()).isEqualTo("another-instance");
    }

    @Test
    void markFailedSkipsAnEventThatIsNoLongerClaimed() {
        OutboxEventEntity event = repository.save(event(OutboxStatus.PUBLISHED, 0));

        OutboxClaimService.DeliveryResult result = claimService.markFailed(event.getId(), "late");

        assertThat(result.updated()).isFalse();
        assertThat(result.terminal()).isFalse();
    }

    @Test
    void redriveResetsFailedEventAndAllowsPublishing() {
        OutboxEventEntity failed = event(OutboxStatus.FAILED, 5);
        failed.markFailedAttempt("last error", 5);
        repository.save(failed);

        int redriven = claimService.redrive(failed.getEventId());

        assertThat(redriven).isEqualTo(1);
        OutboxEventEntity reset = repository.findById(failed.getId()).orElseThrow();
        assertThat(reset.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(reset.getAttempts()).isZero();
        assertThat(reset.getLastError()).isNull();
        assertThat(reset.getNextAttemptAt()).isNull();
        assertThat(reset.getLockedUntil()).isNull();
        assertThat(reset.getLockedBy()).isNull();

        claimService.claimBatch();
        assertThat(claimService.markPublished(failed.getId(), TOPIC)).isTrue();
        assertThat(repository.findById(failed.getId()).orElseThrow().getStatus())
                .isEqualTo(OutboxStatus.PUBLISHED);
    }

    @Test
    void redriveRejectsEventsThatAreNotFailed() {
        OutboxEventEntity pending = repository.save(event(OutboxStatus.PENDING, 1));

        assertThat(claimService.redrive(pending.getEventId())).isZero();
        assertThat(repository.findById(pending.getId()).orElseThrow().getStatus())
                .isEqualTo(OutboxStatus.PENDING);
    }

    @Test
    void redriveAllFailedResetsEveryFailedRow() {
        repository.save(event(OutboxStatus.FAILED, 5));
        repository.save(event(OutboxStatus.FAILED, 5));
        repository.save(event(OutboxStatus.PENDING, 1));

        int redriven = claimService.redriveAllFailed();

        assertThat(redriven).isEqualTo(2);
        assertThat(repository.countByStatus(OutboxStatus.PENDING)).isEqualTo(3);
        assertThat(repository.countByStatus(OutboxStatus.FAILED)).isZero();
    }

    private List<UUID> claimAfterSignal(OutboxClaimService service, CountDownLatch ready, CountDownLatch start)
            throws InterruptedException {
        ready.countDown();
        start.await();
        return OrganizationContext.withOrganization(TestOrganization.ID, () -> service.claimBatch().stream()
                .map(OutboxEventEntity::getId).toList());
    }

    private OutboxClaimService service(int claimBatchSize) {
        OutboxDeliveryProperties delivery = new OutboxDeliveryProperties(
                LOCK, "roadmap.events.DLT", claimBatchSize, "test-instance");
        return new OutboxClaimService(repository, PROPERTIES, delivery, transactionManager);
    }

    private OutboxEventEntity event(OutboxStatus status, int attempts) {
        return OutboxEventEntity.builder()
                .organizationId(TestOrganization.ID)
                .eventId(UUID.randomUUID())
                .eventType(OutboxService.NODE_COMPLETED)
                .aggregateType(OutboxService.AGGREGATE_NODE)
                .aggregateId(UUID.randomUUID())
                .courseCohortId(UUID.randomUUID())
                .messageKey(UUID.randomUUID().toString())
                .payload("{\"test\":\"payload\"}")
                .status(status)
                .attempts(attempts)
                .build();
    }
}
