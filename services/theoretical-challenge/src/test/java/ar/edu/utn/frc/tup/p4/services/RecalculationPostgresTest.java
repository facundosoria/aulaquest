package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.ChallengeOwnerEntity;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.configs.RecalculationSettings;
import ar.edu.utn.frc.tup.p4.dtos.contents.QuestionPointsRequest;
import ar.edu.utn.frc.tup.p4.dtos.corrections.BulkRectifyRequest;
import ar.edu.utn.frc.tup.p4.models.BulkRectifyMode;
import ar.edu.utn.frc.tup.p4.models.CorrectionReasons;
import ar.edu.utn.frc.tup.p4.services.BulkRectificationService;
import ar.edu.utn.frc.tup.p4.dtos.contents.UpdateContentPointsRequest;
import ar.edu.utn.frc.tup.p4.dtos.hu16.ClosureDispatchRequest;
import ar.edu.utn.frc.tup.p4.dtos.hu16.ContentBindingDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemRequestDto;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.events.RecalculationRequired;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.RevisionStatus;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeOwnerRepository;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRevisionRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import ar.edu.utn.frc.tup.p4.repositories.RecalculationRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** HU53-CA1/CA2/CA3/CA4, CI-70/CI-71: bloqueo, rollback y recuperacion sobre PostgreSQL real. */
@EnabledIfDockerAvailable
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class RecalculationPostgresTest {

    private static final Instant NOW = Instant.parse("2026-10-19T12:00:00Z");
    private static final String TEACHER = "teacher-hu53";
    private static final String STUDENT = "student-hu53";

    @Autowired private ItemService itemService;
    @Autowired private EvaluationService evaluationService;
    @Autowired private ManualCorrectionService manual;
    @Autowired private BulkRectificationService bulkRectifications;
    @Autowired private RecalculationRecorder recorder;
    @Autowired private RecalculationProcessor processor;
    @Autowired private EvaluationRevisionRepository preparations;
    @Autowired private RecalculationRepository jobs;
    @Autowired private EvaluationRepository evaluations;
    @Autowired private EvaluationItemRepository details;
    @Autowired private ContentRepository contents;
    @Autowired private ItemRepository items;
    @Autowired private DraftAttemptRepository drafts;
    @Autowired private ContentPointsEditor points;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager transactions;
    @Autowired private JsonMapper mapper;
    @Autowired private ManualCorrectionRepository corrections;
    @Autowired private CorrectionHandoffFinalizer finalizer;
    @Autowired private RecalculationConflictReader conflicts;
    @Autowired private TenantJobOrganizations organizations;
    @Autowired private ChallengeLifecycleService lifecycle;
    @Autowired private ChallengeOwnerRepository owners;

    @ParameterizedTest
    @ValueSource(strings = {RevisionStatus.PENDING, RevisionStatus.PREPARING, RevisionStatus.INCOMPATIBLE})
    @DisplayName("CUE-02 / HU53: drenar los recalculos antes de permitir el archivado")
    void cue02UnfinishedRecalculationsBlockArchival(final String state) {
        final Fixture fixture = fixture(true);
        final UUID challenge = bindChallenge(fixture);
        edit(fixture, false);
        final UUID work = pending();
        new TransactionTemplate(transactions).executeWithoutResult(status ->
                preparations.findById(work).orElseThrow().setStatus(state));
        assertThat(lifecycle.checkForEngine(challenge).reasons()).contains("PENDING_RECALCULATIONS");
        assertThatThrownBy(() -> lifecycle.deactivate(TestOrganizations.PRIMARY, challenge, TEACHER, NOW))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(owners.findById(challenge).orElseThrow().getDeactivatedAt()).isNull();
        assertThat(preparations.findById(work).orElseThrow().getStatus()).isEqualTo(state);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("CUE-02 / HU53: un archivado previo conserva el trabajo sin confirmar ni descartar")
    void cue02PreviouslyArchivedWorkIsPreserved(final boolean prepared) {
        final Fixture fixture = fixture(true);
        final UUID challenge = bindChallenge(fixture);
        edit(fixture, false);
        final UUID work = pending();
        if (prepared) {
            processor.process(work);
        }
        final String previousState = preparations.findById(work).orElseThrow().getStatus();
        new TransactionTemplate(transactions).executeWithoutResult(status ->
                owners.findById(challenge).orElseThrow().setDeactivatedAt(NOW));
        assertThatThrownBy(() -> processor.process(work)).isInstanceOf(ResponseStatusException.class);
        assertThat(preparations.findById(work).orElseThrow().getStatus()).isEqualTo(previousState);
        assertGrade(fixture, "90.00", 1);
        assertThat(eventCount("CHALLENGE_GRADE_RECTIFIED")).isZero();
        assertThatThrownBy(() -> new TransactionTemplate(transactions).executeWithoutResult(status ->
                processor.synchronize(evaluations.lockById(fixture.evaluationId()).orElseThrow())))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(preparations.findById(work).orElseThrow().getStatus()).isEqualTo(previousState);
    }

    @Test
    @DisplayName("CUE-02 / HU53: repetir bajo lock impide archivar si un control previo no vio la edicion")
    void cue02ArchivalWaitsForAcceptedRecalculation() throws Exception {
        final Fixture fixture = fixture(true);
        final UUID challenge = bindChallenge(fixture);
        assertThat(lifecycle.checkForEngine(challenge).allowed()).isTrue();
        final CountDownLatch recorded = new CountDownLatch(1);
        final CountDownLatch commit = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            final var edition = executor.submit(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
                edit(fixture, false);
                recorded.countDown();
                await(commit);
            }));
            await(recorded);
            final var archival = executor.submit(() -> lifecycle.deactivate(TestOrganizations.PRIMARY, challenge, TEACHER, NOW));
            try {
                assertThatThrownBy(() -> archival.get(150, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
            } finally {
                commit.countDown();
            }
            edition.get(30, TimeUnit.SECONDS);
            assertThatThrownBy(() -> archival.get(30, TimeUnit.SECONDS)).hasCauseInstanceOf(ResponseStatusException.class);
        }
        assertThat(owners.findById(challenge).orElseThrow().getDeactivatedAt()).isNull();
        drain();
        assertThat(lifecycle.checkForEngine(challenge).allowed()).isTrue();
        lifecycle.deactivate(TestOrganizations.PRIMARY, challenge, TEACHER, NOW);
        assertThat(owners.findById(challenge).orElseThrow().getDeactivatedAt()).isEqualTo(NOW);
        assertGrade(fixture, "30.00", 2);
    }

    private UUID bindChallenge(final Fixture fixture) {
        final UUID challenge = UUID.randomUUID();
        new TransactionTemplate(transactions).executeWithoutResult(status ->
                contents.findById(fixture.contentId()).orElseThrow().setChallengeId(challenge));
        owners.saveAndFlush(new ChallengeOwnerEntity(challenge, TestOrganizations.PRIMARY, TEACHER, NOW));
        return challenge;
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
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "3");
    }

    @AfterEach
    void cleanup() throws Exception {
        try (Connection connection = MigratedPostgres.asOwner(); Statement statement = connection.createStatement()) {
            statement.execute("UPDATE teoricos.items SET source_item_version_id = NULL, source_item_id = NULL");
            for (final String table : List.of("correction_history", "manual_correction", "outbox_event",
                    "grade_rectification", "evaluation_revision", "recalculation", "evaluation_item", "evaluation",
                    "draft_attempt", "content_items", "contents", "item_audit", "item_versions", "items")) {
                statement.execute("DELETE FROM teoricos." + table);
            }
        }
    }

    @Test
    @DisplayName("HU53-CA1: version, pedido y trabajos se confirman juntos o desaparecen juntos")
    void editionAndQueueShareTheTransaction() {
        final Fixture fixture = fixture(true);
        final int before = versionCount(fixture.itemId());
        assertThatThrownBy(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
            edit(fixture, false);
            assertThat(jobs.count()).isEqualTo(1);
            throw new IllegalStateException("rollback solicitado");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(jobs.count()).isZero();
        assertThat(preparations.count()).isZero();
        assertThat(versionCount(fixture.itemId())).isEqualTo(before);
        edit(fixture, false);
        assertThat(jobs.findAll()).singleElement().satisfies(job -> {
            assertThat(job.getActorId()).isEqualTo(TEACHER);
            assertThat(job.getAffectedCount()).isEqualTo(1);
        });
    }

    @Test
    @DisplayName("HU53-CA2, CI-70: preparar no cambia nota, detalle ni revision que lee el alumno")
    void readsThePreviousGradeWhilePreparing() {
        final Fixture fixture = fixture(true);
        edit(fixture, false);
        final UUID work = pending();
        processor.process(work);
        assertThat(preparations.findById(work).orElseThrow().getStatus()).isEqualTo(RevisionStatus.PREPARING);
        assertGrade(fixture, "90.00", 1);
        assertThat(evaluationService.result(STUDENT, fixture.deliveryId()).rectifiedAt()).isNull();
        assertThat(details.findByEvaluationId(fixture.evaluationId())).extracting(EvaluationItemEntity::getPointsObtained)
                .contains(new BigDecimal("60.00"), new BigDecimal("30.00"));
        processor.process(work);
        assertGrade(fixture, "30.00", 2);
        assertThat(evaluationService.result(STUDENT, fixture.deliveryId()).rectifiedAt()).isNotNull();
        assertThat(eventCount("CHALLENGE_GRADE_RECTIFIED")).isEqualTo(1);
    }

    @Test
    @DisplayName("HU53-CA3: dos workers y dos ediciones conservan dos revisiones sucesivas en orden")
    void concurrentWorkersPreserveOrderedChanges() throws Exception {
        final Fixture fixture = fixture(true);
        edit(fixture, false);
        edit(fixture, true);
        final List<UUID> work = preparations.findPending(TestOrganizations.PRIMARY, PageRequest.of(0, 10));
        final CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            final var second = executor.submit(() -> { await(start); processor.process(work.get(1)); });
            final var first = executor.submit(() -> {
                await(start);
                processor.process(work.getFirst());
                processor.process(work.getFirst());
            });
            start.countDown();
            first.get(30, TimeUnit.SECONDS);
            second.get(30, TimeUnit.SECONDS);
        }
        drain();
        assertGrade(fixture, "90.00", 3);
        assertThat(jdbc.queryForList("select new_grade from teoricos.grade_rectification "
                + "where evaluation_id = ? order by grade_revision", BigDecimal.class, fixture.evaluationId()))
                .containsExactly(new BigDecimal("30.00"), new BigDecimal("90.00"));
    }

    @Test
    @DisplayName("HU53-CA4: reprocesar el trabajo y repetir su huella no crea revisiones ni eventos")
    void replayIsIdempotent() {
        final Fixture fixture = fixture(true);
        edit(fixture, false);
        final UUID work = pending();
        drain();
        processor.process(work);
        processor.process(work);
        assertGrade(fixture, "30.00", 2);
        assertThat(eventCount("CHALLENGE_GRADE_RECTIFIED")).isEqualTo(1);
    }

    @Test
    @DisplayName("HU53 #4858: reiniciar el worker recupera una preparacion y no duplica")
    void resumesAfterPreparationWasCommitted() {
        final Fixture fixture = fixture(true);
        edit(fixture, false);
        processor.process(pending());
        final RecalculationWorker restarted = new RecalculationWorker(preparations, processor,
                new RecalculationSettings(10), jobs, organizations);
        restarted.runBatch();
        restarted.runBatch();
        assertGrade(fixture, "30.00", 2);
        assertThat(preparations.findPending(TestOrganizations.PRIMARY, PageRequest.of(0, 10))).isEmpty();
        assertThat(eventCount("CHALLENGE_GRADE_RECTIFIED")).isEqualTo(1);
    }

    @Test
    @DisplayName("HU53 B6: ultima correccion manual resuelve la cola y emite una sola primera nota vigente")
    void firstManualGradeUsesPendingCriterion() {
        final Fixture fixture = fixture(false);
        edit(fixture, false);
        manual.settle(TEACHER, fixture.correctionId(), new BigDecimal("30.00"), "primera nota");
        drain();
        assertGrade(fixture, "30.00", 1);
        assertThat(eventCount("CHALLENGE_CORRECTED")).isEqualTo(1);
        assertThat(eventCount("CHALLENGE_GRADE_RECTIFIED")).isZero();
    }

    @ParameterizedTest
    @CsvSource({"20.00,true", "60.00,true", "20.00,false", "60.00,false"})
    @DisplayName("HU53/HU91 B2: aceptar la sugerencia usa el maximo pendiente, con baja, suba y respuesta incorrecta")
    void teacherSuggestionUsesTheSynchronizedMaximum(final BigDecimal maximum, final boolean correct) {
        final Fixture fixture = fixture(false);
        suggest(fixture, correct);
        reweight(fixture, maximum);
        final BigDecimal expected = correct ? maximum : new BigDecimal("0.00");
        assertThat(manual.acceptSuggestion(TEACHER, fixture.correctionId()).pointsObtained()).isEqualByComparingTo(expected);
        assertSuggestionGrade(fixture, maximum, expected, TEACHER);
        manual.acceptSuggestion(TEACHER, fixture.correctionId());
        assertThat(jdbc.queryForObject("select count(*) from teoricos.correction_history where manual_correction_id = ?",
                Integer.class, fixture.correctionId())).isEqualTo(1);
    }

    @ParameterizedTest
    @CsvSource({"20.00,true", "60.00,true", "20.00,false", "60.00,false"})
    @DisplayName("HU53/HU96 B2: el finalizador asienta la sugerencia con el maximo vigente sin fallar ni repetir")
    void systemSuggestionUsesTheSynchronizedMaximum(final BigDecimal maximum, final boolean correct) {
        final Fixture fixture = fixture(false);
        suggest(fixture, correct);
        reweight(fixture, maximum);
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            final EvaluationEntity evaluation = evaluations.lockById(fixture.evaluationId()).orElseThrow();
            evaluation.setFinalizeAt(NOW);
            evaluation.setEngineDueAt(Instant.now().plusSeconds(3600));
            assertThat(finalizer.tryFinalize(evaluation, Instant.now())).isTrue();
            assertThat(finalizer.tryFinalize(evaluation, Instant.now())).isFalse();
        });
        assertSuggestionGrade(fixture, maximum, correct ? maximum : new BigDecimal("0.00"), ManualCorrectionService.SYSTEM_ACTOR);
    }

    private void suggest(final Fixture fixture, final boolean correct) {
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            final var correction = corrections.findById(fixture.correctionId()).orElseThrow();
            // D20: el asentado del sistema exige que la IA haya corregido (ai_outcome APPLIED), ademas del camino
            // con IA y needs_review false.
            correction.recordSuggestion(correct, "JUDGED_CONFIDENT", false,
                    "{\"correction_path\":\"AI\",\"needs_review\":false,\"ai_outcome\":\"APPLIED\"}", NOW);
        });
    }

    private void reweight(final Fixture fixture, final BigDecimal maximum) {
        points.updatePoints(TEACHER, fixture.contentId(), new UpdateContentPointsRequest(List.of(
                new QuestionPointsRequest(fixture.seenVersionId(), new BigDecimal("100.00").subtract(maximum)),
                new QuestionPointsRequest(fixture.manualVersionId(), maximum))));
    }

    private void assertSuggestionGrade(final Fixture fixture, final BigDecimal maximum, final BigDecimal expected,
                                       final String actor) {
        assertGrade(fixture, new BigDecimal("100.00").subtract(maximum).add(expected).toPlainString(), 1);
        assertThat(manualAuthor(fixture)).isEqualTo(actor);
        assertThat(jdbc.queryForObject("select new_points from teoricos.correction_history where manual_correction_id = ?",
                BigDecimal.class, fixture.correctionId())).isEqualByComparingTo(expected);
        assertThat(jdbc.queryForObject("select suggested_points from teoricos.correction_history where manual_correction_id = ?",
                BigDecimal.class, fixture.correctionId())).isEqualByComparingTo(expected);
        assertThat(eventCount("CHALLENGE_CORRECTED")).isEqualTo(1);
        assertThat(eventCount("CHALLENGE_GRADE_RECTIFIED")).isZero();
        assertThat(preparations.findUnfinished(fixture.evaluationId())).isEmpty();
    }

    @Test
    @DisplayName("HU53 B5: si el docente cambia durante la preparacion, se descarta sin perder su puntaje")
    void obsoletePreparationDoesNotOverwriteTeacher() {
        final Fixture fixture = fixture(true);
        edit(fixture, false);
        final UUID work = pending();
        processor.process(work);
        // Simula la carrera A6: usa el mismo bloqueo y deja una modificacion posterior a la preparacion.
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            evaluations.lockById(fixture.evaluationId()).orElseThrow();
            details.findByEvaluationId(fixture.evaluationId()).stream()
                    .filter(item -> item.getContentItemId().equals(fixture.manualItemId())).findFirst().orElseThrow()
                    .updateManualScore(new BigDecimal("20.00"));
        });
        processor.process(work);
        assertThat(preparations.findById(work).orElseThrow().getStatus()).isEqualTo(RevisionStatus.DISCARDED);
        drain();
        assertGrade(fixture, "20.00", 2);
        assertThat(manualAuthor(fixture)).isEqualTo(TEACHER);
    }

    @Test
    @DisplayName("HU53 B7: worker y cambio docente A6 serializan sin perder notas ni eventos")
    void workerRacesWithTeacherUpdate() throws Exception {
        final Fixture fixture = fixture(true);
        edit(fixture, false);
        final UUID work = pending();
        final CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            final var worker = executor.submit(() -> { await(start); processor.process(work); processor.process(work); });
            final var teacher = executor.submit(() -> {
                await(start);
                manual.settle(TEACHER, fixture.correctionId(), new BigDecimal("20.00"), "revisar respuesta");
            });
            start.countDown();
            worker.get(30, TimeUnit.SECONDS);
            teacher.get(30, TimeUnit.SECONDS);
        }
        drain();
        assertThat(evaluations.findById(fixture.evaluationId()).orElseThrow().getGrade()).isEqualByComparingTo("20.00");
        assertThat(manualAuthor(fixture)).isEqualTo(TEACHER);
        assertThat(eventCount("CHALLENGE_CORRECTED")).isEqualTo(1);
    }

    @Test
    @DisplayName("HU53 B5: un maximo menor no recorta el puntaje manual ni confirma una nota incompatible")
    void incompatibleManualScoreStaysUntouched() {
        final Fixture fixture = fixture(true);
        points.updatePoints(TEACHER, fixture.contentId(), new UpdateContentPointsRequest(List.of(
                new QuestionPointsRequest(fixture.seenVersionId(), new BigDecimal("80.00")),
                new QuestionPointsRequest(fixture.manualVersionId(), new BigDecimal("20.00")))));
        drain();
        assertGrade(fixture, "90.00", 1);
        assertThat(preparations.findAll()).singleElement().satisfies(preparation ->
                assertThat(preparation.getStatus()).isEqualTo(RevisionStatus.INCOMPATIBLE));
        assertThat(details.findByEvaluationId(fixture.evaluationId())).extracting(EvaluationItemEntity::getPointsObtained)
                .contains(new BigDecimal("30.00"));
        assertThat(eventCount("CHALLENGE_GRADE_RECTIFIED")).isZero();
        assertThat(jobs.refreshProgress()).isZero();
        assertThatThrownBy(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
            manual.settle(TEACHER, fixture.correctionId(), new BigDecimal("15.00"), "ajustar respuesta");
            throw new IllegalStateException("rollback de ambas rectificaciones");
        })).isInstanceOf(IllegalStateException.class);
        assertGrade(fixture, "90.00", 1);
        assertThat(eventCount("CHALLENGE_GRADE_RECTIFIED")).isZero();
        manual.settle(TEACHER, fixture.correctionId(), new BigDecimal("15.00"), "ajustar respuesta");
        assertThat(jobs.refreshProgress()).isEqualTo(1);
        assertThat(jobs.refreshProgress()).isZero();
        drain();
        assertGrade(fixture, "95.00", 3);
        assertThat(jdbc.queryForList("select origin from teoricos.grade_rectification where evaluation_id = ? order by grade_revision",
                String.class, fixture.evaluationId())).containsExactly("MANUAL_UPDATE", "RECALCULATION");
        assertThat(jdbc.queryForList("select reason from teoricos.grade_rectification where evaluation_id = ? order by grade_revision",
                String.class, fixture.evaluationId())).containsExactly("ajustar respuesta", "Cambio de ponderacion del cuestionario");
        assertThat(jdbc.queryForList("select new_grade from teoricos.grade_rectification where evaluation_id = ? order by grade_revision",
                BigDecimal.class, fixture.evaluationId())).containsExactly(new BigDecimal("75.00"), new BigDecimal("95.00"));
        assertThat(jdbc.queryForList("select actor_id from teoricos.grade_rectification where evaluation_id = ? order by grade_revision",
                String.class, fixture.evaluationId())).containsExactly(TEACHER, TEACHER);
        assertThat(eventCount("CHALLENGE_GRADE_RECTIFIED")).isEqualTo(2);
        assertThat(jdbc.queryForList("select payload -> 'payload' ->> 'reason' from teoricos.outbox_event "
                        + "where event_type = 'CHALLENGE_GRADE_RECTIFIED' order by (payload -> 'payload' ->> 'grade_revision')::int",
                String.class)).containsExactly("ajustar respuesta", "Cambio de ponderacion del cuestionario");
    }

    @Test
    @DisplayName("HU53 B6, CI-70: repetir una accion docente conserva el conflicto si su base no cambio")
    void unchangedConflictKeepsItsPreparation() {
        final Fixture fixture = fixture(true);
        reweight(fixture, new BigDecimal("20.00"));
        drain();
        final var original = preparations.findAll().getFirst();
        for (int repetition = 0; repetition < 2; repetition++) {
            manual.settle(TEACHER, fixture.correctionId(), new BigDecimal("30.00"), null);
        }
        assertThat(preparations.findAll()).singleElement().satisfies(candidate -> {
            assertThat(candidate.getId()).isEqualTo(original.getId());
            assertThat(candidate.getStatus()).isEqualTo(RevisionStatus.INCOMPATIBLE);
            assertThat(candidate.getBaseSnapshot()).isEqualTo(original.getBaseSnapshot());
            assertThat(candidate.getItemsSnapshot()).isEqualTo(original.getItemsSnapshot());
        });
        assertGrade(fixture, "90.00", 1);
        assertThat(eventCount("CHALLENGE_GRADE_RECTIFIED")).isZero();
        assertThat(jdbc.queryForObject("select count(*) from teoricos.correction_history where manual_correction_id = ?",
                Integer.class, fixture.correctionId())).isEqualTo(1);
    }

    @Test
    @DisplayName("HU53 B6, CI-70: el docente confirma la candidata preparada vigente sin descartarla")
    void teacherReusesThePreparedCandidate() {
        final Fixture fixture = fixture(true);
        edit(fixture, false);
        final UUID work = pending();
        processor.process(work);
        manual.settle(TEACHER, fixture.correctionId(), new BigDecimal("20.00"), "revisar respuesta");
        assertThat(preparations.findAll()).singleElement().satisfies(candidate -> {
            assertThat(candidate.getId()).isEqualTo(work);
            assertThat(candidate.getStatus()).isEqualTo(RevisionStatus.CONFIRMED);
        });
        assertGrade(fixture, "20.00", 3);
        assertThat(eventCount("CHALLENGE_GRADE_RECTIFIED")).isEqualTo(2);
        assertThat(jdbc.queryForList("select origin from teoricos.grade_rectification where evaluation_id = ? order by grade_revision",
                String.class, fixture.evaluationId())).containsExactly("RECALCULATION", "MANUAL_UPDATE");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("HU53 B5/B6, CI-70: cambiar solo la revision o solo el detalle invalida la candidata docente")
    void changedBaseReplacesTheConflict(final boolean revisionOnly) {
        final Fixture fixture = fixture(true);
        reweight(fixture, new BigDecimal("20.00"));
        drain();
        final var original = preparations.findAll().getFirst();
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            final EvaluationEntity evaluation = evaluations.lockById(fixture.evaluationId()).orElseThrow();
            // Aisla cada componente de la base para que ninguno pueda omitirse al detectar obsolescencia.
            if (revisionOnly) {
                evaluation.setGradeRevision(evaluation.getGradeRevision() + 1);
            } else {
                details.findByEvaluationId(evaluation.getId()).stream()
                        .filter(item -> item.getContentItemId().equals(fixture.manualItemId())).findFirst().orElseThrow()
                        .updateManualScore(new BigDecimal("25.00"));
            }
            processor.synchronize(evaluation);
        });
        assertThat(preparations.count()).isEqualTo(2);
        assertThat(preparations.findById(original.getId()).orElseThrow().getStatus()).isEqualTo(RevisionStatus.DISCARDED);
        assertThat(preparations.findUnfinished(fixture.evaluationId())).singleElement().satisfies(candidate -> {
            assertThat(candidate.getId()).isNotEqualTo(original.getId());
            assertThat(candidate.getStatus()).isEqualTo(RevisionStatus.INCOMPATIBLE);
            assertThat(candidate.getBaseGradeRevision()).isEqualTo(revisionOnly ? 2 : 1);
            if (revisionOnly) {
                assertThat(candidate.getBaseSnapshot()).isEqualTo(original.getBaseSnapshot());
            } else {
                assertThat(candidate.getBaseSnapshot()).isNotEqualTo(original.getBaseSnapshot());
            }
        });
        assertThat(eventCount("CHALLENGE_GRADE_RECTIFIED")).isZero();
    }

    @Test
    @DisplayName("HU53 B6, CI-70: dos ediciones en cola conservan la version vista y permiten corregir")
    void teacherCorrectionProcessesBothQueuedEdits() {
        final Fixture fixture = fixture(true);
        edit(fixture, false);
        edit(fixture, true);
        manual.settle(TEACHER, fixture.correctionId(), new BigDecimal("20.00"), "revisar respuesta");
        assertGrade(fixture, "80.00", 4);
        assertThat(preparations.findUnfinished(fixture.evaluationId())).isEmpty();
        assertThat(jdbc.queryForObject("select ci.item_version_id from teoricos.content_items ci "
                        + "join teoricos.item_versions iv on iv.id = ci.item_version_id where ci.content_id = ? and iv.item_id = ?",
                Long.class, fixture.contentId(), fixture.itemId())).isEqualTo(fixture.seenVersionId());
        assertThat(jdbc.queryForList("select origin from teoricos.grade_rectification where evaluation_id = ? order by grade_revision",
                String.class, fixture.evaluationId())).containsExactly("RECALCULATION", "RECALCULATION", "MANUAL_UPDATE");
        assertThat(eventCount("CHALLENGE_GRADE_RECTIFIED")).isEqualTo(3);
    }

    @Test
    @DisplayName("HU53, CI-70/CI-75: los conflictos propios muestran el maximo pendiente y desaparecen al resolverlos")
    void conflictsAreDiscoverableOnlyByTheirTeacher() {
        final Fixture fixture = fixture(true);
        reweight(fixture, new BigDecimal("20.00"));
        drain();
        reweight(fixture, new BigDecimal("10.00"));
        drain();
        assertThat(conflicts.conflicts(TestOrganizations.PRIMARY, "otro profesor")).isEmpty();
        assertThat(conflicts.conflicts(TestOrganizations.OTHER, TEACHER))
                .as("HU112: el mismo profesor en otra organizacion no ve estos conflictos").isEmpty();
        assertThat(conflicts.conflicts(TestOrganizations.PRIMARY, TEACHER)).singleElement().satisfies(conflict -> {
            assertThat(conflict.correctionId()).isEqualTo(fixture.correctionId());
            assertThat(conflict.statement()).isEqualTo("Explicar");
            assertThat(conflict.pointsObtained()).isEqualByComparingTo("30.00");
            assertThat(conflict.currentPoints()).isEqualByComparingTo("40.00");
            assertThat(conflict.pendingPoints()).isEqualByComparingTo("10.00");
        });
        assertThatThrownBy(() -> new TransactionTemplate(transactions).executeWithoutResult(status ->
                processor.requireCompatible(evaluations.lockById(fixture.evaluationId()).orElseThrow())))
                .isInstanceOfSatisfying(TheoryException.class, failure -> {
                    assertThat(failure.code()).isEqualTo(TheoryErrorCode.THEORY_RECALCULATION_MANUAL_REVIEW_REQUIRED);
                    assertThat(failure.params()).containsEntry("contentItemIds", List.of(fixture.manualItemId()));
                });
        manual.settle(TEACHER, fixture.correctionId(), new BigDecimal("5.00"), "resolver puntaje");
        assertThat(conflicts.conflicts(TestOrganizations.PRIMARY, TEACHER)).isEmpty();
        assertGrade(fixture, "95.00", 4);
    }

    @ParameterizedTest
    @ValueSource(strings = {"manual_correction", "evaluation_item", "evaluation", "content_items", "contents", "evaluation_revision"})
    @DisplayName("HU53/HU20: los conflictos excluyen la baja logica de todas las tablas que cruzan")
    void conflictsExcludeSoftDeletedData(final String table) {
        final Fixture fixture = fixture(true);
        reweight(fixture, new BigDecimal("20.00"));
        drain();
        assertThat(conflicts.conflicts(TestOrganizations.PRIMARY, TEACHER)).hasSize(1);
        jdbc.update("update teoricos." + table + " set deleted_at = ?", Timestamp.from(NOW));
        assertThat(conflicts.conflicts(TestOrganizations.PRIMARY, TEACHER)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"engine_expired_at", "engine_rejected_at"})
    @DisplayName("HU53: los cierres excepcionales dejan de aparecer como conflictos a corregir")
    void conflictsExcludeExceptionalClosures(final String column) {
        final Fixture fixture = fixture(true);
        reweight(fixture, new BigDecimal("20.00"));
        drain();
        jdbc.update("update teoricos.evaluation set " + column + " = ? where id = ?", Timestamp.from(NOW), fixture.evaluationId());
        assertThat(conflicts.conflicts(TestOrganizations.PRIMARY, TEACHER)).isEmpty();
    }

    @Test
    @DisplayName("HU53 rollback: nota, auditoria, evento y estado del trabajo se revierten juntos")
    void confirmationRollsBackTogether() {
        final Fixture fixture = fixture(true);
        edit(fixture, false);
        assertThatThrownBy(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
            processor.synchronize(evaluations.lockById(fixture.evaluationId()).orElseThrow());
            throw new IllegalStateException("fallo despues de confirmar");
        })).isInstanceOf(IllegalStateException.class);
        assertGrade(fixture, "90.00", 1);
        assertThat(eventCount("CHALLENGE_GRADE_RECTIFIED")).isZero();
        assertThat(preparations.findAll()).singleElement().satisfies(preparation ->
                assertThat(preparation.getStatus()).isEqualTo(RevisionStatus.PENDING));
        drain();
        assertGrade(fixture, "30.00", 2);
    }

    @Test
    @DisplayName("HU53 #4852: no toca entregas vacias ni las que no respondieron la pregunta editada")
    void scopeExcludesEmptyAndUnanswered() {
        final Fixture fixture = fixture(true);
        jdbc.update("update teoricos.evaluation set answers_snapshot = '[]'::jsonb where id = ?", fixture.evaluationId());
        edit(fixture, false);
        assertThat(jobs.findAll()).singleElement().satisfies(job -> assertThat(job.getAffectedCount()).isZero());
        assertThat(preparations.count()).isZero();
        final RecalculationWorker worker = new RecalculationWorker(preparations, processor,
                new RecalculationSettings(10), jobs, organizations);
        worker.runBatch();
        assertThat(jobs.findAll().getFirst().getStatus()).isEqualTo("COMPLETED");
        assertThat(jobs.refreshProgress()).isZero();
    }

    @Test
    @DisplayName("HU53 #4852: responder otra pregunta no incorpora la entrega al cambio de clave")
    void scopeExcludesAnUnansweredEditedQuestion() {
        final Fixture fixture = fixture(true);
        jdbc.update("update teoricos.evaluation set answers_snapshot = ?::jsonb where id = ?",
                "[{\"item_version_id\":" + fixture.manualVersionId() + ",\"response\":{\"answer\":\"texto\"}}]",
                fixture.evaluationId());
        edit(fixture, false);
        assertThat(jobs.findAll()).singleElement().satisfies(job -> assertThat(job.getAffectedCount()).isZero());
        assertThat(preparations.count()).isZero();
    }

    @Test
    @DisplayName("HU53 #4852: ponderacion incluye todas las entregas no vacias y conserva el manual")
    void pointChangesAffectTheWholeContent() {
        final Fixture fixture = fixture(true);
        points.updatePoints(TEACHER, fixture.contentId(), new UpdateContentPointsRequest(List.of(
                new QuestionPointsRequest(fixture.seenVersionId(), new BigDecimal("70.00")),
                new QuestionPointsRequest(fixture.manualVersionId(), new BigDecimal("30.00")))));
        drain();
        assertGrade(fixture, "100.00", 2);
        assertThat(manualAuthor(fixture)).isEqualTo(TEACHER);
    }

    @Test
    @DisplayName("HU53 / HU54: criterio distinto con igual total actualiza huella sin rectificacion")
    void unchangedTotalHasNoAcademicRevision() {
        final Fixture fixture = fixture(true);
        jdbc.update("update teoricos.evaluation set answers_snapshot = ?::jsonb, grade = 30 where id = ?",
                "[{\"item_version_id\":" + fixture.seenVersionId() + ",\"response\":{}}]", fixture.evaluationId());
        jdbc.update("update teoricos.evaluation_item set points_obtained = 0 "
                + "where evaluation_id = ? and content_item_id <> ?", fixture.evaluationId(), fixture.manualItemId());
        edit(fixture, false);
        drain();
        assertGrade(fixture, "30.00", 1);
        assertThat(evaluations.findById(fixture.evaluationId()).orElseThrow().getCriterionFingerprint()).isNotBlank();
        assertThat(eventCount("CHALLENGE_GRADE_RECTIFIED")).isZero();
    }

    @Test
    @DisplayName("HU53 rendimiento: 2000 evaluaciones en menos de cinco minutos, por transacciones individuales")
    void recalculatesTwoThousandEvaluationsWithinFiveMinutes() {
        final Fixture fixture = fixture(true);
        jdbc.update("insert into teoricos.evaluation (id, delivery_id, content_id, content_version, status, "
                + "correction, grade, created_at, closed_at, answers_snapshot) "
                + "select gen_random_uuid(), gen_random_uuid(), content_id, content_version, status, correction, "
                + "grade, created_at, closed_at, answers_snapshot from teoricos.evaluation "
                + "cross join generate_series(1, 1999) where id = ?", fixture.evaluationId());
        jdbc.update("insert into teoricos.evaluation_item (evaluation_id, content_item_id, points_assigned, "
                + "points_obtained, status) select e.id, ei.content_item_id, ei.points_assigned, ei.points_obtained, "
                + "ei.status from teoricos.evaluation e cross join teoricos.evaluation_item ei "
                + "where e.content_id = ? and e.id <> ? and ei.evaluation_id = ?",
                fixture.contentId(), fixture.evaluationId(), fixture.evaluationId());
        final long start = System.nanoTime();
        edit(fixture, false);
        final Duration editionElapsed = Duration.ofNanos(System.nanoTime() - start);
        assertThat(preparations.count()).isEqualTo(2000);
        final RecalculationWorker worker = new RecalculationWorker(preparations, processor,
                new RecalculationSettings(100), jobs, organizations);
        for (int batch = 0; batch < 30 && !preparations.findPending(TestOrganizations.PRIMARY, PageRequest.of(0, 1)).isEmpty(); batch++) {
            worker.runBatch();
        }
        final Duration elapsed = Duration.ofNanos(System.nanoTime() - start);
        assertThat(preparations.findPending(TestOrganizations.PRIMARY, PageRequest.of(0, 1))).isEmpty();
        assertThat(eventCount("CHALLENGE_GRADE_RECTIFIED")).isEqualTo(2000);
        assertThat(jdbc.queryForObject("select count(*) from teoricos.evaluation "
                + "where content_id = ? and grade = 30 and grade_revision = 2", Integer.class, fixture.contentId()))
                .isEqualTo(2000);
        assertThat(elapsed).isLessThan(Duration.ofMinutes(5));
        System.out.println("HU53: guardar edicion y encolar 2000 evaluaciones en " + editionElapsed.toMillis()
                + " ms; recalculo completo en " + elapsed.toMillis() + " ms");
    }

    @Test
    @DisplayName("HU53-CA4, CI-71: otra fila con la huella ya aplicada no rectifica de nuevo")
    void fingerprintSkipsAnAlreadyAppliedCriterion() {
        final Fixture fixture = fixture(true);
        edit(fixture, false);
        drain();
        final var first = jobs.findAll().getFirst();
        new TransactionTemplate(transactions).executeWithoutResult(status -> recorder.record(
                new RecalculationRequired(fixture.itemId(), fixture.seenVersionId(), first.getNewVersionId(),
                        TEACHER, "reintentar criterio", Instant.now())));
        drain();
        assertThat(jobs.count()).isEqualTo(2);
        assertGrade(fixture, "30.00", 2);
        assertThat(eventCount("CHALLENGE_GRADE_RECTIFIED")).isEqualTo(1);
    }

    @Test
    @DisplayName("HU53 #4850, CI-70: PostgreSQL impide dos preparaciones abiertas para la misma entrega")
    void onlyOnePreparationCanBeOpen() {
        final Fixture fixture = fixture(true);
        edit(fixture, false);
        edit(fixture, true);
        final List<UUID> work = preparations.findPending(TestOrganizations.PRIMARY, PageRequest.of(0, 10));
        processor.process(work.getFirst());
        assertThatThrownBy(() -> jdbc.update("update teoricos.evaluation_revision set status = 'PREPARING' where id = ?",
                work.get(1))).hasStackTraceContaining("uq_evaluation_revision_preparing");
    }

    @Test
    @DisplayName("HU53 BDD2: cambiar dos preguntas conserva ambos cambios y sus revisiones en orden")
    void twoDifferentEditedQuestionsBothReachTheFinalGrade() {
        final Fixture fixture = fixture(true);
        final Long secondItem = new TransactionTemplate(transactions).execute(status -> {
            final ItemEntity original = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, NOW);
            original.addVersion("Segunda", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", NOW);
            final ItemEntity copy = items.saveAndFlush(ItemEntity.copyOf(
                    items.saveAndFlush(original).getLatestVersion(), TEACHER, NOW));
            final var content = contents.findById(fixture.contentId()).orElseThrow();
            content.getItems().getFirst().setPoints(new BigDecimal("20.00"));
            content.addItem(copy.getLatestVersion(), 3, new BigDecimal("40.00"));
            final var saved = contents.saveAndFlush(content);
            final Long extraId = saved.getItems().stream().filter(item -> item.getOrder() == 3)
                    .findFirst().orElseThrow().getId();
            final var evaluation = evaluations.findById(fixture.evaluationId()).orElseThrow();
            details.findByEvaluationId(evaluation.getId()).stream()
                    .filter(item -> !item.getContentItemId().equals(fixture.manualItemId())).findFirst().orElseThrow()
                    .applyRecalculatedScore(new BigDecimal("20.00"), new BigDecimal("20.00"));
            details.save(new EvaluationItemEntity(evaluation.getId(), extraId,
                    new BigDecimal("40.00"), new BigDecimal("40.00")));
            evaluation.setAnswersSnapshot(evaluation.getAnswersSnapshot().replaceFirst("]$", ","
                    + "{\"item_version_id\":" + copy.getLatestVersion().getId() + ",\"response\":{\"value\":true}}]"));
            return copy.getId();
        });
        edit(fixture, false);
        itemService.updateItem(TestOrganizations.PRIMARY, secondItem, ItemRequestDto.builder().statement("Segunda").type(ItemType.TRUE_FALSE)
                .payload(mapper.readTree("{}")).criterion(mapper.readTree("{\"correct_value\":false}"))
                .reason("segunda clave").recalculationConfirmed(true).build(), TEACHER);
        drain();
        assertGrade(fixture, "30.00", 3);
        assertThat(jdbc.queryForList("select new_grade from teoricos.grade_rectification "
                + "where evaluation_id = ? order by grade_revision", BigDecimal.class, fixture.evaluationId()))
                .containsExactly(new BigDecimal("70.00"), new BigDecimal("30.00"));
    }

    @Test
    @DisplayName("HU53 #4852: una entrega concurrente entra en la cola o usa el criterio nuevo")
    void aConcurrentDeliveryCannotFallOutsideTheRecalculation() throws Exception {
        final Fixture fixture = fixture(true);
        final UUID delivery = UUID.randomUUID();
        final DraftAttemptEntity original = drafts.findByDeliveryId(fixture.deliveryId()).orElseThrow();
        drafts.saveAndFlush(DraftAttemptEntity.builder().correctionDeadlineHours(72).deliveryId(delivery).contentId(fixture.contentId())
                .studentId(STUDENT).presentedVersions(original.getPresentedVersions()).answers(original.getAnswers())
                .closed(false).createdAt(NOW).updatedAt(NOW).build());
        final CountDownLatch gradingLocked = new CountDownLatch(1);
        final CountDownLatch allowCommit = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            final var submission = executor.submit(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
                contents.lockForGrading(fixture.contentId()).orElseThrow();
                gradingLocked.countDown();
                await(allowCommit);
                evaluationService.dispatch(new ClosureDispatchRequest(delivery, null, new ContentBindingDto(fixture.contentId(), 1)));
            }));
            await(gradingLocked);
            final var edition = executor.submit(() -> edit(fixture, false));
            try {
                assertThatThrownBy(() -> edition.get(150, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
            } finally {
                allowCommit.countDown();
            }
            submission.get(30, TimeUnit.SECONDS);
            edition.get(30, TimeUnit.SECONDS);
        }
        assertThat(jobs.findAll()).singleElement().satisfies(job -> assertThat(job.getAffectedCount()).isEqualTo(2));
        drain();
        final EvaluationEntity evaluation = evaluations.findByDeliveryId(delivery).orElseThrow();
        assertThat(details.findByEvaluationId(evaluation.getId())).extracting(EvaluationItemEntity::getPointsObtained)
                .contains(BigDecimal.ZERO.setScale(2));
        assertThat(evaluation.getGradeRevision()).isEqualTo(1);
    }

    @Test
    @DisplayName("HU53 B6: volver a un criterio compatible descarta conflictos viejos y permite la confirmacion manual")
    void aLaterCompatibleCriterionResolvesAnEarlierConflict() {
        final Fixture fixture = fixture(true);
        for (int cycle = 0; cycle < 2; cycle++) {
            points.updatePoints(TEACHER, fixture.contentId(), new UpdateContentPointsRequest(List.of(
                    new QuestionPointsRequest(fixture.seenVersionId(), new BigDecimal("80.00")),
                    new QuestionPointsRequest(fixture.manualVersionId(), new BigDecimal("20.00")))));
            drain();
            points.updatePoints(TEACHER, fixture.contentId(), new UpdateContentPointsRequest(List.of(
                    new QuestionPointsRequest(fixture.seenVersionId(), new BigDecimal("60.00")),
                    new QuestionPointsRequest(fixture.manualVersionId(), new BigDecimal("40.00")))));
            new TransactionTemplate(transactions).executeWithoutResult(status -> {
                final EvaluationEntity evaluation = evaluations.lockById(fixture.evaluationId()).orElseThrow();
                processor.synchronize(evaluation);
                processor.requireCompatible(evaluation);
            });
            assertThat(preparations.findUnfinished(fixture.evaluationId())).isEmpty();
            assertGrade(fixture, "90.00", 1);
        }
        assertThat(eventCount("CHALLENGE_GRADE_RECTIFIED")).isZero();
    }

    private Fixture fixture(final boolean settled) {
        final ItemEntity bank = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, NOW);
        bank.addVersion("Verdadero o falso", ItemType.TRUE_FALSE, "{}",
                "{\"correct_value\":true}", NOW);
        final ItemVersionEntity source = items.saveAndFlush(bank).getLatestVersion();
        final ItemEntity copy = items.saveAndFlush(ItemEntity.copyOf(source, TEACHER, NOW));
        final ItemVersionEntity objective = copy.getLatestVersion();
        final ItemEntity open = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, NOW);
        open.addVersion("Explicar", ItemType.OPEN_ANSWER,
                "{\"instructions\":\"Explicar\"}", "{\"rubric\":\"Justificar\"}", NOW);
        final ItemVersionEntity manualVersion = items.saveAndFlush(open).getLatestVersion();
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), TEACHER, NOW);
        content.setCorrection(CorrectionMode.DEFERRED);
        content.setTotalPoints(new BigDecimal("100.00"));
        content.addItem(objective, 1, new BigDecimal("60.00"));
        content.addItem(manualVersion, 2, new BigDecimal("40.00"));
        final ContentEntity saved = contents.saveAndFlush(content);
        final UUID deliveryId = UUID.randomUUID();
        drafts.saveAndFlush(DraftAttemptEntity.builder().correctionDeadlineHours(72).deliveryId(deliveryId).contentId(content.getId())
                .studentId(STUDENT).presentedVersions(List.of(objective.getId(), manualVersion.getId()).toString())
                .answers("[{\"item_version_id\":" + objective.getId() + ",\"response\":{\"value\":true}},"
                        + "{\"item_version_id\":" + manualVersion.getId() + ",\"response\":{\"answer\":\"respuesta\"}}]")
                .closed(false).createdAt(NOW).updatedAt(NOW).build());
        evaluationService.dispatch(new ClosureDispatchRequest(deliveryId, null, new ContentBindingDto(content.getId(), 1)));
        final EvaluationEntity evaluation = evaluations.findByDeliveryId(deliveryId).orElseThrow();
        final UUID correctionId = jdbc.queryForObject("select mc.id from teoricos.manual_correction mc "
                + "join teoricos.evaluation_item ei on ei.id = mc.evaluation_item_id where ei.evaluation_id = ?",
                UUID.class, evaluation.getId());
        if (settled) {
            manual.settle(TEACHER, correctionId, new BigDecimal("30.00"), "primera nota");
        }
        return new Fixture(saved.getId(), copy.getId(), objective.getId(), manualVersion.getId(),
                saved.getItems().get(1).getId(), evaluation.getId(), deliveryId, correctionId);
    }

    @Test
    @DisplayName("Decision del usuario 2026-10-25 / CI-70: el worker HU53 preserva una corta rectificada por el profesor")
    void userDecision20261025WorkerPreservesTheTeacherScore() {
        final ShortFixture fixture = shortFixture();
        final var automatic = manual.settled(TestOrganizations.PRIMARY, TEACHER, fixture.contentId()).getFirst();
        assertThat(automatic.gradedBy()).isEqualTo("AUTO");
        assertThat(automatic.correctionId().version()).isEqualTo(4);
        final long correctionCount = corrections.count();
        assertThat(manual.settled(TestOrganizations.PRIMARY, TEACHER, fixture.contentId())).containsExactly(automatic);
        assertThat(corrections.count()).isEqualTo(correctionCount);
        assertThat(manual.pending(TestOrganizations.PRIMARY, TEACHER)).isEmpty();

        manual.settle(TEACHER, fixture.correctionId(), new BigDecimal("30.00"), "Revision docente de respuesta corta");
        editShort(fixture);
        drain();

        final var detail = shortDetail(fixture);
        assertThat(detail.getPointsObtained()).isEqualByComparingTo("30.00");
        assertThat(detail.isTeacherScoreFixed()).isTrue();
        assertThat(manual.settled(TestOrganizations.PRIMARY, TEACHER, fixture.contentId())).singleElement().satisfies(row -> {
            assertThat(row.questionType()).isEqualTo(ItemType.SHORT_ANSWER);
            assertThat(row.gradedBy()).isEqualTo("TEACHER");
            assertThat(row.suggestion()).isNull();
        });
        assertThat(evaluations.findById(fixture.evaluationId()).orElseThrow().getGrade()).isEqualByComparingTo("70.00");
        assertThat(preparations.findUnfinished(fixture.evaluationId())).isEmpty();
        assertThat(eventCount("CHALLENGE_GRADE_RECTIFIED")).isEqualTo(1);
        assertThat(manual.history(TEACHER, false, fixture.correctionId())).hasSize(1);
    }

    @Test
    @DisplayName("CI-75 / HU53: una corta rectificada en masa queda preservada ante un recalculo HU53")
    void shortAnswerRectifiedInBulkIsPreservedOnRecalculation() {
        final ShortFixture fixture = shortFixture();
        assertThat(manual.pending(TestOrganizations.PRIMARY, TEACHER)).isEmpty();

        final var response = bulkRectifications.bulkRectify(TestOrganizations.PRIMARY, TEACHER, new BulkRectifyRequest(
                fixture.contentId(), fixture.questionId(), List.of(fixture.correctionId()),
                BulkRectifyMode.POINTS, new BigDecimal("30.00"), "Rectificacion masiva de respuesta corta"));
        assertThat(response.updated()).isEqualTo(1);

        editShort(fixture);
        drain();

        final var detail = shortDetail(fixture);
        assertThat(detail.getPointsObtained()).isEqualByComparingTo("30.00");
        assertThat(detail.isTeacherScoreFixed()).isTrue();
        assertThat(manual.settled(TestOrganizations.PRIMARY, TEACHER, fixture.contentId())).singleElement().satisfies(row -> {
            assertThat(row.questionType()).isEqualTo(ItemType.SHORT_ANSWER);
            assertThat(row.gradedBy()).isEqualTo("TEACHER");
            assertThat(row.suggestion()).isNull();
        });
        assertThat(evaluations.findById(fixture.evaluationId()).orElseThrow().getGrade()).isEqualByComparingTo("70.00");
        assertThat(preparations.findUnfinished(fixture.evaluationId())).isEmpty();
        assertThat(eventCount("CHALLENGE_GRADE_RECTIFIED")).isEqualTo(1);
        assertThat(manual.history(TEACHER, false, fixture.correctionId())).hasSize(1);
    }

    @Test
    @DisplayName("D-J: una rectificacion masiva sin motivo usa el texto estandar en el asiento y el evento")
    void bulkRectificationWithoutReasonStoresTheStandardReason() {
        final ShortFixture fixture = shortFixture();
        final var response = bulkRectifications.bulkRectify(TestOrganizations.PRIMARY, TEACHER, new BulkRectifyRequest(
                fixture.contentId(), fixture.questionId(), List.of(fixture.correctionId()),
                BulkRectifyMode.POINTS, new BigDecimal("30.00"), null));
        assertThat(response.updated()).isEqualTo(1);

        final String rectificationReason = jdbc.queryForObject(
                "SELECT reason FROM teoricos.grade_rectification WHERE evaluation_id = ? ORDER BY grade_revision DESC LIMIT 1",
                String.class, fixture.evaluationId());
        assertThat(rectificationReason).isEqualTo(CorrectionReasons.DEFAULT_MANUAL_REASON);

        final String eventPayload = jdbc.queryForObject(
                "SELECT payload FROM teoricos.outbox_event WHERE aggregate_type = 'EVALUATION' AND aggregate_id = ? "
                        + "AND event_type = 'CHALLENGE_GRADE_RECTIFIED' ORDER BY created_at DESC LIMIT 1",
                String.class, fixture.evaluationId().toString());
        final JsonNode payload = mapper.readTree(eventPayload);
        assertThat(payload.path("payload").path("reason").asText())
                .isEqualTo(CorrectionReasons.DEFAULT_MANUAL_REASON);
    }

    @Test
    @DisplayName("Decision del usuario 2026-10-25: una corta existente sin marca sigue recalculandose automaticamente")
    void userDecision20261025UnmarkedDeliveryStillRecalculates() {
        final ShortFixture fixture = shortFixture();
        assertThat(shortDetail(fixture).isTeacherScoreFixed()).isFalse();

        editShort(fixture);
        drain();

        assertThat(shortDetail(fixture).getPointsObtained()).isEqualByComparingTo("0.00");
        assertThat(shortDetail(fixture).isTeacherScoreFixed()).isFalse();
        assertThat(evaluations.findById(fixture.evaluationId()).orElseThrow().getGrade()).isEqualByComparingTo("40.00");
        assertThat(manual.settled(TestOrganizations.PRIMARY, TEACHER, fixture.contentId()).getFirst().gradedBy()).isEqualTo("AUTO");
    }

    @Test
    @DisplayName("Decision del usuario 2026-10-25: una corta fijada solo queda INCOMPATIBLE si supera el maximo nuevo")
    void userDecision20261025OnlyAnExceededMaximumIsIncompatible() {
        final ShortFixture fixture = shortFixture();
        manual.settle(TEACHER, fixture.correctionId(), new BigDecimal("30.00"), "Revision docente de respuesta corta");
        points.updatePoints(TEACHER, fixture.contentId(), new UpdateContentPointsRequest(List.of(
                new QuestionPointsRequest(fixture.seenVersionId(), new BigDecimal("20.00")),
                new QuestionPointsRequest(fixture.otherVersionId(), new BigDecimal("80.00")))));
        drain();
        assertThat(preparations.findUnfinished(fixture.evaluationId())).singleElement()
                .satisfies(work -> assertThat(work.getStatus()).isEqualTo(RevisionStatus.INCOMPATIBLE));
        assertThat(shortDetail(fixture).getPointsObtained()).isEqualByComparingTo("30.00");
        assertThat(conflicts.conflicts(TestOrganizations.PRIMARY, TEACHER)).singleElement()
                .satisfies(row -> assertThat(row.correctionId()).isEqualTo(fixture.correctionId()));

        points.updatePoints(TEACHER, fixture.contentId(), new UpdateContentPointsRequest(List.of(
                new QuestionPointsRequest(fixture.seenVersionId(), new BigDecimal("40.00")),
                new QuestionPointsRequest(fixture.otherVersionId(), new BigDecimal("60.00")))));
        drain();
        assertThat(preparations.findUnfinished(fixture.evaluationId())).isEmpty();
        assertThat(shortDetail(fixture).getPointsObtained()).isEqualByComparingTo("30.00");
        assertThat(evaluations.findById(fixture.evaluationId()).orElseThrow().getGrade()).isEqualByComparingTo("90.00");
    }

    private ShortFixture shortFixture() {
        final ItemEntity bank = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, NOW);
        bank.addVersion("Nombrar la estructura", ItemType.SHORT_ANSWER, "{}", "{\"answers\":[\"pila\"]}", NOW);
        final ItemEntity copy = items.saveAndFlush(ItemEntity.copyOf(items.saveAndFlush(bank).getLatestVersion(), TEACHER, NOW));
        final var version = copy.getLatestVersion();
        final ItemEntity other = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, NOW);
        other.addVersion("Verdadero o falso", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", NOW);
        final var otherVersion = items.saveAndFlush(other).getLatestVersion();
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), TEACHER, NOW);
        content.setCorrection(CorrectionMode.IMMEDIATE);
        content.setTotalPoints(new BigDecimal("100.00"));
        content.addItem(version, 1, new BigDecimal("60.00"));
        content.addItem(otherVersion, 2, new BigDecimal("40.00"));
        contents.saveAndFlush(content);
        final UUID delivery = UUID.randomUUID();
        drafts.saveAndFlush(DraftAttemptEntity.builder().correctionDeadlineHours(72).deliveryId(delivery).contentId(content.getId())
                .studentId(STUDENT).presentedVersions(List.of(version.getId(), otherVersion.getId()).toString())
                .answers("[{\"item_version_id\":" + version.getId() + ",\"response\":{\"answer\":\"pila\"}},"
                        + "{\"item_version_id\":" + otherVersion.getId() + ",\"response\":{\"value\":true}}]")
                .closed(false).createdAt(NOW).updatedAt(NOW).build());
        evaluationService.dispatch(new ClosureDispatchRequest(delivery, null, new ContentBindingDto(content.getId(), 1)));
        final var evaluation = evaluations.findByDeliveryId(delivery).orElseThrow();
        final var correction = manual.settled(TestOrganizations.PRIMARY, TEACHER, content.getId()).getFirst();
        return new ShortFixture(content.getId(), copy.getId(), correction.questionId(), version.getId(), otherVersion.getId(),
                evaluation.getId(), correction.correctionId());
    }

    private EvaluationItemEntity shortDetail(final ShortFixture fixture) {
        final Long question = jdbc.queryForObject("SELECT id FROM teoricos.content_items WHERE content_id = ? AND item_version_id = ?",
                Long.class, fixture.contentId(), fixture.seenVersionId());
        return details.findByEvaluationId(fixture.evaluationId()).stream()
                .filter(item -> item.getContentItemId().equals(question)).findFirst().orElseThrow();
    }

    private void editShort(final ShortFixture fixture) {
        itemService.updateItem(TestOrganizations.PRIMARY, fixture.itemId(), ItemRequestDto.builder().statement("Nombrar la estructura")
                .type(ItemType.SHORT_ANSWER).payload(mapper.readTree("{}"))
                .criterion(mapper.readTree("{\"answers\":[\"cola\"]}")).reason("Corregir clave de respuesta corta")
                .recalculationConfirmed(true).build(), TEACHER);
    }

    private record ShortFixture(UUID contentId, Long itemId, Long questionId, Long seenVersionId, Long otherVersionId,
                                UUID evaluationId, UUID correctionId) {
    }

    private void edit(final Fixture fixture, final boolean correct) {
        itemService.updateItem(TestOrganizations.PRIMARY, fixture.itemId(), ItemRequestDto.builder().statement("Verdadero o falso")
                .type(ItemType.TRUE_FALSE).payload(mapper.readTree("{}"))
                .criterion(mapper.readTree("{\"correct_value\":" + correct + "}")).reason("revisar criterio")
                // HU51: el profesor ya confirmo el impacto; sin esto el PUT de un recalculo da 428.
                .recalculationConfirmed(true).build(), TEACHER);
    }

    private void drain() {
        final RecalculationWorker worker = new RecalculationWorker(preparations, processor,
                new RecalculationSettings(100), jobs, organizations);
        for (int i = 0; i < 5 && !preparations.findPending(TestOrganizations.PRIMARY, PageRequest.of(0, 100)).isEmpty(); i++) {
            worker.runBatch();
        }
    }

    private UUID pending() {
        return preparations.findPending(TestOrganizations.PRIMARY, PageRequest.of(0, 1)).getFirst();
    }

    private int versionCount(final Long itemId) {
        return jdbc.queryForObject("select count(*) from teoricos.item_versions where item_id = ?", Integer.class, itemId);
    }

    private int eventCount(final String type) {
        return jdbc.queryForObject("select count(*) from teoricos.outbox_event where event_type = ?", Integer.class, type);
    }

    private String manualAuthor(final Fixture fixture) {
        return jdbc.queryForObject("select corrected_by from teoricos.manual_correction where id = ?",
                String.class, fixture.correctionId());
    }

    private void assertGrade(final Fixture fixture, final String grade, final int revision) {
        final EvaluationEntity evaluation = evaluations.findById(fixture.evaluationId()).orElseThrow();
        assertThat(evaluation.getGrade()).isEqualByComparingTo(grade);
        assertThat(evaluation.getGradeRevision()).isEqualTo(revision);
    }

    private static void await(final CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("No inicio la carrera");
            }
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(failure);
        }
    }

    private record Fixture(UUID contentId, Long itemId, Long seenVersionId, Long manualVersionId, Long manualItemId,
                           UUID evaluationId, UUID deliveryId, UUID correctionId) {
    }
}
