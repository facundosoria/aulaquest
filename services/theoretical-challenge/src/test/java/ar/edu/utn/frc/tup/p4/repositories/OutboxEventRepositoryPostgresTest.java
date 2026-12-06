package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** HU54, contrato G04-Motor v0.5 T4: backoff y orden por clave contra el esquema real migrado. */
@EnabledIfDockerAvailable
@SpringBootTest
@Transactional
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class OutboxEventRepositoryPostgresTest {

    private static final Instant NOW = Instant.parse("2000-01-01T12:00:00Z");

    @Autowired private OutboxEventRepository outbox;
    @Autowired private TransactionTemplate transactions;

    @Test
    @DisplayName("INF-05: descubrir solo organizaciones con eventos pendientes vivos, tambien en backoff")
    void discoversOnlyOrganizationsWithPendingEvents() {
        final UUID pending = UUID.randomUUID();
        final UUID published = UUID.randomUUID();
        final UUID deleted = UUID.randomUUID();
        row(pending, "pending", NOW.plusSeconds(60));
        final OutboxEventEntity sent = row(published, "sent", NOW);
        sent.markPublished(NOW);
        outbox.saveAndFlush(sent);
        final OutboxEventEntity removed = row(deleted, "removed", NOW);
        removed.markDeleted(NOW);
        outbox.saveAndFlush(removed);
        assertThat(outbox.findDistinctOrganizationIds()).contains(pending).doesNotContain(published, deleted);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("INT-04 / HU32 CA7: dos publicadores no pueden reservar simultaneamente la misma fila")
    void anotherPublisherWaitsForTheClaimAndCannotRevertItsSuccess() throws Exception {
        final UUID organization = UUID.randomUUID();
        final OutboxEventEntity event = row(organization, UUID.randomUUID().toString(), NOW);
        final var pool = Executors.newSingleThreadExecutor();
        try {
            final var contender = transactions.execute(status -> {
                final var claimed = outbox.findReadyToPublish(organization, OutboxEventEntity.STATUS_PENDING,
                        NOW, PageRequest.of(0, 1));
                assertThat(claimed).hasSize(1);
                final var second = pool.submit(() -> transactions.execute(other -> {
                    final var rows = outbox.findReadyToPublish(organization, OutboxEventEntity.STATUS_PENDING,
                            NOW, PageRequest.of(0, 1));
                    rows.forEach(row -> {
                        row.registerFailedAttempt(NOW);
                        outbox.saveAndFlush(row);
                    });
                    return rows.size();
                }));
                assertThatThrownBy(() -> second.get(400, TimeUnit.MILLISECONDS))
                        .isInstanceOf(TimeoutException.class);
                claimed.getFirst().markPublished(NOW);
                outbox.saveAndFlush(claimed.getFirst());
                return second;
            });
            assertThat(contender.get(5, TimeUnit.SECONDS)).isZero();
            assertThat(outbox.findById(event.getOutboxId()).orElseThrow().getStatus())
                    .isEqualTo(OutboxEventEntity.STATUS_PUBLISHED);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("INT-04: el que espero el lote no publica la sucesora de una fila a la que el otro le fijo backoff")
    void aWaitingPublisherSeesTheBackoffOfThePredecessor() throws Exception {
        final UUID organization = UUID.randomUUID();
        final String key = UUID.randomUUID().toString();
        final OutboxEventEntity first = row(organization, key, NOW);
        row(organization, key, NOW.plusSeconds(1));
        final Instant at = NOW.plusSeconds(1);
        final var pool = Executors.newSingleThreadExecutor();
        try {
            final var contender = transactions.execute(status -> {
                assertThat(outbox.findReadyToPublish(organization, OutboxEventEntity.STATUS_PENDING, at,
                        PageRequest.of(0, 10))).hasSize(2);
                // Como OutboxEventPublisher: lo que devuelve la seleccion se revisa con una consulta nueva.
                final var second = pool.submit(() -> transactions.execute(other -> outbox
                        .findReadyToPublish(organization, OutboxEventEntity.STATUS_PENDING, at, PageRequest.of(0, 10))
                        .stream().filter(row -> !outbox.existsWaitingPredecessor(organization,
                                OutboxEventEntity.STATUS_PENDING, row.getKafkaKey(), row.getCreatedAt(), at))
                        .toList()));
                assertThatThrownBy(() -> second.get(400, TimeUnit.MILLISECONDS))
                        .isInstanceOf(TimeoutException.class);
                // Falla el envio de la primera; la segunda queda intacta por blockedKeys.
                final OutboxEventEntity failed = outbox.findById(first.getOutboxId()).orElseThrow();
                failed.registerFailedAttempt(NOW);
                outbox.saveAndFlush(failed);
                return second;
            });
            assertThat(contender.get(5, TimeUnit.SECONDS)).as("ninguna fila de la clave sale antes que la primera")
                    .isEmpty();
        } finally {
            pool.shutdownNow();
        }
    }

    @DynamicPropertySource
    static void postgres(final DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MigratedPostgres::url);
        registry.add("spring.datasource.username", () -> MigratedPostgres.APP_USER);
        registry.add("spring.datasource.password", () -> MigratedPostgres.APP_PASSWORD);
        registry.add("spring.datasource.driverClassName", () -> "org.postgresql.Driver");
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.jpa.properties.hibernate.default_schema", () -> MigratedPostgres.SCHEMA);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.flyway.enabled", () -> "false");
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "2");
    }

    @Test
    @DisplayName("HU54, contrato v0.5 T4: una clave en backoff retiene sucesoras sin ocupar el lote de otra clave")
    void backoffBlocksTheSameKeyAcrossBatchesUntilTheExactDeadline() {
        final String key = UUID.randomUUID().toString();
        final OutboxEventEntity first = row(key, NOW.minusSeconds(4));
        first.registerFailedAttempt(NOW);
        outbox.saveAndFlush(first);
        row(key, NOW.minusSeconds(3));
        row(key, NOW.minusSeconds(2));
        final OutboxEventEntity other = row(UUID.randomUUID().toString(), NOW.minusSeconds(1));

        assertThat(outbox.findReadyToPublish(TestOrganizations.PRIMARY, OutboxEventEntity.STATUS_PENDING, NOW, PageRequest.of(0, 1)))
                .extracting(OutboxEventEntity::getOutboxId).containsExactly(other.getOutboxId());
        assertThat(outbox.findReadyToPublish(TestOrganizations.PRIMARY, OutboxEventEntity.STATUS_PENDING,
                NOW.plusSeconds(4), PageRequest.of(0, 1)))
                .extracting(OutboxEventEntity::getOutboxId).containsExactly(other.getOutboxId());
        assertThat(outbox.findReadyToPublish(TestOrganizations.PRIMARY, OutboxEventEntity.STATUS_PENDING,
                NOW.plusSeconds(5), PageRequest.of(0, 1)))
                .extracting(OutboxEventEntity::getOutboxId).containsExactly(first.getOutboxId());
    }

    @Test
    @DisplayName("HU54 T4: el empate de fecha retiene al hermano en backoff y ambos se habilitan al vencer")
    void equalTimestampsDoNotCauseAPermanentMutualBlock() {
        final String key = UUID.randomUUID().toString();
        final OutboxEventEntity first = row(key, NOW.minusSeconds(1));
        first.registerFailedAttempt(NOW);
        outbox.saveAndFlush(first);
        final OutboxEventEntity peer = row(key, NOW.minusSeconds(1));

        assertThat(outbox.findReadyToPublish(TestOrganizations.PRIMARY, OutboxEventEntity.STATUS_PENDING,
                NOW, PageRequest.of(0, 2))).isEmpty();
        assertThat(outbox.findReadyToPublish(TestOrganizations.PRIMARY, OutboxEventEntity.STATUS_PENDING,
                NOW.plusSeconds(5), PageRequest.of(0, 2)))
                .extracting(OutboxEventEntity::getOutboxId)
                .containsExactlyInAnyOrder(first.getOutboxId(), peer.getOutboxId());
    }

    @Test
    @DisplayName("HU54, contrato v0.5 T4: filas publicadas y dadas de baja no salen ni retienen sus sucesoras")
    void inactiveRowsNeitherPublishNorBlockTheQueue() {
        final String key = UUID.randomUUID().toString();
        final OutboxEventEntity deleted = row(key, NOW.minusSeconds(3));
        deleted.registerFailedAttempt(NOW);
        deleted.markDeleted(NOW);
        outbox.saveAndFlush(deleted);
        final OutboxEventEntity published = row(key, NOW.minusSeconds(2));
        published.registerFailedAttempt(NOW);
        published.markPublished(NOW);
        outbox.saveAndFlush(published);
        final OutboxEventEntity ready = row(key, NOW.minusSeconds(1));

        assertThat(outbox.findReadyToPublish(TestOrganizations.PRIMARY, OutboxEventEntity.STATUS_PENDING, NOW, PageRequest.of(0, 1)))
                .extracting(OutboxEventEntity::getOutboxId).containsExactly(ready.getOutboxId());
    }

    @Test
    @DisplayName("P8: un evento en backoff de otra organización no bloquea la clave propia")
    void anotherOrganizationsBackoffDoesNotBlockTheOwnQueue() {
        final String key = UUID.randomUUID().toString();
        final OutboxEventEntity otherOrganization = row(TestOrganizations.OTHER, key, NOW.minusSeconds(2));
        otherOrganization.registerFailedAttempt(NOW);
        outbox.saveAndFlush(otherOrganization);
        final OutboxEventEntity own = row(TestOrganizations.PRIMARY, key, NOW.minusSeconds(1));

        assertThat(outbox.findReadyToPublish(TestOrganizations.PRIMARY, OutboxEventEntity.STATUS_PENDING,
                NOW, PageRequest.of(0, 1)))
                .extracting(OutboxEventEntity::getOutboxId).containsExactly(own.getOutboxId());
    }

    @Test
    @DisplayName("HU54 T4: las fechas empatadas se desempatan por id antes de paginar")
    void equalTimestampsHaveAStableOrderAcrossPages() {
        final String key = UUID.randomUUID().toString();
        final OutboxEventEntity laterId = row(key, NOW, UUID.fromString("00000000-0000-0000-0000-000000000002"));
        final OutboxEventEntity firstId = row(key, NOW, UUID.fromString("00000000-0000-0000-0000-000000000001"));

        assertThat(outbox.findReadyToPublish(TestOrganizations.PRIMARY, OutboxEventEntity.STATUS_PENDING, NOW, PageRequest.of(0, 1)))
                .extracting(OutboxEventEntity::getOutboxId).containsExactly(firstId.getOutboxId());
        assertThat(outbox.findReadyToPublish(TestOrganizations.PRIMARY, OutboxEventEntity.STATUS_PENDING, NOW, PageRequest.of(1, 1)))
                .extracting(OutboxEventEntity::getOutboxId).containsExactly(laterId.getOutboxId());
    }

    private OutboxEventEntity row(final String key, final Instant createdAt) {
        return row(key, createdAt, UUID.randomUUID());
    }

    private OutboxEventEntity row(final String key, final Instant createdAt, final UUID id) {
        return row(TestOrganizations.PRIMARY, key, createdAt, id);
    }

    private OutboxEventEntity row(final UUID organizationId, final String key, final Instant createdAt) {
        return row(organizationId, key, createdAt, UUID.randomUUID());
    }

    private OutboxEventEntity row(final UUID organizationId, final String key, final Instant createdAt,
                                  final UUID id) {
        return outbox.saveAndFlush(OutboxEventEntity.builder()
                .outboxId(id).organizationId(organizationId).eventId(UUID.randomUUID())
                .eventType("CHALLENGE_CORRECTED")
                .aggregateType("EVALUATION").aggregateId(key).destinationTopic("challenges.events")
                .kafkaKey(key).payload("{}").status(OutboxEventEntity.STATUS_PENDING)
                .createdAt(createdAt).nextAttemptAt(createdAt).build());
    }
}
