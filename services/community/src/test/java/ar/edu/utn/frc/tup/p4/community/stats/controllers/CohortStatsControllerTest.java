package ar.edu.utn.frc.tup.p4.community.stats.controllers;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.stats.dtos.CohortStatsResponse;
import ar.edu.utn.frc.tup.p4.community.stats.services.CohortStatsService;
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

/**
 * Web slice tests for {@link CohortStatsController} validating parameter binding and RFC 9457 error mapping.
 *
 * <p>Note: Real role authorization and filter security are exercised in the corresponding
 * EndpointIT integration tests; in this slice, @AuthenticationPrincipal is stubbed and 403
 * scenarios verify domain exception translation into ProblemDetail.
 */
@SpringJUnitWebConfig(classes = {
        CohortStatsControllerTest.WebConfig.class,
        GlobalExceptionHandler.class,
        CohortStatsController.class
})
class CohortStatsControllerTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID PROFESSOR_ID = UUID.randomUUID();
    private static final GatewayPrincipal PRINCIPAL =
            GatewayPrincipal.person(PROFESSOR_ID, Set.of("PROFESSOR"));

    @Autowired
    private CohortStatsService statsService;

    private MockMvc mockMvc;

    @Configuration
    @EnableWebMvc
    static class WebConfig implements WebMvcConfigurer {

        @Bean
        CohortStatsService cohortStatsService() {
            return mock(CohortStatsService.class);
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
        reset(statsService);
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/stats returns 200 with complete indicators payload")
    void getStatsReturnsOkWithPayload() throws Exception {
        final CohortStatsResponse response = new CohortStatsResponse(
                COHORT_ID, "OK", Instant.parse("2026-10-31T09:00:00Z"),
                45L, 3L, 12L, 1L, 24L, 1850.5, 75.0
        );

        when(statsService.stats(eq(COHORT_ID), eq(PRINCIPAL))).thenReturn(response);

        mockMvc.perform(get("/api/community/cohorts/{cohortId}/stats", COHORT_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cohort_id").value(COHORT_ID.toString()))
                .andExpect(jsonPath("$.status").value("OK"))
                .andExpect(jsonPath("$.posts").value(45))
                .andExpect(jsonPath("$.questions_unanswered").value(3))
                .andExpect(jsonPath("$.answers_validated_by_teacher").value(12))
                .andExpect(jsonPath("$.open_reports").value(1))
                .andExpect(jsonPath("$.active_participants_7d").value(24))
                .andExpect(jsonPath("$.median_first_response_seconds").value(1850.5))
                .andExpect(jsonPath("$.questions_resolved_pct").value(75.0));

        verify(statsService).stats(COHORT_ID, PRINCIPAL);
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/stats returns 200 with NO_DATA status when community is empty")
    void getStatsReturnsNoDataStatus() throws Exception {
        final CohortStatsResponse noDataResponse = new CohortStatsResponse(
                COHORT_ID, "NO_DATA", Instant.parse("2026-10-31T09:00:00Z"),
                0L, 0L, 0L, 0L, 0L, null, null
        );

        when(statsService.stats(eq(COHORT_ID), eq(PRINCIPAL))).thenReturn(noDataResponse);

        mockMvc.perform(get("/api/community/cohorts/{cohortId}/stats", COHORT_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NO_DATA"))
                .andExpect(jsonPath("$.posts").value(0))
                .andExpect(jsonPath("$.median_first_response_seconds").doesNotExist())
                .andExpect(jsonPath("$.questions_resolved_pct").doesNotExist());
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/stats returns 403 when user lacks permissions")
    void getStatsReturnsForbidden() throws Exception {
        when(statsService.stats(eq(COHORT_ID), eq(PRINCIPAL)))
                .thenThrow(CommunityException.accessDenied("Sin acceso a las metricas de cohorte"));

        mockMvc.perform(get("/api/community/cohorts/{cohortId}/stats", COHORT_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.title").value("Access denied"));
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/stats returns 404 when cohort does not exist")
    void getStatsReturnsNotFound() throws Exception {
        when(statsService.stats(eq(COHORT_ID), eq(PRINCIPAL)))
                .thenThrow(CommunityException.notFound("Cohorte no encontrada"));

        mockMvc.perform(get("/api/community/cohorts/{cohortId}/stats", COHORT_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Not found"));
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/stats returns 400 when cohortId is invalid UUID")
    void getStatsReturnsBadRequestOnInvalidUuid() throws Exception {
        mockMvc.perform(get("/api/community/cohorts/{cohortId}/stats", "invalid-id")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest());
    }
}
