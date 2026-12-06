package com.utn.tpi.roadmap.events.outbox;

import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pruebas de la selección durable de eventos reclamables en {@link OutboxEventRepository}.
 */
@SpringBootTest
class OutboxEventRepositoryTest {

    @Autowired
    private OutboxEventRepository repository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private TransactionTemplate transactionTemplate;

    @BeforeEach
    void setUp() {
        transactionTemplate = new TransactionTemplate(transactionManager);
        repository.deleteAll();
    }

    @Test
    void lockClaimableBatchSelectsOnlyDuePendingRowsInCreationOrder() throws InterruptedException {
        OutboxEventEntity firstDue = repository.save(event(OutboxStatus.PENDING, null));
        Thread.sleep(10);
        OutboxEventEntity future = repository.save(event(OutboxStatus.PENDING, Instant.now().plus(Duration.ofMinutes(10))));
        Thread.sleep(10);
        OutboxEventEntity secondDue = repository.save(event(OutboxStatus.PENDING, Instant.now().minusSeconds(5)));
        OutboxEventEntity failed = repository.save(event(OutboxStatus.FAILED, Instant.now().minusSeconds(5)));
        OutboxEventEntity deleted = event(OutboxStatus.PENDING, Instant.now().minusSeconds(5));
        deleted.softDelete();
        repository.save(deleted);

        List<UUID> selected = transactionTemplate.execute(status -> repository.lockClaimableBatch(10).stream()
                .map(OutboxEventEntity::getId)
                .toList());

        assertThat(selected).containsExactly(firstDue.getId(), secondDue.getId());
        assertThat(selected).doesNotContain(future.getId(), failed.getId(), deleted.getId());
    }

    @Test
    void lockClaimableBatchRecoversExpiredProcessingButNotLiveLocks() {
        OutboxEventEntity expired = processingEvent(Instant.now().minusSeconds(5));
        OutboxEventEntity live = processingEvent(Instant.now().plusSeconds(60));
        repository.saveAll(List.of(expired, live));

        List<UUID> selected = transactionTemplate.execute(status -> repository.lockClaimableBatch(10).stream()
                .map(OutboxEventEntity::getId)
                .toList());

        assertThat(selected).containsExactly(expired.getId());
        assertThat(selected).doesNotContain(live.getId());
    }

    @Test
    void processingWithoutLockIsRecoverable() {
        OutboxEventEntity orphan = event(OutboxStatus.PROCESSING, null);
        repository.save(orphan);

        List<UUID> selected = transactionTemplate.execute(status -> repository.lockClaimableBatch(10).stream()
                .map(OutboxEventEntity::getId)
                .toList());

        assertThat(selected).containsExactly(orphan.getId());
    }

    @Test
    void countByStatusWithExpiredLockCountsOnlyVencidos() {
        repository.save(processingEvent(Instant.now().minusSeconds(5)));
        repository.save(processingEvent(Instant.now().plusSeconds(60)));
        repository.save(event(OutboxStatus.PENDING, null));

        Long expired = transactionTemplate.execute(status ->
                repository.countByStatusWithExpiredLock(OutboxStatus.PROCESSING, Instant.now()));

        assertThat(expired).isEqualTo(1L);
    }

    @Test
    void oldestPendingCreatedAtIgnoresOtherStates() {
        repository.save(event(OutboxStatus.PENDING, null));
        repository.save(event(OutboxStatus.FAILED, null));

        Optional<Instant> oldestPending = transactionTemplate.execute(status ->
                repository.findOldestCreatedAtByStatus(OutboxStatus.PENDING));
        Optional<Instant> oldestPublished = transactionTemplate.execute(status ->
                repository.findOldestCreatedAtByStatus(OutboxStatus.PUBLISHED));

        assertThat(oldestPending).isPresent();
        assertThat(oldestPublished).isEmpty();
    }

    private OutboxEventEntity processingEvent(Instant lockedUntil) {
        OutboxEventEntity entity = event(OutboxStatus.PROCESSING, null);
        entity.markProcessing(lockedUntil, "instance-a");
        return entity;
    }

    private OutboxEventEntity event(OutboxStatus status, Instant nextAttemptAt) {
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
                .attempts(0)
                .nextAttemptAt(nextAttemptAt)
                .build();
    }
}
