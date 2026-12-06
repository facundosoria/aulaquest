package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.attempts.WizardAnswerRequest;
import ar.edu.utn.frc.tup.p4.dtos.attempts.WizardAnswerResponse;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemRequestDto;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.QuizMode;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.ArgumentMatchers.anyLong;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * HU79 (#7238) - El doble clic sobre PostgreSQL: dos confirmaciones del mismo intento al mismo
 * tiempo. Contra la base real, porque lo que se prueba es que la fila del intento ordena las dos
 * transacciones y la segunda ve lo que guardo la primera.
 *
 * <p>Con la espera de bloqueo de produccion (2 s): la segunda confirmacion espera a la primera en
 * lugar de fallar.</p>
 *
 * <p>HU52 (CI-68, opcion C) suma al final la carrera entre la edicion de la clave de una pregunta y su
 * confirmacion, que se ordenan por el bloqueo de la fila de la pregunta.</p>
 */
@EnabledIfDockerAvailable
@SpringBootTest
class WizardConfirmPostgresTest {

    private static final Instant NOW = Instant.parse("2026-10-09T12:00:00Z");
    private static final String STUDENT = "student-79-pg";
    private static final String FINALIZED = "ATTEMPT_FINALIZED";
    private static final String CORRECTED = "CHALLENGE_CORRECTED";
    /** HU52 (opcion C): cuanto se espera para afirmar que la otra transaccion quedo bloqueada (menos que el lock_timeout). */
    private static final long BLOCKED_MILLIS = 600;
    private static final String TEACHER = "teacher-52c-pg";
    private static final String OPTIONS = "{\"options\":[\"a\",\"b\",\"c\",\"d\"]}";

    @Autowired private WizardAttemptService wizard;
    @Autowired private EntityManager entityManager;
    @Autowired private DraftAttemptRepository drafts;
    @Autowired private ContentRepository contents;
    @MockitoSpyBean private ItemRepository items;
    @Autowired private JdbcTemplate jdbc;

    private final JsonMapper mapper = JsonMapper.builder().build();
    private UUID contentId;
    private final List<Long> versions = new ArrayList<>();

    // HU52 (opcion C)
    @Autowired private ItemService itemService;
    @Autowired private PlatformTransactionManager transactionManager;
    private final ExecutorService keyFixPool = Executors.newFixedThreadPool(2);
    private UUID quizId;
    private final List<Long> copies = new ArrayList<>();
    private final List<Long> copyVersions = new ArrayList<>();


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
        // La espera de produccion (application-prod.properties): la segunda confirmacion espera.
        registry.add("spring.datasource.hikari.connection-init-sql", () -> "SET lock_timeout = '2s'");
    }

    /** Un cuestionario del mago de dos preguntas: la correcta de "Pregunta N" es la opcion N. */
    @BeforeEach
    void aWizardQuizWithTwoQuestions() {
        contentId = UUID.randomUUID();
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, contentId, "teacher-79-pg", NOW);
        content.setCorrection(CorrectionMode.IMMEDIATE);
        content.setQuizMode(QuizMode.WIZARD);
        content.setTotalPoints(new BigDecimal("100.00"));
        for (int i = 0; i < 2; i++) {
            ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, "teacher-79-pg", NOW);
            item.addVersion("Pregunta " + i, ItemType.MULTIPLE_CHOICE, "{\"options\":[\"a\",\"b\",\"c\",\"d\"]}",
                    "{\"correct_index\":" + i + "}", NOW);
            item = items.saveAndFlush(item);
            versions.add(item.getLatestVersion().getId());
            content.addItem(item.getLatestVersion(), i + 1, new BigDecimal("50.00"));
        }
        contents.saveAndFlush(content);
    }

    @AfterEach
    void cleanup() throws SQLException {
        keyFixPool.shutdownNow();
        try (Connection owner = MigratedPostgres.asOwner();
             Statement statement = owner.createStatement()) {
            statement.execute("DELETE FROM teoricos.evaluation_revision");
            statement.execute("DELETE FROM teoricos.recalculation");
            statement.execute("DELETE FROM teoricos.outbox_event");
            statement.execute("DELETE FROM teoricos.evaluation_item");
            statement.execute("DELETE FROM teoricos.evaluation");
            statement.execute("DELETE FROM teoricos.draft_attempt");
            statement.execute("DELETE FROM teoricos.content_items");
            statement.execute("DELETE FROM teoricos.contents");
            statement.execute("DELETE FROM teoricos.item_audit");
            statement.execute("UPDATE teoricos.items SET source_item_id = NULL, source_item_version_id = NULL");
            statement.execute("DELETE FROM teoricos.item_versions");
            statement.execute("DELETE FROM teoricos.items");
        }
    }

    @Test
    @DisplayName("HU79 #7238: un doble clic con la misma respuesta guarda una sola y las dos confirmaciones responden igual")
    void aDoubleClickWithTheSameAnswerStoresItOnce() throws Exception {
        final UUID attempt = openAttempt();
        final long current = wizard.current(STUDENT, attempt).question().itemVersionId();

        final List<Outcome> outcomes = concurrently(
                () -> wizard.confirm(STUDENT, attempt, answer(current, rightIndexOf(current))),
                () -> wizard.confirm(STUDENT, attempt, answer(current, rightIndexOf(current))));

        assertThat(outcomes).allSatisfy(outcome -> {
            assertThat(outcome.response()).isNotNull();
            assertThat(outcome.response().correct()).isTrue();
            assertThat(outcome.response().position()).isEqualTo(1);
        });
        assertThat(storedAnswers(attempt)).isEqualTo(1);
        assertThat(wizard.current(STUDENT, attempt).position()).isEqualTo(2);
    }

    @Test
    @DisplayName("HU79 #7238: dos respuestas distintas a la vez: gana una y la otra recibe 409 sin cambiar nada")
    void twoDifferentAnswersAtOnceKeepOnlyTheFirst() throws Exception {
        final UUID attempt = openAttempt();
        final long current = wizard.current(STUDENT, attempt).question().itemVersionId();

        final List<Outcome> outcomes = concurrently(
                () -> wizard.confirm(STUDENT, attempt, answer(current, 0)),
                () -> wizard.confirm(STUDENT, attempt, answer(current, 1)));

        assertThat(outcomes.stream().filter(outcome -> outcome.response() != null)).hasSize(1);
        assertThat(outcomes.stream().map(Outcome::failure).filter(failure -> failure != null))
                .singleElement()
                .satisfies(failure -> assertThat(failure.getReason()).isEqualTo(WizardAttemptErrors.ANSWER_LOCKED));
        assertThat(storedAnswers(attempt)).isEqualTo(1);
    }

    @Test
    @DisplayName("HU79 #7238 / CA4: un doble clic en la ultima pregunta cierra una sola vez y publica los eventos una vez")
    void aDoubleClickOnTheLastQuestionClosesOnce() throws Exception {
        final UUID attempt = openAttempt();
        final long first = wizard.current(STUDENT, attempt).question().itemVersionId();
        wizard.confirm(STUDENT, attempt, answer(first, rightIndexOf(first)));
        final long last = wizard.current(STUDENT, attempt).question().itemVersionId();

        final List<Outcome> outcomes = concurrently(
                () -> wizard.confirm(STUDENT, attempt, answer(last, rightIndexOf(last))),
                () -> wizard.confirm(STUDENT, attempt, answer(last, rightIndexOf(last))));

        assertThat(outcomes).allSatisfy(outcome -> assertThat(outcome.response().finished()).isTrue());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.evaluation WHERE delivery_id = ?",
                Integer.class, attempt)).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT event_type FROM teoricos.outbox_event WHERE kafka_key = ?",
                String.class, attempt.toString())).containsExactlyInAnyOrder(FINALIZED, CORRECTED);
    }


    @Test
    @DisplayName("TRX-01 / HU79: la ultima confirmacion y la edicion del cuestionario respetan contenido -> pregunta")
    void theLastConfirmationDoesNotDeadlockWithContentEditing() throws Exception {
        aWizardQuiz(1);
        final UUID attempt = openOn("student-a");
        final long version = wizard.current("student-a", attempt).question().itemVersionId();
        final int question = copyVersions.indexOf(version);
        final CountDownLatch questionLocked = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final CountDownLatch editing = new CountDownLatch(1);
        doAnswer(call -> {
            final Object result = entityManager.createQuery("select i from ItemEntity i where i.id = "
                            + "(select v.item.id from ItemVersionEntity v where v.id = :versionId)", ItemEntity.class)
                    .setParameter("versionId", call.getArgument(0)).setLockMode(LockModeType.PESSIMISTIC_READ)
                    .getResultStream().findFirst();
            questionLocked.countDown();
            assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
            return result;
        }).when(items).lockForGrading(anyLong());
        final var confirmation = keyFixPool.submit(() -> wizard.confirm("student-a", attempt,
                copyAnswer(question, question)));
        assertThat(questionLocked.await(10, TimeUnit.SECONDS)).isTrue();
        final var edit = keyFixPool.submit(() -> inTransaction(() -> {
            editing.countDown();
            contents.lockById(quizId).orElseThrow();
            return itemService.updateItem(TestOrganizations.PRIMARY, copies.get(question), keyFix(3), TEACHER);
        }));
        try {
            assertThat(editing.await(10, TimeUnit.SECONDS)).isTrue();
            assertBlocked(edit);
        } finally {
            release.countDown();
        }
        assertThat(confirmation.get(10, TimeUnit.SECONDS).finished()).isTrue();
        edit.get(10, TimeUnit.SECONDS);
    }

    // ---------- HU52 (CI-68, opcion C): la edicion de la clave y la confirmacion del mago ----------
    //
    // La edicion de la clave de una pregunta del mago y la confirmacion de esa pregunta se ordenan por
    // el bloqueo de la fila de la pregunta: FOR UPDATE de la edicion contra FOR SHARE de cada
    // confirmacion. Cada escenario retiene una de las dos transacciones abierta (llamandola dentro de
    // una transaccion externa) y comprueba que la otra espera. Viven aca y no en una clase propia para
    // reusar este contexto: otro contexto contra el mismo contenedor deja a la suite sin conexiones.

    @Test
    @DisplayName("HU52 (CI-68, opcion C): una confirmacion en curso hace esperar a la edicion, que al terminar ve la "
            + "respuesta y responde 409 sin version")
    void aConfirmationInProgressMakesTheEditWaitAndThenReject() throws Exception {
        aWizardQuiz(2);
        final UUID attempt = openOn("student-a");
        // Con dos preguntas la confirmacion no cierra el intento: queda abierto con la pregunta confirmada.
        final int question = copyVersions.indexOf(wizard.current("student-a", attempt).question().itemVersionId());
        final CountDownLatch confirmed = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);

        final Future<WizardAnswerResponse> confirmation = keyFixPool.submit(() -> inTransaction(() -> {
            final WizardAnswerResponse response = wizard.confirm("student-a", attempt, copyAnswer(question, question));
            confirmed.countDown();
            release.await(5, TimeUnit.SECONDS);
            return response;
        }));
        assertThat(confirmed.await(5, TimeUnit.SECONDS)).isTrue();
        final Future<?> edit = keyFixPool.submit(() -> itemService.updateItem(TestOrganizations.PRIMARY, copies.get(question), keyFix(3), TEACHER));

        assertBlocked(edit);
        release.countDown();

        assertThat(confirmation.get(5, TimeUnit.SECONDS).correct()).isTrue();
        assertThatThrownBy(() -> edit.get(5, TimeUnit.SECONDS))
                .hasCauseInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("content.wizard.attempts_in_progress");
        assertThat(versionsOf(copies.get(question))).isEqualTo(1);
    }

    @Test
    @DisplayName("HU52 (CI-68, opcion C, C-01): con una edicion en curso, un intento recien abierto confirma despues "
            + "del commit y con la clave nueva, la misma que usa el cierre")
    void aNewAttemptConfirmsAfterTheEditWithTheFixedKey() throws Exception {
        aWizardQuiz(2);
        final CountDownLatch edited = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);

        // La correcta pasa de la opcion N a la opcion 3 en las dos preguntas, antes de que exista el intento.
        final Future<?> edit = keyFixPool.submit(() -> inTransaction(() -> {
            itemService.updateItem(TestOrganizations.PRIMARY, copies.get(0), keyFix(3), TEACHER);
            itemService.updateItem(TestOrganizations.PRIMARY, copies.get(1), keyFix(3), TEACHER);
            edited.countDown();
            release.await(5, TimeUnit.SECONDS);
            return null;
        }));
        assertThat(edited.await(5, TimeUnit.SECONDS)).isTrue();
        final UUID attempt = openOn("student-b");
        final long first = wizard.current("student-b", attempt).question().itemVersionId();
        final Future<WizardAnswerResponse> confirmation = keyFixPool.submit(() ->
                wizard.confirm("student-b", attempt, copyAnswer(copyVersions.indexOf(first), 3)));

        assertBlocked(confirmation);
        release.countDown();
        edit.get(5, TimeUnit.SECONDS);

        assertThat(confirmation.get(5, TimeUnit.SECONDS).correct()).as("informada con la clave nueva").isTrue();
        final long second = wizard.current("student-b", attempt).question().itemVersionId();
        assertThat(wizard.confirm("student-b", attempt, copyAnswer(copyVersions.indexOf(second), 3)).finished()).isTrue();
        assertThat(jdbc.queryForObject("SELECT grade FROM teoricos.evaluation WHERE delivery_id = ?",
                BigDecimal.class, attempt)).as("la nota coincide con lo informado").isEqualByComparingTo("100.00");
    }

    @Test
    @DisplayName("HU52 (CI-68, opcion C): dos alumnos que confirman la misma pregunta a la vez no se esperan entre si")
    void twoStudentsConfirmingTheSameQuestionDoNotBlockEachOther() throws Exception {
        aWizardQuiz(1);
        final UUID first = openOn("student-c");
        final UUID second = openOn("student-d");
        final CountDownLatch confirmed = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);

        final Future<WizardAnswerResponse> holding = keyFixPool.submit(() -> inTransaction(() -> {
            final WizardAnswerResponse response = wizard.confirm("student-c", first, copyAnswer(0, 0));
            confirmed.countDown();
            release.await(5, TimeUnit.SECONDS);
            return response;
        }));
        assertThat(confirmed.await(5, TimeUnit.SECONDS)).isTrue();

        final WizardAnswerResponse other = keyFixPool.submit(() -> wizard.confirm("student-d", second, copyAnswer(0, 0)))
                .get(BLOCKED_MILLIS * 2, TimeUnit.MILLISECONDS);
        release.countDown();

        assertThat(other.correct()).isTrue();
        assertThat(holding.get(5, TimeUnit.SECONDS).correct()).isTrue();
    }

    /**
     * Un cuestionario del mago con copias de verdad (HU50): solo una copia sigue a su version vigente.
     * La correcta de la pregunta N es la opcion N.
     *
     * @param questions cuantas preguntas
     */
    private void aWizardQuiz(final int questions) {
        quizId = UUID.randomUUID();
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, quizId, TEACHER, NOW);
        content.setCorrection(CorrectionMode.IMMEDIATE);
        content.setQuizMode(QuizMode.WIZARD);
        content.setTotalPoints(new BigDecimal("100.00"));
        final ItemEntity bank = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, NOW);
        bank.addVersion("Banco", ItemType.MULTIPLE_CHOICE, OPTIONS, "{\"correct_index\":0}", NOW);
        final ItemEntity savedBank = items.saveAndFlush(bank);
        final BigDecimal points = new BigDecimal("100.00").divide(BigDecimal.valueOf(questions));
        for (int i = 0; i < questions; i++) {
            ItemEntity copy = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, NOW);
            copy.setSourceItemId(savedBank.getId());
            copy.setSourceItemVersionId(savedBank.getLatestVersion().getId());
            copy.addVersion("Pregunta " + i, ItemType.MULTIPLE_CHOICE, OPTIONS, "{\"correct_index\":" + i + "}", NOW);
            copy = items.saveAndFlush(copy);
            copies.add(copy.getId());
            copyVersions.add(copy.getLatestVersion().getId());
            content.addItem(copy.getLatestVersion(), i + 1, points);
        }
        contents.saveAndFlush(content);
    }

    private UUID openOn(final String student) {
        final UUID attempt = UUID.randomUUID();
        drafts.saveAndFlush(DraftAttemptEntity.builder().correctionDeadlineHours(72).deliveryId(attempt).contentId(quizId)
                .studentId(student).createdAt(NOW).updatedAt(NOW).build());
        return attempt;
    }

    private WizardAnswerRequest copyAnswer(final int question, final int index) {
        return new WizardAnswerRequest(copyVersions.get(question), mapper.readTree("{\"selected_index\":" + index + "}"));
    }

    private ItemRequestDto keyFix(final int correct) {
        return ItemRequestDto.builder().type(ItemType.MULTIPLE_CHOICE).statement("Pregunta")
                .payload(mapper.readTree(OPTIONS)).criterion(mapper.readTree("{\"correct_index\":" + correct + "}"))
                .recalculationConfirmed(true)
                .build();
    }

    private <T> T inTransaction(final Callable<T> work) {
        return new TransactionTemplate(transactionManager).execute(status -> {
            try {
                return work.call();
            } catch (RuntimeException ex) {
                throw ex;
            } catch (Exception ex) {
                throw new IllegalStateException(ex);
            }
        });
    }

    private static void assertBlocked(final Future<?> waiting) throws InterruptedException, ExecutionException {
        assertThatThrownBy(() -> waiting.get(BLOCKED_MILLIS, TimeUnit.MILLISECONDS))
                .as("tiene que estar esperando el bloqueo de la pregunta")
                .isInstanceOf(TimeoutException.class);
    }

    private int versionsOf(final long itemId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.item_versions WHERE item_id = ?", Integer.class, itemId);
    }

    /**
     * El resultado de una confirmacion: la respuesta o el rechazo.
     *
     * @param response la respuesta, si se confirmo
     * @param failure  el rechazo, si no
     */
    private record Outcome(WizardAnswerResponse response, ResponseStatusException failure) {
    }

    /**
     * Lanza las dos confirmaciones a la vez, como un doble clic, y espera a las dos.
     *
     * @param first  la primera confirmacion
     * @param second la segunda confirmacion
     * @return lo que respondio cada una
     */
    private static List<Outcome> concurrently(final Callable<WizardAnswerResponse> first,
                                              final Callable<WizardAnswerResponse> second) throws Exception {
        final CountDownLatch start = new CountDownLatch(1);
        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            final List<Future<WizardAnswerResponse>> futures = new ArrayList<>();
            for (final Callable<WizardAnswerResponse> click : List.of(first, second)) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return click.call();
                }));
            }
            start.countDown();
            final List<Outcome> outcomes = new ArrayList<>();
            for (final Future<WizardAnswerResponse> future : futures) {
                try {
                    outcomes.add(new Outcome(future.get(10, TimeUnit.SECONDS), null));
                } catch (ExecutionException ex) {
                    if (!(ex.getCause() instanceof ResponseStatusException rejected)) {
                        throw ex;
                    }
                    outcomes.add(new Outcome(null, rejected));
                }
            }
            return outcomes;
        } finally {
            pool.shutdownNow();
        }
    }

    private UUID openAttempt() {
        final UUID attempt = UUID.randomUUID();
        drafts.saveAndFlush(DraftAttemptEntity.builder().correctionDeadlineHours(72).deliveryId(attempt).contentId(contentId)
                .studentId(STUDENT).createdAt(NOW).updatedAt(NOW).build());
        return attempt;
    }

    private int rightIndexOf(final long version) {
        return versions.indexOf(version);
    }

    private WizardAnswerRequest answer(final long version, final int index) {
        return new WizardAnswerRequest(version, mapper.readTree("{\"selected_index\":" + index + "}"));
    }

    private int storedAnswers(final UUID attempt) {
        return mapper.readTree(drafts.findByDeliveryId(attempt).orElseThrow().getAnswers()).size();
    }
}
