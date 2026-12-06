package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.configs.IntegritySnapshotRetentionSettings;
import ar.edu.utn.frc.tup.p4.dtos.integrity.review.IntegrityReviewDetail;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTelemetryEventRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.DockerClientFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HU118 contra PostgreSQL: el barrido vacia las fotos del texto ({@code ANSWER_SNAPSHOT}) solo de los intentos
 * cerrados, sin alertas {@code OPEN} ni {@code CONTACTED} y con el margen vencido desde el cierre o la ultima
 * resolucion; deja los demas eventos como estaban, trabaja por lotes, es idempotente y no necesita
 * {@code DELETE}, porque corre con {@code teoricos_app}, que no lo tiene (HU20).
 *
 * <p><strong>Necesita Docker.</strong> Sin Docker JUnit lo saltea, y saltado quiere decir que la consulta no
 * se verifico contra PostgreSQL en esa corrida.</p>
 *
 * <p>La base es compartida con otros tests: los intentos de este se cierran en 2020, antes de cualquier dato
 * de los demas, para que el corte no alcance fotos ajenas. El contexto se cierra al terminar la clase para no
 * dejar un pool abierto contra el contenedor compartido.</p>
 */
@EnabledIf("postgresAvailable")
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class IntegritySnapshotRetentionPostgresTest {

    static boolean postgresAvailable() {
        return DockerClientFactory.instance().isDockerAvailable();
    }

    private static final Instant NOW = Instant.parse("2020-06-01T12:00:00Z");
    private static final int MARGIN_DAYS = 30;
    private static final int BATCH = 200;
    private static final long VERSION = 118L;
    private static final String AUTHOR = "prof-hu118";

    @Autowired private AttemptTelemetryEventRepository telemetry;
    @Autowired private TenantJobOrganizations organizations;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private TransactionTemplate transactions;
    @Autowired private IntegrityReviewService reviews;

    private final UUID contentId = UUID.randomUUID();

    @DynamicPropertySource
    static void postgres(final DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MigratedPostgres::url);
        registry.add("spring.datasource.username", () -> MigratedPostgres.APP_USER);
        registry.add("spring.datasource.password", () -> MigratedPostgres.APP_PASSWORD);
        registry.add("spring.datasource.driverClassName", () -> "org.postgresql.Driver");
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.jpa.properties.hibernate.default_schema", () -> MigratedPostgres.SCHEMA);
        // El esquema lo migro el helper con el usuario dueno; la app solo lo valida.
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.flyway.enabled", () -> "false");
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "2");
        registry.add("spring.datasource.hikari.minimum-idle", () -> "1");
    }

    @BeforeEach
    void aContent() {
        jdbc.update("INSERT INTO teoricos.contents (organization_id, id, author_id, total_points, correction, created_at) "
                + "VALUES ('" + TestOrganizations.PRIMARY + "', ?, ?, 100.00, 'IMMEDIATE', now())", contentId, AUTHOR);
    }

    /** La app no puede borrar: se limpia con el usuario dueno, como los demas tests. */
    @AfterEach
    void cleanUp() throws SQLException {
        final String attempts = "(SELECT delivery_id FROM teoricos.draft_attempt WHERE content_id = ?)";
        try (Connection owner = MigratedPostgres.asOwner()) {
            for (final String sql : List.of(
                    "DELETE FROM teoricos.attempt_telemetry_event WHERE attempt_id IN " + attempts,
                    "DELETE FROM teoricos.integrity_flag_resolution WHERE evaluation_id IN "
                            + "(SELECT id FROM teoricos.evaluation WHERE content_id = ?)",
                    "DELETE FROM teoricos.integrity_flag WHERE attempt_id IN " + attempts,
                    "DELETE FROM teoricos.integrity_access_audit WHERE evaluation_id IN "
                            + "(SELECT id FROM teoricos.evaluation WHERE content_id = ?)",
                    "DELETE FROM teoricos.evaluation WHERE content_id = ?",
                    "DELETE FROM teoricos.draft_attempt WHERE content_id = ?",
                    "DELETE FROM teoricos.content_items WHERE content_id = ?",
                    "DELETE FROM teoricos.contents WHERE id = ?")) {
                try (PreparedStatement delete = owner.prepareStatement(sql)) {
                    delete.setObject(1, contentId);
                    delete.executeUpdate();
                }
            }
            try (PreparedStatement versions = owner.prepareStatement("DELETE FROM teoricos.item_versions WHERE item_id "
                    + "IN (SELECT id FROM teoricos.items WHERE author_id = ?)");
                 PreparedStatement items = owner.prepareStatement("DELETE FROM teoricos.items WHERE author_id = ?")) {
                for (final PreparedStatement delete : List.of(versions, items)) {
                    delete.setString(1, AUTHOR);
                    delete.executeUpdate();
                }
            }
        }
    }

    @Test
    @DisplayName("HU118 CA1 / escenario 1: sin alertas y con el margen vencido, las fotos quedan sin texto y con "
            + "deleted_at, y los demas eventos siguen igual")
    void purgesTheSnapshotsOfAnAttemptWithoutFlags() {
        final UUID attempt = closedAttempt(NOW.minus(Duration.ofDays(31)));
        event(attempt, 1, "ANSWER_SNAPSHOT", "{\"text\": \"mi respuesta\"}");
        event(attempt, 2, "PASTE", "{\"length\": 120}");
        event(attempt, 3, "ANSWER_SNAPSHOT", "{\"text\": \"mi respuesta final\"}");

        assertThat(sweep(BATCH)).isEqualTo(2);

        assertThat(snapshots(attempt)).hasSize(2).allSatisfy(row -> {
            assertThat((String) row.get("data")).doesNotContain("text").doesNotContain("respuesta");
            assertThat(((Timestamp) row.get("deleted_at")).toInstant()).isEqualTo(NOW);
        });
        final Map<String, Object> paste = jdbc.queryForMap("SELECT data::text AS data, deleted_at "
                + "FROM teoricos.attempt_telemetry_event WHERE attempt_id = ? AND seq = 2", attempt);
        assertThat((String) paste.get("data")).contains("120");
        assertThat(paste.get("deleted_at")).isNull();
    }

    @Test
    @DisplayName("HU118 CA2 / escenario 2: con una alerta OPEN o CONTACTED las fotos se conservan aunque el margen "
            + "haya vencido")
    void keepsTheSnapshotsWhileAFlagIsOpenOrContacted() {
        final UUID contacted = closedAttempt(NOW.minus(Duration.ofDays(90)));
        event(contacted, 1, "ANSWER_SNAPSHOT", "{\"text\": \"a\"}");
        flag(contacted, "CONTACTED");
        final UUID open = closedAttempt(NOW.minus(Duration.ofDays(90)));
        event(open, 1, "ANSWER_SNAPSHOT", "{\"text\": \"b\"}");
        flag(open, "OPEN");

        sweep(BATCH);

        assertThat(snapshots(contacted)).singleElement().satisfies(this::isKept);
        assertThat(snapshots(open)).singleElement().satisfies(this::isKept);
    }

    @Test
    @DisplayName("HU118 CA3 / escenario 3: el margen se cuenta desde la ultima resolucion si es posterior al cierre")
    void countsTheMarginFromTheLastResolution() {
        final UUID recent = closedAttempt(NOW.minus(Duration.ofDays(60)));
        event(recent, 1, "ANSWER_SNAPSHOT", "{\"text\": \"a\"}");
        resolve(recent, flag(recent, "DISMISSED"), NOW.minus(Duration.ofDays(10)));
        final UUID old = closedAttempt(NOW.minus(Duration.ofDays(60)));
        event(old, 1, "ANSWER_SNAPSHOT", "{\"text\": \"b\"}");
        resolve(old, flag(old, "DISMISSED"), NOW.minus(Duration.ofDays(31)));

        sweep(BATCH);

        assertThat(snapshots(recent)).singleElement().satisfies(this::isKept);
        assertThat(snapshots(old)).singleElement().satisfies(row -> assertThat(row.get("deleted_at")).isNotNull());
    }

    @Test
    @DisplayName("HU118 CA3: un intento cerrado hace menos que el margen conserva sus fotos")
    void keepsTheSnapshotsBeforeTheMarginEnds() {
        final UUID attempt = closedAttempt(NOW.minus(Duration.ofDays(29)));
        event(attempt, 1, "ANSWER_SNAPSHOT", "{\"text\": \"a\"}");

        assertThat(sweep(BATCH)).isZero();
        assertThat(snapshots(attempt)).singleElement().satisfies(this::isKept);
    }

    @Test
    @DisplayName("HU118 CA4: el barrido procesa por lotes y una segunda corrida no escribe nada")
    void worksInBatchesAndIsIdempotent() {
        final UUID first = closedAttempt(NOW.minus(Duration.ofDays(40)));
        event(first, 1, "ANSWER_SNAPSHOT", "{\"text\": \"a\"}");
        final UUID second = closedAttempt(NOW.minus(Duration.ofDays(35)));
        event(second, 1, "ANSWER_SNAPSHOT", "{\"text\": \"b\"}");

        assertThat(sweep(1)).isEqualTo(1);
        assertThat(snapshots(first)).singleElement().satisfies(row -> assertThat(row.get("deleted_at")).isNotNull());
        assertThat(snapshots(second)).singleElement().satisfies(this::isKept);

        assertThat(sweep(1)).isEqualTo(1);
        assertThat(sweep(BATCH)).isZero();
        // Vaciar no es borrar: las filas siguen ahi, con su seq para la idempotencia de la ingesta.
        assertThat(snapshots(first)).hasSize(1);
        assertThat(snapshots(second)).hasSize(1);
    }

    @Test
    @DisplayName("HU118 CA5 / escenario 4: el detalle de un intento vaciado no trae fotos y dice cuando se vaciaron; "
            + "los demas eventos siguen en la linea de tiempo")
    void theDetailOfAPurgedAttemptSaysWhenTheSnapshotsWerePurged() {
        final UUID attempt = closedAttempt(NOW.minus(Duration.ofDays(31)));
        final Long item = jdbc.queryForObject("INSERT INTO teoricos.items (organization_id, author_id) VALUES ('" + TestOrganizations.PRIMARY + "', ?) RETURNING id",
                Long.class, AUTHOR);
        final Long version = jdbc.queryForObject("INSERT INTO teoricos.item_versions (item_id, version_number, "
                + "statement, type, payload, criterion) VALUES (?, 1, 'Pregunta', 'OPEN_ANSWER', '{}', '{}') "
                + "RETURNING id", Long.class, item);
        jdbc.update("INSERT INTO teoricos.content_items (content_id, item_version_id, item_order, points) "
                + "VALUES (?, ?, 1, 100.00)", contentId, version);
        event(attempt, 1, "ANSWER_SNAPSHOT", "{\"text\": \"mi respuesta\"}", version);
        event(attempt, 2, "PASTE", "{\"length\": 120}", version);
        final UUID evaluationId = jdbc.queryForObject("SELECT id FROM teoricos.evaluation WHERE delivery_id = ?",
                UUID.class, attempt);

        sweep(BATCH);
        final IntegrityReviewDetail detail = reviews.detail(TestOrganizations.PRIMARY, evaluationId, AUTHOR, false);

        assertThat(detail.snapshotsPurgedAt()).isEqualTo(NOW);
        assertThat(detail.questions()).singleElement().satisfies(question -> {
            assertThat(question.snapshots()).isEmpty();
            assertThat(question.events()).extracting(IntegrityReviewDetail.Event::type).containsExactly("PASTE");
        });
    }

    private int sweep(final int batchSize) {
        final IntegritySnapshotRetentionSweep sweep = new IntegritySnapshotRetentionSweep(telemetry,
                Clock.fixed(NOW, ZoneOffset.UTC), new IntegritySnapshotRetentionSettings(MARGIN_DAYS, batchSize),
                organizations);
        final Integer purged = transactions.execute(tx -> sweep.purgeExpired());
        return purged == null ? 0 : purged;
    }

    private void isKept(final Map<String, Object> row) {
        assertThat((String) row.get("data")).contains("text");
        assertThat(row.get("deleted_at")).isNull();
    }

    private List<Map<String, Object>> snapshots(final UUID attempt) {
        return jdbc.queryForList("SELECT data::text AS data, deleted_at FROM teoricos.attempt_telemetry_event "
                + "WHERE attempt_id = ? AND type = 'ANSWER_SNAPSHOT' ORDER BY seq", attempt);
    }

    private UUID closedAttempt(final Instant closedAt) {
        final UUID deliveryId = UUID.randomUUID();
        jdbc.update("INSERT INTO teoricos.draft_attempt (id, delivery_id, content_id, student_id, closed, created_at, "
                + "updated_at) VALUES (?, ?, ?, 'alumno-hu118', TRUE, ?, ?)", UUID.randomUUID(), deliveryId,
                contentId, Timestamp.from(closedAt), Timestamp.from(closedAt));
        jdbc.update("INSERT INTO teoricos.evaluation (id, delivery_id, content_id, status, correction, created_at, "
                + "closed_at) VALUES (?, ?, ?, 'FINAL', 'IMMEDIATE', ?, ?)", UUID.randomUUID(), deliveryId, contentId,
                Timestamp.from(closedAt), Timestamp.from(closedAt));
        return deliveryId;
    }

    private void event(final UUID attempt, final long seq, final String type, final String data) {
        event(attempt, seq, type, data, VERSION);
    }

    private void event(final UUID attempt, final long seq, final String type, final String data, final long version) {
        jdbc.update("INSERT INTO teoricos.attempt_telemetry_event (id, attempt_id, seq, type, client_ts, server_ts, "
                + "item_version_id, data) VALUES (?, ?, ?, ?, now(), now(), ?, ?::jsonb)", UUID.randomUUID(), attempt,
                seq, type, version, data);
    }

    private UUID flag(final UUID attempt, final String status) {
        final UUID flagId = UUID.randomUUID();
        jdbc.update("INSERT INTO teoricos.integrity_flag (id, attempt_id, evaluation_id, item_version_id, code, "
                + "severity, status, evidence, created_at) SELECT ?, ?, e.id, ?, 'EXTERNAL_PASTE', 'REVIEW', ?, "
                + "'{}'::jsonb, e.closed_at FROM teoricos.evaluation e WHERE e.delivery_id = ?",
                flagId, attempt, VERSION, status, attempt);
        return flagId;
    }

    private void resolve(final UUID attempt, final UUID flagId, final Instant resolvedAt) {
        jdbc.update("INSERT INTO teoricos.integrity_flag_resolution (id, flag_id, evaluation_id, action, actor_id, "
                + "resolved_at) SELECT ?, ?, e.id, 'DISMISS', '" + AUTHOR + "', ? FROM teoricos.evaluation e "
                + "WHERE e.delivery_id = ?", UUID.randomUUID(), flagId, Timestamp.from(resolvedAt), attempt);
    }
}
