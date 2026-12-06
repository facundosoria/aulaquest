package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.corrections.PendingCorrectionResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.ReanalysisResponse;
import ar.edu.utn.frc.tup.p4.dtos.hu16.ClosureDispatchRequest;
import ar.edu.utn.frc.tup.p4.dtos.hu16.ContentBindingDto;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.ManualCorrectionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.ItemOriginSource;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.ReanalysisStatus;
import ar.edu.utn.frc.tup.p4.models.ReanalysisUnavailableReason;
import ar.edu.utn.frc.tup.p4.models.SuggestionStatus;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import ar.edu.utn.frc.tup.p4.security.OwnershipDeniedException;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Re-analisis de la sugerencia contra el esquema real migrado por Flyway en PostgreSQL: el profesor pide un nuevo
 * analisis, el barrido se lo pide al Tema 07 (de mentira, el mismo stub que usan los IT de la HU91) con una clave nueva
 * y su aclaracion, y solo un resultado {@code APPLIED} reemplaza la sugerencia.
 *
 * <p>Tiene su propio contexto por el stub; se cierra al terminar para no agotar las conexiones del PostgreSQL
 * compartido, igual que {@link CorrectionSuggestionPostgresTest}.</p>
 */
@EnabledIfDockerAvailable
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@ExtendWith(OutputCaptureExtension.class)
class SuggestionReanalysisPostgresTest {

    private static final Instant NOW = Instant.parse("2026-11-09T12:00:00Z");
    private static final UUID COHORT = UUID.fromString("3f2c1a9e-5b7d-4e8f-9a01-2b3c4d5e6f70");
    private static final UUID GENERATION = UUID.fromString("7c9e6679-7425-40de-944b-e07fc1f90ae7");
    private static final String TEACHER = "prof-reanalisis";
    private static final String STUDENT = "student-reanalisis";
    private static final String STATEMENT = "Explique que es una pila";
    private static final String ANSWER = "Una estructura LIFO donde se saca el ultimo que entro";
    private static final String CONTEXT = "Tene en cuenta que el enunciado pedia solo dos ejemplos";
    private static final int MAX = 3;
    /** El motivo de la sugerencia original de cada escenario, para ver que se conserva. */
    private static final String PREVIOUS_REASON = "RUBRIC_NOT_MET";

    @Autowired private EvaluationService closure;
    @Autowired private CorrectionSuggestionService suggestions;
    @Autowired private SuggestionReanalysisService reanalyses;
    @Autowired private SuggestionReanalysisSweep sweep;
    @Autowired private ManualCorrectionService queue;
    @Autowired private LlmCorrectionPortStub llm;
    @Autowired private ContentRepository contents;
    @Autowired private ItemRepository items;
    @Autowired private DraftAttemptRepository drafts;
    @Autowired private ManualCorrectionRepository corrections;
    @Autowired private SuggestionPromotionPolicy promotion;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private JsonMapper mapper;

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
            statement.execute("UPDATE teoricos.items SET source_item_id = NULL, source_item_version_id = NULL");
            statement.execute("DELETE FROM teoricos.item_versions");
            statement.execute("DELETE FROM teoricos.items");
        }
    }

    @Test
    @DisplayName("Re-analisis: con la sugerencia guardada la cola ofrece el re-analisis, y al pedirlo queda en curso")
    void theQueueOffersAndTracksTheReanalysis() {
        final UUID correction = suggestedAnswer(true);

        assertThat(reanalysisInQueue()).isEqualTo(new ReanalysisResponse(null, 0, MAX, true, null));

        final ReanalysisResponse requested = reanalyses.request(TEACHER, correction, CONTEXT);

        final ReanalysisResponse inProgress = new ReanalysisResponse(ReanalysisStatus.REQUESTED, 1, MAX, false,
                ReanalysisUnavailableReason.IN_PROGRESS);
        assertThat(requested).isEqualTo(inProgress);
        assertThat(reanalysisInQueue()).isEqualTo(inProgress);
        // La sugerencia anterior se sigue mostrando mientras tanto.
        assertThat(rowOf(correction).get("suggestion_status")).isEqualTo(SuggestionStatus.SUGGESTED.name());
        assertThat(queue.pending(TestOrganizations.PRIMARY, TEACHER).getFirst().suggestion()).isNotNull();
    }

    @Test
    @DisplayName("Re-analisis: el barrido manda la aclaracion con una clave nueva y un APPLIED reemplaza la sugerencia")
    void anAppliedReanalysisReplacesTheSuggestion() {
        final UUID correction = suggestedAnswer(true);
        final long evaluationItem = evaluationItemOf(correction);
        reanalyses.request(TEACHER, correction, CONTEXT);
        // La sugerencia original ya es APPLIED con RUBRIC_NOT_MET (suggestedAnswer): el re-analisis trae el veredicto
        // contrario para que se vea que la reemplazo y no que quedo la anterior.
        llm.answer(LlmCorrectionPortStub.applied(true, "RUBRIC_MET", 0.9, "Da los dos ejemplos"));

        assertThat(sweep.requestAwaiting()).isEqualTo(1);

        assertThat(llm.calls()).singleElement().satisfies(call -> {
            assertThat(call.idempotencyKey()).isEqualTo(SuggestionIdempotencyKey.ofReanalysis(evaluationItem, 1))
                    .isNotEqualTo(SuggestionIdempotencyKey.of(evaluationItem));
            assertThat(call.request().teacherContext()).isEqualTo(CONTEXT);
            assertThat(call.request().questionStatement()).isEqualTo(STATEMENT);
            assertThat(call.request().studentAnswer()).isEqualTo(ANSWER);
            assertThat(call.courseCohortId()).isEqualTo(COHORT);
            assertThat(call.organizationId()).isEqualTo(TestOrganizations.PRIMARY);
        });
        final Map<String, Object> row = rowOf(correction);
        assertThat(row.get("reanalysis_status")).isEqualTo(ReanalysisStatus.COMPLETED.name());
        // Review PR #209: terminado el pedido, la aclaracion ya no se guarda.
        assertThat(row.get("reanalysis_context")).isNull();
        assertThat(row.get("suggestion_status")).isEqualTo(SuggestionStatus.SUGGESTED.name());
        assertThat(row.get("suggestion_correct")).isEqualTo(true);
        assertThat(row.get("suggestion_reason")).isEqualTo("RUBRIC_MET");
        assertThat(String.valueOf(row.get("suggestion_detail"))).contains("APPLIED");
        assertThat(reanalysisInQueue()).isEqualTo(new ReanalysisResponse(ReanalysisStatus.COMPLETED, 1, MAX, true,
                null));
    }

    @Test
    @DisplayName("Re-analisis: sin aclaracion el cuerpo no lleva teacher_context, y cada re-analisis usa su numero")
    void eachReanalysisHasItsOwnKeyAndOnlySendsTheContextWhenThereIsOne() {
        final UUID correction = suggestedAnswer(true);
        final long evaluationItem = evaluationItemOf(correction);
        llm.answer(LlmCorrectionPortStub.applied(true, "RUBRIC_MET", 1.0, "Bien"));

        reanalyses.request(TEACHER, correction, null);
        sweep.requestAwaiting();
        reanalyses.request(TEACHER, correction, CONTEXT);
        sweep.requestAwaiting();

        assertThat(llm.calls()).hasSize(2);
        assertThat(llm.calls().get(0).request().teacherContext()).isNull();
        assertThat(llm.calls().get(0).idempotencyKey()).isEqualTo(SuggestionIdempotencyKey.ofReanalysis(evaluationItem, 1));
        assertThat(llm.calls().get(1).request().teacherContext()).isEqualTo(CONTEXT);
        assertThat(llm.calls().get(1).idempotencyKey()).isEqualTo(SuggestionIdempotencyKey.ofReanalysis(evaluationItem, 2));
    }

    @Test
    @DisplayName("Re-analisis (contrato 2026-11-10, avisos de IA): un NOT_APPLIED termina en NOT_APPLIED y no en "
            + "FAILED, conserva la sugerencia anterior y no descuenta del tope")
    void aNotAppliedResultFailsAndKeepsTheSuggestion() {
        final UUID correction = suggestedAnswer(true);
        final Map<String, Object> before = rowOf(correction);
        reanalyses.request(TEACHER, correction, null);
        llm.answer(LlmCorrectionPortStub.notApplied(false, "RUBRIC_NOT_MET"));

        assertThat(sweep.requestAwaiting()).isZero();

        final Map<String, Object> after = rowOf(correction);
        assertThat(after.get("reanalysis_status")).isEqualTo(ReanalysisStatus.NOT_APPLIED.name());
        assertThat(after.get("suggestion_correct")).isEqualTo(before.get("suggestion_correct"));
        assertThat(after.get("suggestion_reason")).isEqualTo(before.get("suggestion_reason"));
        assertThat(String.valueOf(after.get("suggestion_detail"))).isEqualTo(String.valueOf(before.get("suggestion_detail")));
        assertThat(after.get("reanalysis_count")).isEqualTo(0);
        assertThat(after.get("reanalysis_sequence")).isEqualTo(1);
        assertThat(reanalysisInQueue()).isEqualTo(new ReanalysisResponse(ReanalysisStatus.NOT_APPLIED, 0, MAX, true, null));
    }

    @Test
    @DisplayName("Re-analisis (contrato 2026-11-10): despues de un NOT_APPLIED el pedido siguiente usa una clave "
            + "nueva, asi el Tema 07 no repite el resultado guardado")
    void afterANotAppliedTheNextRequestUsesANewKey() {
        final UUID correction = suggestedAnswer(true);
        final long evaluationItem = evaluationItemOf(correction);
        reanalyses.request(TEACHER, correction, null);
        llm.answer(LlmCorrectionPortStub.notApplied(false, "RUBRIC_NOT_MET"));
        sweep.requestAwaiting();

        reanalyses.request(TEACHER, correction, null);
        llm.answer(LlmCorrectionPortStub.applied(true, "RUBRIC_MET", 1.0, "Bien"));
        sweep.requestAwaiting();

        assertThat(llm.calls()).extracting(LlmCorrectionPortStub.Call::idempotencyKey).containsExactly(
                SuggestionIdempotencyKey.ofReanalysis(evaluationItem, 1),
                SuggestionIdempotencyKey.ofReanalysis(evaluationItem, 2));
        final Map<String, Object> row = rowOf(correction);
        assertThat(row.get("reanalysis_status")).isEqualTo(ReanalysisStatus.COMPLETED.name());
        assertThat(row.get("reanalysis_count")).isEqualTo(1);
        assertThat(row.get("reanalysis_sequence")).isEqualTo(2);
    }

    @Test
    @DisplayName("Re-analisis (contrato 2026-11-10): con la sugerencia vigente sin IA (NOT_APPLIED o sin ai_outcome) "
            + "no se ofrece y el pedido da 409 NO_AI_RESULT")
    void aSuggestionWithoutAiResultIsNotOffered() {
        final UUID correction = suggestedAnswer(true);
        for (final String detail : List.of("{\"ai_outcome\":\"NOT_APPLIED\"}", "{\"matched_terms\":[\"pila\"]}")) {
            jdbc.update("UPDATE teoricos.manual_correction SET suggestion_detail = ?::jsonb WHERE id = ?", detail,
                    correction);

            assertThat(reanalysisInQueue()).isEqualTo(new ReanalysisResponse(null, 0, MAX, false,
                    ReanalysisUnavailableReason.NO_AI_RESULT));
            assertThatThrownBy(() -> reanalyses.request(TEACHER, correction, null))
                    .isInstanceOfSatisfying(TheoryException.class, ex -> {
                        assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_REANALYSIS_NOT_AVAILABLE);
                        assertThat(ex.params()).containsEntry("reason", "NO_AI_RESULT");
                    });
        }
        assertThat(rowOf(correction).get("reanalysis_count")).isEqualTo(0);
    }

    @Test
    @DisplayName("Re-analisis (contrato 2026-11-10): con la IA intentada y caida (UNAVAILABLE) se ofrece")
    void aSuggestionWithAnUnavailableAiIsOffered() {
        final UUID correction = suggestedAnswer(true);
        jdbc.update("UPDATE teoricos.manual_correction SET suggestion_detail = '{\"ai_outcome\":\"UNAVAILABLE\"}'"
                + "::jsonb WHERE id = ?", correction);

        assertThat(reanalysisInQueue()).isEqualTo(new ReanalysisResponse(null, 0, MAX, true, null));
        assertThat(reanalyses.request(TEACHER, correction, null).status()).isEqualTo(ReanalysisStatus.REQUESTED);
    }

    @Test
    @DisplayName("Re-analisis (contrato 2026-11-10): sin sugerencia guardada (UNAVAILABLE) ya no se ofrece")
    void anUnavailableSuggestionIsNotOffered() {
        final UUID correction = suggestedAnswer(true);
        jdbc.update("UPDATE teoricos.manual_correction SET suggestion_status = 'UNAVAILABLE', "
                + "suggestion_correct = NULL, suggestion_reason = NULL, suggestion_source = NULL, "
                + "suggestion_suspect = NULL, "
                + "suggestion_detail = NULL, suggested_at = NULL WHERE id = ?", correction);

        assertThat(reanalysisInQueue().unavailableReason()).isEqualTo(ReanalysisUnavailableReason.NO_SUGGESTION);
        assertRejected(correction, TheoryErrorCode.THEORY_REANALYSIS_NOT_AVAILABLE);
    }

    @Test
    @DisplayName("Re-analisis: si la IA no responde se reintenta, y pasado give-up-after falla sin respaldo lexico")
    void anUnavailableAiRetriesAndThenFails() {
        final UUID correction = suggestedAnswer(true);
        final Map<String, Object> before = rowOf(correction);
        reanalyses.request(TEACHER, correction, null);
        llm.answer(LlmCorrectionPortStub.aiUnavailable(true, "FULL_COVERAGE"));

        sweep.requestAwaiting();

        Map<String, Object> row = rowOf(correction);
        assertThat(row.get("reanalysis_status")).isEqualTo(ReanalysisStatus.REQUESTED.name());
        assertThat(row.get("reanalysis_attempted_at")).isNotNull();
        assertThat(row.get("suggestion_reason")).isEqualTo(before.get("suggestion_reason"));

        // Paso el plazo de reintentos desde el pedido (give-up-after) y el ultimo intento ya admite otro.
        jdbc.update("UPDATE teoricos.manual_correction SET reanalysis_requested_at = now() - interval '2 hours', "
                + "reanalysis_attempted_at = now() - interval '2 hours' WHERE id = ?", correction);
        sweep.requestAwaiting();

        row = rowOf(correction);
        assertThat(row.get("reanalysis_status")).isEqualTo(ReanalysisStatus.FAILED.name());
        assertThat(row.get("suggestion_status")).isEqualTo(SuggestionStatus.SUGGESTED.name());
        assertThat(row.get("suggestion_correct")).isEqualTo(before.get("suggestion_correct"));
        assertThat(row.get("suggestion_reason")).isEqualTo(before.get("suggestion_reason"));
        assertThat(llm.calls()).hasSize(2);
        // Review PR #217: la IA intentada y caida descuenta del tope; solo NOT_APPLIED se devuelve.
        assertThat(row.get("reanalysis_count")).isEqualTo(1);
        assertThat(reanalysisInQueue()).isEqualTo(new ReanalysisResponse(ReanalysisStatus.FAILED, 1, MAX, true, null));
    }

    @Test
    @DisplayName("Review PR #217: un resultado sin ai_outcome falla al toque y descuenta del tope; solo NOT_APPLIED "
            + "se devuelve")
    void aResultWithoutAiOutcomeFailsAndCounts() {
        final UUID correction = suggestedAnswer(true);
        final Map<String, Object> before = rowOf(correction);
        reanalyses.request(TEACHER, correction, null);
        llm.answer(LlmCorrectionPortStub.suggested(true, "FULL_COVERAGE"));

        assertThat(sweep.requestAwaiting()).isZero();

        final Map<String, Object> after = rowOf(correction);
        assertThat(after.get("reanalysis_status")).isEqualTo(ReanalysisStatus.FAILED.name());
        assertThat(after.get("suggestion_reason")).isEqualTo(before.get("suggestion_reason"));
        assertThat(after.get("reanalysis_count")).isEqualTo(1);
        assertThat(after.get("reanalysis_sequence")).isEqualTo(1);
        assertThat(llm.calls()).hasSize(1);
    }

    @Test
    @DisplayName("Re-analisis: una falla no reintentable del Tema 07 falla al toque")
    void aNonRetryableFailureFails() {
        final UUID correction = suggestedAnswer(true);
        reanalyses.request(TEACHER, correction, null);
        llm.answer(new LlmCorrectionPort.Unavailable(LlmCorrectionPort.Failure.CLIENT_ERROR));

        sweep.requestAwaiting();

        assertThat(rowOf(correction).get("reanalysis_status")).isEqualTo(ReanalysisStatus.FAILED.name());
    }

    @Test
    @DisplayName("Re-analisis: si el profesor corrige mientras responde el Tema 07, el re-analisis se descarta")
    void aGradeDuringTheCallDiscardsTheReanalysis() {
        final UUID correction = suggestedAnswer(true);
        reanalyses.request(TEACHER, correction, null);
        llm.answer(LlmCorrectionPortStub.applied(true, "RUBRIC_MET", 1.0, "Bien"));
        llm.whileAnswering(() -> queue.settle(TEACHER, correction, new BigDecimal("20.00")));

        assertThat(sweep.requestAwaiting()).isZero();

        final Map<String, Object> row = rowOf(correction);
        assertThat(row.get("reanalysis_status")).isNull();
        assertThat(row.get("reanalysis_count")).isEqualTo(1);
        assertThat(row.get("suggestion_reason")).isEqualTo(PREVIOUS_REASON);
    }

    @Test
    @DisplayName("Re-analisis / HU96: si la respuesta pasa a la IA mientras responde el Tema 07, se descarta")
    void aHandoffDuringTheCallDiscardsTheReanalysis() {
        final UUID correction = suggestedAnswer(true);
        reanalyses.request(TEACHER, correction, null);
        llm.answer(LlmCorrectionPortStub.applied(true, "RUBRIC_MET", 1.0, "Bien"));
        llm.whileAnswering(() -> jdbc.update("UPDATE teoricos.manual_correction SET handed_to_ai_at = now() "
                + "WHERE id = ?", correction));

        sweep.requestAwaiting();

        final Map<String, Object> row = rowOf(correction);
        assertThat(row.get("reanalysis_status")).isNull();
        assertThat(row.get("suggestion_reason")).isEqualTo(PREVIOUS_REASON);
    }

    @Test
    @DisplayName("Review PR #209: si el profesor corrige antes del barrido, el re-analisis se descarta en esa misma "
            + "correccion y nunca se pide")
    void aGradeBeforeTheSweepDiscardsAtOnce() {
        final UUID correction = suggestedAnswer(true);
        reanalyses.request(TEACHER, correction, CONTEXT);

        queue.settle(TEACHER, correction, new BigDecimal("20.00"));

        Map<String, Object> row = rowOf(correction);
        assertThat(row.get("reanalysis_status")).isNull();
        assertThat(row.get("reanalysis_context")).isNull();
        sweep.requestAwaiting();
        row = rowOf(correction);
        assertThat(row.get("reanalysis_status")).isNull();
        assertThat(llm.calls()).isEmpty();
    }

    @Test
    @DisplayName("Review PR #209: si la respuesta pasa a la IA antes del barrido, la vuelta siguiente la descarta "
            + "en lugar de dejarla en REQUESTED")
    void aHandoffBeforeTheSweepIsDiscarded() {
        final UUID correction = suggestedAnswer(true);
        reanalyses.request(TEACHER, correction, CONTEXT);
        jdbc.update("UPDATE teoricos.manual_correction SET handed_to_ai_at = now() WHERE id = ?", correction);

        sweep.requestAwaiting();

        final Map<String, Object> row = rowOf(correction);
        assertThat(row.get("reanalysis_status")).isNull();
        assertThat(row.get("reanalysis_context")).isNull();
        assertThat(row.get("reanalysis_count")).isEqualTo(1);
        assertThat(llm.calls()).isEmpty();
    }

    @Test
    @DisplayName("Review PR #209: si vence mientras espera un reintento, la vuelta siguiente la descarta")
    void anExpiryWhileWaitingIsDiscarded() {
        final UUID correction = suggestedAnswer(true);
        reanalyses.request(TEACHER, correction, null);
        llm.answer(LlmCorrectionPortStub.aiUnavailable(true, "FULL_COVERAGE"));
        sweep.requestAwaiting();
        assertThat(rowOf(correction).get("reanalysis_status")).isEqualTo(ReanalysisStatus.REQUESTED.name());

        jdbc.update("UPDATE teoricos.evaluation SET correction_due_at = now() - interval '1 minute', "
                + "finalize_at = NULL");
        sweep.requestAwaiting();

        assertThat(rowOf(correction).get("reanalysis_status")).isNull();
        assertThat(llm.calls()).hasSize(1);
    }

    @Test
    @DisplayName("Review PR #209: el barrido usa el mismo corte que el pedido; si pasa finalize_at (HU96) mientras "
            + "responde el Tema 07, se descarta")
    void aPassedFinalizeAtDuringTheCallDiscards() {
        final UUID correction = suggestedAnswer(true);
        reanalyses.request(TEACHER, correction, null);
        llm.answer(LlmCorrectionPortStub.applied(true, "RUBRIC_MET", 1.0, "Bien"));
        llm.whileAnswering(() -> jdbc.update("UPDATE teoricos.evaluation SET finalize_at = now() - interval "
                + "'1 minute', correction_due_at = now() + interval '1 day'"));

        assertThat(sweep.requestAwaiting()).isZero();

        final Map<String, Object> row = rowOf(correction);
        assertThat(row.get("reanalysis_status")).isNull();
        assertThat(row.get("suggestion_reason")).isEqualTo(PREVIOUS_REASON);
    }

    @Test
    @DisplayName("Review PR #209: una falla inesperada sobre una respuesta que dejo de esperar la descarta con la "
            + "evaluacion bloqueada, en lugar de registrar el intento")
    void aFailureOnAnAnswerThatStoppedWaitingIsDiscarded() {
        final UUID correction = suggestedAnswer(true);
        reanalyses.request(TEACHER, correction, CONTEXT);
        llm.whileAnswering(() -> {
            jdbc.update("UPDATE teoricos.manual_correction SET handed_to_ai_at = now() WHERE id = ?", correction);
            throw new IllegalStateException("falla de prueba");
        });

        sweep.requestAwaiting();

        final Map<String, Object> row = rowOf(correction);
        assertThat(row.get("reanalysis_status")).isNull();
        assertThat(row.get("reanalysis_context")).isNull();
    }

    @Test
    @DisplayName("Una falla inesperada sobre una respuesta que sigue esperando registra el intento y la deja en curso")
    void aFailureOnAnAnswerStillWaitingRecordsTheAttempt() {
        final UUID correction = suggestedAnswer(true);
        reanalyses.request(TEACHER, correction, CONTEXT);
        llm.whileAnswering(() -> {
            throw new IllegalStateException("falla de prueba");
        });

        sweep.requestAwaiting();

        final Map<String, Object> row = rowOf(correction);
        assertThat(row.get("reanalysis_status")).isEqualTo(ReanalysisStatus.REQUESTED.name());
        assertThat(row.get("reanalysis_attempted_at")).isNotNull();
        assertThat(row.get("reanalysis_context")).isEqualTo(CONTEXT);
    }

    @Test
    @DisplayName("Re-analisis / HU96: con un re-analisis en curso el cierre sigue viendo la sugerencia anterior")
    void theHandoffStillSeesThePreviousSuggestion() {
        final UUID correction = suggestedAnswer(true);
        final boolean promotableBefore = promotion.isPromotable(entityOf(correction));

        reanalyses.request(TEACHER, correction, CONTEXT);

        final ManualCorrectionEntity during = entityOf(correction);
        assertThat(during.getSuggestionStatus()).isEqualTo(SuggestionStatus.SUGGESTED);
        assertThat(during.hasSuggestion()).isTrue();
        assertThat(during.hasFallback()).isFalse();
        assertThat(promotion.isPromotable(during)).isEqualTo(promotableBefore);
        // Y el barrido de la sugerencia original no la vuelve a pedir.
        assertThat(suggestions.requestAwaiting()).isZero();
        assertThat(llm.calls()).isEmpty();
    }

    @Test
    @DisplayName("Re-analisis 409: ya hay uno en curso")
    void anotherWhileInProgressIsRejected() {
        final UUID correction = suggestedAnswer(true);
        reanalyses.request(TEACHER, correction, null);

        assertRejected(correction, TheoryErrorCode.THEORY_REANALYSIS_IN_PROGRESS);
    }

    @Test
    @DisplayName("Re-analisis 409: se llego al tope configurado (3)")
    void theLimitIsEnforced() {
        final UUID correction = suggestedAnswer(true);
        jdbc.update("UPDATE teoricos.manual_correction SET reanalysis_count = 3, reanalysis_sequence = 3, "
                + "reanalysis_status = 'FAILED' "
                + "WHERE id = ?", correction);

        assertRejected(correction, TheoryErrorCode.THEORY_REANALYSIS_LIMIT_REACHED);
        assertThat(reanalysisInQueue().unavailableReason()).isEqualTo(ReanalysisUnavailableReason.LIMIT_REACHED);
    }

    @Test
    @DisplayName("Re-analisis 409: una pregunta sin ai_correction no lo admite")
    void withoutAiCorrectionIsRejected() {
        final UUID correction = suggestedAnswer(false);

        assertRejected(correction, TheoryErrorCode.THEORY_REANALYSIS_NOT_AVAILABLE);
        assertThat(reanalysisInQueue().unavailableReason()).isEqualTo(ReanalysisUnavailableReason.NO_AI_CORRECTION);
    }

    @Test
    @DisplayName("Re-analisis 409: una respuesta traspasada a la IA (HU96) no lo admite")
    void aHandedAnswerIsRejected() {
        final UUID correction = suggestedAnswer(true);
        jdbc.update("UPDATE teoricos.manual_correction SET handed_to_ai_at = now() WHERE id = ?", correction);

        assertRejected(correction, TheoryErrorCode.THEORY_REANALYSIS_NOT_AVAILABLE);
        assertThat(reanalysisInQueue().unavailableReason()).isEqualTo(ReanalysisUnavailableReason.HANDED_TO_AI);
    }

    @Test
    @DisplayName("Re-analisis 409: mientras se pide la sugerencia original no se puede")
    void beforeTheOriginalSuggestionIsRejected() {
        closeDelivery(seed(true));
        final UUID correction = queue.pending(TestOrganizations.PRIMARY, TEACHER).getFirst().correctionId();

        assertRejected(correction, TheoryErrorCode.THEORY_REANALYSIS_NOT_AVAILABLE);
    }

    @Test
    @DisplayName("Re-analisis 409: vencido el plazo de correccion da THEORY_CORRECTION_DEADLINE_PASSED")
    void anOverdueAnswerIsRejected() {
        final UUID correction = suggestedAnswer(true);
        // El corte del profesor es finalize_at si la entrega lo tiene (HU96), igual que al asentar: vencen los dos.
        jdbc.update("UPDATE teoricos.evaluation SET correction_due_at = now() - interval '1 minute', "
                + "finalize_at = CASE WHEN finalize_at IS NULL THEN NULL ELSE now() - interval '1 minute' END");

        assertRejected(correction, TheoryErrorCode.THEORY_CORRECTION_DEADLINE_PASSED);
    }

    @Test
    @DisplayName("Re-analisis 409: una respuesta que ya tiene nota no lo admite")
    void aGradedAnswerIsRejected() {
        final UUID correction = suggestedAnswer(true);
        queue.settle(TEACHER, correction, new BigDecimal("20.00"));

        assertThatThrownBy(() -> reanalyses.request(TEACHER, correction, null))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(ex).isNotInstanceOf(TheoryException.class);
                });
        assertThat(rowOf(correction).get("reanalysis_count")).isEqualTo(0);
    }

    @Test
    @DisplayName("Re-analisis autorizacion: otro profesor no puede pedirlo y no cambia nada")
    void anotherTeacherCannotRequest() {
        final UUID correction = suggestedAnswer(true);

        assertThatThrownBy(() -> reanalyses.request("prof-ajeno", correction, null))
                .isInstanceOf(OwnershipDeniedException.class);
        assertThat(rowOf(correction).get("reanalysis_count")).isEqualTo(0);
    }

    @Test
    @DisplayName("Re-analisis seguridad: la aclaracion no llega al log ni a la cola, y la base guarda solo hasta 1000")
    void theContextNeverLeaks(final CapturedOutput output) throws Exception {
        final UUID correction = suggestedAnswer(true);
        llm.answer(LlmCorrectionPortStub.applied(true, "RUBRIC_MET", 1.0, "Bien"));

        reanalyses.request(TEACHER, correction, CONTEXT);
        sweep.requestAwaiting();
        final List<PendingCorrectionResponse> pending = queue.pending(TestOrganizations.PRIMARY, TEACHER);

        assertThat(output.getAll()).contains("[REANALISIS] Re-analisis guardado").doesNotContain(CONTEXT)
                .doesNotContain(ANSWER).doesNotContain(STATEMENT);
        assertThat(mapper.writeValueAsString(pending)).doesNotContain(CONTEXT);
        assertThatThrownBy(() -> jdbc.update("UPDATE teoricos.manual_correction SET reanalysis_context = ? "
                + "WHERE id = ?", "a".repeat(1001), correction)).hasMessageContaining("ck_manual_correction_reanalysis");
    }

    private void assertRejected(final UUID correction, final TheoryErrorCode code) {
        final Object countBefore = rowOf(correction).get("reanalysis_count");
        assertThatThrownBy(() -> reanalyses.request(TEACHER, correction, null))
                .isInstanceOfSatisfying(TheoryException.class, ex -> {
                    assertThat(ex.code()).isEqualTo(code);
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                });
        assertThat(rowOf(correction).get("reanalysis_count")).isEqualTo(countBefore);
    }

    // Una respuesta abierta con la sugerencia original ya guardada por el barrido de la HU91.
    private UUID suggestedAnswer(final boolean aiCorrection) {
        closeDelivery(seed(aiCorrection));
        // Contrato 2026-11-10: el re-analisis se ofrece solo si la sugerencia vigente paso por la IA.
        llm.answer(LlmCorrectionPortStub.applied(false, PREVIOUS_REASON, 0.2, "Falta el tope"));
        suggestions.requestAwaiting();
        llm.reset();
        return queue.pending(TestOrganizations.PRIMARY, TEACHER).getFirst().correctionId();
    }

    private ReanalysisResponse reanalysisInQueue() {
        return queue.pending(TestOrganizations.PRIMARY, TEACHER).getFirst().reanalysis();
    }

    private ManualCorrectionEntity entityOf(final UUID correction) {
        return corrections.findById(correction).orElseThrow();
    }

    private long evaluationItemOf(final UUID correction) {
        return entityOf(correction).getEvaluationItemId();
    }

    private Map<String, Object> rowOf(final UUID correction) {
        return jdbc.queryForMap("SELECT suggestion_status, suggestion_correct, suggestion_reason, suggestion_detail, "
                + "reanalysis_status, reanalysis_count, reanalysis_sequence, reanalysis_attempted_at, "
                + "reanalysis_context "
                + "FROM teoricos.manual_correction "
                + "WHERE id = ?", correction);
    }

    private record Seeded(UUID contentId, UUID deliveryId) {
    }

    // Una abierta de 60 del generador, compuesta como copia (HU50), y una objetiva de 40.
    private Seeded seed(final boolean aiCorrection) {
        final ItemEntity bank = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, NOW);
        bank.setOriginGenerationRequestId(GENERATION);
        bank.setOriginPosition(3);
        bank.setOriginCourseCohortId(COHORT);
        bank.setOriginSource(ItemOriginSource.GENERATOR);
        bank.addVersion(STATEMENT, ItemType.OPEN_ANSWER, "{\"instructions\":\"Maximo 5 lineas\"}",
                "{\"rubric\":\"Debe mencionar LIFO\"}", NOW, aiCorrection);
        final ItemVersionEntity bankVersion = items.saveAndFlush(bank).getVersions().getFirst();
        final ItemVersionEntity open = items.saveAndFlush(ItemEntity.copyOf(bankVersion, TEACHER, NOW))
                .getVersions().getFirst();
        final ItemEntity objectiveItem = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, NOW);
        objectiveItem.addVersion("La pila es FIFO", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":false}", NOW);
        final ItemVersionEntity objective = items.saveAndFlush(objectiveItem).getVersions().getFirst();

        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), TEACHER, NOW);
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
                .answers("[{\"item_version_id\":" + open.getId() + ",\"response\":{\"answer\":\"" + ANSWER + "\"}},"
                        + "{\"item_version_id\":" + objective.getId() + ",\"response\":{\"value\":false}}]")
                .closed(false)
                .createdAt(NOW)
                .updatedAt(NOW)
                .build());
        return new Seeded(contentId, deliveryId);
    }

    private void closeDelivery(final Seeded seeded) {
        closure.dispatch(new ClosureDispatchRequest(seeded.deliveryId(), null,
                new ContentBindingDto(seeded.contentId(), 1)));
    }
}
