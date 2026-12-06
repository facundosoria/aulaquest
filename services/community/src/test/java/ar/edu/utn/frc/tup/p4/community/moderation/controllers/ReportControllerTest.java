package ar.edu.utn.frc.tup.p4.community.moderation.controllers;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ReportItemResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ReportPageResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ReportResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.services.ReportModerationService;
import ar.edu.utn.frc.tup.p4.community.moderation.services.ReportService;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@SpringJUnitWebConfig(classes = {
        ReportControllerTest.WebConfig.class,
        GlobalExceptionHandler.class,
        ReportController.class
})
class ReportControllerTest {

    @Autowired
    private ReportService reportService;

    @Autowired
    private ReportModerationService reportModerationService;

    private MockMvc mockMvc;

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID TARGET_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();
    private static final GatewayPrincipal PRINCIPAL = GatewayPrincipal.person(USER_ID, Set.of("STUDENT"));

    @Configuration
    @EnableWebMvc
    static class WebConfig implements WebMvcConfigurer {

        @Bean
        ReportService reportService() {
            return mock(ReportService.class);
        }

        @Bean
        ReportModerationService reportModerationService() {
            return mock(ReportModerationService.class);
        }

        @Override
        public void addArgumentResolvers(final List<HandlerMethodArgumentResolver> resolvers) {
            resolvers.add(new HandlerMethodArgumentResolver() {
                @Override
                public boolean supportsParameter(final MethodParameter parameter) {
                    return parameter.hasParameterAnnotation(AuthenticationPrincipal.class);
                }

                @Override
                public Object resolveArgument(final MethodParameter parameter,
                                              final ModelAndViewContainer mavContainer,
                                              final NativeWebRequest webRequest,
                                              final WebDataBinderFactory binderFactory) {
                    return PRINCIPAL;
                }
            });
        }
    }

    @BeforeEach
    void setUp(final WebApplicationContext context) {
        reset(reportService);
        reset(reportModerationService);
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    @DisplayName("POST /api/community/cohorts/{cohortId}/reports responde 201 Created con el reporte")
    void createReportReturns201() throws Exception {
        ReportResponse response = new ReportResponse(
                UUID.randomUUID(), COHORT_ID, "POST", TARGET_ID, "OFFENSIVE", null, "PENDING", Instant.now());
        when(reportService.createReport(eq(COHORT_ID), any(), any())).thenReturn(response);

        mockMvc.perform(post("/api/community/cohorts/{cohortId}/reports", COHORT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"target_type\":\"POST\",\"target_id\":\"" + TARGET_ID
                                + "\",\"reason\":\"OFFENSIVE\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(response.id().toString()))
                .andExpect(jsonPath("$.cohort_id").value(COHORT_ID.toString()))
                .andExpect(jsonPath("$.target_type").value("POST"))
                .andExpect(jsonPath("$.target_id").value(TARGET_ID.toString()))
                .andExpect(jsonPath("$.reason").value("OFFENSIVE"))
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    @DisplayName("POST /reports con motivo OTHER y descripcion responde 201 Created")
    void createReportWithOtherReasonReturns201() throws Exception {
        ReportResponse response = new ReportResponse(
                UUID.randomUUID(), COHORT_ID, "ANSWER", TARGET_ID, "OTHER", "detalle", "PENDING", Instant.now());
        when(reportService.createReport(eq(COHORT_ID), any(), any())).thenReturn(response);

        mockMvc.perform(post("/api/community/cohorts/{cohortId}/reports", COHORT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"target_type\":\"ANSWER\",\"target_id\":\"" + TARGET_ID
                                + "\",\"reason\":\"OTHER\",\"description\":\"detalle\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.reason").value("OTHER"))
                .andExpect(jsonPath("$.description").value("detalle"));
    }

    @Test
    @DisplayName("POST /reports sin target_type responde 422 validation-failed")
    void createReportWithoutTargetTypeReturns422() throws Exception {
        mockMvc.perform(post("/api/community/cohorts/{cohortId}/reports", COHORT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"target_id\":\"" + TARGET_ID + "\",\"reason\":\"SPAM\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.errors[0].field").value("target_type"));
    }

    @Test
    @DisplayName("POST /reports con reason invalido responde 400 bad-request")
    void createReportWithInvalidReasonReturns400() throws Exception {
        mockMvc.perform(post("/api/community/cohorts/{cohortId}/reports", COHORT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"target_type\":\"POST\",\"target_id\":\"" + TARGET_ID
                                + "\",\"reason\":\"NOT_A_REASON\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/bad-request"));
    }

    @Test
    @DisplayName("POST /reports con cohortId invalido responde 400 bad-request")
    void createReportWithMalformedCohortReturns400() throws Exception {
        mockMvc.perform(post("/api/community/cohorts/{cohortId}/reports", "not-a-uuid")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"target_type\":\"POST\",\"target_id\":\"" + TARGET_ID + "\",\"reason\":\"SPAM\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/bad-request"));
    }

    @Test
    @DisplayName("POST /reports cuando falta descripcion en OTHER responde 422 validation-failed")
    void createReportWhenOtherWithoutDescriptionReturns422() throws Exception {
        when(reportService.createReport(eq(COHORT_ID), any(), any()))
                .thenThrow(CommunityException.validationFailed("description es obligatoria"));

        mockMvc.perform(post("/api/community/cohorts/{cohortId}/reports", COHORT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"target_type\":\"POST\",\"target_id\":\"" + TARGET_ID + "\",\"reason\":\"OTHER\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"));
    }

    @Test
    @DisplayName("POST /reports duplicado responde 409 conflict")
    void createReportDuplicateReturns409() throws Exception {
        when(reportService.createReport(eq(COHORT_ID), any(), any()))
                .thenThrow(CommunityException.conflict("Ya reportaste este contenido"));

        mockMvc.perform(post("/api/community/cohorts/{cohortId}/reports", COHORT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"target_type\":\"POST\",\"target_id\":\"" + TARGET_ID + "\",\"reason\":\"SPAM\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/conflict"));
    }

    @Test
    @DisplayName("POST /reports sobre contenido inexistente responde 404 not-found")
    void createReportTargetNotFoundReturns404() throws Exception {
        when(reportService.createReport(eq(COHORT_ID), any(), any()))
                .thenThrow(CommunityException.notFound("Contenido no encontrado en la cohorte"));

        mockMvc.perform(post("/api/community/cohorts/{cohortId}/reports", COHORT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"target_type\":\"POST\",\"target_id\":\"" + TARGET_ID + "\",\"reason\":\"SPAM\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"));
    }

    @Test
    @DisplayName("POST /reports cuando el usuario no es miembro responde 403 access-denied")
    void createReportWhenNotMemberReturns403() throws Exception {
        when(reportService.createReport(eq(COHORT_ID), any(), any()))
                .thenThrow(CommunityException.accessDenied("No eres miembro de la cohorte"));

        mockMvc.perform(post("/api/community/cohorts/{cohortId}/reports", COHORT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"target_type\":\"POST\",\"target_id\":\"" + TARGET_ID + "\",\"reason\":\"SPAM\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/reports responde 200 con la pagina y el total")
    void listReportsReturns200() throws Exception {
        ReportItemResponse item = item("PENDING");
        when(reportModerationService.list(eq(COHORT_ID), any(), any()))
                .thenReturn(new ReportPageResponse(List.of(item), 0, 20, 1));

        mockMvc.perform(get("/api/community/cohorts/{cohortId}/reports", COHORT_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].id").value(item.id().toString()))
                .andExpect(jsonPath("$.items[0].target_type").value("POST"))
                .andExpect(jsonPath("$.items[0].status").value("PENDING"))
                .andExpect(jsonPath("$.items[0].target_post_id").value(item.targetPostId().toString()))
                .andExpect(jsonPath("$.items[0].reporter_display_name").value(item.reporterDisplayName()))
                .andExpect(jsonPath("$.items[0].target_author_display_name").value(item.targetAuthorDisplayName()))
                .andExpect(jsonPath("$.items[0].target_author_user_id").value(item.targetAuthorUserId().toString()))
                .andExpect(jsonPath("$.items[0].target_excerpt").value("contenido reportado"));
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/reports con status invalido responde 422 validation-failed")
    void listReportsWithInvalidStatusReturns422() throws Exception {
        mockMvc.perform(get("/api/community/cohorts/{cohortId}/reports", COHORT_ID)
                        .param("status", "NOT_A_STATUS")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.errors[0].field").value("status"));
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/reports con size fuera de rango responde 422 validation-failed")
    void listReportsWithOutOfRangeSizeReturns422() throws Exception {
        mockMvc.perform(get("/api/community/cohorts/{cohortId}/reports", COHORT_ID)
                        .param("size", "51")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.errors[0].field").value("size"));
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/reports cuando la comunidad no existe responde 404 not-found")
    void listReportsWhenCommunityMissingReturns404() throws Exception {
        when(reportModerationService.list(eq(COHORT_ID), any(), any()))
                .thenThrow(CommunityException.notFound("Comunidad no encontrada"));

        mockMvc.perform(get("/api/community/cohorts/{cohortId}/reports", COHORT_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"));
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/reports sin permiso responde 403 access-denied")
    void listReportsWithoutPermissionReturns403() throws Exception {
        when(reportModerationService.list(eq(COHORT_ID), any(), any()))
                .thenThrow(CommunityException.accessDenied("Permiso insuficiente"));

        mockMvc.perform(get("/api/community/cohorts/{cohortId}/reports", COHORT_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));
    }

    @Test
    @DisplayName("PATCH /reports/{reportId} responde 200 con el reporte resuelto")
    void resolveReportReturns200() throws Exception {
        ReportItemResponse resolved = item("RESOLVED");
        when(reportModerationService.resolve(eq(TARGET_ID), any(), any())).thenReturn(resolved);

        mockMvc.perform(patch("/api/community/reports/{reportId}", TARGET_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"RESOLVED\",\"resolution_notes\":\"spam confirmado\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(resolved.id().toString()))
                .andExpect(jsonPath("$.status").value("RESOLVED"))
                .andExpect(jsonPath("$.resolution_notes").value("notas"));
    }

    @Test
    @DisplayName("PATCH /reports/{reportId} sin resolution_notes responde 422 validation-failed")
    void resolveReportWithoutNotesReturns422() throws Exception {
        mockMvc.perform(patch("/api/community/reports/{reportId}", TARGET_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"RESOLVED\",\"resolution_notes\":\"  \"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.errors[0].field").value("resolution_notes"));
    }

    @Test
    @DisplayName("PATCH /reports/{reportId} con status PENDING responde 422 validation-failed")
    void resolveReportWithPendingStatusReturns422() throws Exception {
        when(reportModerationService.resolve(eq(TARGET_ID), any(), any()))
                .thenThrow(CommunityException.validationFailed("status debe ser RESOLVED o DISMISSED"));

        mockMvc.perform(patch("/api/community/reports/{reportId}", TARGET_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"PENDING\",\"resolution_notes\":\"nota\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"));
    }

    @Test
    @DisplayName("PATCH /reports/{reportId} ya resuelto responde 409 conflict")
    void resolveReportAlreadyResolvedReturns409() throws Exception {
        when(reportModerationService.resolve(eq(TARGET_ID), any(), any()))
                .thenThrow(CommunityException.conflict("El reporte ya fue resuelto"));

        mockMvc.perform(patch("/api/community/reports/{reportId}", TARGET_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DISMISSED\",\"resolution_notes\":\"nota\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/conflict"));
    }

    @Test
    @DisplayName("PATCH /reports/{reportId} inexistente responde 404 not-found")
    void resolveUnknownReportReturns404() throws Exception {
        when(reportModerationService.resolve(eq(TARGET_ID), any(), any()))
                .thenThrow(CommunityException.notFound("Reporte no encontrado"));

        mockMvc.perform(patch("/api/community/reports/{reportId}", TARGET_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DISMISSED\",\"resolution_notes\":\"nota\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"));
    }

    @Test
    @DisplayName("PATCH /reports/{reportId} con status invalido responde 400 bad-request")
    void resolveReportWithInvalidStatusReturns400() throws Exception {
        mockMvc.perform(patch("/api/community/reports/{reportId}", TARGET_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"NOT_A_STATUS\",\"resolution_notes\":\"nota\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/bad-request"));
    }

    private static ReportItemResponse item(final String status) {
        final boolean resolved = "RESOLVED".equals(status);
        return new ReportItemResponse(UUID.randomUUID(), COHORT_ID, "POST", TARGET_ID, TARGET_ID, "SPAM", null,
                status, USER_ID, "Reporter", null, Instant.now(), resolved ? USER_ID : null,
                resolved ? "Moderador" : null, resolved ? Instant.now() : null, resolved ? "notas" : null, null, TARGET_ID, "Target Author", null,
                "contenido reportado", resolved);
    }
}
