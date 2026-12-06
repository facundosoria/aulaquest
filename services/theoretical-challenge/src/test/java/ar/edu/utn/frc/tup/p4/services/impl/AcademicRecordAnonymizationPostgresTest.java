package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.configs.RetentionSettings;
import ar.edu.utn.frc.tup.p4.dtos.anonymization.AnonymizationRunPageResponse;
import ar.edu.utn.frc.tup.p4.dtos.anonymization.AnonymizationRunResponse;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.repositories.AnonymizationRunRepository;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradeAppealRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.services.AcademicRecordAnonymizer;
import ar.edu.utn.frc.tup.p4.services.EvaluationService;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * HU19 contra el esquema real migrado por Flyway en PostgreSQL.
 *
 * <p>El CA3 dice que no puede existir <em>ninguna</em> tabla ni columna del sistema con el id original
 * del alumno, y la HU pide revisarlo explicitamente, no solo confiar en un test que mire la columna
 * que uno ya sabe. Por eso este test no nombra tablas: recorre {@code information_schema} y busca el id
 * en cada columna de texto, JSON o UUID de cada tabla del esquema {@code teoricos}, antes y despues de
 * anonimizar. Una tabla nueva de cualquier HU futura que copie al alumno queda cubierta sin tocar este
 * test.</p>
 *
 * <p>Tambien prueba lo que H2 no puede: que {@code updated_at} no cambia con {@code timestamptz} real,
 * y que dos ejecuciones simultaneas sobre el mismo alumno no lo anonimizan dos veces.</p>
 *
 * <p><strong>Necesita Docker.</strong> Sin Docker, Testcontainers lo saltea.</p>
 */
@EnabledIfDockerAvailable
@SpringBootTest
class AcademicRecordAnonymizationPostgresTest {

    private static final String ADMIN = "admin-pg";

    /** Mas que el plazo de retencion por defecto. */
    private static final int EXPIRED_YEARS = 6;

    /** Tipos de columna donde un id de alumno, que es texto, podria quedar copiado. */
    private static final String SEARCHABLE_TYPES = "('character varying', 'text', 'character', 'json', 'jsonb', 'uuid')";

    @Autowired private AcademicRecordAnonymizer anonymizer;
    @Autowired private ItemRepository items;
    @Autowired private ContentRepository contents;
    @Autowired private DraftAttemptRepository drafts;
    @Autowired private GradeAppealRepository appeals;
    @Autowired private EvaluationService evaluations;
    @Autowired private EvaluationRepository evaluationRows;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private Clock clock;
    @Autowired private AnonymizationRunRepository runs;
    @Autowired private RetentionSettings settings;
    @Autowired private MeterRegistry registry;
    @Autowired private TransactionTemplate transactions;

    private AnonymizationFixture fixture;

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

    @BeforeEach
    void setUp() {
        fixture = new AnonymizationFixture(items, contents, drafts, evaluations, jdbc, clock);
    }

    /**
     * Limpia con el usuario dueno: el de la aplicacion no tiene {@code DELETE} desde HU20, asi que
     * {@code AnonymizationFixture#cleanup} no sirve aca.
     */
    @AfterEach
    void cleanup() throws SQLException {
        try (Connection owner = MigratedPostgres.asOwner();
             Statement statement = owner.createStatement()) {
            statement.execute("DELETE FROM teoricos.anonymization_run");
            statement.execute("DELETE FROM teoricos.grade_appeal");
            statement.execute("DELETE FROM teoricos.manual_correction");
            statement.execute("DELETE FROM teoricos.outbox_event");
            statement.execute("DELETE FROM teoricos.evaluation_item");
            statement.execute("DELETE FROM teoricos.evaluation");
            statement.execute("DELETE FROM teoricos.calculated_item_draw");
            statement.execute("DELETE FROM teoricos.draft_attempt");
            statement.execute("DELETE FROM teoricos.content_items");
            statement.execute("DELETE FROM teoricos.contents");
            statement.execute("DELETE FROM teoricos.item_audit");
            statement.execute("DELETE FROM teoricos.item_versions");
            statement.execute("DELETE FROM teoricos.items");
        }
    }


    @Test
    @DisplayName("ITG-05 / HU19: actividad reciente en otra organizacion no bloquea ni se anonimiza con la local")
    void activityInAnotherOrganizationDoesNotBlockLocalAnonymization() {
        final String student = UUID.randomUUID().toString();
        final var localQuiz = fixture.quiz();
        final var otherQuiz = fixture.quiz();
        final UUID local = fixture.submitted(localQuiz, student, true, true);
        fixture.backdate(local, fixture.yearsAgo(EXPIRED_YEARS));
        final UUID other = fixture.submitted(otherQuiz, student, true, true);
        jdbc.update("UPDATE teoricos.contents SET organization_id = ? WHERE id = ?", TestOrganizations.OTHER,
                otherQuiz.contentId());

        anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of(student));

        assertThat(fixture.studentOf(local)).isNotEqualTo(student);
        assertThat(evaluationRows.findByDeliveryId(local).orElseThrow().getStudentId()).isEqualTo(fixture.studentOf(local));
        assertThat(fixture.studentOf(other)).isEqualTo(student);
        assertThat(evaluationRows.findByDeliveryId(other).orElseThrow().getStudentId()).isEqualTo(student);
    }

    @Test
    @DisplayName("HU19 Escenario 2 / CA3 - despues de anonimizar, el id original no aparece en ninguna columna de "
            + "ninguna tabla del esquema")
    void theOriginalIdIsInNoColumnOfAnyTable() throws SQLException {
        final String original = UUID.randomUUID().toString();
        final AnonymizationFixture.Quiz quiz = fixture.quiz();
        final List<UUID> attempts = List.of(
                fixture.submitted(quiz, original, true, true),
                fixture.submitted(quiz, original, false, true),
                fixture.openAttempt(quiz, original, fixture.yearsAgo(EXPIRED_YEARS), null));
        attempts.forEach(attempt -> fixture.backdate(attempt, fixture.yearsAgo(EXPIRED_YEARS)));
        fixture.appealed(attempts.getFirst(), original);
        assertThat(columnsContaining(original))
                .as("el test tiene que encontrar el id antes de anonimizar; si no, no esta probando nada")
                .contains("draft_attempt.student_id", "evaluation.student_id", "grade_appeal.student_id");

        anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of(original));

        assertThat(columnsContaining(original)).isEmpty();
    }

    @Test
    @DisplayName("HU19 Escenario 2 / CA3 / HU122 / D22 - el codigo nuevo solo queda en los intentos, las entregas y "
            + "las apelaciones, el mismo en los tres")
    void theNewCodeIsOnlyInTheAttemptsTheEvaluationsAndTheAppeals() throws SQLException {
        final String original = UUID.randomUUID().toString();
        final AnonymizationFixture.Quiz quiz = fixture.quiz();
        final UUID attempt = fixture.submitted(quiz, original, true, true);
        fixture.backdate(attempt, fixture.yearsAgo(EXPIRED_YEARS));
        final UUID appeal = fixture.appealed(attempt, original);

        anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of(original));

        assertThat(fixture.appellantOf(appeal)).isEqualTo(fixture.studentOf(attempt));
        assertThat(columnsContaining(fixture.studentOf(attempt)))
                .containsExactlyInAnyOrder("draft_attempt.student_id", "evaluation.student_id", "grade_appeal.student_id");
    }

    @Test
    @DisplayName("HU19 / D11 - con timestamptz real, anonimizar no toca updated_at")
    void updatedAtDoesNotChangeOnPostgres() {
        final String original = UUID.randomUUID().toString();
        final AnonymizationFixture.Quiz quiz = fixture.quiz();
        final UUID attempt = fixture.submitted(quiz, original, true, true);
        fixture.backdate(attempt, fixture.yearsAgo(EXPIRED_YEARS));
        final Object before = jdbc.queryForObject(
                "SELECT updated_at FROM teoricos.draft_attempt WHERE delivery_id = ?", Object.class, attempt);

        anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of(original));

        assertThat(jdbc.queryForObject("SELECT updated_at FROM teoricos.draft_attempt WHERE delivery_id = ?",
                Object.class, attempt)).isEqualTo(before);
    }

    @Test
    @DisplayName("HU19 Escenario 3 / CA2 - con NUMERIC(5,2) real, el promedio del cuestionario da exactamente igual")
    void theAverageIsExactOnPostgres() {
        final AnonymizationFixture.Quiz quiz = fixture.quiz();
        final List<String> students = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            final String student = UUID.randomUUID().toString();
            students.add(student);
            final UUID attempt = fixture.submitted(quiz, student, i % 2 == 0, i % 3 == 0);
            fixture.backdate(attempt, fixture.yearsAgo(EXPIRED_YEARS));
        }
        final BigDecimal before = jdbc.queryForObject("SELECT AVG(grade) FROM teoricos.evaluation WHERE content_id = ?",
                BigDecimal.class, quiz.contentId());

        anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, students.subList(0, 4));

        assertThat(jdbc.queryForObject("SELECT AVG(grade) FROM teoricos.evaluation WHERE content_id = ?",
                BigDecimal.class, quiz.contentId())).isEqualTo(before);
    }

    @Test
    @DisplayName("HU19 - dos ejecuciones simultaneas sobre el mismo alumno lo anonimizan una sola vez, con un solo codigo")
    void twoConcurrentRunsAnonymizeTheStudentOnce() throws Exception {
        final String original = UUID.randomUUID().toString();
        final AnonymizationFixture.Quiz quiz = fixture.quiz();
        final List<UUID> attempts = List.of(
                fixture.submitted(quiz, original, true, true),
                fixture.submitted(quiz, original, true, false));
        attempts.forEach(attempt -> fixture.backdate(attempt, fixture.yearsAgo(EXPIRED_YEARS)));

        final CountDownLatch start = new CountDownLatch(1);
        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            final List<Future<AnonymizationRunResponse>> results = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of(original));
                }));
            }
            start.countDown();
            int anonymized = 0;
            for (final Future<AnonymizationRunResponse> result : results) {
                anonymized += result.get(30, TimeUnit.SECONDS).anonymizedStudents();
            }

            assertThat(anonymized).isEqualTo(1);
            assertThat(attempts).extracting(fixture::studentOf).doesNotContain(original);
            assertThat(fixture.studentOf(attempts.get(0))).isEqualTo(fixture.studentOf(attempts.get(1)));
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.anonymization_run", Integer.class))
                    .isEqualTo(2);
        } finally {
            pool.shutdownNow();
        }
    }

    // ---------- Apertura del motor durante la ejecucion (revision del PR #53) ----------

    @Test
    @DisplayName("HU19 / D13 - el motor abre un intento entre la validacion y el reemplazo: 409, nada cambia y el "
            + "intento nuevo sigue siendo del alumno")
    void anAttemptOpenedBetweenValidationAndReplacementRejectsTheBatch() {
        final String original = UUID.randomUUID().toString();
        final AnonymizationFixture.Quiz quiz = fixture.quiz();
        final UUID old = fixture.submitted(quiz, original, true, true);
        fixture.backdate(old, fixture.yearsAgo(EXPIRED_YEARS));
        final UUID[] fresh = new UUID[1];
        final AcademicRecordAnonymizer racing = withConcurrentOpening("withOpenAttempt",
                () -> fresh[0] = fixture.openAttempt(quiz, original, clock.instant(), null));

        assertActivityDuringRun(() -> racing.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of(original)));

        assertThat(fixture.studentOf(old)).isEqualTo(original);
        assertThat(fixture.studentOf(fresh[0])).isEqualTo(original);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.anonymization_run", Integer.class)).isZero();
    }

    @Test
    @DisplayName("HU19 / D13 - el motor abre un intento justo despues del reemplazo: la verificacion final da 409 y "
            + "se revierte lo que ya se habia reemplazado")
    void anAttemptOpenedRightAfterTheReplacementRollsBackTheBatch() {
        final String original = UUID.randomUUID().toString();
        final AnonymizationFixture.Quiz quiz = fixture.quiz();
        final UUID first = fixture.submitted(quiz, original, true, true);
        final UUID second = fixture.submitted(quiz, original, false, true);
        List.of(first, second).forEach(attempt -> fixture.backdate(attempt, fixture.yearsAgo(EXPIRED_YEARS)));
        final UUID[] fresh = new UUID[1];
        final AcademicRecordAnonymizer racing = withConcurrentOpening("replaceStudentId",
                () -> fresh[0] = fixture.openAttempt(quiz, original, clock.instant(), null));

        assertActivityDuringRun(() -> racing.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of(original)));

        assertThat(List.of(first, second, fresh[0])).extracting(fixture::studentOf).containsOnly(original);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.anonymization_run", Integer.class)).isZero();
    }

    /**
     * Un anonimizador igual al de produccion cuyo repositorio de intentos, despues de la primera llamada al
     * metodo indicado, abre un intento en otra transaccion y espera a que se confirme. Es lo que haria el
     * motor con {@code POST /attempts} en ese instante.
     *
     * <p>Se arma con un proxy sobre el repositorio real y no con un mock: las consultas y el {@code UPDATE}
     * corren contra PostgreSQL, y solo se agrega el momento exacto de la apertura. Se ejecuta dentro de un
     * {@link TransactionTemplate} porque el servicio armado a mano no tiene el {@code @Transactional} del
     * bean.</p>
     *
     * @param method  el metodo del repositorio despues del cual se abre el intento
     * @param opening la apertura del intento
     * @return el anonimizador, transaccional
     */
    private AcademicRecordAnonymizer withConcurrentOpening(final String method, final Runnable opening) {
        final AtomicBoolean opened = new AtomicBoolean();
        final DraftAttemptRepository intercepted = (DraftAttemptRepository) Proxy.newProxyInstance(
                DraftAttemptRepository.class.getClassLoader(), new Class<?>[] {DraftAttemptRepository.class},
                (proxy, called, args) -> {
                    final Object result;
                    try {
                        result = called.invoke(drafts, args);
                    } catch (InvocationTargetException ex) {
                        throw ex.getCause();
                    }
                    if (called.getName().equals(method) && opened.compareAndSet(false, true)) {
                        inAnotherTransaction(opening);
                    }
                    return result;
                });
        final JpaAcademicRecordAnonymizer anonymizer = new JpaAcademicRecordAnonymizer(intercepted, appeals,
                evaluationRows, runs, settings, clock, registry);
        return new AcademicRecordAnonymizer() {
            @Override
            public AnonymizationRunResponse anonymize(final UUID organizationId, final String operatorId,
                                                      final List<String> studentIds) {
                return transactions.execute(status -> anonymizer.anonymize(organizationId, operatorId, studentIds));
            }

            @Override
            public AnonymizationRunPageResponse history(final UUID organizationId, final int page, final int size) {
                return anonymizer.history(organizationId, page, size);
            }
        };
    }

    /** Corre la apertura en otro hilo, con su propia transaccion, y espera a que se confirme. */
    private static void inAnotherTransaction(final Runnable opening) {
        final Thread motor = new Thread(opening, "motor-abre-intento");
        motor.start();
        try {
            motor.join(TimeUnit.SECONDS.toMillis(30));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("se interrumpio la apertura concurrente", ex);
        }
    }

    private static void assertActivityDuringRun(final Runnable run) {
        assertThatThrownBy(run::run)
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(ex.getReason()).isEqualTo("student_ids: anonymization.activity_during_run; blocked: 1");
                });
    }

    /**
     * Cada columna de texto, JSON o UUID del esquema que contiene el valor, como {@code tabla.columna}.
     *
     * @param value el valor a buscar
     * @return las columnas donde aparece al menos una vez
     */
    private List<String> columnsContaining(final String value) throws SQLException {
        final List<String> found = new ArrayList<>();
        try (Connection owner = MigratedPostgres.asOwner()) {
            final List<String[]> columns = new ArrayList<>();
            try (PreparedStatement statement = owner.prepareStatement("SELECT table_name, column_name "
                    + "FROM information_schema.columns WHERE table_schema = 'teoricos' "
                    + "AND data_type IN " + SEARCHABLE_TYPES + " ORDER BY table_name, column_name");
                 ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    columns.add(new String[] {rows.getString(1), rows.getString(2)});
                }
            }
            for (final String[] column : columns) {
                // Los nombres salen de information_schema, no del test: se citan para que ninguno se lea como SQL.
                final String sql = "SELECT COUNT(*) FROM teoricos.\"" + column[0] + "\" WHERE \"" + column[1]
                        + "\"::text LIKE ?";
                try (PreparedStatement statement = owner.prepareStatement(sql)) {
                    statement.setString(1, "%" + value + "%");
                    try (ResultSet count = statement.executeQuery()) {
                        count.next();
                        if (count.getLong(1) > 0) {
                            found.add(column[0] + "." + column[1]);
                        }
                    }
                }
            }
        }
        return found;
    }
}

