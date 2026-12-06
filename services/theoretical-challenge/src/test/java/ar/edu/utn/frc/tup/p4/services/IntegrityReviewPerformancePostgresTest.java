package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.integrity.review.IntegrityReviewDetail;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.data.domain.PageRequest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * HU115 contra el esquema real migrado por Flyway en PostgreSQL: la lista corre con y sin filtro de contenido,
 * y la lectura del detalle de un intento con 30 preguntas y 2.000 eventos responde dentro del límite de la HU.
 */
@EnabledIfDockerAvailable
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class IntegrityReviewPerformancePostgresTest {

    /** Preguntas del intento que pide medir HU115. */
    private static final int QUESTIONS = 30;

    /** Eventos de telemetría del intento que pide medir HU115. */
    private static final int EVENTS = 2_000;

    /** Cada cuántos eventos se intercala una salida de la pestaña, que no lleva pregunta. */
    private static final int WINDOW_EVENT_EVERY = 10;

    /** Cada cuántos eventos se intercala una foto del texto. */
    private static final int SNAPSHOT_EVERY = 4;

    /** El límite del p95 que pide HU115, en milisegundos. */
    private static final long P95_LIMIT_MILLIS = 300;

    /** Lecturas que no se miden, para que la primera no pague la preparación. */
    private static final int WARMUP = 5;

    /** Lecturas medidas para sacar el p95. */
    private static final int SAMPLES = 40;

    /** Tamaño de página de la lista. */
    private static final int PAGE_SIZE = 20;

    /** Percentil que se mide. */
    private static final double PERCENTILE = 0.95;

    private static final String TEACHER = "prof-hu115-p95";

    /** Intentos sembrados para medir la lista: una página completa. */
    private static final int LISTED_ATTEMPTS = 20;

    /** Alumnos distintos entre esos intentos: cada uno rindió varios. */
    private static final int LISTED_STUDENTS = 4;

    /** Desafío del contenido sembrado, para probar el filtro de la lista. */
    private static final UUID CHALLENGE = UUID.fromString("5f1c2b9e-0d4a-4c7e-9a31-1b2c3d4e5f60");
    private static final Instant START = Instant.parse("2026-10-21T12:00:00Z");

    @Autowired private IntegrityReviewService review;
    @MockitoBean private G01Port users;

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
            statement.execute("DELETE FROM teoricos.integrity_access_audit");
            statement.execute("DELETE FROM teoricos.attempt_telemetry_event");
            statement.execute("DELETE FROM teoricos.integrity_flag");
            statement.execute("DELETE FROM teoricos.evaluation");
            statement.execute("DELETE FROM teoricos.draft_attempt");
            statement.execute("DELETE FROM teoricos.content_items");
            statement.execute("DELETE FROM teoricos.contents");
            statement.execute("DELETE FROM teoricos.item_versions");
            statement.execute("DELETE FROM teoricos.items");
        }
    }

    @Test
    @DisplayName("HU115 CA performance: con 30 preguntas y 2.000 eventos el p95 del detalle queda por debajo de 300 ms")
    void theP95OfTheDetailWithThirtyQuestionsAndTwoThousandEventsIsUnderTheLimit() throws SQLException {
        when(users.displayNameOf(any(UUID.class), anyString())).thenReturn(Optional.of("Ana Pérez"));
        final UUID evaluationId = seedAttempt();
        final IntegrityReviewDetail detail = review.detail(TestOrganizations.PRIMARY, evaluationId, TEACHER, false);
        assertThat(detail.questions()).hasSize(QUESTIONS);
        assertThat(detail.questions()).flatExtracting(IntegrityReviewDetail.Question::flags).hasSize(QUESTIONS);
        assertThat(detail.questions().stream()
                .mapToInt(question -> question.events().size() + question.snapshots().size()).sum())
                .as("cada evento queda en alguna pregunta").isEqualTo(EVENTS);
        assertThat(detail.questions().getFirst().events())
                .extracting(IntegrityReviewDetail.Event::seq)
                .as("la salida de la pestaña va a la pregunta activa").contains((long) WINDOW_EVENT_EVERY - 1);

        for (int i = 0; i < WARMUP; i++) {
            review.detail(TestOrganizations.PRIMARY, evaluationId, TEACHER, false);
        }
        final List<Long> millis = new ArrayList<>();
        for (int i = 0; i < SAMPLES; i++) {
            final long start = System.nanoTime();
            review.detail(TestOrganizations.PRIMARY, evaluationId, TEACHER, false);
            millis.add(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
        }
        millis.sort(Long::compare);
        final long p95 = millis.get((int) Math.ceil(SAMPLES * PERCENTILE) - 1);

        assertThat(p95).as("p95 en ms").isLessThan(P95_LIMIT_MILLIS);
    }

    @Test
    @DisplayName("HU115 CA lista: PostgreSQL lista el intento con y sin filtro de desafío, y no lo muestra a otro profesor")
    void theListRunsOnPostgresWithAndWithoutTheChallengeFilter() throws SQLException {
        when(users.displayNameOf(any(UUID.class), anyString())).thenReturn(Optional.of("Ana Pérez"));
        final UUID evaluationId = seedAttempt();

        assertThat(review.list(TestOrganizations.PRIMARY, TEACHER, false, null, null, "OPEN", PageRequest.of(0, PAGE_SIZE)).items())
                .singleElement()
                .satisfies(row -> {
                    assertThat(row.evaluationId()).isEqualTo(evaluationId);
                    assertThat(row.studentName()).isEqualTo("Ana Pérez");
                    assertThat(row.openFlags()).isEqualTo(QUESTIONS);
                    assertThat(row.challengeId()).isEqualTo(CHALLENGE);
                });
        assertThat(review.list(TestOrganizations.PRIMARY, TEACHER, false, null, CHALLENGE, "ALL", PageRequest.of(0, PAGE_SIZE)).total()).isEqualTo(1);
        assertThat(review.list(TestOrganizations.PRIMARY, TEACHER, false, null, UUID.randomUUID(), "OPEN", PageRequest.of(0, PAGE_SIZE)).items()).isEmpty();
        assertThat(review.list(TestOrganizations.PRIMARY, "otro-profesor", false, null, null, "OPEN", PageRequest.of(0, PAGE_SIZE)).items()).isEmpty();
    }

    @Test
    @DisplayName("HU115 CA performance: una página de 20 intentos lista con p95 menor a 300 ms y pide un nombre por alumno")
    void theListAsksUsersOncePerStudentAndStaysUnderTheLimit() throws SQLException {
        when(users.displayNameOf(any(UUID.class), anyString())).thenReturn(Optional.of("Ana Pérez"));
        seedListedAttempts();

        assertThat(review.list(TestOrganizations.PRIMARY, TEACHER, false, null, null, "OPEN", PageRequest.of(0, PAGE_SIZE)).items()).hasSize(LISTED_ATTEMPTS)
                .allSatisfy(row -> assertThat(row.studentName()).isEqualTo("Ana Pérez"));
        verify(users, times(LISTED_STUDENTS)).displayNameOf(any(UUID.class), anyString());

        for (int i = 0; i < WARMUP; i++) {
            review.list(TestOrganizations.PRIMARY, TEACHER, false, null, null, "OPEN", PageRequest.of(0, PAGE_SIZE));
        }
        clearInvocations(users);
        final List<Long> millis = new ArrayList<>();
        for (int i = 0; i < SAMPLES; i++) {
            final long start = System.nanoTime();
            review.list(TestOrganizations.PRIMARY, TEACHER, false, null, null, "OPEN", PageRequest.of(0, PAGE_SIZE));
            millis.add(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
        }
        millis.sort(Long::compare);
        final long p95 = millis.get((int) Math.ceil(SAMPLES * PERCENTILE) - 1);

        assertThat(p95).as("p95 de la lista en ms").isLessThan(P95_LIMIT_MILLIS);
    }

    /** Siembra una página de intentos alertados, de pocos alumnos y con una pregunta cada uno. */
    private static void seedListedAttempts() throws SQLException {
        try (Connection owner = MigratedPostgres.asOwner()) {
            owner.setAutoCommit(false);
            final UUID contentId = UUID.randomUUID();
            execute(owner, "INSERT INTO teoricos.contents (organization_id, id,author_id,challenge_id,total_points,correction,created_at) "
                    + "VALUES ('" + TestOrganizations.PRIMARY + "', ?, ?, ?, 100, 'IMMEDIATE', now())", contentId, TEACHER, CHALLENGE);
            final long item = generatedId(owner, "INSERT INTO teoricos.items (organization_id, author_id) VALUES ('" + TestOrganizations.PRIMARY + "', '" + TEACHER
                    + "') RETURNING id");
            final long version = generatedId(owner, "INSERT INTO teoricos.item_versions "
                    + "(item_id, version_number, statement, type, payload, criterion) VALUES (" + item
                    + ", 1, 'Pregunta', 'OPEN_ANSWER', '{}', '{}') RETURNING id");
            execute(owner, "INSERT INTO teoricos.content_items (content_id, item_version_id, item_order, points) "
                    + "VALUES (?, " + version + ", 1, 100.00)", contentId);
            for (int index = 0; index < LISTED_ATTEMPTS; index++) {
                final UUID attemptId = UUID.randomUUID();
                final UUID evaluationId = UUID.randomUUID();
                execute(owner, "INSERT INTO teoricos.draft_attempt (id,delivery_id,content_id,version,closed,student_id) "
                        + "VALUES (?, ?, ?, NULL, TRUE, ?)", UUID.randomUUID(), attemptId, contentId,
                        "student-" + index % LISTED_STUDENTS);
                execute(owner, "INSERT INTO teoricos.evaluation (id,delivery_id,content_id,status,correction,created_at,"
                        + "closed_at) VALUES (?, ?, ?, 'FINAL', 'IMMEDIATE', now(), now())",
                        evaluationId, attemptId, contentId);
                execute(owner, "INSERT INTO teoricos.integrity_flag "
                        + "(id,attempt_id,evaluation_id,item_version_id,code,severity,status,evidence,created_at) "
                        + "VALUES (?, ?, ?, " + version + ", 'EXTERNAL_PASTE', 'REVIEW', 'OPEN', "
                        + "'{\"seqs\":[1]}'::jsonb, now())", UUID.randomUUID(), attemptId, evaluationId);
            }
            owner.commit();
        }
    }

    private static UUID seedAttempt() throws SQLException {
        final UUID contentId = UUID.randomUUID();
        final UUID attemptId = UUID.randomUUID();
        final UUID evaluationId = UUID.randomUUID();
        try (Connection owner = MigratedPostgres.asOwner()) {
            owner.setAutoCommit(false);
            execute(owner, "INSERT INTO teoricos.contents (organization_id, id,author_id,challenge_id,total_points,correction,created_at) "
                    + "VALUES ('" + TestOrganizations.PRIMARY + "', ?, ?, ?, 100, 'IMMEDIATE', now())", contentId, TEACHER, CHALLENGE);
            final List<Long> versions = new ArrayList<>();
            for (int order = 1; order <= QUESTIONS; order++) {
                final long item = generatedId(owner, "INSERT INTO teoricos.items (organization_id, author_id) VALUES ('" + TestOrganizations.PRIMARY + "', '" + TEACHER
                        + "') RETURNING id");
                final long version = generatedId(owner, "INSERT INTO teoricos.item_versions "
                        + "(item_id, version_number, statement, type, payload, criterion) VALUES (" + item
                        + ", 1, 'Pregunta " + order + "', 'OPEN_ANSWER', '{}', '{}') RETURNING id");
                execute(owner, "INSERT INTO teoricos.content_items (content_id, item_version_id, item_order, points) "
                        + "VALUES (?, " + version + ", " + order + ", 1.00)", contentId);
                versions.add(version);
            }
            execute(owner, "INSERT INTO teoricos.draft_attempt (id,delivery_id,content_id,version,closed,student_id) "
                    + "VALUES (?, ?, ?, NULL, TRUE, 'student-hu115')", UUID.randomUUID(), attemptId, contentId);
            execute(owner, "INSERT INTO teoricos.evaluation (id,delivery_id,content_id,status,correction,created_at,"
                    + "closed_at) VALUES (?, ?, ?, 'FINAL', 'IMMEDIATE', now(), now())", evaluationId, attemptId, contentId);
            insertEvents(owner, attemptId, versions);
            for (final Long version : versions) {
                execute(owner, "INSERT INTO teoricos.integrity_flag "
                        + "(id,attempt_id,evaluation_id,item_version_id,code,severity,status,evidence,created_at) "
                        + "VALUES (?, ?, ?, " + version + ", 'EXTERNAL_PASTE', 'REVIEW', 'OPEN', "
                        + "'{\"seqs\":[1]}'::jsonb, now())", UUID.randomUUID(), attemptId, evaluationId);
            }
            owner.commit();
        }
        return evaluationId;
    }

    /** Reparte los eventos en orden entre las preguntas, con salidas de la pestaña y fotos intercaladas. */
    private static void insertEvents(final Connection owner, final UUID attemptId, final List<Long> versions)
            throws SQLException {
        final int perQuestion = EVENTS / versions.size() + 1;
        try (PreparedStatement event = owner.prepareStatement("INSERT INTO teoricos.attempt_telemetry_event "
                + "(id,attempt_id,seq,type,client_ts,server_ts,item_version_id,data) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?::jsonb)")) {
            for (int seq = 0; seq < EVENTS; seq++) {
                final Long version = versions.get(Math.min(seq / perQuestion, versions.size() - 1));
                final boolean window = seq % WINDOW_EVENT_EVERY == WINDOW_EVENT_EVERY - 1;
                final boolean snapshot = !window && seq % SNAPSHOT_EVERY == 0;
                final Timestamp at = Timestamp.from(START.plusSeconds(seq));
                event.setObject(1, UUID.randomUUID());
                event.setObject(2, attemptId);
                event.setLong(3, seq);
                event.setString(4, window ? "VISIBILITY_HIDDEN" : snapshot ? "ANSWER_SNAPSHOT" : "INPUT_DELTA");
                event.setTimestamp(5, at);
                event.setTimestamp(6, at);
                event.setObject(7, window ? null : version);
                event.setString(8, snapshot ? "{\"text\":\"respuesta " + seq + "\"}"
                        : "{\"inserted\":4,\"keystrokes\":4,\"window_ms\":2000}");
                event.addBatch();
            }
            event.executeBatch();
        }
    }

    private static void execute(final Connection owner, final String sql, final Object... values) throws SQLException {
        try (PreparedStatement statement = owner.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) {
                statement.setObject(i + 1, values[i]);
            }
            statement.executeUpdate();
        }
    }

    private static long generatedId(final Connection owner, final String sql) throws SQLException {
        try (Statement statement = owner.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            result.next();
            return result.getLong(1);
        }
    }
}
