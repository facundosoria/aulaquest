package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.config.AuthzConfiguration;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.dtos.CorrectionResponse;
import ar.edu.utn.frc.tup.p4.dtos.CorrectionSummaryResponse;
import ar.edu.utn.frc.tup.p4.dtos.DimensionEvidence;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationResponse;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionState;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSeverity;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSource;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.CorrectionNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.EngineExceptionHandler;
import ar.edu.utn.frc.tup.p4.services.CorrectionQueryService;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.GradingFeedbackResponse;
import ar.edu.utn.frc.tup.p4.services.CorrectionRequeueService;


import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Correction read web slice: role-gated access, the language cache header
 * and the localization of the student-safe feedback.
 */
@WebMvcTest(AttemptCorrectionController.class)
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({EngineExceptionHandler.class, SecurityConfig.class, GatewayIdentityFilter.class, AuthzConfiguration.class})
class AttemptCorrectionControllerTest {

    private static final String PATH = "/api/practical-challenge/attempts";
    private static final String ATTEMPT_ID = "attempt-1";
    private static final UUID CORRECTION_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CorrectionQueryService service;

    @MockitoBean
    private CorrectionRequeueService requeueService;

    @MockitoBean
    private ar.edu.utn.frc.tup.p4.services.GradingPlanAiPendingService aiPending;

    /** Boot 4 web slice has no security wiring; bring it in so the gateway filter runs. */
    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    @Test
    void readsTheCorrectionForTheOwningStudent() throws Exception {
        when(service.findLatest(ATTEMPT_ID, "10000000-0000-4000-8000-000000000001", true, false)).thenReturn(correction());

        mockMvc.perform(get(PATH + "/" + ATTEMPT_ID + "/correction").headers(student("10000000-0000-4000-8000-000000000001")))
                .andExpect(status().isOk())
                .andExpect(header().string("Vary", "Accept-Language"))
                .andExpect(jsonPath("$.attempt_id").value(ATTEMPT_ID))
                .andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    void readsTheCorrectionForAnAssignedProfessor() throws Exception {
        when(service.findLatest(ATTEMPT_ID, "20000000-0000-4000-8000-000000000003", false, false)).thenReturn(correction());

        mockMvc.perform(get(PATH + "/" + ATTEMPT_ID + "/correction").headers(professor()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verdict").value("PASS"));
    }

    @Test
    void readsTheCorrectionForAServiceCaller() throws Exception {
        when(service.findLatest(ATTEMPT_ID, "motor-service", false, true)).thenReturn(correction());

        mockMvc.perform(get(PATH + "/" + ATTEMPT_ID + "/correction").headers(service()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challenge_id").value("challenge-1"));
    }

    @Test
    void publishedLlmFeedbackIsStudentSafeAndDoesNotPretendToTranslateThePublishedTeacherText() throws Exception {
        var content = new GradingFeedbackResponse.Content("Published teacher guidance", List.of(
                new GradingFeedbackResponse.Criterion("code_quality", "Review the responsibility")), List.of());
        var published = new GradingFeedbackResponse(CORRECTION_ID, new BigDecimal("62.00"), "AUTOMATIC", true, 2,
                Instant.parse("2026-10-21T12:00:00Z"), content);
        var response = CorrectionResponse.builder().attemptId(ATTEMPT_ID).challengeId("challenge-1")
                .correctionId(CORRECTION_ID).status(EngineResultStatus.COMPLETED).profileVersion(null)
                .gradingFeedback(published).feedback(List.of(content.summary())).feedbackItems(List.of()).dimensions(List.of()).build();
        when(service.findLatest(ATTEMPT_ID, "10000000-0000-4000-8000-000000000001", true, false)).thenReturn(response);
        when(service.findById(ATTEMPT_ID, CORRECTION_ID, "10000000-0000-4000-8000-000000000001", true, false)).thenReturn(response);
        when(service.summary(ATTEMPT_ID, "10000000-0000-4000-8000-000000000001", true, false, "es"))
                .thenReturn(ar.edu.utn.frc.tup.p4.services.CorrectionSummaryMapper.map(response, List.of(), false, "es"));

        for (String suffix : List.of("/correction", "/corrections/" + CORRECTION_ID)) {
            mockMvc.perform(get(PATH + "/" + ATTEMPT_ID + suffix).headers(student("10000000-0000-4000-8000-000000000001"))
                            .header(HttpHeaders.ACCEPT_LANGUAGE, "es"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.grading_feedback.grade").value(62))
                    .andExpect(jsonPath("$.grading_feedback.content.summary").value("Published teacher guidance"))
                    .andExpect(jsonPath("$.quality").isEmpty())
                    .andExpect(jsonPath("$.profile_version").isEmpty())
                    .andExpect(jsonPath("$.grading_feedback.draft").doesNotExist())
                    .andExpect(jsonPath("$.grading_feedback.private_instruction_sections").doesNotExist());
        }
        mockMvc.perform(get(PATH + "/" + ATTEMPT_ID + "/correction/summary").headers(student("10000000-0000-4000-8000-000000000001"))
                        .header(HttpHeaders.ACCEPT_LANGUAGE, "es"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.grading_feedback.summary").value("Published teacher guidance"))
                .andExpect(jsonPath("$.grading_feedback.criterion_count").value(1))
                .andExpect(jsonPath("$.grading_feedback.content").doesNotExist());
    }

    @Test
    void localizesTheFeedbackAndTheEvidence() throws Exception {
        when(service.findLatest(ATTEMPT_ID, "20000000-0000-4000-8000-000000000003", false, false)).thenReturn(correctionWithFeedback());

        mockMvc.perform(get(PATH + "/" + ATTEMPT_ID + "/correction").headers(professor())
                        .header(HttpHeaders.ACCEPT_LANGUAGE, "en"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.feedback[0]").value("style message"))
                .andExpect(jsonPath("$.feedback_items[0].message").value("style message"))
                .andExpect(jsonPath("$.dimensions[0].evidence.issues[0].message").value("style message"));
    }

    @Test
    void localizingTheEvidenceKeepsTheResultsByComponent() throws Exception {
        FeedbackItem item = FeedbackItem.general(
                FeedbackSource.STATIC, "style", FeedbackSeverity.INFO, DimensionType.CORRECTNESS, "message");
        CorrectionResponse response = correction();
        response.setDimensions(List.of(EvaluationResponse.DimensionResponse.builder()
                .dimension(DimensionType.CORRECTNESS)
                .state(DimensionState.COMPLETED)
                .evidence(new DimensionEvidence(null, List.of(item), 1, 1, null, null, null, null, null, null,
                        List.of(new ar.edu.utn.frc.tup.p4.engine.runner.SuiteOutcome("basic", null, true, BigDecimal.ONE,
                                BigDecimal.ONE, true, "api")),
                        List.of(new ar.edu.utn.frc.tup.p4.engine.runner.ComponentOutcome("web", "COMPLETED",
                                "NO_HIDDEN_TESTS", "no_hidden_tests", BigDecimal.ZERO, BigDecimal.ZERO)), null, null, null))
                .build()));
        when(service.findLatest(ATTEMPT_ID, "20000000-0000-4000-8000-000000000003", false, false)).thenReturn(response);

        mockMvc.perform(get(PATH + "/" + ATTEMPT_ID + "/correction").headers(professor())
                        .header(HttpHeaders.ACCEPT_LANGUAGE, "en"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dimensions[0].evidence.suites[0].component_id").value("api"))
                .andExpect(jsonPath("$.dimensions[0].evidence.components[0].component_id").value("web"))
                .andExpect(jsonPath("$.dimensions[0].evidence.components[0].status").value("COMPLETED"))
                .andExpect(jsonPath("$.dimensions[0].evidence.components[0].compilation_status").value("NO_HIDDEN_TESTS"))
                .andExpect(jsonPath("$.dimensions[0].evidence.components[0].compilation_reason").value("no_hidden_tests"))
                .andExpect(jsonPath("$.dimensions[0].evidence.components[0].earned").value(0))
                .andExpect(jsonPath("$.dimensions[0].evidence.components[0].max").value(0));
    }

    @Test
    void describesEachDimensionInTheRequestedLanguageAndExplainsWhyItDoesNotCount() throws Exception {
        CorrectionResponse response = correction();
        response.setRubric(new ar.edu.utn.frc.tup.p4.dtos.CorrectionRubricResponse("CUSTOM", null, null,
                "Rubric", 1, 60.0, new ar.edu.utn.frc.tup.p4.dtos.EvaluationRubricResponse.Weights(50, 20, 20, 10, null),
                List.of("NAMING", "LONG_METHOD")));
        response.setDimensions(List.of(
                EvaluationResponse.DimensionResponse.builder()
                        .dimension(DimensionType.CORRECTNESS).state(DimensionState.COMPLETED)
                        .subScore(BigDecimal.valueOf(80)).weight(BigDecimal.valueOf(50)).build(),
                EvaluationResponse.DimensionResponse.builder()
                        .dimension(DimensionType.COMPLEXITY).state(DimensionState.NOT_APPLICABLE)
                        .weight(BigDecimal.ZERO)
                        .reason(ar.edu.utn.frc.tup.p4.engine.dimension.DimensionReason.NO_STATIC_ANALYZER)
                        .build(),
                EvaluationResponse.DimensionResponse.builder()
                        .dimension(DimensionType.STYLE).state(DimensionState.COMPLETED)
                        .subScore(BigDecimal.valueOf(90)).weight(BigDecimal.ZERO).build()));
        when(service.findLatest(ATTEMPT_ID, "20000000-0000-4000-8000-000000000003", false, false)).thenReturn(response);

        mockMvc.perform(get(PATH + "/" + ATTEMPT_ID + "/correction").headers(professor())
                        .header(HttpHeaders.ACCEPT_LANGUAGE, "pt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dimensions[0].description")
                        .value(org.hamcrest.Matchers.containsString("mínimo de corretude desta rúbrica é 60%")))
                .andExpect(jsonPath("$.dimensions[1].reason").value("NO_STATIC_ANALYZER"))
                .andExpect(jsonPath("$.dimensions[1].description")
                        .value(org.hamcrest.Matchers.containsString("média de ramos extras por função")))
                .andExpect(jsonPath("$.dimensions[1].description")
                        .value(org.hamcrest.Matchers.containsString("peso 0")))
                .andExpect(jsonPath("$.dimensions[2].description")
                        .value(org.hamcrest.Matchers.containsString("funções curtas")))
                .andExpect(jsonPath("$.dimensions[2].description")
                        .value(org.hamcrest.Matchers.containsString("peso 0")));
    }

    @Test
    void reportsAMissingAttemptAsNotFound() throws Exception {
        when(service.findLatest("missing", "10000000-0000-4000-8000-000000000001", true, false))
                .thenThrow(new AttemptNotFoundException("missing"));

        mockMvc.perform(get(PATH + "/missing/correction").headers(student("10000000-0000-4000-8000-000000000001")))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void reportsAnUnassignedProfessorAsForbidden() throws Exception {
        when(service.findLatest(ATTEMPT_ID, "20000000-0000-4000-8000-000000000003", false, false))
                .thenThrow(new AssessmentAccessDeniedException());

        mockMvc.perform(get(PATH + "/" + ATTEMPT_ID + "/correction").headers(professor()))
                .andExpect(status().isForbidden());
    }

    @Test
    void readsACorrectionByIdWithinItsAttempt() throws Exception {
        when(service.findById(ATTEMPT_ID, CORRECTION_ID, "10000000-0000-4000-8000-000000000001", true, false)).thenReturn(correction());

        mockMvc.perform(get(PATH + "/" + ATTEMPT_ID + "/corrections/" + CORRECTION_ID).headers(student("10000000-0000-4000-8000-000000000001")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.correction_id").value(CORRECTION_ID.toString()));
    }

    @Test
    void rejectsAnInvalidCorrectionIdentifier() throws Exception {
        mockMvc.perform(get(PATH + "/" + ATTEMPT_ID + "/corrections/not-a-uuid").headers(student("10000000-0000-4000-8000-000000000001")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void reportsAnUnknownCorrectionAsNotFound() throws Exception {
        when(service.findById(ATTEMPT_ID, CORRECTION_ID, "10000000-0000-4000-8000-000000000001", true, false))
                .thenThrow(new CorrectionNotFoundException(ATTEMPT_ID));

        mockMvc.perform(get(PATH + "/" + ATTEMPT_ID + "/corrections/" + CORRECTION_ID).headers(student("10000000-0000-4000-8000-000000000001")))
                .andExpect(status().isNotFound());
    }

    @Test
    void passesTheRequestedLanguageToTheSummary() throws Exception {
        when(service.summary(ATTEMPT_ID, "20000000-0000-4000-8000-000000000003", false, false, "en")).thenReturn(summary());

        mockMvc.perform(get(PATH + "/" + ATTEMPT_ID + "/correction/summary").headers(professor())
                        .header(HttpHeaders.ACCEPT_LANGUAGE, "en"))
                .andExpect(status().isOk())
                .andExpect(header().string("Vary", "Accept-Language"))
                .andExpect(jsonPath("$.attempt_id").value(ATTEMPT_ID))
                .andExpect(jsonPath("$.review_available").value(true));
    }

    @Test
    void reportsAMissingAttemptForTheSummaryAsNotFound() throws Exception {
        when(service.summary("missing", "20000000-0000-4000-8000-000000000003", false, false, null))
                .thenThrow(new AttemptNotFoundException("missing"));

        mockMvc.perform(get(PATH + "/missing/correction/summary").headers(professor()))
                .andExpect(status().isNotFound());
    }

    @Test
    void aProfessorCanAskToRetryThePendingAiNow() throws Exception {
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post(PATH + "/" + ATTEMPT_ID + "/ai-grading/retry").headers(professor()))
                .andExpect(status().isAccepted());

        org.mockito.Mockito.verify(aiPending).retryNow(ATTEMPT_ID, "20000000-0000-4000-8000-000000000003");
    }

    @Test
    void aStudentCannotRetryTheAi() throws Exception {
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post(PATH + "/" + ATTEMPT_ID + "/ai-grading/retry")
                        .headers(student("10000000-0000-4000-8000-000000000001")))
                .andExpect(status().isForbidden());

        org.mockito.Mockito.verifyNoInteractions(aiPending);
    }

    @Test
    void anAttemptOfAnotherOrganizationAnswersNotFound() throws Exception {
        org.mockito.Mockito.doThrow(new AttemptNotFoundException(ATTEMPT_ID)).when(aiPending)
                .retryNow(ATTEMPT_ID, "20000000-0000-4000-8000-000000000003");

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post(PATH + "/" + ATTEMPT_ID + "/ai-grading/retry").headers(professor()))
                .andExpect(status().isNotFound());
    }

    @Test
    void thePlanViewExposesTheProvisionalStateInSnakeCase() throws Exception {
        var pending = new ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews.ItemResult(
                "code_quality", "code_quality",
                ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan.Source.NON_DETERMINISTIC,
                BigDecimal.valueOf(50), BigDecimal.valueOf(50), true, 1, null, null, null, null,
                "Code quality", "Assess naming.", null, null, null, true, Instant.parse("2026-11-04T11:00:00Z"));
        var plan = new ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews.Result(UUID.randomUUID(), BigDecimal.valueOf(80),
                true, List.of(), List.of(pending), true, true);
        CorrectionResponse response = correction();
        response.setGradingPlan(plan);
        when(service.findById(ATTEMPT_ID, CORRECTION_ID, "motor-service", false, true)).thenReturn(response);

        mockMvc.perform(get(PATH + "/" + ATTEMPT_ID + "/corrections/" + CORRECTION_ID).headers(service()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.grading_plan.provisional").value(true))
                .andExpect(jsonPath("$.grading_plan.items[0].ai_pending").value(true))
                .andExpect(jsonPath("$.grading_plan.items[0].next_attempt_at").value("2026-11-04T11:00:00Z"));
    }

    @Test
    void rejectsCallersWithoutAnAllowedRole() throws Exception {
        mockMvc.perform(get(PATH + "/" + ATTEMPT_ID + "/correction").headers(user("30000000-0000-4000-8000-000000000002", "ADMIN")))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsCallsWithoutGatewayIdentity() throws Exception {
        mockMvc.perform(get(PATH + "/" + ATTEMPT_ID + "/correction"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void findByIdLocalizesDeterministicPlanItemsByAcceptLanguageAndKeepsLlmGuidance() throws Exception {
        var detItem = new ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews.ItemResult(
                "custom_item_1", "short_functions", ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan.Source.DETERMINISTIC,
                BigDecimal.valueOf(50), BigDecimal.valueOf(50), false, 1, null, BigDecimal.valueOf(80),
                BigDecimal.valueOf(40), BigDecimal.valueOf(40), "Custom teacher label", "Custom description",
                "El criterio se cumple parcialmente (80 de 100).", null, null, false, null);
        var llmItem = new ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews.ItemResult(
                "code_quality", "code_quality", ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan.Source.NON_DETERMINISTIC,
                BigDecimal.valueOf(50), BigDecimal.valueOf(50), false, 1, null, BigDecimal.valueOf(90),
                BigDecimal.valueOf(45), BigDecimal.valueOf(45), "Code quality", "Assess naming.",
                "Bom uso de nomes.", null, null, false, null);
        var plan = new ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews.Result(
                UUID.randomUUID(), BigDecimal.valueOf(85), true, List.of(), List.of(detItem, llmItem), true);
        var feedback = new ar.edu.utn.frc.tup.p4.assessment.review.web.dto.GradingFeedbackResponse(
                UUID.randomUUID(), BigDecimal.valueOf(85), "AUTOMATIC", false, 1, Instant.now(),
                new ar.edu.utn.frc.tup.p4.assessment.review.web.dto.GradingFeedbackResponse.Content(
                        "Resumo geral.", List.of(
                        new ar.edu.utn.frc.tup.p4.assessment.review.web.dto.GradingFeedbackResponse.Criterion(
                                "code_quality", "Bom uso de nomes.", "Mantenha nomes claros e curtos.")),
                        List.of(), "pt"));
        CorrectionResponse response = correction();
        response.setGradingPlan(plan);
        response.setGradingFeedback(feedback);
        when(service.findById(ATTEMPT_ID, CORRECTION_ID, "motor-service", false, true)).thenReturn(response);

        mockMvc.perform(get(PATH + "/" + ATTEMPT_ID + "/corrections/" + CORRECTION_ID)
                        .headers(service())
                        .header(HttpHeaders.ACCEPT_LANGUAGE, "en-US"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.grading_plan.items[0].item_id").value("custom_item_1"))
                .andExpect(jsonPath("$.grading_plan.items[0].ref_id").value("short_functions"))
                .andExpect(jsonPath("$.grading_plan.items[0].label").value("Short and simple functions"))
                .andExpect(jsonPath("$.grading_plan.items[0].description").value(
                        org.hamcrest.Matchers.containsString("Each function")))
                .andExpect(jsonPath("$.grading_plan.items[0].scoring_guidance").value(
                        org.hamcrest.Matchers.containsString("Keep every function")))
                .andExpect(jsonPath("$.grading_plan.items[0].feedback_language").doesNotExist())
                .andExpect(jsonPath("$.grading_plan.items[1].scoring_guidance")
                        .value("Mantenha nomes claros e curtos."))
                .andExpect(jsonPath("$.grading_plan.items[1].feedback_language").value("pt"));
    }

    @Test
    void localizesDeterministicPlanItemWithDistinctItemIdRefIdAndCustomLabelAcrossEsEnPt() throws Exception {
        var detItem = new ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews.ItemResult(
                "arbitrary_item_42", "single_responsibility",
                ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan.Source.DETERMINISTIC,
                BigDecimal.valueOf(100), BigDecimal.valueOf(100), false, 1, null, BigDecimal.valueOf(90),
                BigDecimal.valueOf(90), BigDecimal.valueOf(90), "Custom teacher label",
                "Custom teacher description", "El criterio se cumple casi por completo (90 de 100).", null, null, false, null);
        var plan = new ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews.Result(
                UUID.randomUUID(), BigDecimal.valueOf(90), true, List.of(), List.of(detItem), true);

        for (String lang : List.of("es-AR", "en-US", "pt-BR")) {
            CorrectionResponse response = correction();
            response.setGradingPlan(plan);
            when(service.findLatest(ATTEMPT_ID, "motor-service", false, true)).thenReturn(response);
            var expected = ar.edu.utn.frc.tup.p4.criteria.catalog.CriterionDescriptorMessages
                    .findDeterministic("single_responsibility", lang).orElseThrow();

            mockMvc.perform(get(PATH + "/" + ATTEMPT_ID + "/correction")
                            .headers(service())
                            .header(HttpHeaders.ACCEPT_LANGUAGE, lang))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.grading_plan.items[0].item_id").value("arbitrary_item_42"))
                    .andExpect(jsonPath("$.grading_plan.items[0].ref_id").value("single_responsibility"))
                    .andExpect(jsonPath("$.grading_plan.items[0].label").value(expected.label()))
                    .andExpect(jsonPath("$.grading_plan.items[0].description").value(expected.description()))
                    .andExpect(jsonPath("$.grading_plan.items[0].scoring_guidance").value(expected.scoringGuidance()));
        }
    }

    @Test
    void aPlanItemWithoutDescriptionReceivesALocalizedDefaultInsteadOfAnEmptyText() throws Exception {
        var deterministic = new ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews.ItemResult(
                "custom_item", "unknown_ref", ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan.Source.DETERMINISTIC,
                BigDecimal.valueOf(50), BigDecimal.valueOf(50), false, 1, null, BigDecimal.valueOf(80),
                BigDecimal.valueOf(40), BigDecimal.valueOf(40), "Custom label", null, null, null, null, false, null);
        var llmItem = new ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews.ItemResult(
                "code_quality", "code_quality",
                ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan.Source.NON_DETERMINISTIC,
                BigDecimal.valueOf(50), BigDecimal.valueOf(50), false, 1, null, BigDecimal.valueOf(90),
                BigDecimal.valueOf(45), BigDecimal.valueOf(45), "Code quality", "   ", null, null, null, false, null);
        var plan = new ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews.Result(
                UUID.randomUUID(), BigDecimal.valueOf(85), true, List.of(), List.of(deterministic, llmItem), true);
        CorrectionResponse response = correction();
        response.setGradingPlan(plan);
        when(service.findLatest(ATTEMPT_ID, "motor-service", false, true)).thenReturn(response);

        mockMvc.perform(get(PATH + "/" + ATTEMPT_ID + "/correction").headers(service())
                        .header(HttpHeaders.ACCEPT_LANGUAGE, "es"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.grading_plan.items[0].description")
                        .value(org.hamcrest.Matchers.containsString("Criterio determinístico del plan")))
                .andExpect(jsonPath("$.grading_plan.items[1].description")
                        .value(org.hamcrest.Matchers.containsString("evaluador automático")));
    }

    @Test
    void mixedV4AndV5PlanDoesNotClaimLanguageOnCorrectionResponseItems() throws Exception {
        var v4Item = new ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews.ItemResult(
                "legacy_design", "legacy_design",
                ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan.Source.NON_DETERMINISTIC,
                BigDecimal.valueOf(50), BigDecimal.valueOf(50), false, 1, null, BigDecimal.valueOf(75),
                BigDecimal.valueOf(37.5), BigDecimal.valueOf(37.5), "Legacy design", "Assess modular structure.",
                "Separar responsabilidades.", null, null, false, null);
        var v5Item = new ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews.ItemResult(
                "code_quality", "code_quality",
                ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan.Source.NON_DETERMINISTIC,
                BigDecimal.valueOf(50), BigDecimal.valueOf(50), false, 1, null, BigDecimal.valueOf(90),
                BigDecimal.valueOf(45), BigDecimal.valueOf(45), "Code quality", "Assess naming.",
                "Clear method names.", "Use descriptive names across all classes.", null, false, null);
        var plan = new ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews.Result(
                UUID.randomUUID(), BigDecimal.valueOf(82.5), true, List.of(), List.of(v4Item, v5Item), true);
        var feedback = new ar.edu.utn.frc.tup.p4.assessment.review.web.dto.GradingFeedbackResponse(
                UUID.randomUUID(), BigDecimal.valueOf(82.5), "AUTOMATIC", false, 1, Instant.now(),
                new ar.edu.utn.frc.tup.p4.assessment.review.web.dto.GradingFeedbackResponse.Content(
                        "La evaluación automática terminó.", List.of(
                        new ar.edu.utn.frc.tup.p4.assessment.review.web.dto.GradingFeedbackResponse.Criterion(
                                "legacy_design", "Separar responsabilidades.", null),
                        new ar.edu.utn.frc.tup.p4.assessment.review.web.dto.GradingFeedbackResponse.Criterion(
                                "code_quality", "Clear method names.", "Use descriptive names across all classes.")),
                        List.of(), null));
        CorrectionResponse response = correction();
        response.setGradingPlan(plan);
        response.setGradingFeedback(feedback);
        when(service.findLatest(ATTEMPT_ID, "motor-service", false, true)).thenReturn(response);

        mockMvc.perform(get(PATH + "/" + ATTEMPT_ID + "/correction")
                        .headers(service())
                        .header(HttpHeaders.ACCEPT_LANGUAGE, "en-US"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.grading_feedback.content.language").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.grading_plan.items[0].scoring_guidance").doesNotExist())
                .andExpect(jsonPath("$.grading_plan.items[0].feedback_language").doesNotExist())
                .andExpect(jsonPath("$.grading_plan.items[1].scoring_guidance")
                        .value("Use descriptive names across all classes."))
                .andExpect(jsonPath("$.grading_plan.items[1].feedback_language").doesNotExist());
    }

    private static CorrectionResponse correction() {
        return CorrectionResponse.builder()
                .attemptId(ATTEMPT_ID)
                .challengeId("challenge-1")
                .correctionId(CORRECTION_ID)
                .status(EngineResultStatus.COMPLETED)
                .verdict("PASS")
                .quality(BigDecimal.valueOf(90))
                .profileVersion(1)
                .engineVersion("engine-1")
                .submittedSha("0123456789abcdef0123456789abcdef01234567")
                .evaluatedAt(Instant.parse("2026-10-01T12:00:00Z"))
                .build();
    }

    private static CorrectionResponse correctionWithFeedback() {
        FeedbackItem item = FeedbackItem.general(
                FeedbackSource.STATIC, "style", FeedbackSeverity.INFO, DimensionType.STYLE, "style message");
        CorrectionResponse response = correction();
        response.setFeedbackItems(List.of(item));
        response.setDimensions(List.of(EvaluationResponse.DimensionResponse.builder()
                .dimension(DimensionType.STYLE)
                .state(DimensionState.COMPLETED)
                .evidence(new DimensionEvidence(null, List.of(item), null, null, null, null, null, null, null, null, null, null, null, null, null))
                .build()));
        return response;
    }

    private static CorrectionSummaryResponse summary() {
        return new CorrectionSummaryResponse(ATTEMPT_ID, "challenge-1", CORRECTION_ID,
                EngineResultStatus.COMPLETED, "PASS", null, BigDecimal.valueOf(90), 100, List.of(),
                true, true, false, Instant.parse("2026-10-01T12:00:00Z"));
    }

    private HttpHeaders student(String id) {
        return user(id, "STUDENT");
    }

    private HttpHeaders professor() {
        return user("20000000-0000-4000-8000-000000000003", "PROFESSOR");
    }

    private HttpHeaders user(String id, String role) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, id);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        headers.add(IdentityHeaders.USER_ROLES, role);
        return headers;
    }

    private HttpHeaders service() {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "service");
        headers.add(IdentityHeaders.SERVICE_ID, "motor-service");
        headers.add(IdentityHeaders.SERVICE_SCOPES, "MS,practical-challenge.ping.read");
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }
}
