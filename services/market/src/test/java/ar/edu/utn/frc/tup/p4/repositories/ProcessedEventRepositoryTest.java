package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.ProcessedEventEntity;
import ar.edu.utn.frc.tup.p4.services.ProcessedEventService;
import ar.edu.utn.frc.tup.p4.services.impl.ProcessedEventServiceImpl;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Instant;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Idempotent-consumption table keyed by {@code (organization_id, consumer, event_id)} (identity
 * adoption, B3), on H2 with the schema Hibernate builds from the entity. The Flyway V29 DDL is
 * covered by {@code ProcessedEventsMigrationPostgresTest}, which needs Docker.
 */
@DataJpaTest
@DisplayName("processed_events: one row per organization, consumer and event")
class ProcessedEventRepositoryTest {

    private static final String ACCOUNTING = ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS;
    private static final String COURSES = ProcessedEventService.CONSUMER_COURSES_EVENTS;
    private static final UUID EVENT_ID = UUID.fromString("a10f92b4-7e18-4902-8c11-92b8d91c0001");

    @Autowired
    private ProcessedEventRepository repository;

    @Autowired
    private EntityManager entityManager;

    private static ProcessedEventEntity row(UUID organization, String consumer, UUID eventId) {
        return ProcessedEventEntity.builder().organizationId(organization).consumer(consumer).eventId(eventId)
                .eventType("HOLD_CREATED").processedAt(Instant.parse("2026-10-22T12:00:00Z")).build();
    }

    @Test
    @DisplayName("a row reloads by its three-part key with every field")
    void save_shouldReloadByTheCompositeKey() {
        repository.saveAndFlush(row(ORG_A, ACCOUNTING, EVENT_ID));
        entityManager.clear();

        ProcessedEventEntity loaded = repository.findById(
                new ProcessedEventEntity.Key(ORG_A, ACCOUNTING, EVENT_ID)).orElseThrow();

        assertThat(loaded.getOrganizationId()).isEqualTo(ORG_A);
        assertThat(loaded.getConsumer()).isEqualTo(ACCOUNTING);
        assertThat(loaded.getEventId()).isEqualTo(EVENT_ID);
        assertThat(loaded.getEventType()).isEqualTo("HOLD_CREATED");
        assertThat(loaded.getProcessedAt()).isEqualTo(Instant.parse("2026-10-22T12:00:00Z"));
    }

    @Test
    @DisplayName("the same event_id is recorded once per organization and once per consumer")
    void save_shouldAllowTheSameEventIdForAnotherOrganizationOrConsumer() {
        repository.saveAndFlush(row(ORG_A, ACCOUNTING, EVENT_ID));
        repository.saveAndFlush(row(ORG_B, ACCOUNTING, EVENT_ID));
        repository.saveAndFlush(row(ORG_A, COURSES, EVENT_ID));

        assertThat(repository.count()).isEqualTo(3);
        assertThat(repository.existsById(new ProcessedEventEntity.Key(ORG_B, ACCOUNTING, EVENT_ID))).isTrue();
        assertThat(repository.existsById(new ProcessedEventEntity.Key(ORG_B, COURSES, EVENT_ID))).isFalse();
    }

    @Test
    @DisplayName("a second row with the same organization, consumer and event_id is rejected by the key")
    void save_shouldRejectTheSameKeyTwice() {
        repository.saveAndFlush(row(ORG_A, ACCOUNTING, EVENT_ID));
        entityManager.clear();

        assertThatThrownBy(() -> {
            entityManager.persist(row(ORG_A, ACCOUNTING, EVENT_ID));
            entityManager.flush();
        }).isInstanceOfAny(DataIntegrityViolationException.class, jakarta.persistence.PersistenceException.class);
    }

    @Test
    @DisplayName("markProcessed processes the same event_id twice, once in each organization, and dedupes inside one")
    void markProcessed_shouldBeIdempotentPerOrganization() {
        ProcessedEventService service = new ProcessedEventServiceImpl(repository);

        assertThat(service.markProcessed(ORG_A, ACCOUNTING, EVENT_ID, "HOLD_CREATED")).isTrue();
        assertThat(service.markProcessed(ORG_A, ACCOUNTING, EVENT_ID, "HOLD_CREATED")).isFalse();
        assertThat(service.markProcessed(ORG_B, ACCOUNTING, EVENT_ID, "HOLD_CREATED")).isTrue();
        assertThat(service.markProcessed(ORG_B, ACCOUNTING, EVENT_ID, "HOLD_CREATED")).isFalse();
        assertThat(service.markProcessed(ORG_A, COURSES, EVENT_ID, "COURSE_COHORT_ARCHIVED")).isTrue();
        assertThat(repository.count()).isEqualTo(3);
    }
}
