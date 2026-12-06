package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.data.domain.Limit;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Repository slice test of the relay query and of the retry columns of
 * {@link OutboxEventEntity} (US-5219 T06), against the H2 database of the
 * tests.
 */
@DataJpaTest
class OutboxEventRepositoryTest {

    private static final Instant T0 = Instant.parse("2026-10-01T12:00:00Z");

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private TestEntityManager entityManager;

    private OutboxEventEntity row(UUID id, Instant createdAt) {
        return OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(id)
                .aggregateType(OutboxEventEntity.AGGREGATE_ORDER)
                .aggregateId(1L)
                .topic("accounting.events")
                .eventType("HOLD_CREATE_REQUESTED")
                .payload("{\"eventId\":\"" + id + "\"}")
                .createdAt(createdAt)
                .build();
    }

    private UUID uuid(int n) {
        return new UUID(0L, n);
    }

    @Test
    @DisplayName("relay query: returns neither processed nor failed rows")
    void findDeliverable_shouldExcludeProcessedAndFailedRows() {
        OutboxEventEntity pending = row(uuid(1), T0);
        OutboxEventEntity processed = row(uuid(2), T0.plusSeconds(1));
        processed.setProcessed(true);
        OutboxEventEntity failed = row(uuid(3), T0.plusSeconds(2));
        failed.setFailed(true);
        failed.setAttempts(10);
        OutboxEventEntity waiting = row(uuid(4), T0.plusSeconds(3));
        waiting.setAttempts(2);
        waiting.setNextAttemptAt(T0.plusSeconds(60));
        outboxEventRepository.saveAll(List.of(pending, processed, failed, waiting));
        entityManager.flush();
        entityManager.clear();

        List<OutboxEventEntity> batch = outboxEventRepository
                .findByProcessedFalseAndFailedFalseOrderByCreatedAtAscIdAsc(Limit.of(10));

        assertThat(batch).extracting(OutboxEventEntity::getId).containsExactly(uuid(1), uuid(4));
    }

    @Test
    @DisplayName("relay page query: continues after the (createdAt, id) cursor, skipping processed rows")
    void findPendingAfter_shouldContinueAfterTheCursor() {
        Instant same = T0.plusSeconds(5);
        OutboxEventEntity processed = row(uuid(6), same);
        processed.setProcessed(true);
        outboxEventRepository.saveAll(List.of(
                row(uuid(8), T0),
                row(uuid(5), same),
                processed,
                row(uuid(7), same),
                row(uuid(9), T0.plusSeconds(10))));
        entityManager.flush();
        entityManager.clear();

        List<OutboxEventEntity> page = outboxEventRepository.findPendingAfter(same, uuid(5), Limit.of(10));

        assertThat(page).extracting(OutboxEventEntity::getId).containsExactly(uuid(7), uuid(9));
    }

    @Test
    @DisplayName("relay query: orders by createdAt then id, and respects the limit")
    void findDeliverable_shouldOrderByCreatedAtThenId_andRespectLimit() {
        Instant same = T0.plusSeconds(5);
        outboxEventRepository.saveAll(List.of(
                row(uuid(9), T0.plusSeconds(10)),
                row(uuid(7), same),
                row(uuid(5), same),
                row(uuid(8), T0)));
        entityManager.flush();
        entityManager.clear();

        assertThat(outboxEventRepository.findByProcessedFalseAndFailedFalseOrderByCreatedAtAscIdAsc(Limit.of(10)))
                .extracting(OutboxEventEntity::getId)
                .containsExactly(uuid(8), uuid(5), uuid(7), uuid(9));
        assertThat(outboxEventRepository.findByProcessedFalseAndFailedFalseOrderByCreatedAtAscIdAsc(Limit.of(3)))
                .extracting(OutboxEventEntity::getId)
                .containsExactly(uuid(8), uuid(5), uuid(7));
    }

    @Test
    @DisplayName("relay query: a failed row does not use up a place of the limit")
    void findDeliverable_shouldNotCountFailedRowsInLimit() {
        OutboxEventEntity failed = row(uuid(1), T0);
        failed.setFailed(true);
        outboxEventRepository.saveAll(List.of(failed, row(uuid(2), T0.plusSeconds(1)), row(uuid(3), T0.plusSeconds(2))));
        entityManager.flush();
        entityManager.clear();

        assertThat(outboxEventRepository.findByProcessedFalseAndFailedFalseOrderByCreatedAtAscIdAsc(Limit.of(2)))
                .extracting(OutboxEventEntity::getId)
                .containsExactly(uuid(2), uuid(3));
    }

    @Test
    @DisplayName("columns: attempts, nextAttemptAt and failed are persisted and read back")
    void save_shouldPersistRetryColumns() {
        OutboxEventEntity entity = row(uuid(1), T0);
        entity.setAttempts(4);
        entity.setNextAttemptAt(T0.plusSeconds(32));
        entity.setFailed(true);
        outboxEventRepository.save(entity);
        entityManager.flush();
        entityManager.clear();

        OutboxEventEntity reloaded = outboxEventRepository.findById(uuid(1)).orElseThrow();

        assertThat(reloaded.getAttempts()).isEqualTo(4);
        assertThat(reloaded.getNextAttemptAt()).isEqualTo(T0.plusSeconds(32));
        assertThat(reloaded.isFailed()).isTrue();
        assertThat(reloaded.isProcessed()).isFalse();
    }

    @Test
    @DisplayName("columns: a new row starts with zero attempts, no retry time and not failed")
    void save_shouldDefaultRetryColumns_forNewRow() {
        outboxEventRepository.save(row(uuid(1), T0));
        entityManager.flush();
        entityManager.clear();

        OutboxEventEntity reloaded = outboxEventRepository.findById(uuid(1)).orElseThrow();

        assertThat(reloaded.getAttempts()).isZero();
        assertThat(reloaded.getNextAttemptAt()).isNull();
        assertThat(reloaded.isFailed()).isFalse();
    }

    @Test
    @DisplayName("a retry changes only the retry columns: id, payload and event type stay the same")
    void update_shouldKeepIdentityAndPayload_whenRetryStateChanges() {
        OutboxEventEntity entity = row(uuid(1), T0);
        outboxEventRepository.save(entity);
        entityManager.flush();
        entityManager.clear();

        OutboxEventEntity stored = outboxEventRepository.findById(uuid(1)).orElseThrow();
        stored.setAttempts(1);
        stored.setNextAttemptAt(T0.plusSeconds(2));
        outboxEventRepository.save(stored);
        entityManager.flush();
        entityManager.clear();

        OutboxEventEntity reloaded = outboxEventRepository.findById(uuid(1)).orElseThrow();
        assertThat(reloaded.getId()).isEqualTo(uuid(1));
        assertThat(reloaded.getPayload()).isEqualTo(entity.getPayload());
        assertThat(reloaded.getEventType()).isEqualTo(entity.getEventType());
        assertThat(reloaded.getAttempts()).isEqualTo(1);
    }

    @Test
    @DisplayName("count query: counts pending and waiting rows, ignores processed and failed rows (US-5219 T07)")
    void countByProcessedFalseAndFailedFalse_shouldReturnOnlyPendingRows() {
        OutboxEventEntity pending = row(uuid(1), T0);

        OutboxEventEntity processed = row(uuid(2), T0.plusSeconds(1));
        processed.setProcessed(true);

        OutboxEventEntity failed = row(uuid(3), T0.plusSeconds(2));
        failed.setFailed(true);
        failed.setAttempts(10);

        OutboxEventEntity waiting = row(uuid(4), T0.plusSeconds(3));
        waiting.setAttempts(2);
        waiting.setNextAttemptAt(T0.plusSeconds(60));

        outboxEventRepository.saveAll(List.of(pending, processed, failed, waiting));
        entityManager.flush();
        entityManager.clear();

        long count = outboxEventRepository.countByProcessedFalseAndFailedFalse();
        assertThat(count).isEqualTo(2L);
    }
}
