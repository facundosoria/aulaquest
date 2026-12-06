package ar.edu.utn.frc.tup.p4.services;

import org.junit.jupiter.params.provider.CsvSource;

import ar.edu.utn.frc.tup.p4.models.AiUnavailableReason;

import ar.edu.utn.frc.tup.p4.configs.CorrectionSuggestionSettings;
import ar.edu.utn.frc.tup.p4.dtos.llm.OpenAnswerCorrectionRequest;
import ar.edu.utn.frc.tup.p4.dtos.llm.OpenAnswerCorrectionResponse;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ManualCorrectionEntity;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.SuggestionStatus;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository.SuggestionOrigin;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository.SuggestionSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * HU91-CA6 (#10479) y review B1: cuanto se sigue reintentando una respuesta que el Tema 07 informa en
 * curso o que falla al pedir o guardar. Va con el reloj fijo, que el test de PostgreSQL no puede mover.
 */
@ExtendWith(MockitoExtension.class)
class CorrectionSuggestionServiceTest {

    private static final Instant NOW = Instant.parse("2026-10-03T12:00:00Z");
    private static final Duration GIVE_UP_AFTER = Duration.ofHours(1);
    private static final Duration RETRY_DELAY = Duration.ofMinutes(1);
    private static final UUID CORRECTION = UUID.fromString("5b1f0c2e-8d4a-4f6b-9c3e-2a7d1e0b4c58");
    private static final UUID EVALUATION = UUID.fromString("9a7c2d1e-3b4f-4a6e-8d2c-1f0e9b8a7c65");
    private static final long EVALUATION_ITEM = 11L;
    private static final long VERSION = 21L;
    private static final UUID ITEM_COHORT = UUID.fromString("1c2d3e4f-5a6b-7c8d-9e0f-1a2b3c4d5e6f");
    private static final UUID ORGANIZATION = UUID.fromString("6e5d4c3b-2a19-4f08-8e7d-6c5b4a392817");

    @Mock private ManualCorrectionRepository corrections;
    @Mock private EvaluationItemRepository evaluationItems;
    @Mock private EvaluationRepository evaluations;
    @Mock private LlmCorrectionPort llm;
    @Mock private PlatformTransactionManager transactionManager;
    @Mock private TenantJobOrganizations organizations;

    @Test
    @DisplayName("HU91-CA6: un pedido en curso dentro del plazo sigue esperando para el proximo reintento")
    void anInProgressRequestWithinTheLimitKeepsWaiting() {
        final ManualCorrectionEntity correction = waitingSince(NOW.minus(GIVE_UP_AFTER).plusSeconds(1));

        assertFalse(service().request(CORRECTION));

        assertEquals(SuggestionStatus.REQUESTED, correction.getSuggestionStatus());
        assertEquals(NOW, correction.getSuggestionAttemptedAt(), "el intento queda registrado para ordenar");
        assertEquals(NOW.minus(GIVE_UP_AFTER).plusSeconds(1), correction.getSuggestionRequestedAt(),
                "el primer pedido no cambia: de ahi se cuenta el plazo");
    }

    @Test
    @DisplayName("HU91-CA3: un pedido que sigue en curso pasado el plazo queda sin sugerencia")
    void anInProgressRequestPastTheLimitGivesUp() {
        final ManualCorrectionEntity correction = waitingSince(NOW.minus(GIVE_UP_AFTER));

        assertFalse(service().request(CORRECTION));

        assertEquals(SuggestionStatus.UNAVAILABLE, correction.getSuggestionStatus());
    }

    @Test
    @DisplayName("HU91 review B1: una falla al guardar registra el intento y la respuesta sigue esperando")
    void aFailureWhileSavingRecordsTheAttempt() {
        final ManualCorrectionEntity correction = failingSince(NOW.minus(GIVE_UP_AFTER).plusSeconds(1));

        assertEquals(0, service().requestAwaiting());

        assertEquals(SuggestionStatus.REQUESTED, correction.getSuggestionStatus());
        assertEquals(NOW, correction.getSuggestionAttemptedAt());
    }

    @Test
    @DisplayName("HU91 review B1 / CA3: una respuesta que falla siempre queda sin sugerencia pasado el plazo")
    void aFailureAfterTheLimitGivesUp() {
        final ManualCorrectionEntity correction = failingSince(NOW.minus(GIVE_UP_AFTER));

        assertEquals(0, service().requestAwaiting());

        assertEquals(SuggestionStatus.UNAVAILABLE, correction.getSuggestionStatus());
    }

    @Test
    @DisplayName("HU91 review B1: el barrido pide solo lo nunca intentado o intentado hace mas de retry-delay")
    void theSweepSkipsRecentAttempts() {
        when(organizations.findAll()).thenReturn(List.of(ORGANIZATION));
        when(corrections.findAwaitingSuggestion(ORGANIZATION, SuggestionStatus.REQUESTED, NOW,
                NOW.minus(RETRY_DELAY), PageRequest.of(0, 50))).thenReturn(List.of());

        assertEquals(0, service().requestAwaiting());
    }

    /**
     * @param failure una falla pasajera del Tema 07
     */
    @ParameterizedTest(name = "{0}")
    @EnumSource(names = {"SERVER_ERROR", "TRANSPORT", "TOKEN"})
    @DisplayName("D17: una falla pasajera dentro del plazo sigue esperando y se reintenta con la misma clave")
    void aTransientFailureWithinTheLimitKeepsWaiting(final LlmCorrectionPort.Failure failure) {
        final ManualCorrectionEntity correction = respondingSince(NOW.minus(GIVE_UP_AFTER).plusSeconds(1),
                new LlmCorrectionPort.Unavailable(failure));

        assertFalse(service().request(CORRECTION));

        assertEquals(SuggestionStatus.REQUESTED, correction.getSuggestionStatus());
        assertEquals(NOW, correction.getSuggestionAttemptedAt(), "el intento queda registrado para ordenar");
    }

    /**
     * @param failure una falla pasajera del Tema 07
     */
    @ParameterizedTest(name = "{0}")
    @EnumSource(names = {"SERVER_ERROR", "TRANSPORT", "TOKEN"})
    @DisplayName("D17 / HU91-CA3: una falla pasajera pasado el plazo queda sin sugerencia")
    void aTransientFailurePastTheLimitGivesUp(final LlmCorrectionPort.Failure failure) {
        final ManualCorrectionEntity correction = respondingSince(NOW.minus(GIVE_UP_AFTER),
                new LlmCorrectionPort.Unavailable(failure));

        assertFalse(service().request(CORRECTION));

        assertEquals(SuggestionStatus.UNAVAILABLE, correction.getSuggestionStatus());
    }

    /**
     * @param failure una falla que no se reintenta
     */
    @ParameterizedTest(name = "{0}")
    @EnumSource(names = {"DISABLED", "REJECTED", "CLIENT_ERROR", "INVALID_RESPONSE", "BLANK_ANSWER"})
    @DisplayName("D17 / HU91-CA3: una falla no reintentable queda sin sugerencia al primer intento")
    void aNonRetryableFailureGivesUpAtOnce(final LlmCorrectionPort.Failure failure) {
        final ManualCorrectionEntity correction = respondingSince(NOW.minus(GIVE_UP_AFTER).plusSeconds(1),
                new LlmCorrectionPort.Unavailable(failure));

        assertFalse(service().request(CORRECTION));

        assertEquals(SuggestionStatus.UNAVAILABLE, correction.getSuggestionStatus());
    }

    @Test
    @DisplayName("HU123: una pregunta a mano con cohorte de curso se pide sin origin, con la IA encendida o apagada")
    void aHandWrittenQuestionWithCourseCohortIsRequested() {
        final ManualCorrectionEntity entry = new ManualCorrectionEntity(CORRECTION, EVALUATION_ITEM, NOW);
        when(corrections.findSuggestionOrigins(List.of(EVALUATION_ITEM))).thenReturn(List.of(
                new SuggestionOrigin(EVALUATION_ITEM, ItemType.OPEN_ANSWER, null, null, null, ITEM_COHORT)));

        service().prepare(List.of(entry));

        assertEquals(SuggestionStatus.REQUESTED, entry.getSuggestionStatus());
    }

    @Test
    @DisplayName("HU123: una pregunta a mano sin ninguna cohorte queda NO_ORIGIN")
    void aHandWrittenQuestionWithoutCohortHasNoOrigin() {
        final ManualCorrectionEntity entry = new ManualCorrectionEntity(CORRECTION, EVALUATION_ITEM, NOW);
        when(corrections.findSuggestionOrigins(List.of(EVALUATION_ITEM))).thenReturn(List.of(
                new SuggestionOrigin(EVALUATION_ITEM, ItemType.OPEN_ANSWER, null, null, null, null)));

        service().prepare(List.of(entry));

        assertEquals(SuggestionStatus.NO_ORIGIN, entry.getSuggestionStatus());
    }

    @Test
    @DisplayName("HU123: una pregunta del generador se pide con su origin, con la IA encendida o apagada")
    void aGeneratorQuestionIsRequested() {
        final ManualCorrectionEntity entry = new ManualCorrectionEntity(CORRECTION, EVALUATION_ITEM, NOW);
        when(corrections.findSuggestionOrigins(List.of(EVALUATION_ITEM))).thenReturn(List.of(
                new SuggestionOrigin(EVALUATION_ITEM, ItemType.OPEN_ANSWER, UUID.randomUUID(), 1, ITEM_COHORT,
                        ITEM_COHORT)));

        service().prepare(List.of(entry));

        assertEquals(SuggestionStatus.REQUESTED, entry.getSuggestionStatus());
    }

    @ParameterizedTest(name = "ai_correction={0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("HU123: sin ai_correction el pedido lleva ai_correction=false; con ella el campo no viaja")
    void theRequestCarriesAiCorrectionOnlyWhenTheTeacherTurnedItOff(final boolean aiCorrection) {
        final ManualCorrectionEntity correction = new ManualCorrectionEntity(CORRECTION, EVALUATION_ITEM, NOW);
        correction.requestSuggestion(NOW);
        final SuggestionSource source = new SuggestionSource(CORRECTION, EVALUATION, EVALUATION_ITEM, NOW,
                VERSION, "Que es una pila?", "{\"rubric\":\"LIFO\"}",
                "[{\"item_version_id\":" + VERSION + ",\"response\":{\"answer\":\"Una estructura LIFO\"}}]",
                null, null, null, ITEM_COHORT, ORGANIZATION, aiCorrection);
        when(corrections.claimSuggestion(eq(CORRECTION), eq(SuggestionStatus.REQUESTED), any(), any())).thenReturn(1);
        when(corrections.findSuggestionSource(eq(CORRECTION), eq(SuggestionStatus.REQUESTED), any()))
                .thenReturn(Optional.of(source));
        when(llm.suggest(any(), any(), any(), any()))
                .thenReturn(LlmCorrectionPortStub.suggested(true, "FULL_COVERAGE"));
        when(evaluations.lockById(EVALUATION)).thenReturn(Optional.of(EvaluationEntity.builder().id(EVALUATION)
                .status(EvaluationStatus.PENDING).build()));
        when(corrections.findById(CORRECTION)).thenReturn(Optional.of(correction));
        when(evaluationItems.findById(EVALUATION_ITEM)).thenReturn(Optional.of(
                new EvaluationItemEntity(EVALUATION, 1L, new BigDecimal("60.00"), null)));

        service().request(CORRECTION);

        final ArgumentCaptor<OpenAnswerCorrectionRequest> body =
                ArgumentCaptor.forClass(OpenAnswerCorrectionRequest.class);
        verify(llm).suggest(any(), eq(ITEM_COHORT), body.capture(), any());
        assertEquals(aiCorrection ? null : Boolean.FALSE, body.getValue().aiCorrection());
        assertEquals(SuggestionStatus.SUGGESTED, correction.getSuggestionStatus());
    }

    @Test
    @DisplayName("HU123: un pedido sin origen usa la cohorte del curso del item y no manda origin")
    void aNoOriginRequestUsesTheItemCohortWithoutOrigin() {
        final ManualCorrectionEntity correction = new ManualCorrectionEntity(CORRECTION, EVALUATION_ITEM, NOW);
        correction.requestSuggestion(NOW);
        final SuggestionSource noOrigin = new SuggestionSource(CORRECTION, EVALUATION, EVALUATION_ITEM, NOW, VERSION,
                "Que es una pila?", "{\"rubric\":\"LIFO\"}",
                "[{\"item_version_id\":" + VERSION + ",\"response\":{\"answer\":\"Una estructura LIFO\"}}]",
                null, null, null, ITEM_COHORT, ORGANIZATION, true);
        when(corrections.claimSuggestion(eq(CORRECTION), eq(SuggestionStatus.REQUESTED), any(), any())).thenReturn(1);
        when(corrections.findSuggestionSource(eq(CORRECTION), eq(SuggestionStatus.REQUESTED), any()))
                .thenReturn(Optional.of(noOrigin));
        when(llm.suggest(any(), any(), any(), any())).thenReturn(LlmCorrectionPortStub.suggested(true, "FULL_COVERAGE"));
        when(evaluations.lockById(EVALUATION)).thenReturn(Optional.of(EvaluationEntity.builder().id(EVALUATION)
                .status(EvaluationStatus.PENDING).build()));
        when(corrections.findById(CORRECTION)).thenReturn(Optional.of(correction));
        when(evaluationItems.findById(EVALUATION_ITEM)).thenReturn(Optional.of(
                new EvaluationItemEntity(EVALUATION, 1L, new BigDecimal("60.00"), null)));

        service().request(CORRECTION);

        final ArgumentCaptor<UUID> cohort = ArgumentCaptor.forClass(UUID.class);
        final ArgumentCaptor<OpenAnswerCorrectionRequest> body = ArgumentCaptor.forClass(OpenAnswerCorrectionRequest.class);
        verify(llm).suggest(any(), cohort.capture(), body.capture(), any());
        assertEquals(ITEM_COHORT, cohort.getValue());
        assertNull(body.getValue().origin(), "sin origen del generador el cuerpo no manda origin");
    }

    @Test
    @DisplayName("llm 4.109.0: el pedido lleva los terminos del profesor, con la clave de su revision")
    void theRequestCarriesTheTeacherTermsWithTheKeyOfTheirRevision() {
        final ManualCorrectionEntity correction = new ManualCorrectionEntity(CORRECTION, EVALUATION_ITEM, NOW);
        correction.requestSuggestion(NOW);
        when(corrections.claimSuggestion(eq(CORRECTION), eq(SuggestionStatus.REQUESTED), any(), any())).thenReturn(1);
        when(corrections.findSuggestionSource(eq(CORRECTION), eq(SuggestionStatus.REQUESTED), any()))
                .thenReturn(Optional.of(source(NOW)));
        when(corrections.findCorrectorInputs(EVALUATION_ITEM)).thenReturn(Optional.of(
                new ManualCorrectionRepository.CorrectorInputs("[{\"term\":\"LIFO\",\"synonyms\":[\"pila\"]}]", 3)));
        when(llm.suggest(any(), any(), any(), any())).thenReturn(LlmCorrectionPortStub.suggested(true, "FULL_COVERAGE"));
        when(evaluations.lockById(EVALUATION)).thenReturn(Optional.of(EvaluationEntity.builder().id(EVALUATION)
                .status(EvaluationStatus.PENDING).build()));
        when(corrections.findById(CORRECTION)).thenReturn(Optional.of(correction));
        when(evaluationItems.findById(EVALUATION_ITEM)).thenReturn(Optional.of(
                new EvaluationItemEntity(EVALUATION, 1L, new BigDecimal("60.00"), null)));

        service().request(CORRECTION);

        final ArgumentCaptor<OpenAnswerCorrectionRequest> body = ArgumentCaptor.forClass(OpenAnswerCorrectionRequest.class);
        verify(llm).suggest(any(), any(), body.capture(), eq(SuggestionIdempotencyKey.of(EVALUATION_ITEM, 3)));
        assertEquals(List.of(new OpenAnswerCorrectionRequest.KeyTerm("LIFO", List.of("pila"))), body.getValue().keyTerms());
    }

    @Test
    @DisplayName("HU112: the LLM request carries the organization of persisted content")
    void theRequestCarriesTheOrganizationOfTheContent() {
        final ManualCorrectionEntity correction = new ManualCorrectionEntity(CORRECTION, EVALUATION_ITEM, NOW);
        correction.requestSuggestion(NOW);
        when(corrections.claimSuggestion(eq(CORRECTION), eq(SuggestionStatus.REQUESTED), any(), any())).thenReturn(1);
        when(corrections.findSuggestionSource(eq(CORRECTION), eq(SuggestionStatus.REQUESTED), any()))
                .thenReturn(Optional.of(source(NOW)));
        when(llm.suggest(any(), any(), any(), any())).thenReturn(LlmCorrectionPortStub.suggested(true, "FULL_COVERAGE"));
        when(evaluations.lockById(EVALUATION)).thenReturn(Optional.of(EvaluationEntity.builder().id(EVALUATION)
                .status(EvaluationStatus.PENDING).build()));
        when(corrections.findById(CORRECTION)).thenReturn(Optional.of(correction));
        when(evaluationItems.findById(EVALUATION_ITEM)).thenReturn(Optional.of(
                new EvaluationItemEntity(EVALUATION, 1L, new BigDecimal("60.00"), null)));

        service().request(CORRECTION);

        verify(llm).suggest(eq(ORGANIZATION), any(), any(), any());
    }

    @Test
    @DisplayName("HU123 (review): origen parcial (gen+pos sin cohorte de generacion) rutea por la cohorte del item y omite origin")
    void aPartialOriginUsesTheItemCohortAndOmitsOrigin() {
        final ManualCorrectionEntity correction = new ManualCorrectionEntity(CORRECTION, EVALUATION_ITEM, NOW);
        correction.requestSuggestion(NOW);
        // Importacion parcial (D1): generationRequestId y position presentes, pero sin cohorte de generacion.
        final SuggestionSource partial = new SuggestionSource(CORRECTION, EVALUATION, EVALUATION_ITEM, NOW, VERSION,
                "Que es una pila?", "{\"rubric\":\"LIFO\"}",
                "[{\"item_version_id\":" + VERSION + ",\"response\":{\"answer\":\"Una estructura LIFO\"}}]",
                UUID.randomUUID(), 3, null, ITEM_COHORT, ORGANIZATION, true);
        when(corrections.claimSuggestion(eq(CORRECTION), eq(SuggestionStatus.REQUESTED), any(), any())).thenReturn(1);
        when(corrections.findSuggestionSource(eq(CORRECTION), eq(SuggestionStatus.REQUESTED), any()))
                .thenReturn(Optional.of(partial));
        when(llm.suggest(any(), any(), any(), any())).thenReturn(LlmCorrectionPortStub.suggested(true, "FULL_COVERAGE"));
        when(evaluations.lockById(EVALUATION)).thenReturn(Optional.of(EvaluationEntity.builder().id(EVALUATION)
                .status(EvaluationStatus.PENDING).build()));
        when(corrections.findById(CORRECTION)).thenReturn(Optional.of(correction));
        when(evaluationItems.findById(EVALUATION_ITEM)).thenReturn(Optional.of(
                new EvaluationItemEntity(EVALUATION, 1L, new BigDecimal("60.00"), null)));

        service().request(CORRECTION);

        final ArgumentCaptor<UUID> cohort = ArgumentCaptor.forClass(UUID.class);
        final ArgumentCaptor<OpenAnswerCorrectionRequest> body = ArgumentCaptor.forClass(OpenAnswerCorrectionRequest.class);
        verify(llm).suggest(any(), cohort.capture(), body.capture(), any());
        assertEquals(ITEM_COHORT, cohort.getValue());
        assertNull(body.getValue().origin(), "con la cohorte de generacion ausente no se manda origin");
    }

    @Test
    @DisplayName("cambio 4: cada pedido abre su observacion, para que el RestClient emita el traceparent")
    void eachRequestOpensAnObservation() {
        final List<String> spans = new ArrayList<>();
        final ObservationRegistry registry = ObservationRegistry.create();
        registry.observationConfig().observationHandler(new ObservationHandler<Observation.Context>() {
            @Override
            public boolean supportsContext(final Observation.Context context) {
                return true;
            }

            @Override
            public void onStart(final Observation.Context context) {
                spans.add(context.getName());
            }
        });
        waitingSince(NOW.minus(GIVE_UP_AFTER).plusSeconds(1));

        service(registry).request(CORRECTION);

        assertTrue(spans.contains("teoricos.llm.suggestion"), "el pedido abre su span para el traceparent");
    }

    @Test
    @DisplayName("D19: el pedido lleva grading_instructions y rubric_ref de la version que vio el alumno")
    void theRequestCarriesTheTeacherRubric() {
        final ManualCorrectionEntity correction = new ManualCorrectionEntity(CORRECTION, EVALUATION_ITEM, NOW);
        correction.requestSuggestion(NOW);
        final SuggestionSource withRubric = new SuggestionSource(CORRECTION, EVALUATION, EVALUATION_ITEM, NOW, VERSION,
                "Que es una pila?",
                "{\"rubric\":\"LIFO\",\"grading_instructions\":\"Evalua la claridad\","
                        + "\"rubric_ref\":{\"id\":\"r-1\",\"version\":2}}",
                "[{\"item_version_id\":" + VERSION + ",\"response\":{\"answer\":\"Una estructura LIFO\"}}]",
                UUID.randomUUID(), 1, UUID.randomUUID(), null, ORGANIZATION, true);
        when(corrections.claimSuggestion(eq(CORRECTION), eq(SuggestionStatus.REQUESTED), any(), any())).thenReturn(1);
        when(corrections.findSuggestionSource(eq(CORRECTION), eq(SuggestionStatus.REQUESTED), any()))
                .thenReturn(Optional.of(withRubric));
        when(llm.suggest(any(), any(), any(), any())).thenReturn(LlmCorrectionPortStub.applied(true, "RUBRIC_MET", 0.75, "Cumple"));
        when(evaluations.lockById(EVALUATION)).thenReturn(Optional.of(EvaluationEntity.builder().id(EVALUATION)
                .status(EvaluationStatus.PENDING).build()));
        when(corrections.findById(CORRECTION)).thenReturn(Optional.of(correction));
        when(evaluationItems.findById(EVALUATION_ITEM)).thenReturn(Optional.of(
                new EvaluationItemEntity(EVALUATION, 1L, new BigDecimal("60.00"), null)));

        service().request(CORRECTION);

        final ArgumentCaptor<OpenAnswerCorrectionRequest> body = ArgumentCaptor.forClass(OpenAnswerCorrectionRequest.class);
        verify(llm).suggest(any(), any(), body.capture(), any());
        assertEquals("Evalua la claridad", body.getValue().gradingInstructions());
        assertEquals("r-1", body.getValue().rubricRef().id());
        assertEquals(2, body.getValue().rubricRef().version());
    }

    @Test
    @DisplayName("D24 T-R2: el pedido lleva los criterios y la instruccion general de la version que vio el alumno")
    void theRequestCarriesTheCriteria() {
        final OpenAnswerCorrectionRequest body = requestedBody("{\"grading_instructions\":\"No penalizar la ortografia\","
                + "\"criteria\":[{\"key\":\"concepto\",\"name\":\"Concepto\",\"description\":\"Explica que es\",\"weight\":33.3},"
                + "{\"key\":\"ejemplo\",\"name\":\"Ejemplo\",\"description\":\"Da uno\",\"weight\":66.7}],"
                + "\"saved_rubric_ref\":{\"id\":\"3f2a1c4e-8b7d-4e6f-9a0b-1c2d3e4f5a6b\",\"version\":3}}");

        assertEquals("No penalizar la ortografia", body.gradingInstructions());
        assertEquals(List.of(
                new OpenAnswerCorrectionRequest.Criterion("concepto", "Concepto", "Explica que es", new BigDecimal("33.3")),
                new OpenAnswerCorrectionRequest.Criterion("ejemplo", "Ejemplo", "Da uno", new BigDecimal("66.7"))),
                body.criteria());
    }

    @Test
    @DisplayName("Penalizaciones: el pedido lleva las penalizaciones de la version que vio el alumno, con o sin criterios")
    void theRequestCarriesThePenalties() {
        final OpenAnswerCorrectionRequest body = requestedBody("{\"grading_instructions\":\"Evalua la claridad\","
                + "\"penalties\":[{\"key\":\"sin_ejemplo\",\"name\":\"Sin ejemplo\",\"description\":\"Trae un ejemplo\","
                + "\"weight\":30,\"saved_penalty_ref\":{\"id\":\"3f2a1c4e-8b7d-4e6f-9a0b-1c2d3e4f5a6b\",\"version\":1}}]}");

        assertNull(body.criteria());
        assertEquals(List.of(new OpenAnswerCorrectionRequest.Criterion("sin_ejemplo", "Sin ejemplo", "Trae un ejemplo",
                new BigDecimal("30"))), body.penalties());
    }

    @Test
    @DisplayName("D24 T-R2: sin criterios el campo no viaja y el pedido queda igual que antes")
    void withoutCriteriaTheFieldIsNotSent() {
        final OpenAnswerCorrectionRequest body = requestedBody("{\"grading_instructions\":\"Evalua la claridad\"}");

        assertNull(body.criteria());
        assertNull(body.penalties());
        assertEquals("Evalua la claridad", body.gradingInstructions());
    }

    @Test
    @DisplayName("D24 T-R4: una pregunta cargada con una rubrica de solo texto (criteria vacia) manda solo "
            + "grading_instructions, sin criteria ni saved_rubric_ref")
    void aTextOnlySavedRubricSendsOnlyTheText() {
        final OpenAnswerCorrectionRequest body = requestedBody("{\"grading_instructions\":\"Evalua si explica LIFO\","
                + "\"criteria\":[],\"saved_rubric_ref\":{\"id\":\"3f2a1c4e-8b7d-4e6f-9a0b-1c2d3e4f5a6b\",\"version\":1}}");

        assertEquals("Evalua si explica LIFO", body.gradingInstructions());
        assertNull(body.criteria());
        assertNull(body.rubricRef());
    }

    @Test
    @DisplayName("D24 T-R2: con criterios y sin rubrica escrita, el pedido lleva solo los criterios, sin texto ni rubric_ref")
    void criteriaWithoutWrittenRubricTravelAlone() {
        final OpenAnswerCorrectionRequest body = requestedBody("{\"criteria\":["
                + "{\"key\":\"concepto\",\"name\":\"Concepto\",\"description\":\"Explica que es\",\"weight\":60},"
                + "{\"key\":\"ejemplo\",\"name\":\"Ejemplo\",\"description\":\"Da uno\",\"weight\":40}]}");

        assertNull(body.gradingInstructions());
        assertNull(body.rubricRef());
        assertEquals(List.of("concepto", "ejemplo"),
                body.criteria().stream().map(OpenAnswerCorrectionRequest.Criterion::key).toList());
    }

    @Test
    @DisplayName("D24 T-R2: una rubrica predefinida editada y los criterios viajan juntos, con su rubric_ref")
    void anEditedPredefinedRubricTravelsWithTheCriteria() {
        final OpenAnswerCorrectionRequest body = requestedBody("{\"grading_instructions\":\"Criterio general, "
                + "pero sin penalizar la ortografia\",\"rubric_ref\":{\"id\":\"general-criteria\",\"version\":1},"
                + "\"criteria\":[{\"key\":\"concepto\",\"name\":\"Concepto\",\"description\":\"Explica que es\","
                + "\"weight\":100}]}");

        assertEquals("Criterio general, pero sin penalizar la ortografia", body.gradingInstructions());
        assertEquals("general-criteria", body.rubricRef().id());
        assertEquals(1, body.criteria().size());
    }

    @Test
    @DisplayName("D24: una pregunta vieja con rubric_ref y sin grading_instructions manda el pedido sin rubric_ref")
    void anOldRubricRefWithoutInstructionsIsNotSent() {
        final OpenAnswerCorrectionRequest body = requestedBody("{\"rubric\":\"LIFO\","
                + "\"rubric_ref\":{\"id\":\"r-1\",\"version\":2}}");

        assertNull(body.rubricRef());
        assertNull(body.gradingInstructions());
        assertEquals("LIFO", body.referenceAnswer());
    }

    private OpenAnswerCorrectionRequest requestedBody(final String criterion) {
        final ManualCorrectionEntity correction = new ManualCorrectionEntity(CORRECTION, EVALUATION_ITEM, NOW);
        correction.requestSuggestion(NOW);
        final SuggestionSource source = new SuggestionSource(CORRECTION, EVALUATION, EVALUATION_ITEM, NOW, VERSION,
                "Que es una pila?", criterion,
                "[{\"item_version_id\":" + VERSION + ",\"response\":{\"answer\":\"Una estructura LIFO\"}}]",
                UUID.randomUUID(), 1, UUID.randomUUID(), null, ORGANIZATION, true);
        when(corrections.claimSuggestion(eq(CORRECTION), eq(SuggestionStatus.REQUESTED), any(), any())).thenReturn(1);
        when(corrections.findSuggestionSource(eq(CORRECTION), eq(SuggestionStatus.REQUESTED), any()))
                .thenReturn(Optional.of(source));
        when(llm.suggest(any(), any(), any(), any())).thenReturn(LlmCorrectionPortStub.applied(true, "RUBRIC_MET", 0.75, "Cumple"));
        when(evaluations.lockById(EVALUATION)).thenReturn(Optional.of(EvaluationEntity.builder().id(EVALUATION)
                .status(EvaluationStatus.PENDING).build()));
        when(corrections.findById(CORRECTION)).thenReturn(Optional.of(correction));
        when(evaluationItems.findById(EVALUATION_ITEM)).thenReturn(Optional.of(
                new EvaluationItemEntity(EVALUATION, 1L, new BigDecimal("60.00"), null)));

        service().request(CORRECTION);

        final ArgumentCaptor<OpenAnswerCorrectionRequest> body = ArgumentCaptor.forClass(OpenAnswerCorrectionRequest.class);
        verify(llm).suggest(any(), any(), body.capture(), any());
        return body.getValue();
    }

    @Test
    @DisplayName("Consigna opcional: sin consigna ni rubrica, el pedido al Tema 07 lleva el enunciado como pregunta")
    void aQuestionWithoutInstructionsSendsTheStatement() {
        final ManualCorrectionEntity correction = new ManualCorrectionEntity(CORRECTION, EVALUATION_ITEM, NOW);
        correction.requestSuggestion(NOW);
        final SuggestionSource withoutInstructions = new SuggestionSource(CORRECTION, EVALUATION, EVALUATION_ITEM, NOW,
                VERSION, "Que es una pila?", "{}",
                "[{\"item_version_id\":" + VERSION + ",\"response\":{\"answer\":\"Una estructura LIFO\"}}]",
                UUID.randomUUID(), 1, UUID.randomUUID(), null, ORGANIZATION, true);
        when(corrections.claimSuggestion(eq(CORRECTION), eq(SuggestionStatus.REQUESTED), any(), any())).thenReturn(1);
        when(corrections.findSuggestionSource(eq(CORRECTION), eq(SuggestionStatus.REQUESTED), any()))
                .thenReturn(Optional.of(withoutInstructions));
        when(llm.suggest(any(), any(), any(), any())).thenReturn(LlmCorrectionPortStub.applied(true, "RUBRIC_MET", 0.75, "Cumple"));
        when(evaluations.lockById(EVALUATION)).thenReturn(Optional.of(EvaluationEntity.builder().id(EVALUATION)
                .status(EvaluationStatus.PENDING).build()));
        when(corrections.findById(CORRECTION)).thenReturn(Optional.of(correction));
        when(evaluationItems.findById(EVALUATION_ITEM)).thenReturn(Optional.of(
                new EvaluationItemEntity(EVALUATION, 1L, new BigDecimal("60.00"), null)));

        service().request(CORRECTION);

        final ArgumentCaptor<OpenAnswerCorrectionRequest> body = ArgumentCaptor.forClass(OpenAnswerCorrectionRequest.class);
        verify(llm).suggest(any(), any(), body.capture(), any());
        assertEquals("Que es una pila?", body.getValue().questionStatement());
        assertEquals("Una estructura LIFO", body.getValue().studentAnswer());
        assertNull(body.getValue().gradingInstructions());
    }

    @Test
    @DisplayName("D19: una sugerencia APPLIED guarda score, justification y ai_outcome en el detalle para el profesor")
    void anAppliedSuggestionStoresTheAiFields() {
        final ManualCorrectionEntity correction = respondingSince(NOW,
                LlmCorrectionPortStub.applied(true, "RUBRIC_MET", 0.75, "Cumple la rubrica"));

        assertTrue(service().request(CORRECTION));

        assertEquals(SuggestionStatus.SUGGESTED, correction.getSuggestionStatus());
        final JsonNode detail = JsonMapper.builder().build().readTree(correction.getSuggestionDetail());
        assertEquals("APPLIED", detail.path("ai_outcome").stringValue());
        assertEquals(0.75, detail.path("score").doubleValue());
        assertEquals("Cumple la rubrica", detail.path("justification").stringValue());
        assertTrue(detail.path("criteria_scores").isMissingNode(), "sin criterios no se guarda desglose");
    }

    @Test
    @DisplayName("D24 T-R3: una sugerencia con criterios guarda el desglose por criterio, en orden y con el peso decimal")
    void anAppliedSuggestionWithCriteriaStoresTheBreakdown() {
        final ManualCorrectionEntity correction = respondingSince(NOW, LlmCorrectionPortStub.appliedWithCriteria(0.83,
                List.of(new OpenAnswerCorrectionResponse.CriterionScore("concepto", "Concepto", new BigDecimal("66.7"),
                                1.0, "Explica bien"),
                        new OpenAnswerCorrectionResponse.CriterionScore("ejemplo", "Ejemplo", new BigDecimal("33.3"),
                                0.5, "Ejemplo flojo"))));

        assertTrue(service().request(CORRECTION));

        final JsonNode scores = JsonMapper.builder().build().readTree(correction.getSuggestionDetail()).path("criteria_scores");
        assertEquals(2, scores.size());
        assertEquals("concepto", scores.get(0).path("key").stringValue());
        assertEquals(0, new BigDecimal("66.7").compareTo(scores.get(0).path("weight").decimalValue()));
        assertEquals(0.5, scores.get(1).path("score").doubleValue());
        assertEquals("Ejemplo flojo", scores.get(1).path("justification").stringValue());
    }

    @Test
    @DisplayName("D20: un ai_outcome UNAVAILABLE dentro del plazo sigue esperando para reintentar con la misma clave")
    void anAiUnavailableWithinTheLimitKeepsWaiting() {
        final ManualCorrectionEntity correction = respondingSince(NOW.minus(GIVE_UP_AFTER).plusSeconds(1),
                new LlmCorrectionPort.Unavailable(LlmCorrectionPort.Failure.AI_UNAVAILABLE));

        assertFalse(service().request(CORRECTION));

        assertEquals(SuggestionStatus.REQUESTED, correction.getSuggestionStatus());
        assertEquals(NOW, correction.getSuggestionAttemptedAt());
    }

    @Test
    @DisplayName("D20/CA3: un ai_outcome UNAVAILABLE pasado el plazo queda sin sugerencia")
    void anAiUnavailablePastTheLimitGivesUp() {
        final ManualCorrectionEntity correction = respondingSince(NOW.minus(GIVE_UP_AFTER),
                new LlmCorrectionPort.Unavailable(LlmCorrectionPort.Failure.AI_UNAVAILABLE));

        assertFalse(service().request(CORRECTION));

        assertEquals(SuggestionStatus.UNAVAILABLE, correction.getSuggestionStatus());
    }

    @Test
    @DisplayName("HU91 respaldo lexico: AiUnavailable dentro del plazo guarda el resultado sin IA y sigue REQUESTED")
    void anAiUnavailableWithTheLexicalVerdictKeepsWaitingWithTheFallback() {
        final ManualCorrectionEntity correction = respondingSince(NOW.minus(GIVE_UP_AFTER).plusSeconds(1),
                LlmCorrectionPortStub.aiUnavailable(true, "FULL_COVERAGE"));

        assertFalse(service().request(CORRECTION));

        assertEquals(SuggestionStatus.REQUESTED, correction.getSuggestionStatus());
        assertFalse(correction.hasSuggestion(), "mientras la IA se reintenta, el respaldo no es una sugerencia");
        assertTrue(correction.hasFallback());
        assertEquals(Boolean.TRUE, correction.getSuggestionCorrect());
        assertEquals("FULL_COVERAGE", correction.getSuggestionReason());
        assertNull(correction.getSuggestedAt(), "suggested_at queda vacio hasta rendirse");
        assertNull(correction.getSuggestionSource());
        assertEquals(NOW, correction.getSuggestionAttemptedAt());
        assertEquals("UNAVAILABLE", JsonMapper.builder().build().readTree(correction.getSuggestionDetail())
                .path("ai_outcome").stringValue());
    }

    @Test
    @DisplayName("HU91 respaldo lexico / D20: AiUnavailable al vencer el plazo queda SUGGESTED con ai_outcome UNAVAILABLE")
    void anAiUnavailableWithTheLexicalVerdictPastTheLimitLeavesTheFallback() {
        final ManualCorrectionEntity correction = respondingSince(NOW.minus(GIVE_UP_AFTER),
                LlmCorrectionPortStub.aiUnavailable(false, "NO_COVERAGE"));

        assertTrue(service().request(CORRECTION), "al rendirse queda guardada la sugerencia sin IA");

        assertEquals(SuggestionStatus.SUGGESTED, correction.getSuggestionStatus());
        assertEquals(NOW, correction.getSuggestedAt());
        assertEquals(ManualCorrectionEntity.SUGGESTION_SOURCE_LLM, correction.getSuggestionSource());
        assertEquals(Boolean.FALSE, correction.getSuggestionCorrect());
        assertEquals("NO_COVERAGE", correction.getSuggestionReason());
        final JsonNode detail = JsonMapper.builder().build().readTree(correction.getSuggestionDetail());
        assertEquals("UNAVAILABLE", detail.path("ai_outcome").stringValue());
        assertEquals("NO_AI", detail.path("correction_path").stringValue());
        assertNull(SuggestedScore.from(detail), "D20: una falla tecnica nunca trae score");
    }

    @Test
    @DisplayName("HU91 respaldo lexico: si despues de un AiUnavailable la IA responde APPLIED, gana la de IA")
    void aLaterAppliedSuggestionReplacesTheFallback() {
        final ManualCorrectionEntity correction = respondingSince(NOW.minus(GIVE_UP_AFTER).plusSeconds(1),
                LlmCorrectionPortStub.aiUnavailable(false, "NO_COVERAGE"),
                LlmCorrectionPortStub.applied(true, "RUBRIC_MET", 0.75, "Cumple la rubrica"));

        assertFalse(service().request(CORRECTION));
        assertTrue(service().request(CORRECTION));

        assertEquals(SuggestionStatus.SUGGESTED, correction.getSuggestionStatus());
        assertEquals(Boolean.TRUE, correction.getSuggestionCorrect());
        assertEquals("RUBRIC_MET", correction.getSuggestionReason());
        final JsonNode detail = JsonMapper.builder().build().readTree(correction.getSuggestionDetail());
        assertEquals("APPLIED", detail.path("ai_outcome").stringValue());
        assertEquals(0.75, SuggestedScore.from(detail));
        assertFalse(detail.has("coverage"), "no quedan restos del detalle sin IA");
    }

    /**
     * @param last lo que respondio el ultimo intento, ya vencido el plazo
     */
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"IN_PROGRESS", "TRANSPORT", "SERVER_ERROR", "AI_UNAVAILABLE"})
    @DisplayName("HU91 respaldo lexico: con un respaldo de un intento anterior, un ultimo intento fallido al vencer deja SUGGESTED")
    void aFallbackFromAnEarlierAttemptIsUsedWhenTheLastOneFails(final String last) {
        final LlmCorrectionPort.Outcome outcome = "IN_PROGRESS".equals(last) ? new LlmCorrectionPort.InProgress()
                : new LlmCorrectionPort.Unavailable(LlmCorrectionPort.Failure.valueOf(last));
        final ManualCorrectionEntity correction = respondingSince(NOW.minus(GIVE_UP_AFTER), outcome);
        correction.keepFallback(true, "FULL_COVERAGE", false, "{\"ai_outcome\":\"UNAVAILABLE\"}");

        service().request(CORRECTION);

        assertEquals(SuggestionStatus.SUGGESTED, correction.getSuggestionStatus());
        assertEquals(NOW, correction.getSuggestedAt());
        assertEquals("FULL_COVERAGE", correction.getSuggestionReason());
    }

    @Test
    @DisplayName("HU91 respaldo lexico / review B1: una falla al guardar al vencer el plazo tambien usa el respaldo")
    void aFailureWhileSavingPastTheLimitUsesTheFallback() {
        final ManualCorrectionEntity correction = failingSince(NOW.minus(GIVE_UP_AFTER));
        correction.keepFallback(false, "NO_COVERAGE", false, "{\"ai_outcome\":\"UNAVAILABLE\"}");

        assertEquals(0, service().requestAwaiting());

        assertEquals(SuggestionStatus.SUGGESTED, correction.getSuggestionStatus());
        assertEquals("NO_COVERAGE", correction.getSuggestionReason());
    }

    @Test
    @DisplayName("HU91 respaldo lexico / D17: una falla no reintentable despues de un respaldo queda UNAVAILABLE y lo borra")
    void aNonRetryableFailureAfterAFallbackClearsIt() {
        final ManualCorrectionEntity correction = respondingSince(NOW.minus(GIVE_UP_AFTER).plusSeconds(1),
                new LlmCorrectionPort.Unavailable(LlmCorrectionPort.Failure.REJECTED));
        correction.keepFallback(true, "FULL_COVERAGE", false, "{\"ai_outcome\":\"UNAVAILABLE\"}");

        assertFalse(service().request(CORRECTION));

        assertEquals(SuggestionStatus.UNAVAILABLE, correction.getSuggestionStatus());
        assertNull(correction.getSuggestionCorrect());
        assertNull(correction.getSuggestionReason());
        assertNull(correction.getSuggestionSuspect());
        assertNull(correction.getSuggestionDetail());
    }

    @Test
    @DisplayName("HU91 respaldo lexico: sin respaldo, al vencer el plazo queda UNAVAILABLE como antes")
    void withoutFallbackTheLimitStillGivesUp() {
        final ManualCorrectionEntity correction = respondingSince(NOW.minus(GIVE_UP_AFTER),
                new LlmCorrectionPort.Unavailable(LlmCorrectionPort.Failure.TRANSPORT));

        assertFalse(service().request(CORRECTION));

        assertEquals(SuggestionStatus.UNAVAILABLE, correction.getSuggestionStatus());
        assertNull(correction.getSuggestionCorrect());
        assertNull(correction.getSuggestedAt());
    }

    /**
     * @param failure una falla que no se reintenta
     * @param reason  el motivo que ve el profesor
     */
    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({"BLANK_ANSWER,BLANK_ANSWER", "DISABLED,AI_DISABLED", "REJECTED,TECHNICAL", "CLIENT_ERROR,TECHNICAL",
            "INVALID_RESPONSE,TECHNICAL"})
    @DisplayName("Avisos de IA: una falla no reintentable queda UNAVAILABLE con su motivo")
    void aNonRetryableFailureKeepsItsReason(final LlmCorrectionPort.Failure failure, final AiUnavailableReason reason) {
        final ManualCorrectionEntity correction = respondingSince(NOW.minus(GIVE_UP_AFTER).plusSeconds(1),
                new LlmCorrectionPort.Unavailable(failure));

        assertFalse(service().request(CORRECTION));

        assertEquals(SuggestionStatus.UNAVAILABLE, correction.getSuggestionStatus());
        assertEquals(reason, correction.getSuggestionUnavailableReason());
    }

    /**
     * @param failure una falla pasajera del Tema 07
     */
    @ParameterizedTest(name = "{0}")
    @EnumSource(names = {"SERVER_ERROR", "TRANSPORT", "TOKEN", "RATE_LIMITED"})
    @DisplayName("Avisos de IA: una falla pasajera registra TECHNICAL mientras se reintenta")
    void aTransientFailureRecordsATechnicalReason(final LlmCorrectionPort.Failure failure) {
        final ManualCorrectionEntity waiting = respondingSince(NOW.minus(GIVE_UP_AFTER).plusSeconds(1),
                new LlmCorrectionPort.Unavailable(failure));

        assertFalse(service().request(CORRECTION));

        assertEquals(SuggestionStatus.REQUESTED, waiting.getSuggestionStatus());
        assertEquals(AiUnavailableReason.TECHNICAL, waiting.getSuggestionUnavailableReason());
    }

    /**
     * @param failure una falla pasajera del Tema 07
     */
    @ParameterizedTest(name = "{0}")
    @EnumSource(names = {"SERVER_ERROR", "TRANSPORT", "TOKEN", "RATE_LIMITED"})
    @DisplayName("Avisos de IA: una falla pasajera al rendirse queda UNAVAILABLE con TECHNICAL")
    void aTransientFailurePastTheLimitIsTechnical(final LlmCorrectionPort.Failure failure) {
        final ManualCorrectionEntity givenUp = respondingSince(NOW.minus(GIVE_UP_AFTER),
                new LlmCorrectionPort.Unavailable(failure));

        assertFalse(service().request(CORRECTION));

        assertEquals(SuggestionStatus.UNAVAILABLE, givenUp.getSuggestionStatus());
        assertEquals(AiUnavailableReason.TECHNICAL, givenUp.getSuggestionUnavailableReason());
    }

    /**
     * @param policy el {@code unavailable_reason} del Tema 07 (4.70.0)
     * @param reason el motivo que ve el profesor
     */
    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({"KEY_NO_BALANCE,TEACHER_KEY_NO_BALANCE", "KEY_SUSPENDED,TEACHER_KEY_SUSPENDED",
            "FUNCTION_REQUIRES_TEACHER_KEY,TEACHER_KEY_REQUIRED", "FUNCTION_OFF,FUNCTION_OFF", "STUDENT_CAP,USAGE_CAP",
            "FALLBACK_CAP,USAGE_CAP", "DEPENDENCY_UNAVAILABLE,TECHNICAL", "UN_MOTIVO_NUEVO,TECHNICAL"})
    @DisplayName("Avisos de IA: el respaldo por terminos al rendirse lleva el motivo de politica del Tema 07")
    void theFallbackKeepsThePolicyReason(final String policy, final AiUnavailableReason reason) {
        final ManualCorrectionEntity correction = respondingSince(NOW.minus(GIVE_UP_AFTER),
                aiUnavailableBecause(policy));

        assertTrue(service().request(CORRECTION));

        assertEquals(SuggestionStatus.SUGGESTED, correction.getSuggestionStatus());
        assertEquals(reason, correction.getSuggestionUnavailableReason());
    }

    @Test
    @DisplayName("Avisos de IA: sin el veredicto sin IA, el motivo de politica tambien queda con UNAVAILABLE")
    void anAiUnavailableWithoutVerdictKeepsThePolicyReason() {
        final ManualCorrectionEntity correction = respondingSince(NOW.minus(GIVE_UP_AFTER),
                new LlmCorrectionPort.Unavailable(LlmCorrectionPort.Failure.AI_UNAVAILABLE, "KEY_NO_BALANCE"));

        assertFalse(service().request(CORRECTION));

        assertEquals(SuggestionStatus.UNAVAILABLE, correction.getSuggestionStatus());
        assertEquals(AiUnavailableReason.TEACHER_KEY_NO_BALANCE, correction.getSuggestionUnavailableReason());
    }

    @Test
    @DisplayName("Avisos de IA: un 409 no cambia el motivo del intento anterior")
    void anInProgressAnswerKeepsTheLastReason() {
        final ManualCorrectionEntity correction = respondingSince(NOW.minus(GIVE_UP_AFTER).plusSeconds(1),
                aiUnavailableBecause("KEY_NO_BALANCE"), new LlmCorrectionPort.InProgress());

        assertFalse(service().request(CORRECTION));
        assertFalse(service().request(CORRECTION));

        assertEquals(AiUnavailableReason.TEACHER_KEY_NO_BALANCE, correction.getSuggestionUnavailableReason());
    }

    @Test
    @DisplayName("Avisos de IA: un 409 hasta rendirse, sin motivo registrado, queda UNAVAILABLE con TECHNICAL")
    void onlyInProgressAnswersGiveUpAsTechnical() {
        final ManualCorrectionEntity correction = waitingSince(NOW.minus(GIVE_UP_AFTER));

        assertFalse(service().request(CORRECTION));

        assertEquals(SuggestionStatus.UNAVAILABLE, correction.getSuggestionStatus());
        assertEquals(AiUnavailableReason.TECHNICAL, correction.getSuggestionUnavailableReason());
    }

    @Test
    @DisplayName("Avisos de IA: si despues de una falla la IA corrige, el motivo se borra")
    void aLaterSuggestionClearsTheReason() {
        final ManualCorrectionEntity correction = respondingSince(NOW.minus(GIVE_UP_AFTER).plusSeconds(1),
                aiUnavailableBecause("KEY_NO_BALANCE"),
                LlmCorrectionPortStub.applied(true, "RUBRIC_MET", 0.75, "Cumple la rubrica"));

        assertFalse(service().request(CORRECTION));
        assertTrue(service().request(CORRECTION));

        assertEquals(SuggestionStatus.SUGGESTED, correction.getSuggestionStatus());
        assertNull(correction.getSuggestionUnavailableReason());
    }

    // Avisos de IA: la IA fallo por un corte de politica (4.70.0) y trae el veredicto sin IA.
    private static LlmCorrectionPort.Outcome aiUnavailableBecause(final String policy) {
        final LlmCorrectionPort.AiUnavailable base =
                (LlmCorrectionPort.AiUnavailable) LlmCorrectionPortStub.aiUnavailable(true, "FULL_COVERAGE");
        final OpenAnswerCorrectionResponse lexical = base.correction();
        return new LlmCorrectionPort.AiUnavailable(new OpenAnswerCorrectionResponse(lexical.correct(),
                lexical.needsReview(), lexical.reviewReason(), lexical.correctionPath(), lexical.referenceKind(),
                lexical.coverage(), lexical.matchedTerms(), lexical.missingTerms(), lexical.suspectAnswer(),
                lexical.correctorVersion(), lexical.aiOutcome(), null, null, null, null, null, null, null, policy));
    }

    // Una respuesta que el Tema 07 informa con una falla dada, con la evaluacion todavia pendiente.
    private ManualCorrectionEntity respondingSince(final Instant requestedAt,
                                                   final LlmCorrectionPort.Outcome outcome,
                                                   final LlmCorrectionPort.Outcome... next) {
        final ManualCorrectionEntity correction = new ManualCorrectionEntity(CORRECTION, EVALUATION_ITEM, requestedAt);
        correction.requestSuggestion(requestedAt);
        when(corrections.claimSuggestion(eq(CORRECTION), eq(SuggestionStatus.REQUESTED), any(), any())).thenReturn(1);
        when(corrections.findSuggestionSource(eq(CORRECTION), eq(SuggestionStatus.REQUESTED), any()))
                .thenReturn(Optional.of(source(requestedAt)));
        when(llm.suggest(any(), any(), any(), any())).thenReturn(outcome, next);
        when(evaluations.lockById(EVALUATION)).thenReturn(Optional.of(EvaluationEntity.builder().id(EVALUATION)
                .status(EvaluationStatus.PENDING).build()));
        when(corrections.findById(CORRECTION)).thenReturn(Optional.of(correction));
        when(evaluationItems.findById(EVALUATION_ITEM)).thenReturn(Optional.of(
                new EvaluationItemEntity(EVALUATION, 1L, new BigDecimal("60.00"), null)));
        return correction;
    }

    // El Tema 07 responde, pero guardar falla siempre: por ejemplo un CHECK violado.
    private ManualCorrectionEntity failingSince(final Instant requestedAt) {
        final ManualCorrectionEntity correction = new ManualCorrectionEntity(CORRECTION, EVALUATION_ITEM, requestedAt);
        correction.requestSuggestion(requestedAt);
        when(organizations.findAll()).thenReturn(List.of(ORGANIZATION));
        when(corrections.findAwaitingSuggestion(eq(ORGANIZATION), eq(SuggestionStatus.REQUESTED), eq(NOW),
                eq(NOW.minus(RETRY_DELAY)), any())).thenReturn(List.of(CORRECTION));
        when(corrections.claimSuggestion(eq(CORRECTION), eq(SuggestionStatus.REQUESTED), any(), any())).thenReturn(1);
        when(corrections.findSuggestionSource(eq(CORRECTION), eq(SuggestionStatus.REQUESTED), any()))
                .thenReturn(Optional.of(source(requestedAt)));
        when(llm.suggest(any(), any(), any(), any())).thenReturn(LlmCorrectionPortStub.suggested(true, "FULL_COVERAGE"));
        when(evaluations.lockById(EVALUATION)).thenThrow(new IllegalStateException("check violado"));
        when(corrections.findById(CORRECTION)).thenReturn(Optional.of(correction));
        return correction;
    }

    private static SuggestionSource source(final Instant requestedAt) {
        return new SuggestionSource(CORRECTION, EVALUATION, EVALUATION_ITEM, requestedAt,
                VERSION, "Que es una pila?", "{\"rubric\":\"LIFO\"}",
                "[{\"item_version_id\":" + VERSION + ",\"response\":{\"answer\":\"Una estructura LIFO\"}}]",
                UUID.randomUUID(), 1, UUID.randomUUID(), null, ORGANIZATION, true);
    }

    private ManualCorrectionEntity waitingSince(final Instant requestedAt) {
        final ManualCorrectionEntity correction = new ManualCorrectionEntity(CORRECTION, EVALUATION_ITEM, requestedAt);
        correction.requestSuggestion(requestedAt);
        when(corrections.claimSuggestion(eq(CORRECTION), eq(SuggestionStatus.REQUESTED), any(), any())).thenReturn(1);
        when(corrections.findSuggestionSource(eq(CORRECTION), eq(SuggestionStatus.REQUESTED), any()))
                .thenReturn(Optional.of(source(requestedAt)));
        when(llm.suggest(any(), any(), any(), any())).thenReturn(new LlmCorrectionPort.InProgress());
        when(evaluations.lockById(EVALUATION)).thenReturn(Optional.of(EvaluationEntity.builder().id(EVALUATION)
                .status(EvaluationStatus.PENDING).build()));
        when(corrections.findById(CORRECTION)).thenReturn(Optional.of(correction));
        when(evaluationItems.findById(EVALUATION_ITEM)).thenReturn(Optional.of(
                new EvaluationItemEntity(EVALUATION, 1L, new BigDecimal("60.00"), null)));
        return correction;
    }

    private CorrectionSuggestionService service() {
        return service(ObservationRegistry.NOOP);
    }

    private CorrectionSuggestionService service(final ObservationRegistry registry) {
        return new CorrectionSuggestionService(corrections, evaluationItems, evaluations, llm,
                new CorrectionSuggestionSettings(50, GIVE_UP_AFTER, RETRY_DELAY, 3),
                new TransactionTemplate(transactionManager), JsonMapper.builder().build(),
                Clock.fixed(NOW, ZoneOffset.UTC), new SimpleMeterRegistry(), registry, organizations);
    }
}
