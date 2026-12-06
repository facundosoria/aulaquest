package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.corrections.CorrectionHistoryResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.CorrectionSuggestionResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.CriterionScoreResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.GradeRectificationResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.PendingByContentResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.PendingCorrectionResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.RecalculationConflictResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.ResolveTotalGradeConflictRequest.Choice;
import ar.edu.utn.frc.tup.p4.dtos.corrections.SettledCorrectionResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.TotalGradeConflictResponse;
import ar.edu.utn.frc.tup.p4.dtos.integrity.review.IntegrityReviewDetail;
import ar.edu.utn.frc.tup.p4.dtos.integrity.review.IntegrityReviewPage;
import ar.edu.utn.frc.tup.p4.dtos.corrections.ReanalysisResponse;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.models.ReanalysisStatus;
import ar.edu.utn.frc.tup.p4.models.ReanalysisUnavailableReason;
import ar.edu.utn.frc.tup.p4.services.SuggestionReanalysisService;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.RectificationOrigin;
import ar.edu.utn.frc.tup.p4.models.ReviewReason;
import ar.edu.utn.frc.tup.p4.models.SuggestionStatus;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.security.OwnershipDeniedException;
import ar.edu.utn.frc.tup.p4.dtos.corrections.AdjustedTotalGradeResponse;
import ar.edu.utn.frc.tup.p4.services.IntegrityReviewService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.services.BulkRectificationService;
import ar.edu.utn.frc.tup.p4.services.GradedCorrectionQueue;
import ar.edu.utn.frc.tup.p4.services.ManualCorrectionService;
import ar.edu.utn.frc.tup.p4.services.ManualTotalConflictService;
import ar.edu.utn.frc.tup.p4.services.RecalculationConflictReader;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU36-CA1 / HU56 - El borde HTTP de la cola de correccion manual: solo el profesor
 * que llama, con el id que trae el gateway, y sin datos del alumno en la respuesta.
 */
@SpringBootTest
class CorrectionControllerTest {
    private static final int DEFAULT_PAGE = 0;
    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final long OPEN_FLAGS = 2L;
    private static final long FLAGGED_QUESTIONS = 1L;
    private static final long TOTAL_REVIEWS = 1L;

    private static final String PATH = "/api/theoretical-challenge/corrections/pending";
    private static final String ONE = "/api/theoretical-challenge/corrections/5b1f0c2e-8d4a-4f6b-9c3e-2a7d1e0b4c58";
    private static final UUID CORRECTION = UUID.fromString("5b1f0c2e-8d4a-4f6b-9c3e-2a7d1e0b4c58");
    private static final UUID ATTEMPT_ID = UUID.fromString("0e6a9f41-3c2b-4d7e-8a15-6b9c2d4e7f10");
    private static final String TOTAL_GRADE_TEACHER = "00000000-0000-4000-8000-000000000042";
    private static final String TOTAL_GRADE_FOREIGN_TEACHER = "00000000-0000-4000-8000-000000000043";
    private static final String TOTAL_GRADE_STUDENT = "00000000-0000-4000-8000-000000000007";
    private static final String ATTEMPT_TOTAL_CONFLICT = "/api/theoretical-challenge/attempts/" + ATTEMPT_ID
            + "/total-grade-conflict";

    @Autowired
    private WebApplicationContext webApplicationContext;

    @MockitoBean
    private ManualCorrectionService corrections;

    @MockitoBean
    private BulkRectificationService bulkRectifications;

    @MockitoBean
    private GradedCorrectionQueue gradedQueue;

    @MockitoBean
    private RecalculationConflictReader recalculations;

    @MockitoBean
    private IntegrityReviewService integrityReviews;

    @MockitoBean
    private ManualTotalConflictService totalConflicts;

    @MockitoBean
    private SuggestionReanalysisService reanalyses;

    private MockMvc mockMvc;

    @BeforeEach
    void setUpMockMvc() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(this.webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @Test
    @DisplayName("HU115 CA lectura: profesor obtiene la lista paginada sin cache")
    void teacherReadsIntegrityReviewQueue() throws Exception {
        final UUID contentId = UUID.randomUUID();
        final UUID challengeId = UUID.randomUUID();
        final UUID evaluationId = UUID.randomUUID();
        final var page = new IntegrityReviewPage(List.of(new IntegrityReviewPage.IntegrityReviewRow(evaluationId,
                contentId, challengeId, "Intento 3", Instant.parse("2026-10-21T12:00:00Z"), OPEN_FLAGS,
                FLAGGED_QUESTIONS, "Ana Pérez")), DEFAULT_PAGE, DEFAULT_PAGE_SIZE, TOTAL_REVIEWS);
        when(integrityReviews.list(any(), eq("b76ec63a-7200-57be-8d2b-3e8f7943ab96"), eq(false), any(), eq(challengeId), eq("OPEN"), eq(PageRequest.of(DEFAULT_PAGE, DEFAULT_PAGE_SIZE))))
                .thenReturn(page);

        mockMvc.perform(get("/api/theoretical-challenge/corrections/integrity")
                        .param("challenge_id", challengeId.toString())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, "b76ec63a-7200-57be-8d2b-3e8f7943ab96").header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "private, no-store"))
                .andExpect(jsonPath("$.items[0].evaluation_id").value(evaluationId.toString()))
                .andExpect(jsonPath("$.items[0].challenge_id").value(challengeId.toString()))
                .andExpect(jsonPath("$.items[0].attempt_label").value("Intento 3"))
                .andExpect(jsonPath("$.items[0].student_name").value("Ana Pérez"))
                .andExpect(jsonPath("$.items[0].student_id").doesNotExist())
                .andExpect(jsonPath("$.items[0].content_title").doesNotExist());
    }

    @Test
    @DisplayName("HU115 CA alumno: recibe 403 y no se consulta evidencia")
    void studentCannotReadIntegrityReview() throws Exception {
        mockMvc.perform(get("/api/theoretical-challenge/corrections/integrity")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, "8236c937-25c0-5daa-a36a-882e53713fcf").header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isForbidden());
        verify(integrityReviews, never()).list(any(), anyString(), anyBoolean(), any(), any(), anyString(), any());
    }

    @Test
    @DisplayName("HU115 CA lectura: autor consulta el detalle sin cache y queda autenticado")
    void ownerReadsIntegrityReviewDetail() throws Exception {
        final UUID evaluationId = UUID.randomUUID();
        final IntegrityReviewDetail detail = new IntegrityReviewDetail(evaluationId, UUID.randomUUID(), "Intento 3",
                Instant.parse("2026-10-21T12:00:00Z"), List.of(), "Ana Pérez", null);
        when(integrityReviews.detail(TestOrganizations.PRIMARY, evaluationId,
                "b76ec63a-7200-57be-8d2b-3e8f7943ab96", false)).thenReturn(detail);

        mockMvc.perform(get("/api/theoretical-challenge/corrections/integrity/{evaluationId}", evaluationId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, "b76ec63a-7200-57be-8d2b-3e8f7943ab96").header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "private, no-store"))
                .andExpect(jsonPath("$.evaluation_id").value(evaluationId.toString()))
                .andExpect(jsonPath("$.student_name").value("Ana Pérez"))
                .andExpect(jsonPath("$.questions").isEmpty());
    }

    @Test
    @DisplayName("HU36-CA1 / D25 - el profesor recibe la cola del id que trae el gateway, con el alumno y sin el intento")
    void aTeacherGetsOnlyTheQueueOfTheIdentityTheGatewayBrought() throws Exception {
        final UUID challenge = UUID.randomUUID();
        when(corrections.pending(TestOrganizations.PRIMARY, "b76ec63a-7200-57be-8d2b-3e8f7943ab96", null)).thenReturn(List.of(new PendingCorrectionResponse(CORRECTION,
                UUID.randomUUID(), challenge, "Explique la herencia", "Maximo 10 lineas", null,
                new BigDecimal("25.00"), "Texto completo", 10, true, null, false, 0L, null, null, "0f2d7a52-6c1b-5f3e-9c11-5d3a7e9b2c07", null)));

        this.mockMvc.perform(get(PATH)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "b76ec63a-7200-57be-8d2b-3e8f7943ab96")
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].correction_id").value(CORRECTION.toString()))
                .andExpect(jsonPath("$[0].challenge_id").value(challenge.toString()))
                .andExpect(jsonPath("$[0].statement").value("Explique la herencia"))
                .andExpect(jsonPath("$[0].answer").value("Texto completo"))
                .andExpect(jsonPath("$[0].grade_scale").value(10))
                .andExpect(jsonPath("$[0].due_soon").value(true))
                .andExpect(jsonPath("$[0].student_id").value("0f2d7a52-6c1b-5f3e-9c11-5d3a7e9b2c07"))
                .andExpect(jsonPath("$[0].attempt_id").doesNotExist())
                .andExpect(jsonPath("$[0].waiting_since").doesNotExist());
    }

    @Test
    @DisplayName("Resumen de entregas: con page la cola va paginada, de a 20 si no se pide size")
    void theQueueIsPagedWhenAPageIsAsked() throws Exception {
        final PendingCorrectionResponse row = new PendingCorrectionResponse(CORRECTION, UUID.randomUUID(),
                UUID.randomUUID(), "Explique la herencia", "Maximo 10 lineas", null, new BigDecimal("25.00"),
                "Texto completo", 10, true, null, false, 0L, null, null, "0f2d7a52-6c1b-5f3e-9c11-5d3a7e9b2c07", null);
        when(corrections.pending(TestOrganizations.PRIMARY, "b76ec63a-7200-57be-8d2b-3e8f7943ab96", null))
                .thenReturn(List.of(row));

        this.mockMvc.perform(get(PATH).queryParam("page", "0")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, "b76ec63a-7200-57be-8d2b-3e8f7943ab96")
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].correction_id").value(CORRECTION.toString()))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.total_pages").value(1));
        this.mockMvc.perform(get(PATH).queryParam("page", "-1")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, "b76ec63a-7200-57be-8d2b-3e8f7943ab96")
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("HU123 / D25 - con include_graded la cola trae las corregidas con su nota, su devolucion y el alumno")
    void theQueueWithGradedCarriesTheScoreAndTheFeedback() throws Exception {
        when(gradedQueue.pendingWithGraded(TestOrganizations.PRIMARY, "b76ec63a-7200-57be-8d2b-3e8f7943ab96", null)).thenReturn(List.of(new PendingCorrectionResponse(CORRECTION,
                UUID.randomUUID(), null, "Explique la herencia", null, null, new BigDecimal("25.00"), "Texto", 100,
                false, null, false, 0L, new BigDecimal("20.00"), "Bien explicado", "0f2d7a52-6c1b-5f3e-9c11-5d3a7e9b2c07", null)));

        this.mockMvc.perform(get(PATH).param("include_graded", "true")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, "b76ec63a-7200-57be-8d2b-3e8f7943ab96")
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].current_score").value(20.00))
                .andExpect(jsonPath("$[0].teacher_feedback").value("Bien explicado"))
                .andExpect(jsonPath("$[0].student_id").value("0f2d7a52-6c1b-5f3e-9c11-5d3a7e9b2c07"));

        this.mockMvc.perform(get(PATH).param("include_graded", "true")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, "0f2d7a52-6c1b-5f3e-9c11-5d3a7e9b2c07")
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("HU53 / HU56: los conflictos usan ids anonimos y nombres snake_case sin revelar alumno ni entrega")
    void teacherCanDiscoverAnonymousRecalculationConflicts() throws Exception {
        when(recalculations.conflicts(TestOrganizations.PRIMARY, "b76ec63a-7200-57be-8d2b-3e8f7943ab96", null)).thenReturn(List.of(new RecalculationConflictResponse(CORRECTION,
                UUID.randomUUID(), "Explicar", new BigDecimal("30.00"), new BigDecimal("40.00"), new BigDecimal("20.00"), 100)));
        mockMvc.perform(get("/api/theoretical-challenge/corrections/recalculation-conflicts")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "b76ec63a-7200-57be-8d2b-3e8f7943ab96").header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].correction_id").value(CORRECTION.toString()))
                .andExpect(jsonPath("$[0].current_points").value(40))
                .andExpect(jsonPath("$[0].pending_points").value(20))
                .andExpect(jsonPath("$[0].points_obtained").value(30))
                .andExpect(jsonPath("$[0].grade_scale").value(100))
                .andExpect(jsonPath("$[0].student_id").doesNotExist())
                .andExpect(jsonPath("$[0].attempt_id").doesNotExist())
                .andExpect(jsonPath("$[0].evaluation_id").doesNotExist())
                .andExpect(jsonPath("$[0].preparation_id").doesNotExist());
    }

    @Test
    @DisplayName("O-6 / HU53: el profesor ve el conflicto total sin identidad del alumno")
    void teacherCanDiscoverManualTotalConflicts() throws Exception {
        when(recalculations.totalGradeConflicts(TestOrganizations.PRIMARY, TOTAL_GRADE_TEACHER, null))
                .thenReturn(List.of(new TotalGradeConflictResponse(
                ATTEMPT_ID, UUID.randomUUID(), new BigDecimal("80.00"), new BigDecimal("90.00"), 100)));

        mockMvc.perform(get("/api/theoretical-challenge/corrections/total-grade-conflicts")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, TOTAL_GRADE_TEACHER)
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].attempt_id").value(ATTEMPT_ID.toString()))
                .andExpect(jsonPath("$[0].correction_id").doesNotExist())
                .andExpect(jsonPath("$[0].current_grade").value(80))
                .andExpect(jsonPath("$[0].calculated_grade").value(90))
                .andExpect(jsonPath("$[0].student_id").doesNotExist())
                .andExpect(jsonPath("$[0].evaluation_id").doesNotExist());

        mockMvc.perform(get("/api/theoretical-challenge/corrections/total-grade-conflicts")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, TOTAL_GRADE_STUDENT)
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("O-6 / HU53: solo el profesor resuelve por intento y la eleccion viaja al servicio")
    void professorCanResolveManualTotalConflict() throws Exception {
        when(totalConflicts.resolve(TestOrganizations.PRIMARY, TOTAL_GRADE_TEACHER, ATTEMPT_ID,
                Choice.USE_CALCULATED))
                .thenReturn(new AdjustedTotalGradeResponse(new BigDecimal("90.00"), 3, null, true));

        mockMvc.perform(post(ATTEMPT_TOTAL_CONFLICT).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"choice\":\"USE_CALCULATED\"}")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, TOTAL_GRADE_TEACHER)
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.grade_revision").value(3));

        verify(totalConflicts).resolve(TestOrganizations.PRIMARY, TOTAL_GRADE_TEACHER, ATTEMPT_ID,
                Choice.USE_CALCULATED);
    }

    @Test
    @DisplayName("O-6 / HU53: un alumno no resuelve conflictos de nota total (403) y no se llama al servicio")
    void studentCannotResolveManualTotalConflict() throws Exception {
        mockMvc.perform(post(ATTEMPT_TOTAL_CONFLICT).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"choice\":\"KEEP_MANUAL\"}")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, TOTAL_GRADE_STUDENT)
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(totalConflicts);
    }

    @Test
    @DisplayName("O-6 / HU53: un profesor ajeno al contenido recibe 403 del servicio")
    void foreignTeacherIsForbiddenOnManualTotalConflict() throws Exception {
        when(totalConflicts.resolve(TestOrganizations.PRIMARY, TOTAL_GRADE_FOREIGN_TEACHER, ATTEMPT_ID,
                Choice.KEEP_MANUAL))
                .thenThrow(new OwnershipDeniedException("el intento es de un contenido ajeno"));

        mockMvc.perform(post(ATTEMPT_TOTAL_CONFLICT).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"choice\":\"KEEP_MANUAL\"}")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, TOTAL_GRADE_FOREIGN_TEACHER)
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("O-6 / HU53: un intento inexistente responde 404")
    void unknownAttemptIsNotFoundOnManualTotalConflict() throws Exception {
        when(totalConflicts.resolve(TestOrganizations.PRIMARY, TOTAL_GRADE_TEACHER, ATTEMPT_ID,
                Choice.KEEP_MANUAL))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "no existe el intento entregado"));

        mockMvc.perform(post(ATTEMPT_TOTAL_CONFLICT).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"choice\":\"KEEP_MANUAL\"}")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, TOTAL_GRADE_TEACHER)
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("HU53: un alumno no consulta los conflictos del profesor")
    void studentCannotReadRecalculationConflicts() throws Exception {
        mockMvc.perform(get("/api/theoretical-challenge/corrections/recalculation-conflicts")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "8236c937-25c0-5daa-a36a-882e53713fcf").header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isForbidden());
        verify(recalculations, never()).conflicts(any(), anyString());
    }

    @Test
    @DisplayName("HU53 / issue 93: el conflicto informa codigo estable y preguntas en params camelCase")
    void incompatibleManualScoresHaveAnActionableError() throws Exception {
        when(corrections.settle(anyString(), any(), any(), any(), any())).thenThrow(new TheoryException(
                TheoryErrorCode.THEORY_RECALCULATION_MANUAL_REVIEW_REQUIRED,
                "El criterio pendiente requiere revisar los puntajes manuales", Map.of("contentItemIds", List.of(7L))));
        mockMvc.perform(post(ONE).contentType("application/json").content("{\"points\":15.00,\"reason\":\"revisar nota\"}")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "b76ec63a-7200-57be-8d2b-3e8f7943ab96").header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("about:blank"))
                .andExpect(jsonPath("$.code").value("THEORY_RECALCULATION_MANUAL_REVIEW_REQUIRED"))
                .andExpect(jsonPath("$.params.contentItemIds[0]").value(7));
    }

    @Test
    @DisplayName("HU36-CA1 - sin pendientes la cola es una lista vacia")
    void anEmptyQueueIsAnEmptyList() throws Exception {
        when(corrections.pending(TestOrganizations.PRIMARY, "b76ec63a-7200-57be-8d2b-3e8f7943ab96", null)).thenReturn(List.of());

        this.mockMvc.perform(get(PATH)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "b76ec63a-7200-57be-8d2b-3e8f7943ab96")
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    @DisplayName("HU36-CA1 - un alumno recibe 403 y la cola no se lee")
    void aStudentGets403AndTheQueueIsNeverRead() throws Exception {
        this.mockMvc.perform(get(PATH)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "8236c937-25c0-5daa-a36a-882e53713fcf")
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isForbidden());

        verify(corrections, never()).pending(any(), anyString());
    }

    @Test
    @DisplayName("HU36-CA1 - otro microservicio recibe 403 aunque traiga el rol de profesor")
    void anotherMicroserviceGets403EvenWithTheProfessorRole() throws Exception {
        this.mockMvc.perform(get(PATH)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, "motor-desafios")
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isForbidden());

        verify(corrections, never()).pending(any(), anyString());
    }

    @Test
    @DisplayName("HU36-CA1 - sin identidad del gateway la respuesta es 401")
    void withoutIdentityTheAnswerIs401() throws Exception {
        this.mockMvc.perform(get(PATH)).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("HU36-CA2 / HU56-CA2 - el profesor corrige solo con el id de la respuesta, sin conocer al alumno")
    void aTeacherSettlesAnAnswerAndTheGatewayIdentityIsTheOneUsed() throws Exception {
        when(corrections.settle("b76ec63a-7200-57be-8d2b-3e8f7943ab96", CORRECTION, new BigDecimal("17.5"), null, null))
                .thenReturn(new SettledCorrectionResponse(CORRECTION, new BigDecimal("17.50"), true));

        this.mockMvc.perform(post(ONE).contentType(MediaType.APPLICATION_JSON).content("{\"points\":17.5}")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "b76ec63a-7200-57be-8d2b-3e8f7943ab96")
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.correction_id").value(CORRECTION.toString()))
                .andExpect(jsonPath("$.points_obtained").value(17.50))
                .andExpect(jsonPath("$.challenge_graded").value(true))
                .andExpect(jsonPath("$.student_id").doesNotExist());
    }

    @Test
    @DisplayName("HU34-CA1 / Escenario 1 - corregir con motivo pasa el motivo a la logica de servicio")
    void aTeacherSettlesAnAnswerWithReason() throws Exception {
        when(corrections.settle("b76ec63a-7200-57be-8d2b-3e8f7943ab96", CORRECTION, new BigDecimal("75.0"), "se contemplo el punto 3", null))
                .thenReturn(new SettledCorrectionResponse(CORRECTION, new BigDecimal("75.00"), true));

        this.mockMvc.perform(post(ONE).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"points\":75.0,\"reason\":\"se contemplo el punto 3\"}")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "b76ec63a-7200-57be-8d2b-3e8f7943ab96")
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.correction_id").value(CORRECTION.toString()))
                .andExpect(jsonPath("$.points_obtained").value(75.00));
    }

    @Test
    @DisplayName("D-J - modificar una nota sin motivo (o en blanco) se acepta: el motivo es opcional")
    void modifyingGradeWithoutReasonIsAccepted() throws Exception {
        when(corrections.settle("b76ec63a-7200-57be-8d2b-3e8f7943ab96", CORRECTION, new BigDecimal("75.0"), "   ", null))
                .thenReturn(new SettledCorrectionResponse(CORRECTION, new BigDecimal("75.00"), true));
        this.mockMvc.perform(post(ONE).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"points\":75.0,\"reason\":\"   \"}")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "b76ec63a-7200-57be-8d2b-3e8f7943ab96")
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.points_obtained").value(75.00));
    }

    @Test
    @DisplayName("HU36-CA2 - una nota ausente, negativa o con mas de 2 decimales da 400 y no se asienta")
    void aMissingOrNegativeOrTooPreciseGradeIs400AndNothingIsSettled() throws Exception {
        for (final String body : new String[] {"{}", "{\"points\":null}", "{\"points\":-1}", "{\"points\":1.234}"}) {
            this.mockMvc.perform(post(ONE).contentType(MediaType.APPLICATION_JSON).content(body)
                            .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                            .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "b76ec63a-7200-57be-8d2b-3e8f7943ab96")
                            .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                    .andExpect(status().isBadRequest());
        }

        verify(corrections, never()).settle(anyString(), any(), any(), any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"a", "😀"})
    @DisplayName("HU54 T10: un motivo de 2001 caracteres da 400 antes de llamar al servicio transaccional")
    void oversizedReasonIsRejectedBeforeOpeningTheGradingTransaction(final String character) throws Exception {
        this.mockMvc.perform(post(ONE).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"points\":10,\"reason\":\"" + character.repeat(2001) + "\"}")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, "b76ec63a-7200-57be-8d2b-3e8f7943ab96").header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isBadRequest());

        verify(corrections, never()).settle(anyString(), any(), any(), any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"á", "😀"})
    @DisplayName("HU54 T10: se aceptan 2000 caracteres Unicode sin truncar el motivo")
    void maximumReasonIsPassedToTheServiceWithoutTruncation(final String character) throws Exception {
        final String reason = character.repeat(2000);
        when(corrections.settle("b76ec63a-7200-57be-8d2b-3e8f7943ab96", CORRECTION, BigDecimal.TEN, reason, null))
                .thenReturn(new SettledCorrectionResponse(CORRECTION, BigDecimal.TEN, false));

        this.mockMvc.perform(post(ONE).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"points\":10,\"reason\":\"" + reason + "\"}")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, "b76ec63a-7200-57be-8d2b-3e8f7943ab96").header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isOk());

        verify(corrections).settle("b76ec63a-7200-57be-8d2b-3e8f7943ab96", CORRECTION, BigDecimal.TEN, reason, null);
    }

    @Test
    @DisplayName("HU36-CA3 - un alumno recibe 403 al corregir y no se asienta nada")
    void aStudentCannotSettleAnything() throws Exception {
        this.mockMvc.perform(post(ONE).contentType(MediaType.APPLICATION_JSON).content("{\"points\":10}")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "8236c937-25c0-5daa-a36a-882e53713fcf")
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isForbidden());

        verify(corrections, never()).settle(anyString(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("HU91-CA2 - el profesor acepta la sugerencia con el id que trae el gateway y recibe 200")
    void aTeacherAcceptsTheSuggestion() throws Exception {
        when(corrections.acceptSuggestion("b76ec63a-7200-57be-8d2b-3e8f7943ab96", CORRECTION, null))
                .thenReturn(new SettledCorrectionResponse(CORRECTION, new BigDecimal("25.00"), false));

        this.mockMvc.perform(post(ONE + "/accept-suggestion")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "b76ec63a-7200-57be-8d2b-3e8f7943ab96")
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.points_obtained").value(25.00));

        verify(corrections).acceptSuggestion("b76ec63a-7200-57be-8d2b-3e8f7943ab96", CORRECTION, null);
    }

    @Test
    @DisplayName("HU121-CA1 - al aceptar la sugerencia, la devolucion editada llega al servicio")
    void aTeacherAcceptsTheSuggestionWithFeedback() throws Exception {
        when(corrections.acceptSuggestion("b76ec63a-7200-57be-8d2b-3e8f7943ab96", CORRECTION, "Bien planteado"))
                .thenReturn(new SettledCorrectionResponse(CORRECTION, new BigDecimal("25.00"), false));

        this.mockMvc.perform(post(ONE + "/accept-suggestion").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"teacher_feedback\":\"Bien planteado\"}")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "b76ec63a-7200-57be-8d2b-3e8f7943ab96")
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isOk());

        verify(corrections).acceptSuggestion("b76ec63a-7200-57be-8d2b-3e8f7943ab96", CORRECTION, "Bien planteado");
    }

    @Test
    @DisplayName("HU121-CA1 - corregir a mano pasa la devolucion al servicio")
    void aTeacherSettlesWithFeedback() throws Exception {
        when(corrections.settle("b76ec63a-7200-57be-8d2b-3e8f7943ab96", CORRECTION, BigDecimal.TEN, null, "Falto un ejemplo"))
                .thenReturn(new SettledCorrectionResponse(CORRECTION, BigDecimal.TEN, false));

        this.mockMvc.perform(post(ONE).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"points\":10,\"teacher_feedback\":\"Falto un ejemplo\"}")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "b76ec63a-7200-57be-8d2b-3e8f7943ab96").header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isOk());

        verify(corrections).settle("b76ec63a-7200-57be-8d2b-3e8f7943ab96", CORRECTION, BigDecimal.TEN, null, "Falto un ejemplo");
    }

    @Test
    @DisplayName("HU121 escenario 5 - una devolucion de 2001 caracteres da 400 con teacher_feedback y no se asienta nada")
    void aTooLongFeedbackIsRejected() throws Exception {
        this.mockMvc.perform(post(ONE + "/accept-suggestion").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"teacher_feedback\":\"" + "a".repeat(2001) + "\"}")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "b76ec63a-7200-57be-8d2b-3e8f7943ab96")
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("teacher_feedback"));

        verify(corrections, never()).acceptSuggestion(anyString(), any(), any());
    }

    @Test
    @DisplayName("HU91-CA2 - un alumno no puede aceptar una sugerencia: 403 y no se asienta nada")
    void aStudentCannotAcceptTheSuggestion() throws Exception {
        this.mockMvc.perform(post(ONE + "/accept-suggestion")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "8236c937-25c0-5daa-a36a-882e53713fcf")
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isForbidden());

        verify(corrections, never()).acceptSuggestion(anyString(), any(), any());
    }

    @Test
    @DisplayName("HU91-CA2 - aceptar sin sugerencia responde el 409 del servicio")
    void acceptingWithoutSuggestionIsAConflict() throws Exception {
        when(corrections.acceptSuggestion("b76ec63a-7200-57be-8d2b-3e8f7943ab96", CORRECTION, null)).thenThrow(new ResponseStatusException(
                HttpStatus.CONFLICT, "la respuesta no tiene sugerencia para aceptar"));

        this.mockMvc.perform(post(ONE + "/accept-suggestion")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "b76ec63a-7200-57be-8d2b-3e8f7943ab96")
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isConflict());
    }

    private static final String TEACHER_ID = "b76ec63a-7200-57be-8d2b-3e8f7943ab96";

    private ResultActions reanalyzeAs(final String role, final String body)
            throws Exception {
        final var request = post(ONE + "/reanalyze")
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.USER_ID, TEACHER_ID)
                .header(IdentityHeaders.USER_ROLES, role);
        return this.mockMvc.perform(body == null ? request
                : request.contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    @DisplayName("Re-analisis - el profesor lo pide con aclaracion: 202 con el re-analisis en REQUESTED, sin el texto")
    void aTeacherRequestsAReanalysis() throws Exception {
        when(reanalyses.request(TEACHER_ID, CORRECTION, "Solo dos ejemplos")).thenReturn(
                new ReanalysisResponse(ReanalysisStatus.REQUESTED, 1, 3, false, ReanalysisUnavailableReason.IN_PROGRESS));

        reanalyzeAs("PROFESSOR", "{\"teacher_context\":\"  Solo dos ejemplos  \"}")
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("REQUESTED"))
                .andExpect(jsonPath("$.count").value(1))
                .andExpect(jsonPath("$.max").value(3))
                .andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.unavailable_reason").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.teacher_context").doesNotExist());

        verify(reanalyses).request(TEACHER_ID, CORRECTION, "Solo dos ejemplos");
    }

    @Test
    @DisplayName("Re-analisis - sin cuerpo o con la aclaracion en blanco se pide sin contexto")
    void aReanalysisWithoutContext() throws Exception {
        when(reanalyses.request(TEACHER_ID, CORRECTION, null)).thenReturn(
                new ReanalysisResponse(ReanalysisStatus.REQUESTED, 1, 3, false, ReanalysisUnavailableReason.IN_PROGRESS));

        reanalyzeAs("PROFESSOR", null).andExpect(status().isAccepted());
        reanalyzeAs("PROFESSOR", "{\"teacher_context\":\"   \"}").andExpect(status().isAccepted());

        verify(reanalyses, times(2)).request(TEACHER_ID, CORRECTION, null);
    }

    @Test
    @DisplayName("Re-analisis - mas de 1000 caracteres despues de recortar da 400 y no se pide nada; 1000 con espacios pasa")
    void aTooLongContextIsRejected() throws Exception {
        reanalyzeAs("PROFESSOR", "{\"teacher_context\":\"" + "a".repeat(1001) + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("teacher_context"));
        verify(reanalyses, never()).request(anyString(), any(), any());

        reanalyzeAs("PROFESSOR", "{\"teacher_context\":\"  " + "a".repeat(1000) + "  \"}")
                .andExpect(status().isAccepted());
        verify(reanalyses).request(TEACHER_ID, CORRECTION, "a".repeat(1000));
    }

    @Test
    @DisplayName("Contrato 2026-11-10 - una sugerencia que no paso por la IA da 409 con params.reason NO_AI_RESULT")
    void aSuggestionWithoutAiResultIsAConflict() throws Exception {
        when(reanalyses.request(TEACHER_ID, CORRECTION, null))
                .thenThrow(new TheoryException(TheoryErrorCode.THEORY_REANALYSIS_NOT_AVAILABLE, "no",
                        Map.of("reason", "NO_AI_RESULT")));

        reanalyzeAs("PROFESSOR", null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("THEORY_REANALYSIS_NOT_AVAILABLE"))
                .andExpect(jsonPath("$.params.reason").value("NO_AI_RESULT"));
    }

    @Test
    @DisplayName("Re-analisis - un alumno no puede pedirlo: 403 y no se pide nada")
    void aStudentCannotRequestAReanalysis() throws Exception {
        reanalyzeAs("STUDENT", null).andExpect(status().isForbidden());

        verify(reanalyses, never()).request(anyString(), any(), any());
    }

    @Test
    @DisplayName("Re-analisis - los 409 del servicio salen con su code: no disponible, en curso, tope y plazo")
    void theConflictsCarryTheirCodes() throws Exception {
        when(reanalyses.request(TEACHER_ID, CORRECTION, null))
                .thenThrow(new TheoryException(TheoryErrorCode.THEORY_REANALYSIS_NOT_AVAILABLE, "no",
                        Map.of("reason", "HANDED_TO_AI")))
                .thenThrow(new TheoryException(TheoryErrorCode.THEORY_REANALYSIS_IN_PROGRESS, "en curso"))
                .thenThrow(new TheoryException(TheoryErrorCode.THEORY_REANALYSIS_LIMIT_REACHED, "tope",
                        Map.of("max", 3)))
                .thenThrow(new TheoryException(TheoryErrorCode.THEORY_CORRECTION_DEADLINE_PASSED, "vencio"))
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT, "la correccion ya esta finalizada"));

        reanalyzeAs("PROFESSOR", null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("THEORY_REANALYSIS_NOT_AVAILABLE"))
                .andExpect(jsonPath("$.params.reason").value("HANDED_TO_AI"));
        reanalyzeAs("PROFESSOR", null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("THEORY_REANALYSIS_IN_PROGRESS"));
        reanalyzeAs("PROFESSOR", null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("THEORY_REANALYSIS_LIMIT_REACHED"))
                .andExpect(jsonPath("$.params.max").value(3));
        reanalyzeAs("PROFESSOR", null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("THEORY_CORRECTION_DEADLINE_PASSED"));
        reanalyzeAs("PROFESSOR", null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));
    }

    @Test
    @DisplayName("HU91-CA2 - la sugerencia viaja en la cola con sus claves en snake_case")
    void theSuggestionTravelsInSnakeCase() throws Exception {
        when(corrections.pending(TestOrganizations.PRIMARY, "b76ec63a-7200-57be-8d2b-3e8f7943ab96", null)).thenReturn(List.of(new PendingCorrectionResponse(CORRECTION,
                UUID.randomUUID(), null, "Explique la herencia", null, null, new BigDecimal("25.00"), "Texto", 100,
                false,
                new CorrectionSuggestionResponse(SuggestionStatus.SUGGESTED, true, new BigDecimal("25.00"),
                        // Issue #202: con APPLIED la vista no manda cobertura ni terminos.
                        ReviewReason.RUBRIC_MET, "LLM_SERVICE", false, null, null, null,
                        true, "AI", "APPLIED", 0.75, "Cumple la rubrica",
                        List.of(new CriterionScoreResponse("concepto", "Concepto", new BigDecimal("60"), 1.0,
                                "Explica bien")), null, null, null, null), false, 0L, null, null, null, null)));

        this.mockMvc.perform(get(PATH)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "b76ec63a-7200-57be-8d2b-3e8f7943ab96")
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].suggestion.status").value("SUGGESTED"))
                .andExpect(jsonPath("$[0].suggestion.suggested_points").value(25.00))
                .andExpect(jsonPath("$[0].suggestion.review_reason").value("RUBRIC_MET"))
                .andExpect(jsonPath("$[0].suggestion.suspect_answer").value(false))
                // Issue #202: la clave viaja en snake_case, en null con APPLIED.
                .andExpect(jsonPath("$[0].suggestion.matched_terms").value(nullValue()))
                .andExpect(jsonPath("$[0].suggestion.coverage").value(nullValue()))
                .andExpect(jsonPath("$[0].suggestion.needs_review").value(true))
                .andExpect(jsonPath("$[0].suggestion.correction_path").value("AI"))
                // D19: los campos nuevos del camino con IA por rubrica, solo para el profesor, en snake_case
                .andExpect(jsonPath("$[0].suggestion.ai_outcome").value("APPLIED"))
                .andExpect(jsonPath("$[0].suggestion.score").value(0.75))
                .andExpect(jsonPath("$[0].suggestion.justification").value("Cumple la rubrica"))
                // D24: el desglose por criterio, tambien en snake_case
                .andExpect(jsonPath("$[0].suggestion.criteria_scores[0].key").value("concepto"))
                .andExpect(jsonPath("$[0].suggestion.criteria_scores[0].weight").value(60))
                .andExpect(jsonPath("$[0].suggestion.criteria_scores[0].score").value(1.0))
                .andExpect(jsonPath("$[0].suggestion.criteria_scores[0].justification").value("Explica bien"));
    }

    @Test
    @DisplayName("HU34-CA1 / Task #4797 - el profesor dueno consulta el historial y recibe 200 con la lista")
    void aTeacherCanGetCorrectionHistory() throws Exception {
        when(corrections.history("b76ec63a-7200-57be-8d2b-3e8f7943ab96", false, CORRECTION)).thenReturn(List.of(
                new CorrectionHistoryResponse(1L, CORRECTION, "b76ec63a-7200-57be-8d2b-3e8f7943ab96", null, new BigDecimal("60.00"), null, Instant.now(),
                        null, null, null),
                new CorrectionHistoryResponse(2L, CORRECTION, "b76ec63a-7200-57be-8d2b-3e8f7943ab96", new BigDecimal("60.00"), new BigDecimal("75.00"),
                        "se contemplo el punto 3", Instant.now(), null, null, null)));

        this.mockMvc.perform(get(ONE + "/history")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "b76ec63a-7200-57be-8d2b-3e8f7943ab96")
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].id").value(1))
                .andExpect(jsonPath("$[0].previous_points").doesNotExist())
                .andExpect(jsonPath("$[0].new_points").value(60.00))
                .andExpect(jsonPath("$[1].previous_points").value(60.00))
                .andExpect(jsonPath("$[1].new_points").value(75.00))
                .andExpect(jsonPath("$[1].reason").value("se contemplo el punto 3"));
    }

    @Test
    @DisplayName("HU34 / Task #4797 - un ADMIN puede consultar el historial con flag isAdmin=true")
    void anAdminCanGetCorrectionHistory() throws Exception {
        when(corrections.history("fa14a6ca-6be9-5ab8-a56e-1814be9ac3ef", true, CORRECTION)).thenReturn(List.of());

        this.mockMvc.perform(get(ONE + "/history")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "fa14a6ca-6be9-5ab8-a56e-1814be9ac3ef")
                        .header(IdentityHeaders.USER_ROLES, "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    @DisplayName("HU34 / Task #4797 - un alumno recibe 403 al consultar el historial")
    void aStudentCannotGetCorrectionHistory() throws Exception {
        this.mockMvc.perform(get(ONE + "/history")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "8236c937-25c0-5daa-a36a-882e53713fcf")
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isForbidden());

        verify(corrections, never()).history(anyString(), any(Boolean.class), any());
    }

    @Test
    @DisplayName("HU54 - el profesor dueno ve las rectificaciones de la nota en snake_case")
    void aTeacherGetsTheRectificationsInSnakeCase() throws Exception {
        final UUID audit = UUID.randomUUID();
        when(corrections.rectifications("b76ec63a-7200-57be-8d2b-3e8f7943ab96", false, CORRECTION)).thenReturn(List.of(new GradeRectificationResponse(
                audit, 2, new BigDecimal("60.00"), new BigDecimal("80.50"), RectificationOrigin.MANUAL_UPDATE,
                "se contemplo el punto 3", "b76ec63a-7200-57be-8d2b-3e8f7943ab96", Instant.parse("2026-10-19T15:10:00Z"))));

        this.mockMvc.perform(get(ONE + "/rectifications")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "b76ec63a-7200-57be-8d2b-3e8f7943ab96")
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].audit_id").value(audit.toString()))
                .andExpect(jsonPath("$[0].grade_revision").value(2))
                .andExpect(jsonPath("$[0].previous_grade").value(60.00))
                .andExpect(jsonPath("$[0].new_grade").value(80.50))
                .andExpect(jsonPath("$[0].origin").value("MANUAL_UPDATE"))
                .andExpect(jsonPath("$[0].actor_id").value("b76ec63a-7200-57be-8d2b-3e8f7943ab96"))
                .andExpect(jsonPath("$[0].rectified_at").value("2026-10-19T15:10:00Z"));
    }

    @Test
    @DisplayName("HU54 - un ADMIN ve las rectificaciones con isAdmin=true")
    void anAdminGetsTheRectifications() throws Exception {
        when(corrections.rectifications("fa14a6ca-6be9-5ab8-a56e-1814be9ac3ef", true, CORRECTION)).thenReturn(List.of());

        this.mockMvc.perform(get(ONE + "/rectifications")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "fa14a6ca-6be9-5ab8-a56e-1814be9ac3ef")
                        .header(IdentityHeaders.USER_ROLES, "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    @DisplayName("HU54 - un alumno recibe 403 y las rectificaciones no se leen")
    void aStudentCannotGetTheRectifications() throws Exception {
        this.mockMvc.perform(get(ONE + "/rectifications")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "8236c937-25c0-5daa-a36a-882e53713fcf")
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isForbidden());

        verify(corrections, never()).rectifications(anyString(), any(Boolean.class), any());
    }

    @Test
    @DisplayName("HU36 extra - el conteo por contenido es solo del profesor y no trae al alumno")
    void theCountByContentIsOnlyForTheTeacherAndCarriesNoStudent() throws Exception {
        final UUID content = UUID.randomUUID();
        final UUID challenge = UUID.randomUUID();
        when(corrections.pendingByContent(TestOrganizations.PRIMARY, "b76ec63a-7200-57be-8d2b-3e8f7943ab96", null)).thenReturn(List.of(new PendingByContentResponse(content, challenge,
                12, Instant.parse("2026-10-12T17:00:00Z"), null, null)));

        this.mockMvc.perform(get(PATH + "/count")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "b76ec63a-7200-57be-8d2b-3e8f7943ab96")
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].content_id").value(content.toString()))
                .andExpect(jsonPath("$[0].challenge_id").value(challenge.toString()))
                .andExpect(jsonPath("$[0].pending").value(12))
                .andExpect(jsonPath("$[0].next_due_at").value("2026-10-12T17:00:00Z"));

        this.mockMvc.perform(get(PATH + "/count")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "8236c937-25c0-5daa-a36a-882e53713fcf")
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isForbidden());
    }
}
