package ar.edu.utn.frc.tup.p4.community.integration.kafka.dedup;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class ProcessedEventRepositoryIT extends AbstractIntegrationTest {

    @Autowired
    private ProcessedEventRepository repository;

    @Test
    @DisplayName("insert marks event as processed and prevents duplicate processing")
    void insertAndExists_idempotency() {
        final UUID eventId = UUID.randomUUID();
        final String topic = "courses.cohort.created";
        final UUID organizationId = TestOrganizations.ORGANIZATION_ID;

        assertThat(repository.exists(eventId, topic, organizationId)).isFalse();

        final boolean firstInsert = repository.markProcessed(eventId, topic, organizationId);
        assertThat(firstInsert).isTrue();
        assertThat(repository.exists(eventId, topic, organizationId)).isTrue();

        // Duplicate insert should return false and not crash
        final boolean duplicateInsert = repository.markProcessed(eventId, topic, organizationId);
        assertThat(duplicateInsert).isFalse();
        assertThat(repository.exists(eventId, topic, organizationId)).isTrue();

        final Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM processed_events WHERE event_id = ?", Integer.class, eventId);
        assertThat(count).isEqualTo(1);
    }
}
