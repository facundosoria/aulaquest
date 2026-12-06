package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.domain.Limit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Issue #190: on Postgres an {@code @Lob String} payload became an {@code oid}
 * large object, which the driver refuses to read in auto-commit mode, so the
 * relay (which reads its batch outside a transaction) failed on every tick.
 * Runs against a real Postgres and outside any test transaction, the same way
 * the relay reads. {@code disabledWithoutDocker = true}: skipped, not failed,
 * without a Docker daemon.
 */
@Testcontainers(disabledWithoutDocker = true)
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@TestPropertySource(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@DisplayName("Issue #190: outbox payload on Postgres")
class OutboxEventRepositoryPostgresTest {

    private static final String PAYLOAD = "{\"event_type\":\"HOLD_CREATE_REQUESTED\",\"payload\":{\"amount\":150}}";

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("la columna payload se crea como text, no como large object (oid)")
    void payloadColumnShouldBeText() {
        String dataType = jdbcTemplate.queryForObject(
                "select data_type from information_schema.columns "
                        + "where table_name = 'outbox_events' and column_name = 'payload'",
                String.class);

        assertThat(dataType).isEqualTo("text");
    }

    @Test
    @DisplayName("el lote pendiente se lee fuera de una transacción, como lo lee el relay")
    void pendingBatchShouldBeReadableOutsideTransaction() {
        outboxEventRepository.deleteAll();
        UUID id = UUID.randomUUID();
        outboxEventRepository.save(OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(id)
                .aggregateType(OutboxEventEntity.AGGREGATE_ORDER)
                .aggregateId(1L)
                .topic("accounting.events")
                .eventType("HOLD_CREATE_REQUESTED")
                .payload(PAYLOAD)
                .createdAt(Instant.now())
                .processed(false)
                .attempts(0)
                .failed(false)
                .build());

        List<OutboxEventEntity> batch =
                outboxEventRepository.findByProcessedFalseAndFailedFalseOrderByCreatedAtAscIdAsc(Limit.of(10));

        assertThat(batch).singleElement().satisfies(row -> {
            assertThat(row.getId()).isEqualTo(id);
            assertThat(row.getPayload()).isEqualTo(PAYLOAD);
        });
    }
}
