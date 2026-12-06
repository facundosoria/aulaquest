package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.models.AiUnavailableReason;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.corrections.CorrectionHistoryResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.CorrectionSuggestionResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.CriterionScoreResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.PendingCorrectionResponse;
import ar.edu.utn.frc.tup.p4.dtos.llm.OpenAnswerCorrectionResponse;
import ar.edu.utn.frc.tup.p4.dtos.hu16.ClosureDispatchRequest;
import ar.edu.utn.frc.tup.p4.dtos.hu16.ContentBindingDto;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.models.ItemOriginSource;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.ReviewReason;
import ar.edu.utn.frc.tup.p4.models.SuggestionStatus;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import ar.edu.utn.frc.tup.p4.security.OwnershipDeniedException;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * HU91 (#10479, #8458) contra el esquema real migrado por Flyway en PostgreSQL: el cierre de una entrega
 * diferida deja cada respuesta abierta esperando la sugerencia, el barrido se la pide al Tema 07 (de
 * mentira) con la cohorte del generador y la clave de la respuesta, y lo que vuelve se guarda sin tocar
 * nunca la nota.
 *
 * <p>El Tema 07 de mentira hace que esta clase tenga su propio contexto de Spring. Se cierra al terminar
 * ({@link DirtiesContext}) para que su pool no se sume a los de los demas contextos guardados y agote las
 * conexiones del PostgreSQL compartido.</p>
 */
@EnabledIfDockerAvailable
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@ExtendWith(OutputCaptureExtension.class)
class CorrectionSuggestionPostgresTest {

    private static final Instant NOW = Instant.parse("2026-10-03T12:00:00Z");
    private static final UUID COHORT = UUID.fromString("3f2c1a9e-5b7d-4e8f-9a01-2b3c4d5e6f70");
    private static final UUID GENERATION = UUID.fromString("7c9e6679-7425-40de-944b-e07fc1f90ae7");
    private static final String TEACHER = "prof-hu91";
    private static final String STUDENT = "student-hu91-secreto";
    private static final String STATEMENT = "Explique que es una pila";
    private static final String ANSWER = "Una estructura LIFO donde se saca el ultimo que entro";
    private static final String RUBRIC = "Debe mencionar LIFO y el tope";

    @Autowired private EvaluationService closure;
    @Autowired private CorrectionSuggestionService suggestions;
    @Autowired private ManualCorrectionService queue;
    @Autowired private LlmCorrectionPortStub llm;
    @Autowired private ContentRepository contents;
    @Autowired private ItemRepository items;
    @Autowired private DraftAttemptRepository drafts;
    @Autowired private EvaluationRepository evaluations;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private JsonMapper mapper;
    @Autowired private MeterRegistry meters;
    @Autowired private ManualCorrectionRepository corrections;
    @Autowired private SuggestionPromotionPolicy promotion;

    /** El Tema 07 de mentira reemplaza al cliente HTTP en todo el contexto. */
    @TestConfiguration
    static class FakeLlm {
        @Bean
        @Primary
        LlmCorrectionPortStub llmCorrectionPortStub() {
            return new LlmCorrectionPortStub();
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
    }

    @BeforeEach
    void resetLlm() {
        llm.reset();
    }

    @AfterEach
    void cleanup() throws SQLException {
        try (Connection owner = MigratedPostgres.asOwner();
             Statement statement = owner.createStatement()) {
            statement.execute("DELETE FROM teoricos.correction_history");
            statement.execute("DELETE FROM teoricos.manual_correction");
            statement.execute("DELETE FROM teoricos.outbox_event");
            statement.execute("DELETE FROM teoricos.evaluation_item");
            statement.execute("DELETE FROM teoricos.evaluation");
            statement.execute("DELETE FROM teoricos.draft_attempt");
            statement.execute("DELETE FROM teoricos.content_items");
            statement.execute("DELETE FROM teoricos.contents");
            statement.execute("DELETE FROM teoricos.item_audit");
            // La copia de HU50 apunta a la version del banco, y la version a su item: se corta el ciclo primero.
            statement.execute("UPDATE teoricos.items SET source_item_id = NULL, source_item_version_id = NULL");
            statement.execute("DELETE FROM teoricos.item_versions");
            statement.execute("DELETE FROM teoricos.items");
        }
    }

    @Test
    @DisplayName("HU91 #10479: el cierre deja la respuesta abierta esperando sugerencia y el alumno no espera al Tema 07")
    void theClosureOnlyMarksTheRequest() {
        final UUID delivery = closeDelivery(seed(true, ANSWER));

        assertThat(suggestionOf(delivery).get("suggestion_status")).isEqualTo(SuggestionStatus.REQUESTED.name());
        assertThat(llm.calls()).isEmpty();
    }

    @Test
    @DisplayName("HU91-CA1 escenario 1 (#10479): el barrido manda enunciado, respuesta, rubrica y origen, y guarda la sugerencia")
    void aGeneratedQuestionGetsItsSuggestion() {
        final UUID delivery = closeDelivery(seed(true, ANSWER));

        assertThat(suggestions.requestAwaiting()).isEqualTo(1);

        assertThat(llm.calls()).singleElement().satisfies(call -> {
            // HU112: the organization comes from persisted content through the JPQL query exercised on PostgreSQL.
            assertThat(call.organizationId()).isEqualTo(TestOrganizations.PRIMARY);
            assertThat(call.courseCohortId()).isEqualTo(COHORT);
            assertThat(call.request().questionStatement()).isEqualTo(STATEMENT);
            assertThat(call.request().studentAnswer()).isEqualTo(ANSWER);
            assertThat(call.request().referenceAnswer()).isEqualTo(RUBRIC);
            assertThat(call.request().origin().generationRequestId()).isEqualTo(GENERATION);
            assertThat(call.request().origin().position()).isEqualTo(3);
            assertThat(call.idempotencyKey()).isEqualTo(SuggestionIdempotencyKey.of(evaluationItemOf(delivery)));
        });
        final Map<String, Object> stored = suggestionOf(delivery);
        assertThat(stored.get("suggestion_status")).isEqualTo(SuggestionStatus.SUGGESTED.name());
        assertThat(stored.get("suggestion_correct")).isEqualTo(true);
        assertThat(stored.get("suggestion_reason")).isEqualTo("FULL_COVERAGE");
        assertThat(stored.get("suggestion_source")).isEqualTo("LLM_SERVICE");
        assertThat(String.valueOf(stored.get("suggestion_detail"))).contains("\"matched_terms\"", "pila");
    }

    @Test
    @DisplayName("HU112: correction sends the organization of content from another organization")
    void aContentOfAnotherOrganizationSendsThatOrganization() {
        final UUID delivery = closeDelivery(seed(OpenQuestion.generated(), ANSWER, TestOrganizations.OTHER));

        assertThat(suggestions.requestAwaiting()).isEqualTo(1);

        assertThat(llm.calls()).singleElement().satisfies(call -> {
            assertThat(call.organizationId()).isEqualTo(TestOrganizations.OTHER);
            assertThat(call.idempotencyKey()).isEqualTo(SuggestionIdempotencyKey.of(evaluationItemOf(delivery)));
        });
        assertThat(suggestionOf(delivery).get("suggestion_status")).isEqualTo(SuggestionStatus.SUGGESTED.name());
    }

    @Test
    @DisplayName("HU91-CA5 escenario 1 (#10479): la sugerencia no cambia la nota, que sigue pendiente")
    void theSuggestionNeverChangesTheGrade() {
        final UUID delivery = closeDelivery(seed(true, ANSWER));

        suggestions.requestAwaiting();

        final EvaluationEntity evaluation = evaluations.findByDeliveryId(delivery).orElseThrow();
        assertThat(evaluation.getStatus()).isEqualTo(EvaluationStatus.PENDING);
        assertThat(evaluation.getGrade()).isNull();
        assertThat(jdbc.queryForObject("SELECT points_obtained FROM teoricos.evaluation_item WHERE id = ?",
                BigDecimal.class, evaluationItemOf(delivery))).isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.outbox_event WHERE event_type = "
                + "'CHALLENGE_CORRECTED'", Integer.class)).isZero();
    }

    @Test
    @DisplayName("HU91-CA4 (#10479): el pedido no lleva al alumno ni al intento")
    void theRequestCarriesNoStudentData() {
        final UUID delivery = closeDelivery(seed(true, ANSWER));

        suggestions.requestAwaiting();

        assertThat(llm.calls()).singleElement().satisfies(call -> assertThat(call.request().toString())
                .doesNotContain(STUDENT).doesNotContain(delivery.toString()));
    }

    @Test
    @DisplayName("HU91 D2 (#10479): el origen se lee del item del banco aunque el contenido use la copia de HU50")
    void theOriginComesFromTheBankItem() {
        closeDelivery(seed(true, ANSWER));

        suggestions.requestAwaiting();

        assertThat(llm.calls()).singleElement()
                .satisfies(call -> assertThat(call.request().origin().generationRequestId()).isEqualTo(GENERATION));
    }

    @Test
    @DisplayName("HU91 escenario 4 / D3 (#10479): una pregunta cargada a mano queda sin origen y no se le pide nada al Tema 07")
    void aHandWrittenQuestionIsNotSent() {
        final UUID delivery = closeDelivery(seed(false, ANSWER));

        assertThat(suggestionOf(delivery).get("suggestion_status")).isEqualTo(SuggestionStatus.NO_ORIGIN.name());
        assertThat(suggestions.requestAwaiting()).isZero();
        assertThat(llm.calls()).isEmpty();
    }

    @Test
    @DisplayName("HU123: una pregunta a mano con ai_correction en un curso se pide por enunciado, sin origin")
    void aHandWrittenQuestionWithAiCorrectionIsRequestedByStatement() {
        final UUID delivery = closeDelivery(seed(OpenQuestion.handWritten().inACourse(), ANSWER));

        assertThat(suggestionOf(delivery).get("suggestion_status")).isEqualTo(SuggestionStatus.REQUESTED.name());
        assertThat(suggestions.requestAwaiting()).isEqualTo(1);

        assertThat(llm.calls()).singleElement().satisfies(call -> {
            assertThat(call.courseCohortId()).isEqualTo(COHORT);
            assertThat(call.request().origin()).isNull();
            assertThat(call.request().questionStatement()).isEqualTo(STATEMENT);
        });
        assertThat(suggestionOf(delivery).get("suggestion_status")).isEqualTo(SuggestionStatus.SUGGESTED.name());
    }

    @Test
    @DisplayName("HU123: una pregunta a mano en un curso sin ai_correction se pide igual, solo sin IA")
    void aHandWrittenQuestionWithoutAiCorrectionIsRequestedWithoutAi() {
        final UUID delivery = closeDelivery(seed(OpenQuestion.handWritten().withoutAiCorrection().inACourse(), ANSWER));

        assertThat(suggestionOf(delivery).get("suggestion_status")).isEqualTo(SuggestionStatus.REQUESTED.name());
        assertThat(suggestions.requestAwaiting()).isEqualTo(1);
        assertThat(llm.calls()).singleElement().satisfies(call -> {
            assertThat(call.courseCohortId()).isEqualTo(COHORT);
            assertThat(call.request().aiCorrection()).isFalse();
        });
        assertThat(suggestionOf(delivery).get("suggestion_status")).isEqualTo(SuggestionStatus.SUGGESTED.name());
    }

    @Test
    @DisplayName("HU123: una pregunta del generador con ai_correction en false se pide con su origen, solo sin IA")
    void aGeneratedQuestionWithoutAiCorrectionIsRequestedWithoutAi() {
        final UUID delivery = closeDelivery(seed(OpenQuestion.generated().withoutAiCorrection(), ANSWER));

        assertThat(suggestionOf(delivery).get("suggestion_status")).isEqualTo(SuggestionStatus.REQUESTED.name());
        assertThat(suggestions.requestAwaiting()).isEqualTo(1);
        assertThat(llm.calls()).singleElement().satisfies(call -> {
            assertThat(call.request().origin().generationRequestId()).isEqualTo(GENERATION);
            assertThat(call.request().aiCorrection()).isFalse();
        });
    }

    @Test
    @DisplayName("HU123: la copia del contenido se edito y prendio la marca: se pide con IA, por la ultima version")
    void aNewerCopyVersionWithAiCorrectionIsRequested() {
        final UUID delivery = closeDelivery(seed(OpenQuestion.handWritten().withoutAiCorrection().inACourse()
                .editedAfterComposing(true), ANSWER));

        assertThat(suggestionOf(delivery).get("suggestion_status")).isEqualTo(SuggestionStatus.REQUESTED.name());
        assertThat(suggestions.requestAwaiting()).isEqualTo(1);
        assertThat(llm.calls()).singleElement()
                .satisfies(call -> assertThat(call.request().aiCorrection()).isNull());
    }

    @Test
    @DisplayName("HU123: la copia del contenido se edito y apago la marca: se pide solo sin IA, por la ultima version")
    void aNewerCopyVersionWithoutAiCorrectionIsRequestedWithoutAi() {
        final UUID delivery = closeDelivery(seed(OpenQuestion.handWritten().inACourse().editedAfterComposing(false),
                ANSWER));

        assertThat(suggestionOf(delivery).get("suggestion_status")).isEqualTo(SuggestionStatus.REQUESTED.name());
        assertThat(suggestions.requestAwaiting()).isEqualTo(1);
        assertThat(llm.calls()).singleElement()
                .satisfies(call -> assertThat(call.request().aiCorrection()).isFalse());
    }

    @Test
    @DisplayName("HU123: la ultima version de la copia esta dada de baja: se usa la marca de la version compuesta")
    void aDeletedNewerCopyVersionFallsBackToTheComposedOne() {
        final Seeded seeded = seed(OpenQuestion.handWritten().inACourse().editedAfterComposing(false),
                ANSWER);
        jdbc.update("UPDATE teoricos.item_versions SET deleted_at = now() WHERE version_number = 2 "
                + "AND item_id IN (SELECT id FROM teoricos.items WHERE source_item_id IS NOT NULL)");

        final UUID delivery = closeDelivery(seeded);

        assertThat(suggestionOf(delivery).get("suggestion_status")).isEqualTo(SuggestionStatus.REQUESTED.name());
        assertThat(suggestions.requestAwaiting()).isEqualTo(1);
        assertThat(llm.calls()).singleElement()
                .satisfies(call -> assertThat(call.request().aiCorrection()).isNull());
    }

    @Test
    @DisplayName("HU123: un contenido que apunta a una version del banco (no copia) usa la marca de esa version")
    void aNonCopyItemUsesTheComposedVersion() {
        final UUID delivery = closeDelivery(seed(OpenQuestion.handWritten().inACourse().editedAfterComposing(false)
                .composedFromTheBank(), ANSWER));

        assertThat(suggestionOf(delivery).get("suggestion_status")).isEqualTo(SuggestionStatus.REQUESTED.name());
        assertThat(suggestions.requestAwaiting()).isEqualTo(1);
    }

    @Test
    @DisplayName("HU91 D1 (#8456): una pregunta importada sin cohorte queda sin origen y no se le pide nada al Tema 07")
    void anImportedQuestionWithoutCohortIsNotSent() {
        final Seeded seeded = seed(true, ANSWER);
        jdbc.update("UPDATE teoricos.items SET origin_course_cohort_id = NULL");

        final UUID delivery = closeDelivery(seeded);

        assertThat(suggestionOf(delivery).get("suggestion_status")).isEqualTo(SuggestionStatus.NO_ORIGIN.name());
        assertThat(suggestions.requestAwaiting()).isZero();
        assertThat(llm.calls()).isEmpty();
    }

    @Test
    @DisplayName("HU108 (#8212): una abierta importada desde un archivo no le manda a Tema 07 un origen que no conoce, "
            + "aunque tenga pedido, posicion y cohorte")
    void aQuestionImportedFromAFileIsNotSentAsGenerated() {
        final Seeded seeded = seed(true, ANSWER);
        jdbc.update("UPDATE teoricos.items SET origin_source = 'FILE' WHERE origin_source IS NOT NULL");

        final UUID delivery = closeDelivery(seeded);

        assertThat(suggestionOf(delivery).get("suggestion_status")).isEqualTo(SuggestionStatus.NO_ORIGIN.name());
        assertThat(suggestions.requestAwaiting()).isZero();
        assertThat(llm.calls()).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = LlmCorrectionPort.Failure.class, names = {"SERVER_ERROR", "RATE_LIMITED"})
    @DisplayName("D17 escenario 3 (#8458): una falla pasajera (5xx) deja la respuesta REQUESTED y se reintenta con la misma clave")
    void aTransientFailureKeepsTheAnswerRequestedAndRetries(final LlmCorrectionPort.Failure failure) {
        final UUID delivery = closeDelivery(seed(true, ANSWER));
        llm.answer(new LlmCorrectionPort.Unavailable(failure));

        assertThat(suggestions.requestAwaiting()).isZero();

        final Map<String, Object> stored = suggestionOf(delivery);
        assertThat(stored.get("suggestion_status")).isEqualTo(SuggestionStatus.REQUESTED.name());
        assertThat(stored.get("suggestion_correct")).isNull();
        assertThat(queue.pending(TestOrganizations.PRIMARY, TEACHER)).hasSize(1);
        assertThat(evaluations.findByDeliveryId(delivery).orElseThrow().getStatus()).isEqualTo(EvaluationStatus.PENDING);

        assertThat(suggestions.requestAwaiting()).as("COR-07: retry-delay impide un reintento inmediato").isZero();
        assertThat(llm.calls()).hasSize(1);
        // Pasado retry-delay se vuelve a pedir con la misma clave.
        attemptedMinutesAgo(2);
        assertThat(suggestions.requestAwaiting()).isZero();
        assertThat(llm.calls()).as("una falla pasajera se reintenta").hasSize(2);
        assertThat(llm.calls()).extracting(LlmCorrectionPortStub.Call::idempotencyKey)
                .containsOnly(SuggestionIdempotencyKey.of(evaluationItemOf(delivery)));
        // HU112: retries keep the same organization so LLM sees the idempotency key in the same scope.
        assertThat(llm.calls()).extracting(LlmCorrectionPortStub.Call::organizationId)
                .containsOnly(TestOrganizations.PRIMARY);
    }

    @ParameterizedTest
    @EnumSource(value = LlmCorrectionPort.Failure.class, names = {"SERVER_ERROR", "RATE_LIMITED"})
    @DisplayName("D17 / HU91-CA3 (#8458): pasada la ventana de reintentos, una falla pasajera queda UNAVAILABLE")
    void aTransientFailureGivesUpAfterTheWindow(final LlmCorrectionPort.Failure failure) {
        final UUID delivery = closeDelivery(seed(true, ANSWER));
        llm.answer(new LlmCorrectionPort.Unavailable(failure));
        suggestions.requestAwaiting();
        // El primer pedido quedo viejo: se agoto give-up-after y ya no se sigue reintentando.
        jdbc.update("UPDATE teoricos.manual_correction SET suggestion_requested_at = now() - interval '2 hours', "
                + "suggestion_attempted_at = now() - interval '2 minutes'");

        assertThat(suggestions.requestAwaiting()).isZero();

        assertThat(suggestionOf(delivery).get("suggestion_status")).isEqualTo(SuggestionStatus.UNAVAILABLE.name());
        // Avisos de IA: el profesor ve que fue una falla tecnica.
        assertThat(suggestionOf(delivery).get("suggestion_unavailable_reason"))
                .isEqualTo(AiUnavailableReason.TECHNICAL.name());
        assertThat(queue.pending(TestOrganizations.PRIMARY, TEACHER).getFirst().suggestion().unavailableReason())
                .isEqualTo(AiUnavailableReason.TECHNICAL);
    }

    @Test
    @DisplayName("HU91-CA6 (#10479): un pedido en curso se reintenta con la misma clave y deja una sola sugerencia")
    void anInProgressRequestIsRetriedWithTheSameKey() {
        final UUID delivery = closeDelivery(seed(true, ANSWER));
        llm.answer(new LlmCorrectionPort.InProgress());

        suggestions.requestAwaiting();
        assertThat(suggestionOf(delivery).get("suggestion_status")).isEqualTo(SuggestionStatus.REQUESTED.name());
        assertThat(suggestions.requestAwaiting()).as("antes de retry-delay no se reintenta").isZero();
        assertThat(llm.calls()).hasSize(1);

        llm.answer(LlmCorrectionPortStub.suggested(false, "PARTIAL_COVERAGE"));
        attemptedMinutesAgo(2);
        suggestions.requestAwaiting();
        suggestions.requestAwaiting();

        assertThat(llm.calls()).hasSize(2);
        assertThat(llm.calls()).extracting(LlmCorrectionPortStub.Call::idempotencyKey).containsOnly(
                SuggestionIdempotencyKey.of(evaluationItemOf(delivery)));
        // HU112: retrying a 409 keeps the organization sent with the first request.
        assertThat(llm.calls()).extracting(LlmCorrectionPortStub.Call::organizationId)
                .containsOnly(TestOrganizations.PRIMARY);
        assertThat(suggestionOf(delivery).get("suggestion_reason")).isEqualTo("PARTIAL_COVERAGE");
    }

    @Test
    @DisplayName("HU91-CA5 (#10479): una respuesta que el profesor ya corrigio no se pide")
    void aCorrectedAnswerIsNotRequested() {
        closeDelivery(seed(true, ANSWER));
        queue.settle(TEACHER, queue.pending(TestOrganizations.PRIMARY, TEACHER).getFirst().correctionId(), new BigDecimal("30.00"));

        assertThat(suggestions.requestAwaiting()).isZero();
        assertThat(llm.calls()).isEmpty();
    }

    @Test
    @DisplayName("HU91-CA5 (#10479): si el profesor corrige mientras responde el Tema 07, la sugerencia se descarta")
    void aSuggestionArrivingAfterTheTeacherIsDiscarded() {
        final UUID delivery = closeDelivery(seed(true, ANSWER));
        final UUID correction = queue.pending(TestOrganizations.PRIMARY, TEACHER).getFirst().correctionId();
        llm.whileAnswering(() -> queue.settle(TEACHER, correction, new BigDecimal("30.00")));

        assertThat(suggestions.requestAwaiting()).isZero();

        assertThat(suggestionOf(delivery).get("suggestion_correct")).isNull();
        assertThat(jdbc.queryForObject("SELECT points_obtained FROM teoricos.evaluation_item WHERE id = ?",
                BigDecimal.class, evaluationItemOf(delivery))).isEqualByComparingTo("30.00");
    }

    @Test
    @DisplayName("HU91-CA3 (#8458): una respuesta abierta en blanco queda sin sugerencia y no se le pide al Tema 07")
    void aBlankAnswerIsNotSent() {
        final UUID delivery = closeDelivery(seed(true, "   "));

        suggestions.requestAwaiting();

        assertThat(llm.calls()).isEmpty();
        assertThat(suggestionOf(delivery).get("suggestion_status")).isEqualTo(SuggestionStatus.UNAVAILABLE.name());
    }

    @Test
    @DisplayName("HU91-CA2 escenario 1 (#8457): la cola muestra la sugerencia correcta con el puntaje completo y su motivo")
    void theQueueShowsTheSuggestion() {
        closeDelivery(seed(true, ANSWER));
        suggestions.requestAwaiting();

        final CorrectionSuggestionResponse suggestion = queue.pending(TestOrganizations.PRIMARY, TEACHER).getFirst().suggestion();

        assertThat(suggestion.status()).isEqualTo(SuggestionStatus.SUGGESTED);
        assertThat(suggestion.correct()).isTrue();
        assertThat(suggestion.suggestedPoints()).isEqualByComparingTo("60.00");
        assertThat(suggestion.reviewReason()).isEqualTo(ReviewReason.FULL_COVERAGE);
        assertThat(suggestion.source()).isEqualTo("LLM_SERVICE");
        assertThat(suggestion.suspectAnswer()).isFalse();
        assertThat(suggestion.coverage()).isEqualTo(0.8);
        assertThat(suggestion.matchedTerms()).containsExactly("pila", "lifo");
        assertThat(suggestion.missingTerms()).containsExactly("tope");
    }

    @Test
    @DisplayName("HU91 (#8457): una sugerencia incorrecta sugiere 0")
    void anIncorrectSuggestionSuggestsZero() {
        closeDelivery(seed(true, ANSWER));
        llm.answer(LlmCorrectionPortStub.suggested(false, "NO_COVERAGE"));
        suggestions.requestAwaiting();

        final CorrectionSuggestionResponse suggestion = queue.pending(TestOrganizations.PRIMARY, TEACHER).getFirst().suggestion();

        assertThat(suggestion.correct()).isFalse();
        assertThat(suggestion.suggestedPoints()).isEqualByComparingTo("0.00");
        assertThat(suggestion.reviewReason()).isEqualTo(ReviewReason.NO_COVERAGE);
    }

    @Test
    @DisplayName("Cambio D21 (2026-11-08): una PARTIAL_COVERAGE sin IA sugiere coverage x el puntaje, y aceptar asienta "
            + "y audita ese mismo puntaje")
    void aLexicalPartialSuggestsAndSettlesTheSameProportionalPoints() {
        closeDelivery(seed(true, ANSWER));
        llm.answer(LlmCorrectionPortStub.partial(0.3333));
        suggestions.requestAwaiting();

        final PendingCorrectionResponse pending = queue.pending(TestOrganizations.PRIMARY, TEACHER).getFirst();
        final CorrectionSuggestionResponse suggestion = pending.suggestion();

        assertThat(suggestion.correct()).isFalse();
        assertThat(suggestion.reviewReason()).isEqualTo(ReviewReason.PARTIAL_COVERAGE);
        assertThat(suggestion.suggestedPoints()).isEqualByComparingTo("20.00");
        assertThat(queue.acceptSuggestion(TEACHER, pending.correctionId()).pointsObtained())
                .isEqualByComparingTo(suggestion.suggestedPoints());
        assertThat(queue.history(TEACHER, false, pending.correctionId())).singleElement()
                .satisfies(row -> assertThat(row.suggestedPoints()).isEqualByComparingTo(suggestion.suggestedPoints()));
    }

    @Test
    @DisplayName("HU91 (#8457): un review_reason desconocido se muestra como REVIEW")
    void anUnknownReasonIsShownAsReview() {
        final UUID delivery = closeDelivery(seed(true, ANSWER));
        llm.answer(LlmCorrectionPortStub.suggested(true, "SOME_FUTURE_REASON"));
        suggestions.requestAwaiting();

        assertThat(queue.pending(TestOrganizations.PRIMARY, TEACHER).getFirst().suggestion().reviewReason()).isEqualTo(ReviewReason.REVIEW);
        assertThat(suggestionOf(delivery).get("suggestion_reason")).as("en la base queda el valor original")
                .isEqualTo("SOME_FUTURE_REASON");
    }

    @Test
    @DisplayName("HU91 escenario 4 (#8457): una pregunta cargada a mano aparece sin material para sugerir")
    void aHandWrittenQuestionShowsNoOrigin() {
        closeDelivery(seed(false, ANSWER));

        final CorrectionSuggestionResponse suggestion = queue.pending(TestOrganizations.PRIMARY, TEACHER).getFirst().suggestion();

        assertThat(suggestion.status()).isEqualTo(SuggestionStatus.NO_ORIGIN);
        assertThat(suggestion.correct()).isNull();
        assertThat(suggestion.suggestedPoints()).isNull();
    }

    @Test
    @DisplayName("HU91-CA3 escenario 3 (#8457): con un pedido rechazado (4xx) la cola la muestra sin sugerencia ni puntaje")
    void aFailedRequestShowsNoSuggestion() {
        closeDelivery(seed(true, ANSWER));
        llm.answer(new LlmCorrectionPort.Unavailable(LlmCorrectionPort.Failure.CLIENT_ERROR));
        suggestions.requestAwaiting();

        final CorrectionSuggestionResponse suggestion = queue.pending(TestOrganizations.PRIMARY, TEACHER).getFirst().suggestion();

        assertThat(suggestion.status()).isEqualTo(SuggestionStatus.UNAVAILABLE);
        assertThat(suggestion.suggestedPoints()).isNull();
    }

    @Test
    @DisplayName("HU91 respaldo lexico: con la IA caida el resultado sin IA queda guardado pero la cola no lo muestra ni se acepta")
    void aWaitingFallbackIsStoredButNotShown() {
        final UUID delivery = closeDelivery(seed(true, ANSWER));
        llm.answer(LlmCorrectionPortStub.aiUnavailable(true, "FULL_COVERAGE"));

        assertThat(suggestions.requestAwaiting()).isZero();

        final Map<String, Object> stored = suggestionOf(delivery);
        assertThat(stored.get("suggestion_status")).isEqualTo(SuggestionStatus.REQUESTED.name());
        assertThat(stored.get("suggestion_correct")).isEqualTo(true);
        assertThat(stored.get("suggestion_reason")).isEqualTo("FULL_COVERAGE");
        assertThat(String.valueOf(stored.get("suggestion_detail"))).contains("\"ai_outcome\": \"UNAVAILABLE\"");
        assertThat(jdbc.queryForObject("SELECT suggested_at FROM teoricos.manual_correction", Instant.class)).isNull();
        final PendingCorrectionResponse pending = queue.pending(TestOrganizations.PRIMARY, TEACHER).getFirst();
        assertThat(pending.suggestion().status()).isEqualTo(SuggestionStatus.REQUESTED);
        assertThat(pending.suggestion().correct()).isNull();
        assertThat(pending.suggestion().suggestedPoints()).isNull();
        assertThatThrownBy(() -> queue.acceptSuggestion(TEACHER, pending.correctionId()))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        // El profesor corrige a mano mientras se espera: el historial no copia el respaldo como sugerencia.
        queue.settle(TEACHER, pending.correctionId(), new BigDecimal("20.00"));
        assertThat(queue.history(TEACHER, false, pending.correctionId())).singleElement().satisfies(row -> {
            assertThat(row.suggestionCorrect()).isNull();
            assertThat(row.suggestionReason()).isNull();
            assertThat(row.suggestedPoints()).isNull();
        });
    }

    @Test
    @DisplayName("HU91 respaldo lexico / D20: al vencer give-up-after con un timeout queda la sugerencia sin IA, el profesor "
            + "la ve en la cola y no se asienta sola")
    void theFallbackBecomesTheSuggestionAfterTheWindow() {
        final UUID delivery = closeDelivery(seed(true, ANSWER));
        llm.answer(LlmCorrectionPortStub.aiUnavailable(true, "FULL_COVERAGE"));
        suggestions.requestAwaiting();
        // El ultimo intento es un timeout ya pasada la ventana: se usa el respaldo del intento anterior.
        llm.answer(new LlmCorrectionPort.Unavailable(LlmCorrectionPort.Failure.TRANSPORT));
        jdbc.update("UPDATE teoricos.manual_correction SET suggestion_requested_at = now() - interval '2 hours', "
                + "suggestion_attempted_at = now() - interval '2 minutes'");

        assertThat(suggestions.requestAwaiting()).isZero();

        assertThat(llm.calls()).hasSize(2);
        final Map<String, Object> stored = suggestionOf(delivery);
        assertThat(stored.get("suggestion_status")).isEqualTo(SuggestionStatus.SUGGESTED.name());
        assertThat(stored.get("suggestion_source")).isEqualTo("LLM_SERVICE");
        assertThat(jdbc.queryForObject("SELECT suggested_at FROM teoricos.manual_correction", Instant.class)).isNotNull();
        final PendingCorrectionResponse pending = queue.pending(TestOrganizations.PRIMARY, TEACHER).getFirst();
        final CorrectionSuggestionResponse suggestion = pending.suggestion();
        assertThat(suggestion.status()).isEqualTo(SuggestionStatus.SUGGESTED);
        assertThat(suggestion.aiOutcome()).isEqualTo("UNAVAILABLE");
        assertThat(suggestion.correctionPath()).isEqualTo("NO_AI");
        assertThat(suggestion.score()).isNull();
        assertThat(suggestion.justification()).isNull();
        assertThat(suggestion.suggestedPoints()).as("binario, como NOT_APPLIED").isEqualByComparingTo("60.00");
        assertThat(suggestion.matchedTerms()).containsExactly("pila", "lifo");
        assertThat(promotion.isPromotable(corrections.findById(pending.correctionId()).orElseThrow()))
                .as("D20: una falla tecnica nunca se asienta sola").isFalse();
        assertThat(evaluations.findByDeliveryId(delivery).orElseThrow().getStatus()).isEqualTo(EvaluationStatus.PENDING);

        assertThat(queue.acceptSuggestion(TEACHER, pending.correctionId()).pointsObtained()).isEqualByComparingTo("60.00");
        assertThat(queue.history(TEACHER, false, pending.correctionId())).singleElement().satisfies(row -> {
            assertThat(row.suggestionCorrect()).isTrue();
            assertThat(row.suggestedPoints()).isEqualByComparingTo("60.00");
        });
        assertThat(jdbc.queryForObject("SELECT ai_assisted FROM teoricos.manual_correction", Boolean.class))
                .as("HU121: la IA no corrigio").isFalse();
    }

    @Test
    @DisplayName("HU91 respaldo lexico / D17: una falla no reintentable despues del respaldo deja UNAVAILABLE sin datos")
    void aNonRetryableFailureAfterTheFallbackClearsIt() {
        final UUID delivery = closeDelivery(seed(true, ANSWER));
        llm.answer(LlmCorrectionPortStub.aiUnavailable(true, "FULL_COVERAGE"));
        suggestions.requestAwaiting();
        llm.answer(new LlmCorrectionPort.Unavailable(LlmCorrectionPort.Failure.REJECTED));
        attemptedMinutesAgo(2);

        assertThat(suggestions.requestAwaiting()).isZero();

        final Map<String, Object> stored = suggestionOf(delivery);
        assertThat(stored.get("suggestion_status")).isEqualTo(SuggestionStatus.UNAVAILABLE.name());
        assertThat(stored.get("suggestion_correct")).isNull();
        assertThat(stored.get("suggestion_reason")).isNull();
        assertThat(stored.get("suggestion_detail")).isNull();
    }

    @Test
    @DisplayName("HU91 respaldo lexico: si la IA responde APPLIED despues de un AiUnavailable, gana la de IA")
    void aLaterAppliedSuggestionReplacesTheFallback() {
        final UUID delivery = closeDelivery(seed(true, ANSWER));
        llm.answer(LlmCorrectionPortStub.aiUnavailable(false, "NO_COVERAGE"));
        suggestions.requestAwaiting();
        llm.answer(LlmCorrectionPortStub.applied(true, "RUBRIC_MET", 0.75, "Cumple la rubrica"));
        attemptedMinutesAgo(2);

        assertThat(suggestions.requestAwaiting()).isEqualTo(1);

        final Map<String, Object> stored = suggestionOf(delivery);
        assertThat(stored.get("suggestion_status")).isEqualTo(SuggestionStatus.SUGGESTED.name());
        assertThat(stored.get("suggestion_reason")).isEqualTo("RUBRIC_MET");
        final CorrectionSuggestionResponse suggestion = queue.pending(TestOrganizations.PRIMARY, TEACHER).getFirst()
                .suggestion();
        assertThat(suggestion.aiOutcome()).isEqualTo("APPLIED");
        assertThat(suggestion.score()).isEqualTo(0.75);
        assertThat(suggestion.suggestedPoints()).isEqualByComparingTo("45.00");
    }

    @Test
    @DisplayName("HU91-CA2 (#8457): aceptar asienta el puntaje sugerido y el historial guarda autor y sugerencia original")
    void acceptingSettlesTheSuggestedPoints() {
        final UUID delivery = closeDelivery(seed(true, ANSWER));
        suggestions.requestAwaiting();
        final UUID correction = queue.pending(TestOrganizations.PRIMARY, TEACHER).getFirst().correctionId();

        assertThat(queue.acceptSuggestion(TEACHER, correction).pointsObtained()).isEqualByComparingTo("60.00");

        assertThat(jdbc.queryForObject("SELECT points_obtained FROM teoricos.evaluation_item WHERE id = ?",
                BigDecimal.class, evaluationItemOf(delivery))).isEqualByComparingTo("60.00");
        assertThat(queue.history(TEACHER, false, correction)).singleElement().satisfies(row -> {
            assertThat(row.teacherId()).isEqualTo(TEACHER);
            assertThat(row.newPoints()).isEqualByComparingTo("60.00");
            assertThat(row.suggestionCorrect()).isTrue();
            assertThat(row.suggestionReason()).isEqualTo(ReviewReason.FULL_COVERAGE);
            assertThat(row.suggestedPoints()).isEqualByComparingTo("60.00");
        });
    }

    @Test
    @DisplayName("HU91-CA2 escenario 2 (#8457): el profesor pone otro puntaje y el historial guarda la sugerencia original")
    void theTeacherOverridesTheSuggestion() {
        closeDelivery(seed(true, ANSWER));
        suggestions.requestAwaiting();
        final UUID correction = queue.pending(TestOrganizations.PRIMARY, TEACHER).getFirst().correctionId();

        queue.settle(TEACHER, correction, new BigDecimal("20.00"));

        final CorrectionHistoryResponse row = queue.history(TEACHER, false, correction).getFirst();
        assertThat(row.teacherId()).isEqualTo(TEACHER);
        assertThat(row.newPoints()).isEqualByComparingTo("20.00");
        assertThat(row.suggestionCorrect()).isTrue();
        assertThat(row.suggestedPoints()).isEqualByComparingTo("60.00");
    }

    @Test
    @DisplayName("HU91-CA2 (#8457): corregir una respuesta sin sugerencia deja el historial sin sugerencia")
    void aCorrectionWithoutSuggestionKeepsTheHistoryWithoutIt() {
        closeDelivery(seed(false, ANSWER));
        final UUID correction = queue.pending(TestOrganizations.PRIMARY, TEACHER).getFirst().correctionId();

        queue.settle(TEACHER, correction, new BigDecimal("20.00"));

        final CorrectionHistoryResponse row = queue.history(TEACHER, false, correction).getFirst();
        assertThat(row.suggestionCorrect()).isNull();
        assertThat(row.suggestionReason()).isNull();
        assertThat(row.suggestedPoints()).isNull();
    }

    @Test
    @DisplayName("HU91-CA2 (#8457): no se puede aceptar una respuesta sin sugerencia")
    void aResponseWithoutSuggestionCannotBeAccepted() {
        closeDelivery(seed(false, ANSWER));
        final UUID correction = queue.pending(TestOrganizations.PRIMARY, TEACHER).getFirst().correctionId();

        assertThatThrownBy(() -> queue.acceptSuggestion(TEACHER, correction))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    @DisplayName("HU91-CA2 (#8457): aceptar una respuesta ya corregida da 409 y no cambia la nota")
    void anAlreadyCorrectedAnswerCannotBeAccepted() {
        final UUID delivery = closeDelivery(seed(true, ANSWER));
        suggestions.requestAwaiting();
        final UUID correction = queue.pending(TestOrganizations.PRIMARY, TEACHER).getFirst().correctionId();
        queue.settle(TEACHER, correction, new BigDecimal("20.00"));

        assertThatThrownBy(() -> queue.acceptSuggestion(TEACHER, correction))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        assertThat(jdbc.queryForObject("SELECT points_obtained FROM teoricos.evaluation_item WHERE id = ?",
                BigDecimal.class, evaluationItemOf(delivery))).isEqualByComparingTo("20.00");
    }

    @Test
    @DisplayName("HU91-CA2 (#8457): otro profesor no puede aceptar la sugerencia de un contenido ajeno")
    void anotherTeacherCannotAccept() {
        final UUID delivery = closeDelivery(seed(true, ANSWER));
        suggestions.requestAwaiting();
        final UUID correction = queue.pending(TestOrganizations.PRIMARY, TEACHER).getFirst().correctionId();

        assertThatThrownBy(() -> queue.acceptSuggestion("prof-ajeno", correction))
                .isInstanceOf(OwnershipDeniedException.class);
        assertThat(jdbc.queryForObject("SELECT points_obtained FROM teoricos.evaluation_item WHERE id = ?",
                BigDecimal.class, evaluationItemOf(delivery))).isNull();
    }

    @Test
    @DisplayName("HU91 (#8457): el resultado que ve el alumno no trae la sugerencia, los terminos ni el motivo")
    void theStudentNeverSeesTheSuggestion() throws Exception {
        final UUID delivery = closeDelivery(seed(true, ANSWER));
        suggestions.requestAwaiting();

        final String json = mapper.writeValueAsString(closure.result(STUDENT, delivery));

        assertThat(json).doesNotContain("suggest").doesNotContain("matched_terms").doesNotContain("missing_terms")
                .doesNotContain("FULL_COVERAGE").doesNotContain("LLM_SERVICE").doesNotContain("lifo");
    }

    @Test
    @DisplayName("HU91 (#8457) / D25: la cola con sugerencia lleva el student_id pero no el id de la entrega")
    void theQueueWithSuggestionCarriesTheStudentButNotTheDelivery() throws Exception {
        final UUID delivery = closeDelivery(seed(true, ANSWER));
        suggestions.requestAwaiting();

        final List<PendingCorrectionResponse> pending = queue.pending(TestOrganizations.PRIMARY, TEACHER);

        assertThat(mapper.writeValueAsString(pending)).contains(STUDENT).doesNotContain(delivery.toString());
    }

    @Test
    @DisplayName("HU91 seguridad (#8459): el log no lleva la respuesta, la rubrica, el enunciado ni los terminos")
    void theLogNeverCarriesTheTexts(final CapturedOutput output) {
        closeDelivery(seed(true, ANSWER));

        suggestions.requestAwaiting();
        queue.pending(TestOrganizations.PRIMARY, TEACHER);

        assertThat(output.getAll()).contains("[HU91] Sugerencia guardada")
                .doesNotContain(ANSWER).doesNotContain(RUBRIC).doesNotContain(STATEMENT)
                .doesNotContain("\"lifo\"").doesNotContain("matched_terms");
    }

    @Test
    @DisplayName("HU91 seguridad (#8459): ante un pedido rechazado el log tampoco lleva los textos")
    void theFailureLogNeverCarriesTheTexts(final CapturedOutput output) {
        closeDelivery(seed(true, ANSWER));
        llm.answer(new LlmCorrectionPort.Unavailable(LlmCorrectionPort.Failure.CLIENT_ERROR));

        suggestions.requestAwaiting();

        assertThat(output.getAll()).contains("motivo=client_error")
                .doesNotContain(ANSWER).doesNotContain(RUBRIC).doesNotContain(STATEMENT);
    }

    @Test
    @DisplayName("HU91 autorizacion (#8459): otro profesor no ve la respuesta ni su sugerencia en su cola")
    void anotherTeacherDoesNotSeeTheSuggestion() {
        closeDelivery(seed(true, ANSWER));
        suggestions.requestAwaiting();

        assertThat(queue.pending(TestOrganizations.PRIMARY, TEACHER)).hasSize(1);
        assertThat(queue.pending(TestOrganizations.PRIMARY, "prof-ajeno")).isEmpty();
    }

    @Test
    @DisplayName("HU91-CA5 / HU82 (#8459): a una entrega con el plazo vencido no se le pide sugerencia")
    void anExpiredDeliveryIsNotRequested() {
        final UUID delivery = closeDelivery(seed(true, ANSWER));
        jdbc.update("UPDATE teoricos.evaluation SET correction_due_at = now() - interval '1 minute' "
                + "WHERE delivery_id = ?", delivery);

        assertThat(suggestions.requestAwaiting()).isZero();
        assertThat(llm.calls()).isEmpty();
    }

    @Test
    @DisplayName("HU91 escenario 1 (#8459): la nota oficial se calcula recien cuando el profesor acepta")
    void theOfficialGradeWaitsForTheTeacher() {
        final UUID delivery = closeDelivery(seed(true, ANSWER));
        suggestions.requestAwaiting();
        assertThat(evaluations.findByDeliveryId(delivery).orElseThrow().getGrade()).isNull();

        final UUID correction = queue.pending(TestOrganizations.PRIMARY, TEACHER).getFirst().correctionId();
        assertThat(queue.acceptSuggestion(TEACHER, correction).challengeGraded()).isTrue();

        final EvaluationEntity evaluation = evaluations.findByDeliveryId(delivery).orElseThrow();
        assertThat(evaluation.getStatus()).isEqualTo(EvaluationStatus.FINAL);
        assertThat(evaluation.getGrade()).as("60 de la abierta aceptada y 40 de la objetiva")
                .isEqualByComparingTo("100.00");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.outbox_event WHERE event_type = "
                + "'CHALLENGE_CORRECTED'", Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("HU91 review HU121 (#10479): una respuesta intentada hace poco espera y el barrido sigue con las demas")
    void aRecentlyAttemptedAnswerDoesNotBlockTheOthers() {
        final UUID stuck = closeDelivery(seed(true, "respuesta que falla"));
        // La segunda pregunta es otra del mismo pedido: el mismo origen chocaria con ux_items_author_origin.
        jdbc.update("UPDATE teoricos.items SET origin_position = 9 WHERE origin_position = 3");
        final UUID next = closeDelivery(seed(true, ANSWER));
        jdbc.update("UPDATE teoricos.manual_correction SET suggestion_attempted_at = now() WHERE id = ("
                + "SELECT mc.id FROM teoricos.manual_correction mc JOIN teoricos.evaluation_item ei "
                + "ON ei.id = mc.evaluation_item_id JOIN teoricos.evaluation e ON e.id = ei.evaluation_id "
                + "WHERE e.delivery_id = ?)", stuck);

        assertThat(suggestions.requestAwaiting()).isEqualTo(1);

        assertThat(llm.calls()).singleElement()
                .satisfies(call -> assertThat(call.request().studentAnswer()).isEqualTo(ANSWER));
        assertThat(suggestionOf(next).get("suggestion_status")).isEqualTo(SuggestionStatus.SUGGESTED.name());
        assertThat(suggestionOf(stuck).get("suggestion_status")).isEqualTo(SuggestionStatus.REQUESTED.name());
    }

    @Test
    @DisplayName("HU91 review HU121 (#10479): un review_reason mas largo que la columna se recorta y se muestra como REVIEW")
    void aTooLongReasonIsTruncated() {
        final UUID delivery = closeDelivery(seed(true, ANSWER));
        llm.answer(LlmCorrectionPortStub.suggested(true, "R".repeat(80)));

        assertThat(suggestions.requestAwaiting()).isEqualTo(1);

        assertThat(String.valueOf(suggestionOf(delivery).get("suggestion_reason"))).hasSize(64);
        assertThat(queue.pending(TestOrganizations.PRIMARY, TEACHER).getFirst().suggestion().reviewReason()).isEqualTo(ReviewReason.REVIEW);
    }

    @Test
    @DisplayName("HU91 review 8 (#8458): la respuesta en blanco queda con su propio motivo en la metrica")
    void aBlankAnswerIsCountedAsSuch() {
        final UUID delivery = closeDelivery(seed(true, "   "));
        final double before = blankAnswers();

        suggestions.requestAwaiting();

        assertThat(blankAnswers()).isEqualTo(before + 1);
        // Avisos de IA: el profesor ve que el alumno no respondio, no que la IA fallo.
        assertThat(suggestionOf(delivery).get("suggestion_unavailable_reason"))
                .isEqualTo(AiUnavailableReason.BLANK_ANSWER.name());
        assertThat(llm.calls()).isEmpty();
    }

    @Test
    @DisplayName("HU91 / LLM-EP12-H02: la cola muestra el motivo del juez con IA, el camino y needs_review")
    void theQueueShowsTheAiPath() {
        closeDelivery(seed(true, ANSWER));
        llm.answer(LlmCorrectionPortStub.judged(true, "JUDGED_CONFIDENT", false));
        suggestions.requestAwaiting();

        final CorrectionSuggestionResponse suggestion = queue.pending(TestOrganizations.PRIMARY, TEACHER).getFirst().suggestion();

        assertThat(suggestion.reviewReason()).isEqualTo(ReviewReason.JUDGED_CONFIDENT);
        assertThat(suggestion.needsReview()).isFalse();
        assertThat(suggestion.correctionPath()).isEqualTo("AI");
        assertThat(suggestion.suggestedPoints()).isEqualByComparingTo("60.00");
    }

    @Test
    @DisplayName("HU91 / D19-D21: la cola muestra el puntaje ponderado por score, el ai_outcome y la justificacion")
    void theQueueShowsTheRubricScore() {
        closeDelivery(seed(true, ANSWER));
        llm.answer(LlmCorrectionPortStub.applied(true, "RUBRIC_MET", 0.5, "Cumple la rubrica"));
        suggestions.requestAwaiting();

        final CorrectionSuggestionResponse suggestion = queue.pending(TestOrganizations.PRIMARY, TEACHER).getFirst().suggestion();

        assertThat(suggestion.reviewReason()).isEqualTo(ReviewReason.RUBRIC_MET);
        assertThat(suggestion.aiOutcome()).isEqualTo("APPLIED");
        assertThat(suggestion.score()).isEqualTo(0.5);
        assertThat(suggestion.justification()).isEqualTo("Cumple la rubrica");
        // D21: la abierta vale 60; con score 0.5 el puntaje sugerido es 30.00 (2 decimales, CI-69).
        assertThat(suggestion.suggestedPoints()).isEqualByComparingTo("30.00");
        // D24: sin criterios no hay desglose.
        assertThat(suggestion.criteriaScores()).isNull();
    }

    @Test
    @DisplayName("D24 T-R3: la cola muestra el desglose por criterio y el puntaje sugerido sigue saliendo de score")
    void theQueueShowsTheBreakdownByCriterion() {
        final UUID delivery = closeDelivery(seed(true, ANSWER));
        llm.answer(LlmCorrectionPortStub.appliedWithCriteria(0.6, List.of(
                new OpenAnswerCorrectionResponse.CriterionScore("concepto", "Concepto", new BigDecimal("60"), 1.0,
                        "Explica bien el concepto"),
                new OpenAnswerCorrectionResponse.CriterionScore("ejemplo", "Ejemplo", new BigDecimal("40"), 0.0,
                        "Falta un ejemplo propio"))));
        suggestions.requestAwaiting();

        final CorrectionSuggestionResponse suggestion = queue.pending(TestOrganizations.PRIMARY, TEACHER).getFirst().suggestion();

        assertThat(suggestion.criteriaScores()).extracting(CriterionScoreResponse::key).containsExactly("concepto", "ejemplo");
        assertThat(suggestion.criteriaScores().getFirst().weight()).isEqualByComparingTo("60");
        assertThat(suggestion.criteriaScores().getFirst().score()).isEqualTo(1.0);
        assertThat(suggestion.criteriaScores().get(1).justification()).isEqualTo("Falta un ejemplo propio");
        // SuggestedScore no cambia: 0.6 de los 60 puntos de la abierta, sin recalcular con el desglose.
        assertThat(suggestion.suggestedPoints()).isEqualByComparingTo("36.00");

        queue.acceptSuggestion(TEACHER, queue.pending(TestOrganizations.PRIMARY, TEACHER).getFirst().correctionId());

        // El alumno no ve los fundamentos por criterio: son solo para el docente.
        assertThat(feedbackOf(delivery).values()).noneMatch(value -> String.valueOf(value).contains("Falta un ejemplo"));
    }

    @Test
    @DisplayName("HU121 escenario 1: aceptar una sugerencia APPLIED con devolucion editada guarda esa devolucion y ai_assisted")
    void acceptingWithEditedFeedbackStoresItAsAiAssisted() {
        final UUID delivery = closeDelivery(seed(true, ANSWER));
        llm.answer(LlmCorrectionPortStub.applied(true, "RUBRIC_MET", 0.5, "Cumple la rubrica"));
        suggestions.requestAwaiting();
        final UUID correction = queue.pending(TestOrganizations.PRIMARY, TEACHER).getFirst().correctionId();

        queue.acceptSuggestion(TEACHER, correction, "Bien, pero falto un ejemplo");

        assertThat(feedbackOf(delivery)).containsEntry("teacher_feedback", "Bien, pero falto un ejemplo")
                .containsEntry("ai_assisted", true);
    }

    @Test
    @DisplayName("HU121 escenario 2: aceptar sin devolucion no le muestra al alumno la justificacion de la IA")
    void acceptingWithoutFeedbackNeverShowsTheJustification() {
        final UUID delivery = closeDelivery(seed(true, ANSWER));
        llm.answer(LlmCorrectionPortStub.applied(true, "RUBRIC_MET", 0.5, "Cumple la rubrica"));
        suggestions.requestAwaiting();
        final UUID correction = queue.pending(TestOrganizations.PRIMARY, TEACHER).getFirst().correctionId();

        queue.acceptSuggestion(TEACHER, correction);

        assertThat(feedbackOf(delivery).get("teacher_feedback")).isNull();
        assertThat(feedbackOf(delivery)).containsEntry("ai_assisted", true);
    }

    @Test
    @DisplayName("HU121-CA1: aceptar otra vez la misma sugerencia guarda la devolucion nueva")
    void acceptingAgainKeepsTheNewFeedback() {
        final UUID delivery = closeDelivery(seed(true, ANSWER));
        llm.answer(LlmCorrectionPortStub.applied(true, "RUBRIC_MET", 0.5, "Cumple la rubrica"));
        suggestions.requestAwaiting();
        final UUID correction = queue.pending(TestOrganizations.PRIMARY, TEACHER).getFirst().correctionId();
        queue.acceptSuggestion(TEACHER, correction);

        queue.acceptSuggestion(TEACHER, correction, "Bien planteado");

        assertThat(feedbackOf(delivery)).containsEntry("teacher_feedback", "Bien planteado")
                .containsEntry("ai_assisted", true);
    }

    @Test
    @DisplayName("COR-04 / HU121-CA3: repetir el puntaje conserva ai_assisted y permite actualizar la devolucion")
    void reSettlingTheSameScorePreservesAiAssistance() {
        final UUID delivery = closeDelivery(seed(true, ANSWER));
        llm.answer(LlmCorrectionPortStub.applied(true, "RUBRIC_MET", 0.5, "Cumple la rubrica"));
        suggestions.requestAwaiting();
        final UUID correction = queue.pending(TestOrganizations.PRIMARY, TEACHER).getFirst().correctionId();
        final BigDecimal accepted = queue.acceptSuggestion(TEACHER, correction).pointsObtained();

        final int historySize = queue.history(TEACHER, false, correction).size();
        queue.settle(TEACHER, correction, accepted, "Revisada a mano", "Nueva devolucion");

        assertThat(feedbackOf(delivery)).containsEntry("ai_assisted", true)
                .containsEntry("teacher_feedback", "Nueva devolucion");
        assertThat(queue.history(TEACHER, false, correction)).hasSize(historySize);
    }

    @Test
    @DisplayName("COR-04 / HU121: aceptar una sugerencia equivalente no reclasifica una decision manual")
    void acceptingAnEquivalentSuggestionPreservesManualAssistance() {
        final UUID delivery = closeDelivery(seed(true, ANSWER));
        llm.answer(LlmCorrectionPortStub.applied(true, "RUBRIC_MET", 0.5, "Cumple la rubrica"));
        suggestions.requestAwaiting();
        final UUID correction = queue.pending(TestOrganizations.PRIMARY, TEACHER).getFirst().correctionId();
        queue.settle(TEACHER, correction, new BigDecimal("30.00"));
        final int historySize = queue.history(TEACHER, false, correction).size();

        queue.acceptSuggestion(TEACHER, correction, "Nueva devolucion");

        assertThat(feedbackOf(delivery)).containsEntry("ai_assisted", false)
                .containsEntry("teacher_feedback", "Nueva devolucion");
        assertThat(queue.history(TEACHER, false, correction)).hasSize(historySize);
    }

    @Test
    @DisplayName("COR-08 / HU91-CA6: dos workers comparten un lease y el HTTP no mantiene una transaccion")
    void concurrentWorkersClaimTheSuggestionBeforeHttp() throws Exception {
        closeDelivery(seed(true, ANSWER));
        final UUID correction = queue.pending(TestOrganizations.PRIMARY, TEACHER).getFirst().correctionId();
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        llm.whileAnswering(() -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            entered.countDown();
            try {
                assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(ex);
            }
        });
        try (var executor = Executors.newSingleThreadExecutor()) {
            final var first = executor.submit(() -> suggestions.request(correction));
            try {
                assertThat(entered.await(10, TimeUnit.SECONDS)).isTrue();
                assertThat(suggestions.request(correction)).isFalse();
                assertThat(llm.calls()).hasSize(1);
            } finally {
                release.countDown();
            }
            assertThat(first.get(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    @DisplayName("HU121 escenario 3: aceptar una sugerencia sin IA (NOT_APPLIED) no marca ai_assisted")
    void acceptingANonAiSuggestionIsNotAiAssisted() {
        final UUID delivery = closeDelivery(seed(true, ANSWER));
        suggestions.requestAwaiting();
        final UUID correction = queue.pending(TestOrganizations.PRIMARY, TEACHER).getFirst().correctionId();

        queue.acceptSuggestion(TEACHER, correction, "Correcta");

        assertThat(feedbackOf(delivery)).containsEntry("teacher_feedback", "Correcta")
                .containsEntry("ai_assisted", false);
    }

    @Test
    @DisplayName("HU121-CA3: una nota puesta a mano guarda la devolucion y no cuenta como corregida con IA")
    void aManualGradeIsNotAiAssisted() {
        final UUID delivery = closeDelivery(seed(true, ANSWER));
        llm.answer(LlmCorrectionPortStub.applied(true, "RUBRIC_MET", 0.5, "Cumple la rubrica"));
        suggestions.requestAwaiting();
        final UUID correction = queue.pending(TestOrganizations.PRIMARY, TEACHER).getFirst().correctionId();

        queue.settle(TEACHER, correction, new BigDecimal("20.00"), null, "Faltan conceptos clave");

        assertThat(feedbackOf(delivery)).containsEntry("teacher_feedback", "Faltan conceptos clave")
                .containsEntry("ai_assisted", false);
    }

    @Test
    @DisplayName("HU121-CA1: PostgreSQL rechaza una devolucion de mas de 2000 caracteres")
    void theDatabaseRejectsATooLongFeedback() {
        closeDelivery(seed(false, ANSWER));

        assertThatThrownBy(() -> jdbc.update("UPDATE teoricos.manual_correction SET teacher_feedback = repeat('a', 2001)"))
                .hasMessageContaining("ck_manual_correction_feedback_length");
    }

    private Map<String, Object> feedbackOf(final UUID delivery) {
        return jdbc.queryForMap("SELECT teacher_feedback, ai_assisted FROM teoricos.manual_correction "
                + "WHERE evaluation_item_id = ?", evaluationItemOf(delivery));
    }

    @Test
    @DisplayName("HU91-CA5 / LLM-EP12-H02: aunque el juez este seguro (needs_review false) la nota espera al profesor")
    void aConfidentJudgeStillWaitsForTheTeacher() {
        final UUID delivery = closeDelivery(seed(true, ANSWER));
        llm.answer(LlmCorrectionPortStub.judged(true, "JUDGED_CONFIDENT", false));

        suggestions.requestAwaiting();

        final EvaluationEntity evaluation = evaluations.findByDeliveryId(delivery).orElseThrow();
        assertThat(evaluation.getStatus()).isEqualTo(EvaluationStatus.PENDING);
        assertThat(evaluation.getGrade()).isNull();
        assertThat(jdbc.queryForObject("SELECT points_obtained FROM teoricos.evaluation_item WHERE id = ?",
                BigDecimal.class, evaluationItemOf(delivery))).isNull();
    }

    private double blankAnswers() {
        return meters.counter(LlmCorrectionPort.REQUESTS_METRIC, LlmCorrectionPort.OUTCOME_TAG,
                LlmCorrectionPort.Failure.BLANK_ANSWER.tag()).count();
    }

    private void attemptedMinutesAgo(final int minutes) {
        jdbc.update("UPDATE teoricos.manual_correction SET suggestion_attempted_at = now() - make_interval(mins => ?)",
                minutes);
    }

    private record Seeded(UUID contentId, UUID deliveryId) {
    }

    // Una abierta de 60 importada del generador (o cargada a mano) y una objetiva de 40. El contenido usa la
    // copia de la abierta, como hace HU50 al componer. Con la correccion con IA pedida (HU123), como las
    // preguntas que HU91 siempre sugirio.
    private Seeded seed(final boolean imported, final String answer) {
        return seed(imported ? OpenQuestion.generated() : OpenQuestion.handWritten(), answer);
    }

    /**
     * HU123 - Como esta la pregunta abierta del escenario, para que cada test diga lo que cambia en lugar de pasar
     * booleanos posicionales.
     *
     * @param fromGenerator            si el item del banco tiene el origen completo del generador
     * @param aiCorrection             la marca de la version que se compone
     * @param inCourse                 si el banco tiene la cohorte del curso (HU111); la copia de HU50 no la hereda
     * @param newerVersionAiCorrection la marca de una version 2 que se edito despues de componer, o {@code null}
     * @param composeBank              si el contenido apunta al item del banco y no a una copia de HU50
     */
    private record OpenQuestion(boolean fromGenerator, boolean aiCorrection, boolean inCourse,
                                Boolean newerVersionAiCorrection, boolean composeBank) {

        static OpenQuestion generated() {
            return new OpenQuestion(true, true, false, null, false);
        }

        static OpenQuestion handWritten() {
            return new OpenQuestion(false, true, false, null, false);
        }

        OpenQuestion withoutAiCorrection() {
            return new OpenQuestion(fromGenerator, false, inCourse, newerVersionAiCorrection, composeBank);
        }

        OpenQuestion inACourse() {
            return new OpenQuestion(fromGenerator, aiCorrection, true, newerVersionAiCorrection, composeBank);
        }

        OpenQuestion editedAfterComposing(final boolean newerAiCorrection) {
            return new OpenQuestion(fromGenerator, aiCorrection, inCourse, newerAiCorrection, composeBank);
        }

        OpenQuestion composedFromTheBank() {
            return new OpenQuestion(fromGenerator, aiCorrection, inCourse, newerVersionAiCorrection, true);
        }
    }

    private Seeded seed(final OpenQuestion question, final String answer) {
        return seed(question, answer, TestOrganizations.PRIMARY);
    }

    /**
     * HU112 - The same scenario with the bank and content in the requested organization.
     *
     * @param question     open-question setup
     * @param answer       student answer
     * @param organization organization of the bank and content
     * @return content and delivery
     */
    private Seeded seed(final OpenQuestion question, final String answer, final UUID organization) {
        final ItemEntity bank = new ItemEntity(organization, TEACHER, NOW);
        if (question.inCourse()) {
            bank.setCourseCohortId(COHORT);
        }
        if (question.fromGenerator()) {
            bank.setOriginGenerationRequestId(GENERATION);
            bank.setOriginPosition(3);
            bank.setOriginCourseCohortId(COHORT);
            bank.setOriginSource(ItemOriginSource.GENERATOR);
        }
        bank.addVersion(STATEMENT, ItemType.OPEN_ANSWER, "{\"instructions\":\"Maximo 5 lineas\"}",
                "{\"rubric\":\"" + RUBRIC + "\"}", NOW, question.aiCorrection());
        final ItemEntity savedBank = items.saveAndFlush(bank);
        final ItemVersionEntity bankVersion = savedBank.getVersions().getFirst();
        final ItemEntity composed = question.composeBank() ? savedBank : items.saveAndFlush(
                ItemEntity.copyOf(bankVersion, TEACHER, NOW));
        final ItemVersionEntity open = composed.getVersions().getFirst();
        if (question.newerVersionAiCorrection() != null) {
            composed.addVersion(STATEMENT, ItemType.OPEN_ANSWER, open.getPayload(), open.getCriterion(), NOW,
                    question.newerVersionAiCorrection());
            items.saveAndFlush(composed);
        }
        final ItemEntity objectiveItem = new ItemEntity(organization, TEACHER, NOW);
        objectiveItem.addVersion("La pila es FIFO", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":false}", NOW);
        final ItemVersionEntity objective = items.saveAndFlush(objectiveItem).getVersions().getFirst();

        final ContentEntity content = new ContentEntity(organization, UUID.randomUUID(), TEACHER, NOW);
        content.setCorrection(CorrectionMode.DEFERRED);
        content.setTotalPoints(new BigDecimal("100.00"));
        content.addItem(open, 1, new BigDecimal("60.00"));
        content.addItem(objective, 2, new BigDecimal("40.00"));
        final UUID contentId = contents.saveAndFlush(content).getId();

        final UUID deliveryId = UUID.randomUUID();
        drafts.saveAndFlush(DraftAttemptEntity.builder().correctionDeadlineHours(72)
                .deliveryId(deliveryId)
                .contentId(contentId)
                .studentId(STUDENT)
                .presentedVersions(List.of(open.getId(), objective.getId()).toString())
                .answers("[{\"item_version_id\":" + open.getId() + ",\"response\":{\"answer\":\"" + answer + "\"}},"
                        + "{\"item_version_id\":" + objective.getId() + ",\"response\":{\"value\":false}}]")
                .closed(false)
                .createdAt(NOW)
                .updatedAt(NOW)
                .build());
        return new Seeded(contentId, deliveryId);
    }

    private UUID closeDelivery(final Seeded seeded) {
        closure.dispatch(new ClosureDispatchRequest(seeded.deliveryId(), null,
                new ContentBindingDto(seeded.contentId(), 1)));
        return seeded.deliveryId();
    }

    private long evaluationItemOf(final UUID delivery) {
        return jdbc.queryForObject("SELECT ei.id FROM teoricos.evaluation_item ei "
                + "JOIN teoricos.evaluation e ON e.id = ei.evaluation_id "
                + "WHERE e.delivery_id = ? AND ei.points_assigned = 60.00", Long.class, delivery);
    }

    private Map<String, Object> suggestionOf(final UUID delivery) {
        return jdbc.queryForMap("SELECT mc.suggestion_status, mc.suggestion_correct, mc.suggestion_reason, "
                + "mc.suggestion_source, mc.suggestion_detail, mc.suggestion_unavailable_reason FROM teoricos.manual_correction mc "
                + "JOIN teoricos.evaluation_item ei ON ei.id = mc.evaluation_item_id "
                + "JOIN teoricos.evaluation e ON e.id = ei.evaluation_id WHERE e.delivery_id = ?", delivery);
    }
}
