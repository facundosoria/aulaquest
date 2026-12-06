package ar.edu.utn.frc.tup.p4.llm.outbox;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Consultas de conteo del monitor de HELD contra el esquema generado por Hibernate. */
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
class LlmOutboxHeldCountsTest {

    private static final Instant OLD = Instant.parse("2026-10-01T10:00:00Z");
    private static final Instant CUTOFF = Instant.parse("2026-11-01T00:00:00Z");
    private static final Instant RECENT = Instant.parse("2026-11-05T10:00:00Z");

    @Autowired
    private LlmOutboxRepository repository;

    @Test
    void countsOnlyHeldEventsGroupedByTheirReason() {
        event(LlmOutboxStatus.HELD, "NO_USABLE_EVIDENCE", OLD);
        event(LlmOutboxStatus.HELD, "NO_USABLE_EVIDENCE", RECENT);
        event(LlmOutboxStatus.HELD, "INVALID_SNAPSHOT", OLD);
        event(LlmOutboxStatus.HELD, null, OLD);
        event(LlmOutboxStatus.PENDING, "NO_USABLE_EVIDENCE", OLD);
        event(LlmOutboxStatus.PUBLISHED, null, OLD);

        Map<String, Long> held = counts(repository.countByStatusGroupedByLastError(LlmOutboxStatus.HELD));

        assertThat(held).hasSize(3)
                .containsEntry("NO_USABLE_EVIDENCE", 2L)
                .containsEntry("INVALID_SNAPSHOT", 1L);
        assertThat(held.get(null)).isEqualTo(1L);
    }

    @Test
    void countsOnlyHeldEventsCreatedBeforeTheCutoff() {
        event(LlmOutboxStatus.HELD, "NO_USABLE_EVIDENCE", OLD);
        event(LlmOutboxStatus.HELD, "NO_USABLE_EVIDENCE", RECENT);
        event(LlmOutboxStatus.HELD, "INVALID_SNAPSHOT", OLD);
        event(LlmOutboxStatus.PENDING, "NO_USABLE_EVIDENCE", OLD);

        assertThat(counts(repository.countByStatusCreatedBeforeGroupedByLastError(
                LlmOutboxStatus.HELD, CUTOFF)))
                .containsExactlyInAnyOrderEntriesOf(
                        Map.of("NO_USABLE_EVIDENCE", 1L, "INVALID_SNAPSHOT", 1L));
    }

    private void event(LlmOutboxStatus status, String reason, Instant createdAt) {
        repository.saveAndFlush(LlmOutboxEventEntity.builder()
                .id(UUID.randomUUID())
                .aggregateId(UUID.randomUUID().toString())
                .organizationId(UUID.randomUUID())
                .eventType("ATTEMPT_CLOSED")
                .eventBody("{}")
                .traceparent("00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01")
                .requestId("request")
                .status(status)
                .attempts(0)
                .createdAt(createdAt)
                .lastError(reason)
                .build());
    }

    private static Map<String, Long> counts(List<Object[]> rows) {
        Map<String, Long> result = new LinkedHashMap<>();
        for (Object[] row : rows) {
            result.put((String) row[0], ((Number) row[1]).longValue());
        }
        return result;
    }
}
