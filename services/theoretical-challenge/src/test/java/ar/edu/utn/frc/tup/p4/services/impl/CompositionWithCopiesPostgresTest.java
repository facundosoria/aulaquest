package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentItemRequest;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.services.ContentComposer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * HU50 - CI-72 contra PostgreSQL real: las claves foraneas y el CHECK de la copia
 * (que H2 no tiene, porque su esquema lo genera Hibernate) y el p95 de la
 * composicion con 30 preguntas.
 */
@EnabledIfDockerAvailable
@SpringBootTest
class CompositionWithCopiesPostgresTest {

    private static final Logger LOG = LoggerFactory.getLogger(CompositionWithCopiesPostgresTest.class);

    private static final String TEACHER = "teacher-hu50-pg";

    /** Lo que pide la historia: la copia entra en la transaccion sin pasar de 500 ms. */
    private static final long P95_LIMIT_MS = 500;

    /** Las preguntas de la composicion que fija la historia. */
    private static final int QUESTIONS = 30;

    /** Composiciones medidas, despues de calentar la JVM y el pool. */
    private static final int MEASURED = 20;

    private static final int WARM_UP = 3;

    @Autowired private ContentComposer composer;
    @Autowired private ItemRepository items;
    @Autowired private JdbcTemplate jdbc;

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
    }

    @AfterEach
    void cleanup() throws SQLException {
        try (Connection owner = MigratedPostgres.asOwner();
             Statement statement = owner.createStatement()) {
            statement.execute("DELETE FROM teoricos.outbox_event");
            statement.execute("DELETE FROM teoricos.content_items");
            statement.execute("DELETE FROM teoricos.contents");
            statement.execute("DELETE FROM teoricos.challenge_owner");
            statement.execute("DELETE FROM teoricos.item_audit");
            // HU50: las copias apuntan a la pregunta y a la version del banco.
            statement.execute("UPDATE teoricos.items SET source_item_id = NULL, source_item_version_id = NULL");
            statement.execute("DELETE FROM teoricos.item_versions");
            statement.execute("DELETE FROM teoricos.items");
        }
    }

    @Test
    @DisplayName("HU50 Performance (CI-72): componer 30 preguntas copiandolas tiene un p95 por debajo de 500 ms")
    void composingThirtyQuestionsWithTheirCopiesStaysUnderTheP95() {
        final List<ContentItemRequest> request = thirtyBankQuestions();
        for (int i = 0; i < WARM_UP; i++) {
            composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(UUID.randomUUID(), request));
        }

        final List<Long> millis = new ArrayList<>();
        for (int i = 0; i < MEASURED; i++) {
            final long start = System.nanoTime();
            composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(UUID.randomUUID(), request));
            millis.add((System.nanoTime() - start) / 1_000_000);
        }

        final long p95 = millis.stream().sorted().toList().get((int) Math.ceil(MEASURED * 0.95) - 1);
        LOG.info("[HU50] Composicion con {} preguntas copiadas: p95={} ms, mediciones={}", QUESTIONS, p95, millis);
        assertThat(p95).as("p95 de la composicion con %d preguntas, en ms: %s", QUESTIONS, millis)
                .isLessThan(P95_LIMIT_MS);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.items WHERE source_item_id IS NOT NULL",
                Long.class)).isEqualTo((long) QUESTIONS * (WARM_UP + MEASURED));
    }

    @Test
    @DisplayName("HU50 datos obligatorios (CI-72): la base exige el origen y la version copiada juntos (ck_items_source_complete)")
    void theDatabaseRequiresTheOriginAndTheCopiedVersionTogether() {
        final ItemEntity bank = bankQuestion("Que es un puerto");

        assertThatThrownBy(() -> jdbc.update("INSERT INTO teoricos.items (organization_id, author_id, created_at, source_item_id) "
                + "VALUES ('" + TestOrganizations.PRIMARY + "', ?, now(), ?)", TEACHER, bank.getId()))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_items_source_complete");
    }

    @Test
    @DisplayName("HU50 datos obligatorios (CI-72): la copia no puede apuntar a una pregunta del banco que no existe (fk_items_source_item)")
    void aCopyCannotPointToAMissingBankQuestion() {
        final ItemEntity bank = bankQuestion("Que es un adaptador");

        assertThatThrownBy(() -> jdbc.update("INSERT INTO teoricos.items "
                + "(organization_id, author_id, created_at, source_item_id, source_item_version_id) VALUES ('" + TestOrganizations.PRIMARY + "', ?, now(), ?, ?)",
                TEACHER, 999_999L, bank.getLatestVersion().getId()))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_items_source_item");
    }

    @Test
    @DisplayName("HU50 CI-72, issue #102: dos composiciones concurrentes cruzan reservas sin compartir copias ni perder auditorias")
    void concurrentCompositionsCrossAllocationBoundariesWithoutSharingCopies() throws Exception {
        final int compositions = 60;
        final ItemEntity bank = bankQuestion("Pregunta concurrente");
        final List<ContentItemRequest> request = List.of(new ContentItemRequest(
                bank.getLatestVersion().getId(), 1, new BigDecimal("100.00")));
        final List<Callable<UUID>> tasks = new ArrayList<>();
        for (int i = 0; i < compositions; i++) {
            tasks.add(() -> composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(UUID.randomUUID(), request)).contentId());
        }
        final List<UUID> contentIds = new ArrayList<>();
        try (var executor = Executors.newFixedThreadPool(2)) {
            for (var result : executor.invokeAll(tasks)) {
                contentIds.add(result.get());
            }
        }
        assertThat(contentIds).hasSize(compositions).doesNotHaveDuplicates();
        assertThat(jdbc.queryForObject("SELECT COUNT(DISTINCT item_version_id) FROM teoricos.content_items",
                Long.class)).isEqualTo(compositions);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.items WHERE source_item_id = ? "
                + "AND source_item_version_id = ? AND author_id = ?", Long.class,
                bank.getId(), bank.getLatestVersion().getId(), TEACHER)).isEqualTo(compositions);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.item_audit WHERE operation = 'CREATE'",
                Long.class)).isEqualTo(compositions);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.outbox_event", Long.class)).isEqualTo(compositions);
    }

    @Test
    @DisplayName("HU50 CI-72, issue #102: un fallo del lote revierte copias, versiones, auditorias, contenido, propietario y outbox")
    void aBatchFailureRollsBackTheWholeComposition() {
        final ItemEntity first = bankQuestion("Primera pregunta");
        final ItemEntity second = bankQuestion("Segunda pregunta");
        final List<ContentItemRequest> request = List.of(
                new ContentItemRequest(first.getLatestVersion().getId(), 1, new BigDecimal("50.00")),
                new ContentItemRequest(second.getLatestVersion().getId(), 1, new BigDecimal("50.00")));

        assertThatThrownBy(() -> composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(UUID.randomUUID(), request)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uq_content_item_order");

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.items", Long.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.item_versions", Long.class)).isEqualTo(2);
        for (final String table : List.of("item_audit", "content_items", "contents", "challenge_owner", "outbox_event")) {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teoricos." + table, Long.class)).as(table).isZero();
        }
    }

    @Test
    @DisplayName("HU50 CI-72, issue #102: recomposiciones concurrentes conservan un unico vigente aunque el reloj no avance")
    void concurrentRecompositionsRemainOrderedWhenTheClockDoesNotAdvance() throws Exception {
        final int compositions = 12;
        final ItemEntity bank = bankQuestion("Pregunta recompuesta");
        final UUID challenge = UUID.randomUUID();
        final List<ContentItemRequest> request = List.of(new ContentItemRequest(
                bank.getLatestVersion().getId(), 1, new BigDecimal("100.00")));
        final UUID first = composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(challenge, request)).contentId();
        // Simula una marca previa que el reloj actual todavia no alcanzo, sin demoras artificiales.
        final Instant previous = Instant.now().plusSeconds(60).truncatedTo(ChronoUnit.MICROS);
        jdbc.update("UPDATE teoricos.contents SET created_at = ? WHERE id = ?", Timestamp.from(previous), first);
        final List<Callable<UUID>> tasks = new ArrayList<>();
        for (int i = 0; i < compositions; i++) {
            tasks.add(() -> composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(challenge, request)).contentId());
        }
        final List<UUID> contentIds = new ArrayList<>();
        try (var executor = Executors.newFixedThreadPool(2)) {
            for (var result : executor.invokeAll(tasks)) {
                contentIds.add(result.get());
            }
        }
        assertThat(contentIds).hasSize(compositions).doesNotHaveDuplicates();
        assertThat(jdbc.queryForObject("SELECT COUNT(DISTINCT created_at) FROM teoricos.contents WHERE challenge_id = ?",
                Long.class, challenge)).isEqualTo(compositions + 1);
        final UUID current = jdbc.queryForObject("SELECT id FROM teoricos.contents WHERE challenge_id = ? "
                + "ORDER BY created_at DESC LIMIT 1", UUID.class, challenge);
        assertThat(contentIds).contains(current);
        assertThat(items.findCopiesOf(bank.getId(), TEACHER)).extracting(usage -> usage.contentId()).containsExactly(current);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.outbox_event", Long.class)).isEqualTo(1);
    }

    private List<ContentItemRequest> thirtyBankQuestions() {
        final List<ContentItemRequest> request = new ArrayList<>();
        for (int i = 1; i <= QUESTIONS; i++) {
            final BigDecimal points = i == QUESTIONS ? new BigDecimal("4.30") : new BigDecimal("3.30");
            request.add(new ContentItemRequest(bankQuestion("Pregunta " + i).getLatestVersion().getId(), i,
                    points));
        }
        return request;
    }

    private ItemEntity bankQuestion(final String statement) {
        final Instant now = Instant.now();
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, now);
        item.addVersion(statement, ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", now);
        return items.save(item);
    }
}
