package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;

import ar.edu.utn.frc.tup.p4.dtos.telemetry.TelemetryBatchRequest;
import ar.edu.utn.frc.tup.p4.dtos.telemetry.TelemetryBatchRequest.TelemetryEventRequest;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.models.TelemetryEventType;
import ar.edu.utn.frc.tup.p4.entities.AttemptTelemetryEventEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTelemetryEventRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptTelemetryRateLimiter;
import ar.edu.utn.frc.tup.p4.services.IntegrityFlagEvaluator;
import ar.edu.utn.frc.tup.p4.services.IntegrityEvaluationJobs;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import static org.mockito.Mockito.doThrow;
import org.springframework.test.util.AopTestUtils;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * HU113 contra el esquema real migrado por Flyway en PostgreSQL: la idempotencia por {@code seq} y la
 * concurrencia de lotes descansan en el UNIQUE y en el bloqueo de la fila del intento, que H2 no reproduce;
 * el p95 de la ingesta se mide con inserciones reales, y una evaluación que falla no deshace la entrega.
 */
@EnabledIfDockerAvailable
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class AttemptTelemetryPostgresTest {

    private static final Logger LOG = LoggerFactory.getLogger(AttemptTelemetryPostgresTest.class);

    private static final String STUDENT = "student-hu113-pg";

    /** Eventos por lote que fija HU113 CA2 para medir. */
    private static final int BATCH_EVENTS = 200;

    /** El límite del p95 de un lote de 200 eventos que pide HU113 CA2, en milisegundos. */
    private static final long P95_LIMIT_MILLIS = 80;

    /** Lotes que no se miden, para que el primero no pague la preparación. */
    private static final int WARMUP = 5;

    /**
     * Lotes medidos para sacar el p95. Con 30, el p95 era el segundo peor valor y dos picos de la maquina
     * alcanzaban para que fallara; con 100 es el sexto peor. El limite no cambia.
     */
    private static final int SAMPLES = 100;

    /** Percentil que se mide. */
    private static final double PERCENTILE = 0.95;

    /** Lotes que mandan a la vez dos pestañas del mismo intento. */
    private static final int CONCURRENT_BATCHES = 2;

    /** Eventos de cada lote concurrente, con las mismas secuencias en los dos. */
    private static final int CONCURRENT_EVENTS = 100;

    /** Caracteres de un pegado externo que alcanza el umbral predeterminado de EXTERNAL_PASTE. */
    private static final int PASTED_CHARS = 120;

    private static final Instant START = Instant.now().truncatedTo(ChronoUnit.SECONDS);

    @Autowired private AttemptTelemetryService telemetry;
    @MockitoSpyBean private IntegrityFlagEvaluator evaluator;
    @Autowired private IntegrityEvaluationJobs jobs;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private JsonMapper mapper;
    @Autowired private AttemptTelemetryEventRepository events;
    /** El límite de 30 lotes por minuto se prueba aparte: acá se mandan más lotes para medir. */
    @MockitoBean private AttemptTelemetryRateLimiter rateLimiter;

    private UUID attemptId;
    private long versionId;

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
        // HU113 CA2: misma opcion del driver que en produccion; el INSERT de varias filas no depende de su reescritura.
        registry.add("spring.datasource.hikari.data-source-properties.reWriteBatchedInserts", () -> "true");
        // ITG-03: sin espera entre reintentos para probarlos en el mismo test, y con pocos intentos.
        registry.add("app.integrity.evaluation.retry-backoff", () -> "PT0S");
        registry.add("app.integrity.evaluation.max-attempts", () -> "2");
    }

    @BeforeEach
    void seedOpenAttempt() throws SQLException {
        final UUID contentId = UUID.randomUUID();
        attemptId = UUID.randomUUID();
        try (Connection owner = MigratedPostgres.asOwner()) {
            owner.setAutoCommit(false);
            execute(owner, "INSERT INTO teoricos.contents (organization_id, id,author_id,total_points,correction,created_at) "
                    + "VALUES ('" + TestOrganizations.PRIMARY + "', ?, 'prof-hu113-pg', 100, 'IMMEDIATE', now())", contentId);
            final long item = generatedId(owner, "INSERT INTO teoricos.items (organization_id, author_id) VALUES ('" + TestOrganizations.PRIMARY + "', 'prof-hu113-pg') "
                    + "RETURNING id");
            versionId = generatedId(owner, "INSERT INTO teoricos.item_versions "
                    + "(item_id, version_number, statement, type, payload, criterion) VALUES (" + item
                    + ", 1, 'Pregunta abierta', 'OPEN_ANSWER', '{}', '{}') RETURNING id");
            execute(owner, "INSERT INTO teoricos.content_items (content_id, item_version_id, item_order, points) "
                    + "VALUES (?, " + versionId + ", 1, 100.00)", contentId);
            execute(owner, "INSERT INTO teoricos.draft_attempt "
                    + "(id,delivery_id,content_id,version,closed,student_id,presented_versions) "
                    + "VALUES (?, ?, ?, NULL, FALSE, '" + STUDENT + "', '[" + versionId + "]'::jsonb)",
                    UUID.randomUUID(), attemptId, contentId);
            owner.commit();
        }
    }

    @AfterEach
    void cleanup() throws SQLException {
        try (Connection owner = MigratedPostgres.asOwner();
             Statement statement = owner.createStatement()) {
            statement.execute("DELETE FROM teoricos.attempt_telemetry_event");
            statement.execute("DELETE FROM teoricos.integrity_flag");
            statement.execute("DELETE FROM teoricos.integrity_evaluation_job");
            statement.execute("DELETE FROM teoricos.evaluation");
            statement.execute("DELETE FROM teoricos.draft_attempt");
            statement.execute("DELETE FROM teoricos.content_items");
            statement.execute("DELETE FROM teoricos.contents");
            statement.execute("DELETE FROM teoricos.item_versions");
            statement.execute("DELETE FROM teoricos.items");
        }
    }

    @Test
    @DisplayName("HU113 CA2: un lote reenviado con secuencias repetidas guarda cada seq una sola vez")
    void aRepeatedSequenceIsStoredOnce() {
        assertThat(telemetry.accept(STUDENT, attemptId, batch(0, 10), -1)).isEqualTo(10);
        assertThat(telemetry.accept(STUDENT, attemptId, batch(5, 10), -1))
                .as("H-07: cuentan solo las cinco secuencias nuevas, no las ya guardadas").isEqualTo(5);

        assertThat(storedSequences()).containsExactlyElementsOf(LongStream.range(0, 15).boxed().toList());
    }

    @Test
    @DisplayName("HU113 CA2: un reintento no sobrescribe JSON ni revive un hecho dado de baja")
    void aRetryPreservesTheOriginalFactIncludingItsLogicalDeletion() {
        telemetry.accept(STUDENT, attemptId, pasteBatch(), -1);
        jdbc.update("UPDATE teoricos.attempt_telemetry_event SET deleted_at = now() WHERE attempt_id = ?", attemptId);
        telemetry.accept(STUDENT, attemptId, new TelemetryBatchRequest(List.of(new TelemetryEventRequest(0L,
                TelemetryEventType.WINDOW_FOCUS, START.toString(), null, mapper.readTree("{}")))), -1);

        assertThat(storedSequences()).containsExactly(0L);
        assertThat(events.findActiveByAttemptId(attemptId)).isEmpty();
        final String original = jdbc.queryForObject("SELECT data FROM teoricos.attempt_telemetry_event WHERE attempt_id = ?",
                String.class, attemptId);
        assertThat(mapper.readTree(original).path("length").asInt()).isEqualTo(PASTED_CHARS);
    }

    @Test
    @DisplayName("HU113 CA2: los eventos de ventana conservan JSON, fecha UTC y version nula")
    void aWindowEventKeepsItsJsonTimestampAndNullQuestion() {
        telemetry.accept(STUDENT, attemptId, new TelemetryBatchRequest(List.of(new TelemetryEventRequest(0L,
                TelemetryEventType.WINDOW_FOCUS, START.toString(), null, mapper.readTree("{}")))), -1);

        assertThat(events.findActiveByAttemptId(attemptId)).singleElement().satisfies(event -> {
            assertThat(event.getType()).isEqualTo(TelemetryEventType.WINDOW_FOCUS);
            assertThat(event.getItemVersionId()).isNull();
            assertThat(event.getClientTs()).isEqualTo(START);
            assertThat(mapper.readTree(event.getData()).isObject()).isTrue();
            assertThat(event.getServerTimestamp()).isNotNull();
        });
    }

    @Test
    @DisplayName("HU113 CA2: una restriccion fallida revierte todo el lote en la transaccion JPA")
    void aFailedInsertRollsBackEveryEventInTheBatch() {
        final AttemptTelemetryEventEntity valid = new AttemptTelemetryEventEntity(attemptId, 0,
                TelemetryEventType.WINDOW_FOCUS, START, START, null, "{}");
        final AttemptTelemetryEventEntity invalid = new AttemptTelemetryEventEntity(UUID.randomUUID(), 1,
                TelemetryEventType.WINDOW_FOCUS, START, START, null, "{}");
        final TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> events.insertBatch(List.of(valid, invalid))))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(storedSequences()).isEmpty();
    }

    @Test
    @DisplayName("HU113 CA2: dos lotes concurrentes con las mismas secuencias no fallan ni duplican eventos")
    void concurrentBatchesWithTheSameSequencesNeitherFailNorDuplicate() throws Exception {
        final ExecutorService pool = Executors.newFixedThreadPool(CONCURRENT_BATCHES);
        final CountDownLatch start = new CountDownLatch(1);
        try {
            final List<Future<Integer>> sent = new ArrayList<>();
            for (int tab = 0; tab < CONCURRENT_BATCHES; tab++) {
                sent.add(pool.submit(() -> {
                    start.await();
                    return telemetry.accept(STUDENT, attemptId, batch(0, CONCURRENT_EVENTS), -1);
                }));
            }
            start.countDown();
            int inserted = 0;
            for (final Future<Integer> result : sent) {
                inserted += result.get(30, TimeUnit.SECONDS);
            }
            // H-07: entre todos los lotes concurrentes cada secuencia se inserta una sola vez.
            assertThat(inserted).isEqualTo(CONCURRENT_EVENTS);
        } finally {
            pool.shutdownNow();
        }

        assertThat(storedSequences()).hasSize(CONCURRENT_EVENTS).doesNotHaveDuplicates();
    }

    @Test
    @DisplayName("HU113 CA2: un lote de 200 eventos nuevos se guarda en PostgreSQL con p95 menor a 80 ms")
    void theP95OfABatchOfTwoHundredEventsIsUnderTheLimit() {
        long nextSeq = 0;
        for (int i = 0; i < WARMUP; i++, nextSeq += BATCH_EVENTS) {
            telemetry.accept(STUDENT, attemptId, batch(nextSeq, BATCH_EVENTS), -1);
        }
        final List<Long> millis = new ArrayList<>();
        for (int i = 0; i < SAMPLES; i++, nextSeq += BATCH_EVENTS) {
            final TelemetryBatchRequest request = batch(nextSeq, BATCH_EVENTS);
            final long begin = System.nanoTime();
            telemetry.accept(STUDENT, attemptId, request, -1);
            millis.add(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - begin));
        }
        millis.sort(Long::compare);
        final long p95 = millis.get((int) Math.ceil(SAMPLES * PERCENTILE) - 1);
        LOG.info("[HU113] Ingesta de {} eventos: p95={} ms, mediciones={}", BATCH_EVENTS, p95, millis);

        assertThat(storedSequences()).hasSize((WARMUP + SAMPLES) * BATCH_EVENTS);
        assertThat(p95).as("p95 en ms: %s", millis).isLessThan(P95_LIMIT_MILLIS);
    }

    @Test
    @DisplayName("ITG-03 / TRX-02: un calculo fallido conserva el cierre y se recupera en otro barrido")
    void aFailingEvaluationIsRetriedWithoutUndoingTheClosedAttempt() {
        telemetry.accept(STUDENT, attemptId, pasteBatch(), -1);
        final UUID evaluationId = enqueueEvaluation();
        final IntegrityFlagEvaluator target = AopTestUtils.getUltimateTargetObject(evaluator);
        doThrow(new IllegalStateException("base temporalmente no disponible")).when(target).evaluate(any(), any());

        jobs.runBatch();

        assertThat(jdbc.queryForObject("SELECT closed FROM teoricos.draft_attempt WHERE delivery_id = ?",
                Boolean.class, attemptId)).isTrue();
        assertThat(jdbc.queryForObject("SELECT completed_at IS NULL FROM teoricos.integrity_evaluation_job "
                + "WHERE evaluation_id = ?", Boolean.class, evaluationId)).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.integrity_flag WHERE attempt_id = ?",
                Long.class, attemptId)).isZero();
        doCallRealMethod().when(target).evaluate(any(), any());
        jobs.runBatch();
        jobs.runBatch();
        assertThat(jdbc.queryForList("SELECT code FROM teoricos.integrity_flag WHERE evaluation_id = ?",
                String.class, evaluationId)).containsExactly("EXTERNAL_PASTE");
        assertThat(jdbc.queryForObject("SELECT completed_at IS NOT NULL FROM teoricos.integrity_evaluation_job "
                + "WHERE evaluation_id = ?", Boolean.class, evaluationId)).isTrue();
    }

    @Test
    @DisplayName("ITG-03 / TRX-02: confirmar el cierre solo encola; el barrido evalua una sola vez")
    void theEvaluationRunsOutsideTheCloseCommit() {
        telemetry.accept(STUDENT, attemptId, pasteBatch(), -1);
        final UUID evaluationId = enqueueEvaluation();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.integrity_flag WHERE evaluation_id = ?",
                Long.class, evaluationId)).isZero();
        jobs.runBatch();
        jobs.runBatch();
        assertThat(jdbc.queryForList("SELECT code FROM teoricos.integrity_flag WHERE evaluation_id = ?",
                String.class, evaluationId)).containsExactly("EXTERNAL_PASTE");
    }

    @Test
    @DisplayName("ITG-03 (revision PR #187): una tarea que falla siempre deja de reintentarse al agotar los intentos")
    void aJobThatAlwaysFailsStopsAfterItsAttempts() {
        final UUID evaluationId = enqueueEvaluation();
        final IntegrityFlagEvaluator target = AopTestUtils.getUltimateTargetObject(evaluator);
        doThrow(new IllegalStateException("dato inconsistente")).when(target).evaluate(any(), eq(evaluationId));
        try {
            jobs.runBatch();
            jobs.runBatch();
            jobs.runBatch();

            verify(target, times(2)).evaluate(any(), eq(evaluationId));
            assertThat(jdbc.queryForMap("SELECT attempts, completed_at FROM teoricos.integrity_evaluation_job "
                    + "WHERE evaluation_id = ?", evaluationId))
                    .containsEntry("attempts", 2).containsEntry("completed_at", null);
        } finally {
            doCallRealMethod().when(target).evaluate(any(), any());
        }
    }

    @Test
    @DisplayName("ITG-03 (revision PR #187): una tarea tomada por otra replica se saltea sin esperar su bloqueo")
    void aJobLockedByAnotherReplicaIsSkippedWithoutWaiting() throws Exception {
        telemetry.accept(STUDENT, attemptId, pasteBatch(), -1);
        final UUID evaluationId = enqueueEvaluation();
        try (Connection replica = MigratedPostgres.asOwner()) {
            replica.setAutoCommit(false);
            try (PreparedStatement lock = replica.prepareStatement(
                    "SELECT 1 FROM teoricos.integrity_evaluation_job WHERE evaluation_id = ? FOR UPDATE")) {
                lock.setObject(1, evaluationId);
                lock.executeQuery().close();
            }
            final ExecutorService sweep = Executors.newSingleThreadExecutor();
            try {
                sweep.submit(jobs::runBatch).get(10, TimeUnit.SECONDS);
            } finally {
                sweep.shutdownNow();
            }
            replica.rollback();
        }
        assertThat(jdbc.queryForObject("SELECT completed_at IS NULL FROM teoricos.integrity_evaluation_job "
                + "WHERE evaluation_id = ?", Boolean.class, evaluationId)).isTrue();

        jobs.runBatch();

        assertThat(jdbc.queryForList("SELECT code FROM teoricos.integrity_flag WHERE evaluation_id = ?",
                String.class, evaluationId)).containsExactly("EXTERNAL_PASTE");
    }

    @Test
    @DisplayName("ITG-03 / TRX-02: revertir el cierre revierte tambien la tarea pendiente")
    void aRolledBackCloseLeavesNoJob() {
        final UUID[] result = new UUID[1];
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            result[0] = enqueueEvaluation();
            status.setRollbackOnly();
        });
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.integrity_evaluation_job WHERE evaluation_id = ?",
                Long.class, result[0])).isZero();
        assertThat(jdbc.queryForObject("SELECT closed FROM teoricos.draft_attempt WHERE delivery_id = ?",
                Boolean.class, attemptId)).isFalse();
    }

    private UUID enqueueEvaluation() {
        final UUID evaluationId = UUID.randomUUID();
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            jdbc.update("UPDATE teoricos.draft_attempt SET closed = TRUE WHERE delivery_id = ?", attemptId);
            jdbc.update("INSERT INTO teoricos.evaluation (id,delivery_id,content_id,status,correction,created_at,"
                    + "closed_at) SELECT ?, delivery_id, content_id, 'FINAL', 'IMMEDIATE', now(), now() "
                    + "FROM teoricos.draft_attempt WHERE delivery_id = ?", evaluationId, attemptId);
            jobs.enqueue(attemptId, evaluationId, TestOrganizations.PRIMARY);
        });
        return evaluationId;
    }

    private TelemetryBatchRequest batch(final long firstSeq, final int size) {
        final List<TelemetryEventRequest> events = new ArrayList<>(size);
        for (long seq = firstSeq; seq < firstSeq + size; seq++) {
            events.add(new TelemetryEventRequest(seq, TelemetryEventType.INPUT_DELTA,
                    START.plusMillis(seq).toString(), versionId,
                    mapper.readTree("{\"inserted\":4,\"deleted\":0,\"keystrokes\":4,\"window_ms\":1000}")));
        }
        return new TelemetryBatchRequest(events);
    }

    private TelemetryBatchRequest pasteBatch() {
        return new TelemetryBatchRequest(List.of(new TelemetryEventRequest(0L, TelemetryEventType.PASTE,
                START.toString(), versionId, mapper.readTree("{\"length\":" + PASTED_CHARS + ",\"internal\":false}"))));
    }

    private List<Long> storedSequences() {
        return jdbc.queryForList("SELECT seq FROM teoricos.attempt_telemetry_event WHERE attempt_id = ? ORDER BY seq",
                Long.class, attemptId);
    }

    private static long generatedId(final Connection owner, final String sql) throws SQLException {
        try (Statement statement = owner.createStatement(); ResultSet result = statement.executeQuery(sql)) {
            result.next();
            return result.getLong(1);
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
}
